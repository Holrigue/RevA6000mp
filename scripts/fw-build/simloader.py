#!/usr/bin/env python3
"""RevA6000mp — chargeur du simulateur avec « étape bis » pour l'updater d'usine (correctif SIMULATEUR seulement).

Problème (diagnostic du 2026-12-04, docs/fw-build.md) : le stage 1 de la machine complète dépose l'état de montage
MUMIN (PA 0x80000000, 128 Ko) avec le nand.ko du firmware 3.21. L'updater d'usine du dump (nflasha1) relit cet état
avec SON nand.ko. Un build différent (A6000 de l'utilisateur : noyau 2015) recalcule une autre disposition, les tables
ne concordent plus : « mumin_setup_partition : unknown partition table », aucun gadget USB.

Correctif : en mode updater, le stage 1 ne démarre pas tout de suite le vrai updater. Il démarre le NOYAU de l'updater
avec un petit initramfs « bis » :
  1. les modules NAND de l'updater lui-même (devno, dmac, ldec, lld, nand), nand.ko avec boot_mode=1 ;
  2. a6kcopy -mumin : l'état est déposé par le nand.ko qui va le relire ;
  3. préparation du vrai noyau + initrd de l'updater (nflasha1) avec le même descripteur que le stage 1 ;
  4. reboot -f → stage 2 → vrai updater.
Rien n'est écrit sur la NAND hors de la COPIE émulée (boot_mode=1 monte la NAND comme le fait l'updater). Le dépôt
a6000-qemu / a6000-fw-decomp n'est pas modifié : run.sh prend le chargeur par A6K_LOADER.

Marqueurs mémoire pour l'hôte (g1sim.py) : en cas d'échec, l'étape bis écrit « RVBX » à PA 0x80027F00 et le numéro
de l'étape à 0x80027F04, puis attend. Si le descripteur « A6KB » (0x80027000) reste en place, le reboot -f n'a pas
abouti : g1sim fait le reset SoC par le moniteur, comme le ferait le chargeur.

Les modules de l'updater sont fournis par l'utilisateur (--kmods), extraits de nflasha1 de SON dump. Ils ne vont
jamais dans le dépôt. Pur stdlib.

Usage manuel :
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
WINDOW = 0xF00000                   # initrd=0x80628000,0x00F00000 (cmdline intégré de l'updater)
FAIL_PA, FAIL_MAGIC = 0x80027F00, 0x58425652      # "RVBX" en petit-boutiste
DESC_PA, DESC_MAGIC = 0x80027000, 0x424B3641      # "A6KB"
BIS_LIBS = ("ld-", "libc-", "libc.so", "libcrypt", "ld-linux")

ILEN_LINE = "    ILEN=$(a6kcopy -f2p /mnt/updater/boot/initrd.img 0x90400000 | len)\n"


def ilen_bis(kib: int) -> str:
    """Branche updater du stage 1 : bis.cpio (complété côté hôte à un multiple de 1 Kio, `kib` Kio) suivi de zéros
    jusqu'à WINDOW. Le dd de ce busybox 1.13.4 n'a ni conv= ni ibs/obs (constaté en émulation, 2026-12-04) : on copie
    le cpio avec cat, puis dd seek= tronque à seek×bs et ajoute les zéros."""
    return (
        "    # RevA6000mp : étape bis (état MUMIN déposé par le nand.ko de l'updater lui-même, scripts/fw-build/simloader.py)\n"
        "    [ -e /dev/zero ] || mknod /dev/zero c 1 5 || fail \"bis /dev/zero\"\n"
        "    cat /bis.cpio > /tmp/bis.img || fail \"bis cpio\"\n"
        f"    dd if=/dev/zero of=/tmp/bis.img bs=1024 seek={kib} count={WINDOW // 1024 - kib} 2>/dev/null || fail \"bis zero\"\n"
        "    ILEN=$(a6kcopy -f2p /tmp/bis.img 0x90400000 | len)\n"
        "    echo \"a6k-loader: RevA6000mp bis initramfs staged ($ILEN)\"\n"
    )


BIS_INIT = f"""#!/bin/sh
# RevA6000mp — étape bis sur le noyau de l'updater d'usine (voir scripts/fw-build/simloader.py)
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
    """[(nom, mode, données, (rdevmajor, rdevminor))] jusqu'au TRAILER."""
    out, p = [], 0
    while True:
        if buf[p:p + 6] != b"070701":
            raise ValueError(f"cpio : en-tête newc attendu à {p:#x}")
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
        raise SystemExit("simloader : la branche updater de loader.sh n'a pas la forme attendue (ILEN=… initrd.img) ; "
                         "rien n'est construit")
    return text.replace(ILEN_LINE, ilen_bis(kib))


def gdev_offset(machine: Path, ko: Path) -> int | None:
    """Décalage de g_dev dans l'image du module, par la fonction module_core_offset de la machine montée
    (provision/mkinitramfs.py, chargée seule : le script de construction n'est pas exécuté)."""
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
        raise SystemExit(f"simloader : absents du loader.cpio : {sorted(missing)}")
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
    out += b"\0" * (-len(out) % 1024)        # multiple de 1 Kio : dd seek= du stage 1 (voir ilen_bis)
    if len(out) > WINDOW:
        raise SystemExit(f"simloader : initramfs bis trop grand ({len(out)} > {WINDOW})")
    return out


def base_loader(machine: Path) -> Path:
    """loader.cpio de la machine, reconstruit comme run.sh s'il manque ou s'il est plus vieux que ses sources."""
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
        raise SystemExit(f"simloader : chargeur trop grand pour la fenêtre de 8 Mio ({len(loader)})")
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(loader)
    return {"loader": str(out), "taille": len(loader), "bis": len(bis), "nand_g_dev": gdev}


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--machine", type=Path, required=True, help="a6000-qemu montée (…/completo/a6000-qemu)")
    ap.add_argument("--kmods", type=Path, required=True, help="dossier avec devno/dmac/ldec/lld/nand.ko de l'updater")
    ap.add_argument("--out", type=Path, required=True)
    print(build(**vars(ap.parse_args(argv))))
    return 0


if __name__ == "__main__":
    sys.exit(main())
