#!/usr/bin/env python3
"""RevA6000mp — simulator loader with a "bis step" for the factory updater (SIMULATOR fix only).

Problem (diagnosis of 2026-12-04, docs/fw-build.md): the complete machine's stage 1 lays out the MUMIN mount state
(PA 0x80000000, 128 KB) with the 3.21 firmware's nand.ko. The dump's factory updater (nflasha1) reads this state back
with ITS OWN nand.ko. A different build (the user's A6000: 2015 kernel) computes another layout, the tables no longer
match: "mumin_setup_partition : unknown partition table", no USB gadget.

Fix: in updater mode, stage 1 does not start the real updater right away. It starts the updater's KERNEL with a
small "bis" initramfs:
  1. the updater's own NAND modules (devno, dmac, ldec, lld, nand), nand.ko with boot_mode=1;
  2. a6kcopy -mumin: the state is laid out by the nand.ko that will read it back;
  3. preparation of the real updater kernel + initrd (nflasha1) with the same descriptor as stage 1;
  4. reboot -f → stage 2 → real updater.
Nothing is written to the NAND outside the emulated COPY (boot_mode=1 mounts the NAND like the updater does). The
a6000-qemu / a6000-fw-decomp repos are not modified: run.sh takes the loader through A6K_LOADER.

Memory markers for the host (g1sim.py): on failure, the bis step writes "RVBX" at PA 0x80027F00 and the step number
at 0x80027F04, then waits. If the "A6KB" descriptor (0x80027000) stays in place, the reboot -f did not complete:
g1sim does the SoC reset through the monitor, as the loader would.

The updater modules are supplied by the user (--kmods), extracted from nflasha1 of THEIR dump. They never go into
the repo. Pure stdlib.

Manual usage:
  simloader.py --machine ~/.cache/a6000-emu/completo/a6000-qemu --kmods DIR --out loader-bis.cpio
"""
from __future__ import annotations

import argparse
import ast
import stat
import subprocess
import sys
from pathlib import Path

KMODS = ("devno", "dmac", "ldec", "lld", "nand")
WINDOW = 0xF00000                   # initrd=0x80628000,0x00F00000 (updater's built-in cmdline)
FAIL_PA, FAIL_MAGIC = 0x80027F00, 0x58425652      # "RVBX" en petit-boutiste
DESC_PA, DESC_MAGIC = 0x80027000, 0x424B3641      # "A6KB"
BIS_LIBS = ("ld-", "libc-", "libc.so", "libcrypt", "ld-linux")

ILEN_LINE = "    ILEN=$(a6kcopy -f2p /mnt/updater/boot/initrd.img 0x90400000 | len)\n"


def ilen_bis(kib: int) -> str:
    """Stage 1 updater branch: bis.cpio (padded on the host to a multiple of 1 KiB, `kib` KiB) followed by zeros up to
    WINDOW. This busybox 1.13.4's dd has neither conv= nor ibs/obs (seen in emulation, 2026-12-04): the cpio is copied
    with cat, then dd seek= truncates at seek×bs and appends the zeros."""
    return (
        "    # RevA6000mp: bis step (MUMIN state laid out by the updater's own nand.ko, scripts/fw-build/simloader.py)\n"
        "    [ -e /dev/zero ] || mknod /dev/zero c 1 5 || fail \"bis /dev/zero\"\n"
        "    cat /bis.cpio > /tmp/bis.img || fail \"bis cpio\"\n"
        f"    dd if=/dev/zero of=/tmp/bis.img bs=1024 seek={kib} count={WINDOW // 1024 - kib} 2>/dev/null || fail \"bis zero\"\n"
        "    ILEN=$(a6kcopy -f2p /tmp/bis.img 0x90400000 | len)\n"
        "    echo \"a6k-loader: RevA6000mp bis initramfs staged ($ILEN)\"\n"
    )


BIS_INIT = f"""#!/bin/sh
# RevA6000mp — bis step on the factory updater's kernel (see scripts/fw-build/simloader.py)
export PATH=/bin
mount -t proc proc /proc
STEP=0
fail() {{ a6kcopy -w32 {FAIL_PA + 4:#x} $STEP; a6kcopy -w32 {FAIL_PA:#x} {FAIL_MAGIC:#x}; while :; do sleep 60; done; }}
STEP=1
insmod /kmod/devno.ko || fail
insmod /kmod/dmac.ko pri_mode_ch_0_3=1 pri_mode_ch_4_7=1 || fail
insmod /kmod/ldec.ko || fail
insmod /kmod/lld.ko || fail
insmod /kmod/nand.ko boot_mode=1 || fail
STEP=2
NBASE=$(sed -n 's/^nand .* Live \\(0x[0-9a-f]*\\).*/\\1/p' /proc/modules)
if [ -n "$NBASE" ] && [ -f /kmod/nand.g_dev ]; then
    a6kcopy -mumin $NBASE $(cat /kmod/nand.g_dev) || fail
else
    DEV=$(grep ' g_dev' /proc/kallsyms | grep '\\[nand\\]' | sed 's/ .*//')
    [ -n "$DEV" ] || fail
    a6kcopy -mumin 0x$DEV || fail
fi
STEP=3
mknod /dev/nflasha1 b 252 1
mkdir -p /mnt/updater
mount -t vfat -o ro /dev/nflasha1 /mnt/updater || fail
STEP=4
LA=$(cat /mnt/updater/boot/loadaddr.txt) || fail
KDST=$(echo "$LA" | sed 's/,.*//')
IDST=$(echo "$LA" | sed 's/^[^,]*,//; s/[^0-9a-fA-Fx].*//')
len() {{ sed -n 's/^a6kcopy: loaded \\(0x[0-9a-f]*\\) bytes.*/\\1/p'; }}
KLEN=$(a6kcopy -f2p /mnt/updater/boot/vmlinux.bin 0x90000000 | len)
ILEN=$(a6kcopy -f2p /mnt/updater/boot/initrd.img 0x90400000 | len)
[ -n "$KDST" ] && [ -n "$IDST" ] && [ -n "$KLEN" ] && [ -n "$ILEN" ] || fail
a6kcopy -w32 0x80027004 0x90000000 $KLEN 0x90400000 $ILEN 0x584b3641 $KDST $IDST || fail
a6kcopy -w32 {DESC_PA:#x} {DESC_MAGIC:#x} || fail
STEP=5
sync
reboot -f
fail
"""


# ---- cpio newc ----------------------------------------------------------------------------------------------------
def read_cpio(buf: bytes) -> list[tuple[str, int, bytes, tuple[int, int]]]:
    """[(name, mode, data, (rdevmajor, rdevminor))] up to the TRAILER."""
    out, p = [], 0
    while True:
        if buf[p:p + 6] != b"070701":
            raise ValueError(f"cpio: newc header expected at {p:#x}")
        f = [int(buf[p + 6 + 8 * i:p + 14 + 8 * i], 16) for i in range(13)]
        mode, size, rdev, nsz = f[1], f[6], (f[9], f[10]), f[11]
        name = buf[p + 110:p + 110 + nsz - 1].decode()
        p += 110 + nsz
        p += -p % 4
        data = bytes(buf[p:p + size])
        p += size
        p += -p % 4
        if name == "TRAILER!!!":
            return out
        out.append((name, mode, data, rdev))


def write_cpio(ents) -> bytes:
    def hdr(ino, mode, size, nlink, name, rdev):
        nm = name.encode() + b"\0"
        h = b"070701" + b"".join(b"%08X" % v for v in (ino, mode, 0, 0, nlink, 0, size, 0, 0, rdev[0], rdev[1],
                                                         len(nm), 0)) + nm
        return h + b"\0" * (-len(h) % 4)
    buf = bytearray()
    for i, (name, mode, data, rdev) in enumerate(ents, 1):
        buf += hdr(i, mode, len(data), 2 if stat.S_ISDIR(mode) else 1, name, rdev)
        buf += data + b"\0" * (-len(data) % 4)
    buf += hdr(0, 0, 0, 1, "TRAILER!!!", (0, 0))
    buf += b"\0" * (-len(buf) % 512)
    return bytes(buf)


# ---- construction -------------------------------------------------------------------------------------------------
def patch_loader_init(text: str, kib: int) -> str:
    if text.count(ILEN_LINE) != 1:
        raise SystemExit("simloader: loader.sh's updater branch does not have the expected shape (ILEN=… initrd.img); "
                         "nothing is built")
    return text.replace(ILEN_LINE, ilen_bis(kib))


def gdev_offset(machine: Path, ko: Path) -> int | None:
    """Offset of g_dev in the module image, through the built machine's module_core_offset function
    (provision/mkinitramfs.py, loaded alone: the build script is not run)."""
    src = (machine / "provision" / "mkinitramfs.py").read_text()
    fn = next((n for n in ast.parse(src).body if isinstance(n, ast.FunctionDef) and n.name == "module_core_offset"),
              None)
    if fn is None:
        return None
    ns: dict = {}
    mod = ast.fix_missing_locations(ast.Module([ast.Import([ast.alias("struct")]), fn], []))
    exec(compile(mod, "mkinitramfs.py", "exec"), ns)
    try:
        return ns["module_core_offset"](str(ko), "g_dev")
    except SystemExit:
        return None


def build_bis(base: list, kmods: Path, gdev: int | None) -> bytes:
    keep = {}
    for name, mode, data, rdev in base:
        if name in ("bin/busybox", "bin/a6kcopy") or (name.startswith("lib/") and
                                                        name[4:].startswith(BIS_LIBS)):
            keep[name] = (name, mode, data, rdev)
    missing = {"bin/busybox", "bin/a6kcopy"} - keep.keys()
    if missing:
        raise SystemExit(f"simloader: missing from loader.cpio: {sorted(missing)}")
    D = stat.S_IFDIR | 0o755
    ents = [(d, D, b"", (0, 0)) for d in ("bin", "sbin", "lib", "kmod", "dev", "proc", "tmp", "mnt")]
    ents += list(keep.values())
    for a in ("sh", "mount", "insmod", "cat", "echo", "dd", "sleep", "mkdir", "mknod", "sync", "reboot", "sed", "grep"):
        ents.append((f"bin/{a}", stat.S_IFLNK | 0o777, b"busybox", (0, 0)))
    for ko in KMODS:
        p = kmods / f"{ko}.ko"
        if not p.is_file():
            raise SystemExit(f"simloader : module de l'updater manquant : {p}")
        ents.append((f"kmod/{ko}.ko", stat.S_IFREG | 0o644, p.read_bytes(), (0, 0)))
    if gdev is not None:
        ents.append(("kmod/nand.g_dev", stat.S_IFREG | 0o644, b"0x%x\n" % gdev, (0, 0)))
    init = BIS_INIT.encode()
    ents.append(("init", stat.S_IFREG | 0o755, init, (0, 0)))
    ents.append(("sbin/init", stat.S_IFREG | 0o755, init, (0, 0)))
    C = stat.S_IFCHR | 0o600
    ents += [("dev/console", C, b"", (5, 1)), ("dev/mem", C, b"", (1, 1)), ("dev/null", C, b"", (1, 3))]
    out = write_cpio(ents)
    out += b"\0" * (-len(out) % 1024)        # multiple of 1 KiB: stage 1's dd seek= (see ilen_bis)
    if len(out) > WINDOW:
        raise SystemExit(f"simloader : initramfs bis trop grand ({len(out)} > {WINDOW})")
    return out


def base_loader(machine: Path) -> Path:
    """The machine's loader.cpio, rebuilt like run.sh does if missing or older than its sources."""
    lc = machine / "provision" / "loader.cpio"
    srcs = [machine / "provision" / n for n in ("loader.sh", "mkinitramfs.py", "a6kcopy")]
    if not lc.is_file() or any(s.is_file() and s.stat().st_mtime > lc.stat().st_mtime for s in srcs):
        fw = machine / "firmware"
        subprocess.run([sys.executable, "-I", str(machine / "provision" / "mkinitramfs.py"), str(lc), "loader.sh"],
                       check=True, env={"A6K_FW": str(fw), "PATH": "/usr/bin:/bin"}, stdout=subprocess.DEVNULL)
    return lc


def build(machine: Path, kmods: Path, out: Path) -> dict:
    base = read_cpio(base_loader(machine).read_bytes())
    gdev = gdev_offset(machine, kmods / "nand.ko")
    bis = build_bis(base, kmods, gdev)
    ents = []
    for name, mode, data, rdev in base:
        if name == "init":
            data = patch_loader_init(data.decode(), len(bis) // 1024).encode()
        ents.append((name, mode, data, rdev))
    ents.append(("bis.cpio", stat.S_IFREG | 0o644, bis, (0, 0)))
    loader = write_cpio(ents)
    if len(loader) > 8 << 20:
        raise SystemExit(f"simloader: loader too large for the 8 MiB window ({len(loader)})")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(loader)
    return {"loader": str(out), "taille": len(loader), "bis": len(bis), "nand_g_dev": gdev}


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--machine", type=Path, required=True, help="built a6000-qemu (…/completo/a6000-qemu)")
    ap.add_argument("--kmods", type=Path, required=True, help="folder with the updater's devno/dmac/ldec/lld/nand.ko")
    ap.add_argument("--out", type=Path, required=True)
    print(build(**vars(ap.parse_args(argv))))
    return 0


if __name__ == "__main__":
    sys.exit(main())
