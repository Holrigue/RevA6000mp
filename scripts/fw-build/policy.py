"""RevA6000mp — guard for the tiered firmware policy (CLAUDE.md rule 4). Pure stdlib.

Checks a built firmware.tar against Sony's official 3.21 firmware.tar, BEFORE any packaging
(.dat). Only reads bytes; writes nothing, flashes nothing.

Rules (docs/firmware-policy.md, a6000-fw-decomp g11/g22):
  R1  a single change per package (G3), and only in an allowed member (/usr = nflasha15,
      or nflasha3 which carries av-cam, like the 3.38 that booted);
  R2  never: bootloader, Darwin (microcode), partition table, factory updater
      (nflasha1: the only proven recovery path, R49) — these members must be identical
      to Sony's;
  R3  every other member byte-identical to Sony's, except part_image.sum (recomputed);
  R4  WBI (nflasha5): a modified /usr (nflasha15) requires a package WITHOUT nflasha5 (with Sony's
      WBI, the rebuilt /usr gives an inconsistent snapshot: 0/6 boots). A change of nflasha3
      (av-cam) KEEPS Sony's WBI (av-cam has no page in the WBI and Loader3 reloads it; the 3.38
      booted). The Sony return package is the untouched official tar, WBI included;
  R5  part_image.sum consistent: every line checks out (CRC-32 + size) and every partition
      image in the tar has its line;
  R6  version: strictly higher than the installed version, never already consumed, ≤ 3.99.
"""
from __future__ import annotations

import io
import re
import tarfile
import zlib

PART_SUM = "0701_part_image_sum/part_image.sum"
PART_DIR = "0700_part_image/"
NFLASHA5 = PART_DIR + "dev/nflasha5"

# R1: members an experimental package may modify (one at a time).
CHANGEABLE = {
    PART_DIR + "dev/nflasha15": "/usr (TPZL-compressed ext2)",
    PART_DIR + "dev/nflasha3": "kernel, initrd and av-cam",
}
# R2: untouchable members, whatever happens.
_FORBIDDEN_PATTERNS = [
    (re.compile(r"^0640_darwin/|^0641_darwin_sum/"), "Darwin microcode"),
    (re.compile(r"^0300_partconf/"), "partition table"),
    (re.compile(r"(^|/)[^/]*(loader|boot|pformat)[^/]*$", re.I), "bootloader"),
    (re.compile(r"^0700_part_image/dev/nflasha1$"), "factory updater (SWD recovery R49)"),
]
MAX_VERSION = (3, 99)


class PolicyError(Exception):
    pass


def forbidden_reason(name: str) -> str | None:
    for rx, why in _FORBIDDEN_PATTERNS:
        if rx.search(name):
            return why
    return None


def read_tar(data: bytes) -> dict[str, bytes]:
    """{name: content} of the regular files of a tar (directories are ignored)."""
    out: dict[str, bytes] = {}
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:") as tf:
        for m in tf.getmembers():
            if m.isfile():
                f = tf.extractfile(m)
                out[m.name] = f.read() if f else b""
    return out


def parse_version(v: str) -> tuple[int, int]:
    m = re.fullmatch(r"(\d)\.(\d\d)", v)
    if not m:
        raise PolicyError(f"malformed version: {v!r} (expected X.YY)")
    return int(m.group(1)), int(m.group(2))


def sum_lines(text: str) -> dict[str, tuple[str, str]]:
    """{path: (type, crc32, size, line)} of part_image.sum (Sony format: type,crc,size,…,path,)."""
    out: dict[str, tuple[str, str]] = {}
    for line in text.splitlines():
        if not line or line.startswith("#"):
            continue
        f = line.split(",")
        if len(f) < 11:
            raise PolicyError(f"invalid part_image.sum line: {line!r}")
        if f[10] in out:
            raise PolicyError(f"duplicate path in part_image.sum: {f[10]}")
        out[f[10]] = (f[0].strip(), f[1].lower(), f[2].lower(), line)
    return out


# Type 5 = directory (e.g. "5,ffffffff,00000000,000001ed,…,dev," at the top of Sony 3.21's
# part_image.sum): no member or CRC to check, but the line must stay Sony's.
SUM_DIR_TYPE = "5"


def _check(checks: list[dict], cid: str, ok: bool, detail: str) -> None:
    checks.append({"id": cid, "ok": bool(ok), "detail": detail})


USR = PART_DIR + "dev/nflasha15"


def wbi_dropped_for(change: str | None) -> bool:
    """R4: only a modified /usr drops the WBI."""
    return change == USR


def check_tar(base: dict[str, bytes], new: dict[str, bytes], change: str | None) -> list[dict]:
    """Applies R1–R5. `change` = the modified member (None for a "Sony return" package)."""
    checks: list[dict] = []
    drop_wbi = wbi_dropped_for(change)

    # R1
    if change is not None:
        _check(checks, "R1.allowed_member", change in CHANGEABLE,
               f"{change}: {CHANGEABLE.get(change, 'member not allowed')}")
        _check(checks, "R1.change_effective", change in new and new.get(change) != base.get(change),
               f"{change} does differ from Sony")

    expected_absent = {NFLASHA5} if drop_wbi else set()
    allowed_diff = {PART_SUM} | ({change} if change else set())

    # R2 + R3
    for name in sorted(set(base) | set(new)):
        why = forbidden_reason(name)
        if name in expected_absent:
            continue
        if name not in new:
            _check(checks, f"R3.present:{name}", False, "Sony member missing from the package")
            continue
        if name not in base:
            _check(checks, f"R3.added:{name}", False, "member added (not in Sony's)")
            continue
        same = base[name] == new[name]
        if why:
            _check(checks, f"R2.intact:{name}", same and name != change, f"{why}: must stay identical to Sony")
        elif name not in allowed_diff:
            if not same:
                _check(checks, f"R3.identical:{name}", False, "modified without being the declared change")
    _check(checks, "R3.others_identical",
           not any(c["id"].startswith("R3.") and not c["ok"] for c in checks),
           "every other member is byte-identical to Sony's")

    # R4
    sums_text = new.get(PART_SUM, b"").decode("ascii", "replace")
    try:
        lines = sum_lines(sums_text)
    except PolicyError as e:
        _check(checks, "R5.sum_readable", False, str(e))
        return checks
    if drop_wbi:
        _check(checks, "R4.no_nflasha5", NFLASHA5 not in new and "dev/nflasha5" not in lines,
               "/usr modified: neither an nflasha5 member nor a dev/nflasha5 line (Sony's WBI is not resumed)")
    elif NFLASHA5 in base:
        _check(checks, "R4.wbi_sony", new.get(NFLASHA5) == base[NFLASHA5],
               "Sony's WBI kept as is")

    # R5
    _check(checks, "R5.sum_present", PART_SUM in new and bool(lines), PART_SUM)
    bad = []
    try:
        base_lines = sum_lines(base.get(PART_SUM, b"").decode("ascii", "replace"))
    except PolicyError:
        base_lines = {}
    base_dirs = {p: e[3] for p, e in base_lines.items() if e[0] == SUM_DIR_TYPE}
    new_dirs = {p: e[3] for p, e in lines.items() if e[0] == SUM_DIR_TYPE}
    if new_dirs != base_dirs:
        bad.append(f"directory lines differ from Sony: {sorted(set(new_dirs.items()) ^ set(base_dirs.items()))}")
    for path, (typ, crc, size, _line) in lines.items():
        if typ == SUM_DIR_TYPE:
            continue
        data = new.get(PART_DIR + path)
        if data is None:
            bad.append(f"{path}: line without member")
        elif crc != f"{zlib.crc32(data) & 0xFFFFFFFF:08x}" or size != f"{len(data):08x}":
            bad.append(f"{path}: wrong CRC/size")
    for name in new:
        if name.startswith(PART_DIR + "dev/") and name[len(PART_DIR):] not in lines:
            bad.append(f"{name}: no line in part_image.sum")
    _check(checks, "R5.sum_consistent", not bad, "; ".join(bad) or
           f"{len(lines) - len(new_dirs)} images checked, {len(new_dirs)} directory line(s) identical to Sony")
    return checks


def check_versions(installed: str, consumed: list[str], experimental: str | None,
                   retour: str) -> list[dict]:
    """R6. `experimental` None = return package only."""
    checks: list[dict] = []
    inst = parse_version(installed)
    order = [v for v in (experimental, retour) if v]
    prev = inst
    for v in order:
        pv = parse_version(v)
        _check(checks, f"R6.higher:{v}", pv > prev, f"{v} > {'%d.%02d' % prev}")
        _check(checks, f"R6.not_consumed:{v}", v not in consumed, f"{v} never installed")
        _check(checks, f"R6.ceiling:{v}", pv <= MAX_VERSION, f"{v} ≤ 3.99")
        prev = pv
    return checks


def failed(checks: list[dict]) -> list[dict]:
    return [c for c in checks if not c["ok"]]
