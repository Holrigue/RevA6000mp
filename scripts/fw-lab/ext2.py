"""ext2 (little-endian): read a file and modify it IN PLACE, at constant size.

RevA6000mp — firmware test bench, EMULATOR ONLY. GPLv3.

The A6000 /usr (nflasha15, decompressed from TPZL) is a 155,516,928-byte ext2 with 1 KiB blocks
(a6000-fw-decomp, docs/gui/g09 and g04). Only the DATA BLOCKS of the target file are touched, with
the same number of bytes: inodes, bitmaps, directories and layout stay identical to Sony's.
So e2fsck has nothing to complain about (ext2 has no data checksum).
"""
from __future__ import annotations

import stat
import struct
from dataclasses import dataclass

SB_OFFSET = 1024
MAGIC = 0xEF53
INCOMPAT_EXTENTS = 0x40
ROOT_INO = 2


class Ext2Error(ValueError):
    pass


@dataclass(frozen=True)
class Entry:
    path: str
    ino: int
    mode: int
    size: int

    @property
    def is_dir(self) -> bool:
        return stat.S_ISDIR(self.mode)

    @property
    def is_file(self) -> bool:
        return stat.S_ISREG(self.mode)


class Ext2:
    def __init__(self, data: bytes):
        if len(data) < SB_OFFSET + 1024:
            raise Ext2Error("image too short")
        sb = data[SB_OFFSET:SB_OFFSET + 1024]
        if struct.unpack_from("<H", sb, 56)[0] != MAGIC:
            raise Ext2Error("ext2 magic (0xEF53) missing at 1024+56")
        self.data = data
        (self.inodes_count, self.blocks_count) = struct.unpack_from("<II", sb, 0)
        self.first_data_block, log_bs = struct.unpack_from("<II", sb, 20)
        self.bs = 1024 << log_bs
        self.blocks_per_group = struct.unpack_from("<I", sb, 32)[0]
        self.inodes_per_group = struct.unpack_from("<I", sb, 40)[0]
        rev = struct.unpack_from("<I", sb, 76)[0]
        self.inode_size = struct.unpack_from("<H", sb, 88)[0] if rev >= 1 else 128
        self.incompat = struct.unpack_from("<I", sb, 96)[0] if rev >= 1 else 0
        if self.incompat & INCOMPAT_EXTENTS:
            raise Ext2Error("extents (ext4) not supported")
        if self.blocks_count * self.bs > len(data):
            raise Ext2Error(f"truncated image: {self.blocks_count} blocks of {self.bs} B > {len(data)} B")
        self.gdt = (self.first_data_block + 1) * self.bs

    @property
    def size(self) -> int:
        return self.blocks_count * self.bs

    # ------------------------------------------------------------------ inodes

    def _inode_pos(self, ino: int) -> int:
        if not 1 <= ino <= self.inodes_count:
            raise Ext2Error(f"inode out of range: {ino}")
        group, index = divmod(ino - 1, self.inodes_per_group)
        table = struct.unpack_from("<I", self.data, self.gdt + 32 * group + 8)[0]
        return table * self.bs + index * self.inode_size

    def _inode(self, ino: int) -> tuple[int, int, tuple[int, ...]]:
        p = self._inode_pos(ino)
        mode = struct.unpack_from("<H", self.data, p)[0]
        size = struct.unpack_from("<I", self.data, p + 4)[0]
        if stat.S_ISREG(mode):
            size |= struct.unpack_from("<I", self.data, p + 108)[0] << 32
        blocks = struct.unpack_from("<15I", self.data, p + 40)
        return mode, size, blocks

    def _ptrs(self, block: int) -> tuple[int, ...]:
        return struct.unpack_from(f"<{self.bs // 4}I", self.data, block * self.bs)

    def file_blocks(self, ino: int) -> list[int]:
        """Physical block numbers of the file, in logical order (0 = hole)."""
        mode, size, b = self._inode(ino)
        if stat.S_ISLNK(mode) and size < 60:
            return []                                    # "fast" symlink
        n = (size + self.bs - 1) // self.bs
        out: list[int] = list(b[:12])

        def walk(block: int, depth: int) -> None:
            if len(out) >= n:
                return
            if block == 0:
                out.extend([0] * min(n - len(out), (self.bs // 4) ** depth))
                return
            for p in self._ptrs(block):
                if len(out) >= n:
                    return
                if depth == 1:
                    out.append(p)
                else:
                    walk(p, depth - 1)

        walk(b[12], 1)
        walk(b[13], 2)
        walk(b[14], 3)
        return out[:n]

    # ------------------------------------------------------------------ directories

    def _dir(self, ino: int) -> list[tuple[str, int]]:
        mode, size, _b = self._inode(ino)
        if not stat.S_ISDIR(mode):
            raise Ext2Error(f"inode {ino} is not a directory")
        out = []
        for blk in self.file_blocks(ino):
            if blk == 0:
                continue
            base, pos = blk * self.bs, 0
            while pos < self.bs:
                child, rec_len, name_len = struct.unpack_from("<IHB", self.data, base + pos)
                if rec_len < 8:
                    raise Ext2Error(f"invalid directory entry (inode {ino})")
                if child:
                    name = self.data[base + pos + 8:base + pos + 8 + name_len].decode("utf-8", "replace")
                    if name not in (".", ".."):
                        out.append((name, child))
                pos += rec_len
        return out

    def entries(self) -> list[Entry]:
        out: list[Entry] = []

        def walk(prefix: str, ino: int, depth: int) -> None:
            if depth > 64:
                raise Ext2Error("directory tree too deep")
            for name, child in self._dir(ino):
                mode, size, _b = self._inode(child)
                path = prefix + "/" + name
                out.append(Entry(path, child, mode, size))
                if stat.S_ISDIR(mode):
                    walk(path, child, depth + 1)

        mode, size, _b = self._inode(ROOT_INO)
        out.append(Entry("/", ROOT_INO, mode, size))
        walk("", ROOT_INO, 0)
        return out

    def find(self, path: str) -> Entry:
        ino = ROOT_INO
        parts = [p for p in path.strip("/").split("/") if p]
        for i, part in enumerate(parts):
            hit = [c for n, c in self._dir(ino) if n == part]
            if not hit:
                raise Ext2Error(f"not found: /{'/'.join(parts[:i + 1])}")
            ino = hit[0]
        mode, size, _b = self._inode(ino)
        return Entry("/" + "/".join(parts), ino, mode, size)

    def read(self, path: str) -> bytes:
        e = self.find(path)
        if not e.is_file:
            raise Ext2Error(f"not a regular file: {e.path}")
        out = bytearray()
        for blk in self.file_blocks(e.ino):
            out += b"\0" * self.bs if blk == 0 else self.data[blk * self.bs:(blk + 1) * self.bs]
        return bytes(out[:e.size])

    # ------------------------------------------------------------------ patch

    def patch_file(self, path: str, new_content: bytes) -> tuple[bytes, list[int]]:
        """(new image, modified bytes [start, end)): same size, only data blocks change."""
        e = self.find(path)
        if not e.is_file:
            raise Ext2Error(f"not a regular file: {e.path}")
        if len(new_content) != e.size:
            raise Ext2Error("the new content must have exactly the same size")
        img = bytearray(self.data)
        touched: list[int] = []
        for i, blk in enumerate(self.file_blocks(e.ino)):
            lo, hi = i * self.bs, min((i + 1) * self.bs, e.size)
            old = self.data[blk * self.bs:blk * self.bs + (hi - lo)] if blk else b"\0" * (hi - lo)
            if old == new_content[lo:hi]:
                continue
            if blk == 0:
                raise Ext2Error("sparse block (hole): cannot be modified without allocating a block")
            img[blk * self.bs:blk * self.bs + (hi - lo)] = new_content[lo:hi]
            touched.append(blk)
        if not touched:
            raise Ext2Error("no change")
        return bytes(img), touched
