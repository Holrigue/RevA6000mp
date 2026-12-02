"""cramfs (Linux, little-endian) : lecture et patch d'un fichier À TAILLE CONSTANTE.

RevA6000mp — banc d'essai firmware, ÉMULATEUR UNIQUEMENT. GPLv3.

Pourquoi « à taille constante » : remplacer le contenu d'une page de 4096 B d'un fichier par un
nouveau flux zlib qui tient dans l'emplacement de l'ancien (complété par des zéros) ne déplace
rien d'autre dans l'image. L'image cramfs garde sa taille, donc la partition TPZL qui la contient
ne change que dans les blocs touchés (voir fwlab.py). Le noyau Linux décompresse chaque page avec
inflate(Z_FINISH) et s'arrête à la fin du flux : les zéros qui suivent ne sont pas lus.

Format (fs/cramfs/cramfs_fs.h) :
  superbloc 76 B : magic, size, flags, future, signature[16], fsid{crc, edition, blocks, files},
                   name[16], inode racine (12 B)
  inode 12 B     : mode:16 uid:16 | size:24 gid:8 | namelen:6 offset:26 (offset en mots de 4 B)
  fichier        : tableau de ceil(size/4096) pointeurs u32 (fin de chaque page compressée), puis
                   les pages zlib bout à bout
"""
from __future__ import annotations

import stat
import struct
import zlib
from dataclasses import dataclass

MAGIC = 0x28CD3D45
SIGNATURE = b"Compressed ROMFS"
PAGE = 4096
FLAG_FSID_V2 = 0x1
FLAG_SORTED_DIRS = 0x2
FLAG_HOLES = 0x100
FLAG_EXT_BLOCK_POINTERS = 0x800
SUPPORTED_FLAGS = FLAG_FSID_V2 | FLAG_SORTED_DIRS | FLAG_HOLES | 0x200  # 0x200 = WRONG_SIGNATURE


class CramfsError(ValueError):
    pass


class _NoFit(CramfsError):
    """La page recompressée ne tient pas dans son emplacement."""


@dataclass(frozen=True)
class Entry:
    path: str
    mode: int
    size: int
    offset: int  # en octets dans l'image
    ipos: int = 64  # position de l'inode dans l'image (64 = racine)

    @property
    def is_dir(self) -> bool:
        return stat.S_ISDIR(self.mode)

    @property
    def is_file(self) -> bool:
        return stat.S_ISREG(self.mode)


def _inode(data: bytes, pos: int) -> tuple[int, int, int, int]:
    a, b, c = struct.unpack_from("<III", data, pos)
    mode = a & 0xFFFF
    size = b & 0xFFFFFF
    namelen = (c & 0x3F) * 4
    offset = (c >> 6) * 4
    return mode, size, namelen, offset


class Cramfs:
    def __init__(self, data: bytes):
        if len(data) < 76:
            raise CramfsError("image trop courte")
        # Comme le noyau (cramfs_fill_super) : superbloc à 0, sinon à 512 (image « paddée »,
        # mkcramfs -p). Les décalages des inodes restent absolus depuis le début de l'image.
        base = 0
        magic = struct.unpack_from("<I", data, 0)[0]
        if magic != MAGIC and len(data) >= 512 + 76 and struct.unpack_from("<I", data, 512)[0] == MAGIC:
            base = 512
            magic = MAGIC
        if magic != MAGIC:
            raise CramfsError(f"magic cramfs absent à 0 et à 512 (0x{magic:08x}) — image non prise en charge")
        size, flags = struct.unpack_from("<II", data, base + 4)
        if data[base + 16:base + 32] != SIGNATURE:
            raise CramfsError("signature « Compressed ROMFS » absente")
        if flags & ~SUPPORTED_FLAGS:
            raise CramfsError(f"options cramfs non prises en charge : 0x{flags:x}")
        if flags & FLAG_EXT_BLOCK_POINTERS:
            raise CramfsError("pointeurs de blocs étendus non pris en charge")
        if size > len(data):
            raise CramfsError(f"taille déclarée {size} > image {len(data)}")
        self.data = data
        self.base = base
        self.size = size
        self.flags = flags

    # ------------------------------------------------------------------ lecture

    def entries(self) -> list[Entry]:
        out: list[Entry] = []
        mode, size, _nl, offset = _inode(self.data, self.base + 64)
        out.append(Entry("/", mode, size, offset))
        self._walk("", offset, size, out)
        return out

    def _walk(self, prefix: str, offset: int, size: int, out: list[Entry]) -> None:
        pos, end = offset, offset + size
        while pos < end:
            mode, fsize, namelen, foff = _inode(self.data, pos)
            name = self.data[pos + 12:pos + 12 + namelen].rstrip(b"\0").decode("utf-8", "replace")
            path = prefix + "/" + name
            out.append(Entry(path, mode, fsize, foff, pos))
            if stat.S_ISDIR(mode) and fsize:
                self._walk(path, foff, fsize, out)
            pos += 12 + namelen

    def find(self, path: str) -> Entry:
        path = "/" + path.strip("/")
        for e in self.entries():
            if e.path == path:
                return e
        raise CramfsError(f"fichier introuvable : {path}")

    def _pages(self, e: Entry) -> list[tuple[int, int]]:
        """[(début, fin)] de chaque page compressée du fichier."""
        n = (e.size + PAGE - 1) // PAGE
        ptrs = struct.unpack_from(f"<{n}I", self.data, e.offset) if n else ()
        start = e.offset + 4 * n
        out = []
        for p in ptrs:
            if p & 0xC0000000:
                raise CramfsError("drapeaux de bloc (non compressé / direct) non pris en charge")
            out.append((start, p))
            start = p
        return out

    def read(self, path: str) -> bytes:
        e = self.find(path)
        if not e.is_file:
            raise CramfsError(f"pas un fichier ordinaire : {e.path}")
        out = bytearray()
        for i, (a, b) in enumerate(self._pages(e)):
            want = min(PAGE, e.size - i * PAGE)
            if a == b:  # trou
                out += b"\0" * want
                continue
            page = zlib.decompressobj().decompress(self.data[a:b])
            if len(page) != want:
                raise CramfsError(f"page {i} de {e.path} : {len(page)} B au lieu de {want}")
            out += page
        return bytes(out)

    def crc_ok(self) -> bool | None:
        if not self.flags & FLAG_FSID_V2:
            return None
        return crc(self.data[:self.size], self.base) == struct.unpack_from("<I", self.data, self.base + 32)[0]

    # ------------------------------------------------------------------ patch

    def patch_file(self, path: str, new_content: bytes, room: int | None = None) -> tuple[bytes, str]:
        """(nouvelle image, méthode) où ``path`` a ``new_content`` (même longueur) ; le reste est intact.

        1) « en place » : chaque page modifiée tient dans son emplacement ;
        2) sinon « déplacé » : le fichier entier (pointeurs + pages) est recopié à la fin de l'image,
           dans la place libre jusqu'à ``room`` octets (par défaut : la longueur des données), et seul
           son inode est mis à jour. Les données des autres fichiers ne bougent pas.
        """
        try:
            return self._patch_in_place(path, new_content), "en place"
        except _NoFit:
            return self._patch_relocate(path, new_content, len(self.data) if room is None else room), "déplacé"

    def _patch_relocate(self, path: str, new_content: bytes, room: int) -> bytes:
        e = self.find(path)
        n = (len(new_content) + PAGE - 1) // PAGE
        start = (self.size + 3) & ~3
        pages = [_smallest_zlib(new_content[i * PAGE:(i + 1) * PAGE]) for i in range(n)]
        ptrs, cur = [], start + 4 * n
        for c in pages:
            cur += len(c)
            ptrs.append(cur)
        new_size = (cur + 3) & ~3
        if new_size > room:
            raise CramfsError(f"pas de place pour déplacer le fichier : il faudrait {new_size} o, {room} disponibles")
        if start // 4 >= 1 << 26:
            raise CramfsError("décalage d'inode hors limite")
        img = bytearray(self.data)
        if len(img) < new_size:
            img += b"\0" * (new_size - len(img))
        img[start:new_size] = struct.pack(f"<{n}I", *ptrs) + b"".join(pages) + b"\0" * (new_size - cur)
        c = struct.unpack_from("<I", img, e.ipos + 8)[0]
        struct.pack_into("<I", img, e.ipos + 8, (c & 0x3F) | ((start // 4) << 6))
        struct.pack_into("<I", img, self.base + 4, new_size)
        if self.flags & FLAG_FSID_V2:
            struct.pack_into("<I", img, self.base + 32, crc(bytes(img[:new_size]), self.base))
        return bytes(img)

    def _patch_in_place(self, path: str, new_content: bytes) -> bytes:
        e = self.find(path)
        if not e.is_file:
            raise CramfsError(f"pas un fichier ordinaire : {e.path}")
        old = self.read(path)
        if len(new_content) != len(old):
            raise CramfsError("le nouveau contenu doit avoir exactement la même taille")
        img = bytearray(self.data)
        for i, (a, b) in enumerate(self._pages(e)):
            lo, hi = i * PAGE, min((i + 1) * PAGE, len(old))
            if old[lo:hi] == new_content[lo:hi]:
                continue
            if a == b:
                raise CramfsError("page creuse (trou) : non modifiable sans déplacer l'image")
            comp = _smallest_zlib(new_content[lo:hi])
            if len(comp) > b - a:
                raise _NoFit(f"page {i} : {len(comp)} B compressés > emplacement de {b - a} B")
            img[a:b] = comp + b"\0" * (b - a - len(comp))
        if self.flags & FLAG_FSID_V2:
            struct.pack_into("<I", img, self.base + 32, crc(bytes(img[:self.size]), self.base))
        return bytes(img)


def _smallest_zlib(raw: bytes) -> bytes:
    """Flux zlib le plus court parmi quelques réglages (niveau, stratégie, mémoire)."""
    best = None
    for level in (9, 8, 6):
        for strategy in (zlib.Z_DEFAULT_STRATEGY, zlib.Z_FILTERED):
            for mem in (9, 8):
                co = zlib.compressobj(level, zlib.DEFLATED, 15, mem, strategy)
                out = co.compress(raw) + co.flush()
                if best is None or len(out) < len(best):
                    best = out
    assert zlib.decompress(best) == raw
    return best


def crc(image: bytes, base: int = 0) -> int:
    """CRC32 cramfs : de superbloc à la fin (le bourrage de 512 o n'est PAS compté, comme
    mkcramfs -p / fsck.cramfs), champ fsid.crc mis à zéro."""
    z = bytearray(image[base:])
    z[32:36] = b"\0\0\0\0"
    return zlib.crc32(bytes(z)) & 0xFFFFFFFF
