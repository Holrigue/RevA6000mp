#!/usr/bin/env python3
"""Tests de simloader.py sur un chargeur synthétique (aucun binaire Sony). Pur stdlib."""
from __future__ import annotations

import stat
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import simloader as S  # noqa: E402

LOADER_SH = ("#!/bin/sh\nif [ -f /mnt/setting/updater/mode ]; then\n"
             "    KLEN=$(a6kcopy -f2p /mnt/updater/boot/vmlinux.bin 0x90000000 | len)\n"
             + S.ILEN_LINE + "fi\nreboot -f\n")
MKINIT = "import struct\n\ndef module_core_offset(ko, sym):\n    return 0x1bf34\n\nraise SystemExit('script exécuté')\n"


def fake_machine(t: Path, init=LOADER_SH) -> Path:
    m = t / "a6000-qemu"
    (m / "provision").mkdir(parents=True)
    (m / "provision" / "mkinitramfs.py").write_text(MKINIT)
    R = stat.S_IFREG | 0o755
    ents = [("bin", stat.S_IFDIR | 0o755, b"", (0, 0)),
            ("bin/busybox", R, b"BB" * 100, (0, 0)), ("bin/a6kcopy", R, b"AK" * 50, (0, 0)),
            ("lib/ld-2.11.2.so", R, b"ld", (0, 0)), ("lib/libc-2.11.2.so", R, b"libc", (0, 0)),
            ("lib/libcrypt-2.11.2.so", R, b"crypt", (0, 0)), ("lib/libstdc++.so.6.0.14", R, b"x" * 999, (0, 0)),
            ("lib/libc.so.6", stat.S_IFLNK | 0o777, b"libc-2.11.2.so", (0, 0)),
            ("kmod/nand.ko", stat.S_IFREG | 0o644, b"NAND321", (0, 0)),
            ("dev/mem", stat.S_IFCHR | 0o600, b"", (1, 1)),
            ("init", R, init.encode(), (0, 0))]
    (m / "provision" / "loader.cpio").write_bytes(S.write_cpio(ents))
    return m


def fake_kmods(t: Path) -> Path:
    k = t / "kmods"
    k.mkdir()
    for ko in S.KMODS:
        (k / f"{ko}.ko").write_bytes(f"UPD-{ko}".encode())
    return k


def test_cpio_roundtrip():
    ents = [("a", stat.S_IFREG | 0o644, b"xyz", (0, 0)), ("dev/null", stat.S_IFCHR | 0o600, b"", (1, 3))]
    assert S.read_cpio(S.write_cpio(ents)) == ents


def test_build():
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        r = S.build(fake_machine(t), fake_kmods(t), t / "out" / "loader-bis.cpio")
        assert r["nand_g_dev"] == 0x1bf34, r          # fonction chargée seule, script non exécuté
        ents = {n: (m, d, rd) for n, m, d, rd in S.read_cpio(Path(r["loader"]).read_bytes())}
        init = ents["init"][1].decode()
        assert S.ILEN_LINE not in init and "/tmp/bis.img" in init and "conv=" not in init, "dd de busybox 1.13.4 sans conv="
        assert init.index("mknod /dev/zero c 1 5") < init.index("dd if=/dev/zero"), "/dev/zero absent du cpio"
        bisraw = ents["bis.cpio"][1]
        kib = len(bisraw) // 1024
        assert len(bisraw) % 1024 == 0 and f"seek={kib} count={15360 - kib}" in init, init
        assert init.index("cat /bis.cpio > /tmp/bis.img") < init.index("dd if=/dev/zero")
        assert ents["kmod/nand.ko"][1] == b"NAND321", "le stage 1 garde le nand.ko 3.21"
        assert ents["dev/mem"][2] == (1, 1)
        bis = {n: (m, d, rd) for n, m, d, rd in S.read_cpio(ents["bis.cpio"][1])}
        for ko in S.KMODS:
            assert bis[f"kmod/{ko}.ko"][1] == f"UPD-{ko}".encode(), ko
        assert bis["kmod/nand.g_dev"][1] == b"0x1bf34\n"
        assert "lib/libstdc++.so.6.0.14" not in bis and "lib/libc-2.11.2.so" in bis and "lib/libc.so.6" in bis
        assert bis["init"][1] == bis["sbin/init"][1] and b"boot_mode=1" in bis["init"][1]
        assert stat.S_ISLNK(bis["bin/reboot"][0]) and bis["dev/mem"][2] == (1, 1)


def test_refuses_unexpected_loader():
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        m = fake_machine(t, init="#!/bin/sh\nreboot -f\n")
        try:
            S.build(m, fake_kmods(t), t / "x.cpio")
        except SystemExit as e:
            assert "forme attendue" in str(e)
        else:
            raise AssertionError("loader inattendu accepté")
        assert not (t / "x.cpio").exists()


def test_missing_kmod():
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        k = fake_kmods(t)
        (k / "lld.ko").unlink()
        try:
            S.build(fake_machine(t), k, t / "x.cpio")
        except SystemExit as e:
            assert "lld.ko" in str(e)
        else:
            raise AssertionError("module manquant accepté")


def test_shell_syntax():
    for script in (S.BIS_INIT, S.patch_loader_init(LOADER_SH, 1575)):
        r = subprocess.run(["sh", "-n"], input=script, text=True, capture_output=True)
        assert r.returncode == 0, r.stderr


def main() -> int:
    bad = 0
    for name, fn in [(k, v) for k, v in globals().items() if k.startswith("test_")]:
        try:
            fn()
            print(f"  OK   {name}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"  FAIL {name} : {e!r}")
    print("Tous les tests OK." if not bad else f"{bad} test(s) en échec.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
