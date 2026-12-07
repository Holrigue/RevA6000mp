#!/usr/bin/env python3
"""RevA6000mp — firmware test bench, EMULATOR ONLY (never flashed to the camera).

Modifies /usr (nflasha15) in a COPY of the NAND dump, to boot that copy in a6000-qemu.
The original dump is opened read-only; nothing is written into the repository.

Why the dump and not the updater: a6000-qemu's provision.sh writes the WHOLE dump into the emulated
NAND (the updater only provides the provisioning kernel). So /usr comes from the dump.

Chain (sources: sony-a6000-re docs 02/03/12; a6000-fw-decomp docs/gui g09/g11/g22 and
scripts/e25_27/tpzl.py, MIT):
  dump[0x08B40000, 100 MiB] --TPZL--> ext2 (155,516,928 B, 1 KiB blocks)
  ext2 --file bytes replaced IN PLACE, same size--> ext2'   (identical metadata)
  ext2' --tpzl.patch_decompressed (fixed encoder + hardware_violations)--> TPZL'
        (+ if possible: same TPZL table, modified blocks put back at their original offset)
  dump copy with TPZL'  -->  scripts/fw-lab/run-mod.sh (separate emulated NAND)

WARNING (a6000-fw-decomp g22/g11): on the REAL camera, 6/6 rebuilt /usr images did not boot,
because normal boot resumes the warm-boot image (WBI, nflasha5), which keeps the table and caches
of Sony's /usr. a6000-qemu cold-boots: a success here does NOT prove that a real flash would boot.
This bench remains an emulator bench.

Commands:
  check    --dump D [--fw DIR]        valid TPZL, CRC = updater 3.21, identical to the updater,
                                       unmodified rebuild identical, ext2 readable
  ls       --dump D [--grep TXT] [--max-size N]   files in /usr
  cat      --dump D PATH              contents of a /usr file
  patch    --dump D --out COPY --file PATH --find TXT --replace TXT [--member-out IMG]
           --member-out: also writes the new nflasha15 member (TPZL, in Sony's package
           shape) for scripts/fw-build/fwbuild.py pair --change nflasha15 --image IMG
  selftest                             full chain on a synthetic ext2 (no Sony file)
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(REPO, "references", "a6000-fw-decomp", "scripts"))

import ext2  # noqa: E402

try:
    from e25_27 import tpzl  # noqa: E402  (a6000-fw-decomp, MIT)
except ImportError:
    sys.exit("tpzl.py not found: run scripts/fetch-references.sh (a6000-fw-decomp)")

# A6000 partition table (partinf.conf, sony-a6000-re doc 02).
NFLASHA15_OFFSET = 0x08B40000
NFLASHA15_SIZE = 100 * 1024 * 1024
NFLASHA15_UPDATER_CRC = 0xDF198ECD      # part_image.sum of the 3.21 update
NFLASHA15_UPDATER_LEN = 84042977
WORK = os.path.join(REPO, "references", "a6000-qemu", "state", "fw-lab")   # outside git
PROTECTED = ("a6000.nand", "a6000.nand.pristine")


def log(msg: str) -> None:
    print(msg, flush=True)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def read_region(dump: str, offset: int, size: int) -> bytes:
    with open(dump, "rb") as f:                       # read-only
        f.seek(0, os.SEEK_END)
        if f.tell() < offset + size:
            raise SystemExit(f"dump too short ({f.tell()} B) for region 0x{offset:x}+0x{size:x}")
        f.seek(offset)
        return f.read(size)


def tpzl_end(img: "tpzl.TpzlImage") -> int:
    return max(o + s for o, s in img.entries)


def load(dump: str, offset: int, size: int, cache: bool = True):
    """(raw region, TPZL image, decompressed /usr). The decompressed image is cached outside the repo."""
    region = read_region(dump, offset, size)
    img = tpzl.TpzlImage.parse(region)
    key = sha256(region[:tpzl_end(img)])[:16]
    path = os.path.join(WORK, f"nflasha15-{key}.img")
    if cache and os.path.isfile(path):
        data = open(path, "rb").read()
    else:
        log(f"TPZL decompression ({len(img.entries)} blocks)…")
        data = img.decompressed()
        if cache:
            os.makedirs(WORK, exist_ok=True)
            with open(path, "wb") as f:
                f.write(data)
            os.chmod(path, 0o600)
    return region, img, data


def cmd_check(a) -> int:
    region, img, data = load(a.dump, a.offset, a.size, not a.no_cache)
    end = tpzl_end(img)
    part = region[:end]
    log(f"TPZL: {len(img.entries)} blocks of {img.block_size} B, {end} B, sha256 {sha256(part)[:16]}…")
    viol = tpzl.hardware_violations(img)
    log(f"hardware constraints (Loader3/ARM7/LDEC): {'OK' if not viol else viol[:3]}")
    crc = zlib.crc32(region[:NFLASHA15_UPDATER_LEN]) & 0xFFFFFFFF
    log(f"CRC32 of the first {NFLASHA15_UPDATER_LEN} bytes: {crc:08x} "
        f"({'= updater 3.21' if crc == NFLASHA15_UPDATER_CRC else 'differs from updater 3.21 df198ecd'})")
    if a.fw:
        p = os.path.join(a.fw, "unpacked", "firmware.tar_unpacked", "0700_part_image", "dev", "nflasha15")
        if os.path.isfile(p):
            ref = open(p, "rb").read()
            log(f"identical to the updater's nflasha15 image ({len(ref)} B): {'YES' if region[:len(ref)] == ref else 'NO'}")
        else:
            log(f"(updater image not found: {p})")
    rebuilt, _info = tpzl.rebuild(img, {0: data[:img.block_size]}, workers=1)
    same = rebuilt == part
    log(f"unmodified rebuild byte-identical: {'YES' if same else 'NO'}")
    try:
        fs = ext2.Ext2(data)
    except ext2.Ext2Error as e:
        log(f"ext2 not recognised: {e}")
        return 1
    files = [e for e in fs.entries() if e.is_file]
    log(f"ext2: {fs.blocks_count} blocks of {fs.bs} B ({fs.size} B), {len(files)} files")
    return 0 if (not viol and same) else 1


def cmd_ls(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    for e in ext2.Ext2(data).entries():
        if not e.is_file or (a.max_size and e.size > a.max_size):
            continue
        if a.grep and a.grep.lower() not in e.path.lower():
            continue
        print(f"{e.size:>10}  /usr{e.path}")
    return 0


def cmd_cat(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    sys.stdout.buffer.write(ext2.Ext2(data).read(a.path))
    return 0


def guard_out(out: str, dump: str) -> None:
    out_abs = os.path.abspath(out)
    if os.path.exists(out_abs):
        raise SystemExit(f"refused: {out} already exists (never overwritten)")
    if os.path.abspath(dump) == out_abs or os.path.basename(out_abs) in PROTECTED:
        raise SystemExit("refused: the output must be a NEW copy, not the dump or the original NAND")
    if out_abs.startswith(REPO + os.sep) and not out_abs.startswith(os.path.join(REPO, "references") + os.sep):
        raise SystemExit("refused: no dump copy inside the repository (personal data)")


def keep_layout(img, rebuilt: bytes, changed: list[int]) -> bytes | None:
    """Same TPZL table as Sony's if each recompressed block fits in its original slot."""
    new = tpzl.TpzlImage.parse(rebuilt)
    out = bytearray(img.data[:tpzl_end(img)])
    for i in changed:
        off, size = img.entries[i]
        blk = new.block(i).rstrip(b"\0")
        if len(blk) > size:
            return None
        out[off:off + size] = blk + b"\0" * (size - len(blk))
    return bytes(out)


def patch_partition(region: bytes, img, data: bytes, path: str, find: bytes, replace: bytes):
    """New region (same size) + report. Every check runs before anything is written."""
    if len(find) != len(replace):
        raise SystemExit("--find and --replace must have the same length (in bytes)")
    fs = ext2.Ext2(data)
    old = fs.read(path)
    if old.count(find) != 1:
        raise SystemExit(f"\"{find.decode(errors='replace')}\" must appear exactly once "
                         f"in {path} (found {old.count(find)} times)")
    new = old.replace(find, replace)
    new_fs, touched = fs.patch_file(path, new)
    rebuilt, info = tpzl.patch_decompressed(img, new_fs)        # raises if a hardware constraint breaks
    changed = [i["block"] for i in info if i["recompressed"]]
    same_toc = keep_layout(img, rebuilt, changed)
    new_tpzl = same_toc if same_toc is not None else rebuilt
    if len(new_tpzl) > len(region):
        raise SystemExit(f"rebuilt partition too large: {len(new_tpzl)} > {len(region)}")
    old_end = tpzl_end(img)
    out = bytearray(region)
    out[:len(new_tpzl)] = new_tpzl
    if len(new_tpzl) < old_end:
        out[len(new_tpzl):old_end] = b"\0" * (old_end - len(new_tpzl))   # Sony pads with 0x00
    # Independent check: read the produced region back as the NAND would.
    img2 = tpzl.TpzlImage.parse(bytes(out))
    if tpzl.hardware_violations(img2):
        raise SystemExit("hardware constraint violated after rebuild")
    data2 = img2.decompressed()
    if data2 != new_fs:
        raise SystemExit("the /usr read back does not match the intended /usr")
    diff = [i for i in range(0, len(data), fs.bs) if data[i:i + fs.bs] != data2[i:i + fs.bs]]
    if sorted(b * fs.bs for b in touched) != diff:
        raise SystemExit("ext2 blocks other than the file's have changed")
    if ext2.Ext2(data2).read(path) != new:
        raise SystemExit("the file read back does not match the intended content")
    return bytes(out), new_fs, new_tpzl, {
        "fichier": "/usr/" + path.strip("/"),
        "blocs_ext2_modifies": touched,
        "blocs_tpzl_modifies": changed,
        "table_tpzl_identique_a_sony": same_toc is not None,
        "taille_tpzl": [old_end, len(new_tpzl)],
        "contraintes_materielles": "OK",
    }


def e2fsck_ok(image: bytes, t: str) -> str:
    """'OK', 'absent' or the e2fsck -fn message on a temporary copy."""
    if not shutil.which("e2fsck"):
        return "absent"
    p = os.path.join(t, "fsck.img")
    open(p, "wb").write(image)
    r = subprocess.run(["e2fsck", "-fn", p], capture_output=True, text=True)
    return "OK" if r.returncode == 0 else (r.stdout + r.stderr)[-400:]


def cmd_patch(a) -> int:
    guard_out(a.out, a.dump)
    if a.member_out:
        guard_out(a.member_out, a.dump)
    region, img, data = load(a.dump, a.offset, a.size, not a.no_cache)
    new_region, new_fs, member, report = patch_partition(region, img, data, a.file,
                                                 a.find.encode("utf-8"), a.replace.encode("utf-8"))
    with tempfile.TemporaryDirectory(dir=WORK if os.path.isdir(WORK) else None) as t:
        report["e2fsck_avant"] = e2fsck_ok(data, t)
        report["e2fsck_apres"] = e2fsck_ok(new_fs, t)
    if report["e2fsck_apres"] not in ("OK", "absent") and report["e2fsck_avant"] == "OK":
        raise SystemExit(f"e2fsck rejects the modified /usr: {report['e2fsck_apres']}")
    log("copying the dump…")
    tmp = a.out + ".tmp"
    if os.path.exists(tmp):
        raise SystemExit(f"refused: {tmp} already exists (left over from a previous run? delete it)")
    done = False
    try:
        shutil.copyfile(a.dump, tmp)
        try:
            os.chmod(tmp, 0o600)
        except OSError as e:            # e.g. /mnt/c under WSL (DrvFs): no Unix permissions
            log(f"warning: mode 600 not applied ({e}) — prefer the WSL Linux disk")
        with open(tmp, "r+b") as f:
            f.seek(a.offset)
            f.write(new_region)
        with open(tmp, "rb") as f:      # check: read the written region back
            f.seek(a.offset)
            if f.read(len(new_region)) != new_region:
                raise SystemExit("copy read-back mismatch")
        os.replace(tmp, a.out)
        done = True
    finally:
        if not done and os.path.exists(tmp):
            os.remove(tmp)               # never leave a partial 480 MB copy behind
    if a.member_out:
        # The package member = the TPZL image alone (Sony: 84,042,977 B in 3.21), without the
        # partition padding. Check: read back, it gives the intended /usr.
        if tpzl.TpzlImage.parse(member).decompressed() != new_fs:
            raise SystemExit("nflasha15 member inconsistent with the intended /usr")
        with open(a.member_out, "xb") as f:
            f.write(member)
        report["membre_nflasha15"] = {"fichier": os.path.abspath(a.member_out), "taille": len(member),
                                      "sha256": sha256(member)}
    report["copie"] = os.path.abspath(a.out)
    report["sha256_copie"] = sha256(open(a.out, "rb").read())
    print(json.dumps(report, ensure_ascii=False, indent=2))
    log("OK. Next step: scripts/fw-lab/run-mod.sh (SEPARATE emulated NAND).")
    return 0


# ---------------------------------------------------------------------- synthetic self-test

def build_tpzl(raw: bytes) -> bytes:
    """TPZL in Sony's format (16 chunks of 4096 B per block, 512 alignment, 0x00 padding)."""
    bs = 1 << tpzl.DEFAULT_BLOCK_LOG2
    raw = raw + b"\0" * (-len(raw) % bs)
    blocks = []
    for b in range(0, len(raw), bs):
        blocks.append(b"".join(min(tpzl.encode_lz(raw[p:p + 4096]), tpzl.encode_raw(raw[p:p + 4096]), key=len)
                               for p in range(b, b + bs, 4096)))
    n = len(blocks)
    data_off = tpzl._align(tpzl.TOC_OFFSET + 8 * n)
    toc, body, cur = bytearray(), bytearray(), data_off
    for c in blocks:
        ps = tpzl._align(len(c))
        toc += struct.pack("<II", cur, ps)
        body += c + b"\0" * (ps - len(c))
        cur += ps
    head = bytearray(struct.pack("<4sIII", tpzl.MAGIC, tpzl.DEFAULT_BLOCK_LOG2, tpzl.TOC_OFFSET, len(toc)))
    head += b"\0" * (tpzl.TOC_OFFSET - len(head)) + toc
    head += b"\0" * (data_off - len(head))
    return bytes(head + body)


def cmd_selftest(_a) -> int:
    if not shutil.which("mke2fs"):
        raise SystemExit("mke2fs required (e2fsprogs package, installed by default on Ubuntu)")
    import random
    rnd = random.Random(6000)
    with tempfile.TemporaryDirectory() as t:
        root = os.path.join(t, "usr")
        os.makedirs(os.path.join(root, "share", "doc"))
        os.makedirs(os.path.join(root, "bin"))
        lines = ["%04d option_%d = %d ; build %x" % (i, i * 7, i * i, i * 1234567) for i in range(400)]
        open(os.path.join(root, "share", "doc", "version.txt"), "w").write("userland 3.21 original\n" + "\n".join(lines))
        tool = bytes(rnd.getrandbits(8) for _ in range(300000))   # > 12 blocks: exercises the indirect block
        open(os.path.join(root, "bin", "tool"), "wb").write(tool)
        fsfile = os.path.join(t, "usr.ext2")
        subprocess.run(["mke2fs", "-q", "-t", "ext2", "-b", "1024", "-d", root, fsfile, "1024"], check=True)
        fsimg = open(fsfile, "rb").read()
        fs0 = ext2.Ext2(fsimg)
        assert fs0.read("bin/tool") == tool, "read with indirect block"
        part = build_tpzl(fsimg)
        off, size = 8192, tpzl._align(len(part) + 300000)
        dump = os.path.join(t, "dump")
        with open(dump, "wb") as f:
            f.write(os.urandom(off) + part + b"\0" * (size - len(part)) + os.urandom(4096))
        region = read_region(dump, off, size)
        img = tpzl.TpzlImage.parse(region)
        assert not tpzl.hardware_violations(img), "invalid synthetic TPZL"
        data = img.decompressed()
        rebuilt, _ = tpzl.rebuild(img, {0: data[:img.block_size]}, workers=1)
        assert rebuilt == part, "unmodified rebuild not identical"
        new_region, new_fs, member, rep = patch_partition(region, img, data, "share/doc/version.txt",
                                                  b"3.21 original", b"3.21 REVA-LAB")
        assert e2fsck_ok(new_fs, t) in ("OK", "absent"), "e2fsck"
        assert tpzl.TpzlImage.parse(member).decompressed() == new_fs, "nflasha15 member"
        if shutil.which("debugfs"):
            p = os.path.join(t, "mod.ext2")
            open(p, "wb").write(new_fs)
            r = subprocess.run(["debugfs", "-R", "cat /share/doc/version.txt", p], capture_output=True)
            assert r.stdout.startswith(b"userland 3.21 REVA-LAB"), "debugfs"
            r = subprocess.run(["debugfs", "-R", "cat /bin/tool", p], capture_output=True)
            assert r.stdout == tool, "another file was modified (debugfs)"
        log(f"selftest OK: TPZL {len(img.entries)} blocks, identical when unmodified; patch verified "
            f"(e2fsck -fn, debugfs); ext2 blocks {rep['blocs_ext2_modifies']}, TPZL blocks "
            f"{rep['blocs_tpzl_modifies']}, TPZL table identical: {rep['table_tpzl_identique_a_sony']}")
    return 0


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)

    def common(sp):
        sp.add_argument("--dump", required=True, help="NAND dump of YOUR camera (read, never modified)")
        sp.add_argument("--offset", type=lambda x: int(x, 0), default=NFLASHA15_OFFSET)
        sp.add_argument("--size", type=lambda x: int(x, 0), default=NFLASHA15_SIZE)
        sp.add_argument("--no-cache", action="store_true")

    sp = sub.add_parser("check"); common(sp); sp.add_argument("--fw")
    sp = sub.add_parser("ls"); common(sp); sp.add_argument("--grep"); sp.add_argument("--max-size", type=int, default=0)
    sp = sub.add_parser("cat"); common(sp); sp.add_argument("path")
    sp = sub.add_parser("patch"); common(sp)
    sp.add_argument("--out", required=True); sp.add_argument("--file", required=True)
    sp.add_argument("--find", required=True); sp.add_argument("--replace", required=True)
    sp.add_argument("--member-out", help="also writes the package's nflasha15 member (for fwbuild.py)")
    sub.add_parser("selftest")
    a = p.parse_args()
    return {"check": cmd_check, "ls": cmd_ls, "cat": cmd_cat, "patch": cmd_patch, "selftest": cmd_selftest}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
