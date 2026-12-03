"""RevA6000mp — garde-fou de la politique firmware par paliers (CLAUDE.md règle 4). Pur stdlib.

Vérifie un firmware.tar construit par rapport au firmware.tar officiel Sony 3.21, AVANT tout
empaquetage (.dat). Ne lit que des octets ; n'écrit rien, ne flashe rien.

Règles (docs/firmware-politique-proposee.md, a6000-fw-decomp g11/g22) :
  R1  un seul changement par paquet (G3), et seulement dans un membre autorisé (/usr = nflasha15,
      ou nflasha3 qui porte av-cam, comme le 3.38 qui a démarré) ;
  R2  jamais : chargeur de démarrage, Darwin (microcode), table des partitions, updater d'usine
      (nflasha1 : seule voie de récupération prouvée, R49) — ces membres doivent être identiques
      à Sony ;
  R3  tout autre membre identique à Sony à l'octet, sauf part_image.sum (recalculé) ;
  R4  WBI (nflasha5) : un /usr modifié (nflasha15) exige un paquet SANS nflasha5 (avec la WBI de
      Sony, le /usr recomposé donne une instantanée incohérente : 0/6 démarrages). Un changement de
      nflasha3 (av-cam) GARDE la WBI de Sony (av-cam n'a aucune page dans la WBI et Loader3 le
      recharge ; le 3.38 a démarré). Le retour Sony est le tar officiel intact, WBI comprise ;
  R5  part_image.sum cohérent : chaque ligne vérifie (CRC-32 + taille) et chaque image de
      partition du tar a sa ligne ;
  R6  version : strictement supérieure à la version installée, jamais déjà consommée, ≤ 3.99.
"""
from __future__ import annotations

import io
import re
import tarfile
import zlib

PART_SUM = "0701_part_image_sum/part_image.sum"
PART_DIR = "0700_part_image/"
NFLASHA5 = PART_DIR + "dev/nflasha5"

# R1 : membres qu'un paquet expérimental peut modifier (un seul à la fois).
CHANGEABLE = {
    PART_DIR + "dev/nflasha15": "/usr (ext2 compressé TPZL)",
    PART_DIR + "dev/nflasha3": "noyau, initrd et av-cam",
}
# R2 : membres intouchables, quoi qu'il arrive.
_FORBIDDEN_PATTERNS = [
    (re.compile(r"^0640_darwin/|^0641_darwin_sum/"), "microcode Darwin"),
    (re.compile(r"^0300_partconf/"), "table des partitions"),
    (re.compile(r"(^|/)[^/]*(loader|boot|pformat)[^/]*$", re.I), "chargeur de démarrage"),
    (re.compile(r"^0700_part_image/dev/nflasha1$"), "updater d'usine (récupération SWD R49)"),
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
    """{nom: contenu} des fichiers réguliers d'un tar (les répertoires sont ignorés)."""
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
        raise PolicyError(f"version mal formée : {v!r} (attendu X.YY)")
    return int(m.group(1)), int(m.group(2))


def sum_lines(text: str) -> dict[str, tuple[str, str]]:
    """{chemin: (type, crc32, taille, ligne)} de part_image.sum (format Sony : type,crc,taille,…,chemin,)."""
    out: dict[str, tuple[str, str]] = {}
    for line in text.splitlines():
        if not line or line.startswith("#"):
            continue
        f = line.split(",")
        if len(f) < 11:
            raise PolicyError(f"ligne de part_image.sum invalide : {line!r}")
        if f[10] in out:
            raise PolicyError(f"chemin en double dans part_image.sum : {f[10]}")
        out[f[10]] = (f[0].strip(), f[1].lower(), f[2].lower(), line)
    return out


# Type 5 = répertoire (ex. « 5,ffffffff,00000000,000001ed,…,dev, » en tête du part_image.sum de
# Sony 3.21) : pas de membre ni de CRC à vérifier, mais la ligne doit rester celle de Sony.
SUM_DIR_TYPE = "5"


def _check(checks: list[dict], cid: str, ok: bool, detail: str) -> None:
    checks.append({"id": cid, "ok": bool(ok), "detail": detail})


USR = PART_DIR + "dev/nflasha15"


def wbi_dropped_for(change: str | None) -> bool:
    """R4 : seul un /usr modifié retire la WBI."""
    return change == USR


def check_tar(base: dict[str, bytes], new: dict[str, bytes], change: str | None) -> list[dict]:
    """Applique R1–R5. `change` = le membre modifié (None pour un paquet « retour Sony »)."""
    checks: list[dict] = []
    drop_wbi = wbi_dropped_for(change)

    # R1
    if change is not None:
        _check(checks, "R1.membre_autorise", change in CHANGEABLE,
               f"{change} : {CHANGEABLE.get(change, 'membre non autorisé')}")
        _check(checks, "R1.change_effectif", change in new and new.get(change) != base.get(change),
               f"{change} diffère bien de Sony")

    expected_absent = {NFLASHA5} if drop_wbi else set()
    allowed_diff = {PART_SUM} | ({change} if change else set())

    # R2 + R3
    for name in sorted(set(base) | set(new)):
        why = forbidden_reason(name)
        if name in expected_absent:
            continue
        if name not in new:
            _check(checks, f"R3.present:{name}", False, "membre Sony absent du paquet")
            continue
        if name not in base:
            _check(checks, f"R3.ajout:{name}", False, "membre ajouté (absent de Sony)")
            continue
        same = base[name] == new[name]
        if why:
            _check(checks, f"R2.intact:{name}", same and name != change, f"{why} : doit rester identique à Sony")
        elif name not in allowed_diff:
            if not same:
                _check(checks, f"R3.identique:{name}", False, "modifié sans être le changement déclaré")
    _check(checks, "R3.autres_identiques",
           not any(c["id"].startswith("R3.") and not c["ok"] for c in checks),
           "tous les autres membres sont identiques à Sony à l'octet")

    # R4
    sums_text = new.get(PART_SUM, b"").decode("ascii", "replace")
    try:
        lines = sum_lines(sums_text)
    except PolicyError as e:
        _check(checks, "R5.sum_lisible", False, str(e))
        return checks
    if drop_wbi:
        _check(checks, "R4.sans_nflasha5", NFLASHA5 not in new and "dev/nflasha5" not in lines,
               "/usr modifié : ni membre nflasha5 ni ligne dev/nflasha5 (pas de reprise de la WBI de Sony)")
    elif NFLASHA5 in base:
        _check(checks, "R4.wbi_sony", new.get(NFLASHA5) == base[NFLASHA5],
               "WBI de Sony gardée telle quelle")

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
        bad.append(f"lignes de répertoire différentes de Sony : {sorted(set(new_dirs.items()) ^ set(base_dirs.items()))}")
    for path, (typ, crc, size, _line) in lines.items():
        if typ == SUM_DIR_TYPE:
            continue
        data = new.get(PART_DIR + path)
        if data is None:
            bad.append(f"{path} : ligne sans membre")
        elif crc != f"{zlib.crc32(data) & 0xFFFFFFFF:08x}" or size != f"{len(data):08x}":
            bad.append(f"{path} : CRC/taille faux")
    for name in new:
        if name.startswith(PART_DIR + "dev/") and name[len(PART_DIR):] not in lines:
            bad.append(f"{name} : sans ligne dans part_image.sum")
    _check(checks, "R5.sum_coherent", not bad, "; ".join(bad) or
           f"{len(lines) - len(new_dirs)} images vérifiées, {len(new_dirs)} répertoire(s) identique(s) à Sony")
    return checks


def check_versions(installed: str, consumed: list[str], experimental: str | None,
                   retour: str) -> list[dict]:
    """R6. `experimental` None = paquet retour seul."""
    checks: list[dict] = []
    inst = parse_version(installed)
    order = [v for v in (experimental, retour) if v]
    prev = inst
    for v in order:
        pv = parse_version(v)
        _check(checks, f"R6.superieure:{v}", pv > prev, f"{v} > {'%d.%02d' % prev}")
        _check(checks, f"R6.non_consommee:{v}", v not in consumed, f"{v} jamais installée")
        _check(checks, f"R6.plafond:{v}", pv <= MAX_VERSION, f"{v} ≤ 3.99")
        prev = pv
    return checks


def failed(checks: list[dict]) -> list[dict]:
    return [c for c in checks if not c["ok"]]
