#!/usr/bin/env python3
"""Tests de policy.py sur des firmware.tar SYNTHÉTIQUES (aucun octet Sony). Pur stdlib."""
from __future__ import annotations

import io
import sys
import tarfile
import zlib
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import policy as P  # noqa: E402

DEV = P.PART_DIR + "dev/"


def sum_line(path: str, data: bytes) -> str:
    return f"1,{zlib.crc32(data) & 0xFFFFFFFF:08x},{len(data):08x},0,0,0,0,0,0,0,{path},"


DIR_LINE = "5,ffffffff,00000000,000001ed,0,0,0,0,0,0,dev,"   # comme la 1re ligne du sum Sony 3.21


def make_sum(parts: dict[str, bytes], dir_line: str = DIR_LINE) -> bytes:
    lines = ([dir_line] if dir_line else []) + [sum_line(n[len(P.PART_DIR):], d) for n, d in parts.items()]
    return ("\n".join(lines) + "\n").encode()


def base_members() -> dict[str, bytes]:
    parts = {DEV + "nflasha1": b"updater-usine", DEV + "nflasha3": b"noyau+avcam",
             DEV + "nflasha5": b"wbi", DEV + "nflasha15": b"usr-sony"}
    m = {"0100_config/mount.conf": b"cfg", "0300_partconf/partinf.conf": b"table",
         "0640_darwin/darwin_core.bin": b"darwin", "0641_darwin_sum/darwin.sum": b"dsum",
         "0110_backup/loader_sum.bin": b"ldr"}
    m.update(parts)
    m[P.PART_SUM] = make_sum(parts)
    return m


def variant(change=None, data=None, drop_wbi=None, extra=None) -> dict[str, bytes]:
    if drop_wbi is None:
        drop_wbi = P.wbi_dropped_for(change)
    m = base_members()
    if drop_wbi:
        del m[DEV + "nflasha5"]
    if change:
        m[change] = data
    m.update(extra or {})
    m[P.PART_SUM] = make_sum({k: v for k, v in m.items() if k.startswith(DEV)})
    return m


def tar_roundtrip(m: dict[str, bytes]) -> dict[str, bytes]:
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:", format=tarfile.USTAR_FORMAT) as tf:
        for n, d in m.items():
            ti = tarfile.TarInfo(n)
            ti.size = len(d)
            tf.addfile(ti, io.BytesIO(d))
    return P.read_tar(buf.getvalue())


CASES = []


def case(fn):
    CASES.append(fn)
    return fn


def ids_failed(checks):
    return {c["id"].split(":")[0] for c in P.failed(checks)}


@case
def experimental_usr_ok():
    c = P.check_tar(base_members(), tar_roundtrip(variant(DEV + "nflasha15", b"usr-mod")), DEV + "nflasha15")
    assert not P.failed(c), P.failed(c)
    assert any(x["id"] == "R4.sans_nflasha5" for x in c)


@case
def retour_ok():
    c = P.check_tar(base_members(), tar_roundtrip(base_members()), None)   # tar officiel intact
    assert not P.failed(c), P.failed(c)
    assert any(x["id"] == "R4.wbi_sony" for x in c)


@case
def retour_without_wbi_refused():
    assert "R3.present" in ids_failed(P.check_tar(base_members(), variant(drop_wbi=True), None))


@case
def avcam_member_ok():
    c = P.check_tar(base_members(), variant(DEV + "nflasha3", b"avcam-mod"), DEV + "nflasha3")
    assert not P.failed(c), P.failed(c)
    assert any(x["id"] == "R4.wbi_sony" for x in c)   # av-cam : la WBI de Sony reste


@case
def darwin_change_refused():
    new = variant(extra={"0640_darwin/darwin_core.bin": b"darwin-patch"})
    assert "R2.intact" in ids_failed(P.check_tar(base_members(), new, None))
    assert "R1.membre_autorise" in ids_failed(P.check_tar(base_members(), new, "0640_darwin/darwin_core.bin"))


@case
def partition_table_refused():
    new = variant(extra={"0300_partconf/partinf.conf": b"table2"})
    assert "R2.intact" in ids_failed(P.check_tar(base_members(), new, None))


@case
def loader_refused():
    new = variant(extra={"0110_backup/loader_sum.bin": b"x"})
    assert "R2.intact" in ids_failed(P.check_tar(base_members(), new, None))


@case
def factory_updater_refused():
    new = variant(DEV + "nflasha1", b"evil")
    assert "R1.membre_autorise" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha1"))


@case
def two_changes_refused():
    new = variant(DEV + "nflasha15", b"usr-mod", extra={DEV + "nflasha3": b"avcam-mod"})
    assert "R3.identique" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha15"))


@case
def undeclared_change_refused():
    new = variant(DEV + "nflasha15", b"usr-mod")
    assert "R3.identique" in ids_failed(P.check_tar(base_members(), new, None))


@case
def no_effective_change_refused():
    assert "R1.change_effectif" in ids_failed(P.check_tar(base_members(), variant(), DEV + "nflasha15"))


@case
def wbi_present_refused():
    new = variant(DEV + "nflasha15", b"usr-mod", drop_wbi=False)
    assert "R4.sans_nflasha5" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha15"))


@case
def stale_sum_refused():
    new = variant(DEV + "nflasha15", b"usr-mod")
    new[P.PART_SUM] = make_sum({k: v for k, v in variant().items() if k.startswith(DEV)})
    assert "R5.sum_coherent" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha15"))


@case
def sum_directory_line_ok():
    # Régression 2026-12-03 : le tar Sony 3.21 intact échouait (« dev : ligne sans membre »).
    base = base_members()
    assert DIR_LINE in base[P.PART_SUM].decode()
    assert not P.failed(P.check_tar(base, tar_roundtrip(base), None))


@case
def sum_directory_line_changed_refused():
    new = variant(DEV + "nflasha15", b"usr-mod")
    parts = {k: v for k, v in new.items() if k.startswith(DEV)}
    new[P.PART_SUM] = make_sum(parts, DIR_LINE.replace("000001ed", "000001ff"))
    assert "R5.sum_coherent" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha15"))
    new[P.PART_SUM] = make_sum(parts, None)                      # ligne de répertoire supprimée
    assert "R5.sum_coherent" in ids_failed(P.check_tar(base_members(), new, DEV + "nflasha15"))


@case
def added_member_refused():
    new = variant(extra={"0900_extra/payload": b"x"})
    assert "R3.ajout" in ids_failed(P.check_tar(base_members(), new, None))


@case
def removed_member_refused():
    new = variant()
    del new["0100_config/mount.conf"]
    assert "R3.present" in ids_failed(P.check_tar(base_members(), new, None))


@case
def versions_ok():
    assert not P.failed(P.check_versions("3.21", [], "3.30", "3.31"))
    assert not P.failed(P.check_versions("3.21", [], None, "3.22"))


@case
def versions_refused():
    assert P.failed(P.check_versions("3.21", [], "3.21", "3.22"))      # pas strictement supérieure
    assert P.failed(P.check_versions("3.21", [], "3.31", "3.30"))      # retour ≤ expérimental
    assert P.failed(P.check_versions("3.30", ["3.31"], "3.31", "3.32"))  # déjà consommée
    assert P.failed(P.check_versions("3.21", [], "3.99", "4.00"))      # plafond 3.99
    try:
        P.parse_version("3.3")
        raise AssertionError("version mal formée acceptée")
    except P.PolicyError:
        pass


def main() -> int:
    bad = 0
    for fn in CASES:
        try:
            fn()
            print(f"  OK   {fn.__name__}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"  FAIL {fn.__name__} : {e!r}")
    print("Tous les tests OK." if not bad else f"{bad} test(s) en échec.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
