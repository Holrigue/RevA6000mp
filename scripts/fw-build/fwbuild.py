#!/usr/bin/env python3
"""RevA6000mp — construction de paquets firmware par paires, sous la politique par paliers.

NE FLASHE RIEN. Produit des fichiers .dat hors du dépôt et les fait passer par le simulateur
(machine complète d'a6000-fw-decomp : Loader3, échelle BIS, WBI, noyau Sony, updater Sony par
l'USB virtuel). Chaque flash réel exige le feu vert explicite de l'utilisateur (CLAUDE.md règle 4).

Une PAIRE = un paquet expérimental (UN changement ; sans WBI si /usr change) + son paquet
« retour Sony » (tar officiel 3.21 intact, WBI comprise, version supérieure), construits ensemble : le retour existe AVANT que
l'expérimental puisse être installé (G0).

Entrées (sur le PC de l'utilisateur, jamais dans le dépôt) : le dossier du firmware 3.21 officiel
extrait par a6000-fw-decomp (firmware.tar, updater.img, config.yaml) et, pour g1, le dump NAND.

Commandes :
  selftest                                    règles de la politique sur des tar synthétiques
  lint  --tar T [--change M]                  contrôle d'un firmware.tar face à Sony 3.21
  pair  --change M --image F --exp-version V --ret-version W [--out D]
                                              construit expérimental + retour, contrôle les deux
  retour --version W [--out D]                retour Sony seul
  g1    --out D --dump DUMP [--minutes N] [--updater-wait M] [--updater-kmods DIR] [--machine DIR] [--temoin]
                                              simulateur : installe exp puis retour par l'updater
                                              Sony dans la machine complète, sur une copie du dump
Membres modifiables (--change) : nflasha15 (/usr), nflasha3 (noyau/av-cam).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
sys.path.insert(0, str(HERE))
import policy as P  # noqa: E402

REF = REPO / "references" / "a6000-fw-decomp"
DEFAULT_FW = REF / "firmware" / "extracted" / "fw321"
DEFAULT_OUT = Path(os.environ.get("REVA_FW_OUT", Path.home() / ".cache" / "reva6000mp" / "fw-build"))
VERSIONS = HERE / "versions.json"


def sha(b: bytes) -> str:
    return hashlib.sha256(b).hexdigest()


def member(short: str) -> str:
    name = short if short.startswith(P.PART_DIR) else P.PART_DIR + "dev/" + short
    if name not in P.CHANGEABLE:
        raise SystemExit(f"--change {short} refusé : seuls {', '.join(sorted(P.CHANGEABLE))} (règle R1)")
    return name


def ref_modules():
    """Modules d'a6000-fw-decomp (MIT) : tar à l'octet près, sums Sony, fwtool."""
    if not (REF / "scripts").is_dir():
        raise SystemExit("a6000-fw-decomp introuvable : lancer scripts/fetch-references.sh")
    sys.path.insert(0, str(REF / "scripts"))
    from e25_05 import build_packages as B  # noqa: E402
    from e25_27 import build, sums, tarball  # noqa: E402
    return B, build, sums, tarball


def load_fw(fw: Path) -> tuple[bytes, Path, str]:
    tar, upd, cfg = fw / "firmware.tar", fw / "updater.img", fw / "config.yaml"
    for p in (tar, upd, cfg):
        if not p.is_file():
            raise SystemExit(f"manquant : {p} (firmware 3.21 officiel extrait par a6000-fw-decomp)")
    return tar.read_bytes(), upd, cfg.read_text()


def versions() -> dict:
    return json.loads(VERSIONS.read_text(encoding="utf-8"))


def build_tar(base: bytes, change: str | None, image: bytes | None) -> bytes:
    """Retour Sony (change None) : le tar officiel INTACT, WBI comprise (seule la version d'en-tête
    du .dat change), comme la marche arrière validée d'a6000-fw-decomp (paquet « B »)."""
    if change is None:
        return base
    drop_wbi = P.wbi_dropped_for(change)
    _, build, sums, tarball = ref_modules()
    members = P.read_tar(base)
    text = members[P.PART_SUM].decode("ascii")
    repl: dict[str, bytes | None] = {}
    text, _ = sums.update(text, change[len(P.PART_DIR):], image)
    repl[change] = image
    if drop_wbi:
        lines = text.splitlines(keepends=True)
        kept = [ln for ln in lines if not ln.rstrip().endswith(",dev/nflasha5,")]
        if len(kept) != len(lines) - 1:
            raise SystemExit("ligne dev/nflasha5 introuvable dans part_image.sum")
        text = "".join(kept)
        repl[P.NFLASHA5] = None
    repl[P.PART_SUM] = text.encode("ascii")
    out, _ = tarball.rebuild(base, repl)
    return out


def lint(base: bytes, new: bytes, change: str | None) -> list[dict]:
    return P.check_tar(P.read_tar(base), P.read_tar(new), change)


def pack(tar_bytes: bytes, updater: Path, cfg_text: str, version: str, out: Path,
         base: bytes, change: str | None) -> dict:
    """firmware.tar → .dat (fwtool), puis relecture du .dat et nouveau contrôle de la politique."""
    B, build, _, _ = ref_modules()
    out.mkdir(parents=True, exist_ok=True)
    (out / "firmware.tar").write_bytes(tar_bytes)
    cfg = out / f"config-{version.replace('.', '')}.yaml"
    cfg.write_text(build._config_text(cfg_text, version), encoding="utf-8")
    pkg = out / "package"
    B.pack(cfg, out / "firmware.tar", updater, pkg)
    header = B.header_of(pkg / "firmware_packed.fdat")
    checks = [{"id": "pack.version", "ok": header["version"] == version, "detail": header["version"]},
              {"id": "pack.modele", "ok": header["model"] == f"0x{build.MODEL:08x}", "detail": header["model"]}]
    with tempfile.TemporaryDirectory() as tmp:
        B.unpack(pkg / "firmware_packed.dat", Path(tmp))
        back = next(Path(tmp).rglob("firmware.tar")).read_bytes()
    checks.append({"id": "pack.relecture_tar", "ok": back == tar_bytes, "detail": "tar du .dat = tar construit"})
    checks += [dict(c, id="relu." + c["id"]) for c in lint(base, back, change)]
    dat = pkg / "firmware_packed.dat"
    return {"version": version, "dat": str(dat), "dat_sha256": sha(dat.read_bytes()),
            "tar_sha256": sha(tar_bytes), "checks": checks}


def report(name: str, checks: list[dict]) -> bool:
    bad = P.failed(checks)
    print(f"{name} : {len(checks) - len(bad)}/{len(checks)} contrôles OK")
    for c in bad:
        print(f"  ÉCHEC {c['id']} : {c['detail']}")
    return not bad


def cmd_lint(a) -> int:
    base, _, _ = load_fw(a.fw)
    return 0 if report("lint", lint(base, a.tar.read_bytes(), member(a.change) if a.change else None)) else 1


def image_checks(change: str, image: bytes) -> list[dict]:
    """Membre /usr : TPZL valide, contraintes matérielles respectées (le brick « 3.25 » venait
    d'un alignement TPZL faux), ext2 lisible."""
    if change != P.PART_DIR + "dev/nflasha15":
        return []
    sys.path.insert(0, str(REF / "scripts"))
    from e25_27 import tpzl  # noqa: E402
    try:
        img = tpzl.TpzlImage.parse(image)
        viol = tpzl.hardware_violations(img)
        ext2_ok = img.decompressed()[1080:1082] == b"\x53\xef"
    except Exception as e:  # noqa: BLE001
        return [{"id": "image.tpzl", "ok": False, "detail": f"TPZL illisible : {e}"}]
    return [{"id": "image.tpzl_contraintes", "ok": not viol, "detail": str(viol)[:300] or "aucune violation"},
            {"id": "image.ext2", "ok": ext2_ok, "detail": "signature ext2 du superbloc"}]


def _build_one(role: str, base: bytes, upd: Path, cfg: str, version: str, out: Path,
               change: str | None, image: bytes | None) -> dict:
    tar_bytes = build_tar(base, change, image)
    pre = (image_checks(change, image) if change else []) + lint(base, tar_bytes, change)
    if not report(f"{role} {version} (tar)", pre):
        raise SystemExit(f"{role} refusé par la politique : rien n'est empaqueté")
    res = pack(tar_bytes, upd, cfg, version, out / f"{role}-{version}", base, change)
    res.update(role=role, change=change, sans_wbi=P.wbi_dropped_for(change), checks=pre + res["checks"])
    if not report(f"{role} {version} (.dat)", res["checks"]):
        raise SystemExit(f"{role} : contrôle du .dat en échec")
    return res


def write_manifest(out: Path, payload: dict) -> Path:
    payload = dict(payload, statut="CONSTRUIT HORS LIGNE — INSTALLATION NON AUTORISÉE sans feu vert explicite",
                   genere=time.strftime("%Y-%m-%d %H:%M:%S"))
    p = out / "manifest.json"
    p.write_text(json.dumps(payload, indent=1, ensure_ascii=False), encoding="utf-8")
    print(f"manifeste : {p}")
    return p


def cmd_pair(a) -> int:
    v = versions()
    vc = P.check_versions(v["installed"], v["consumed"], a.exp_version, a.ret_version)
    if not report("versions", vc):
        return 1
    change = member(a.change)
    base, upd, cfg = load_fw(a.fw)
    out = a.out / f"paire-{a.exp_version}-{a.ret_version}"
    exp = _build_one("experimental", base, upd, cfg, a.exp_version, out, change, a.image.read_bytes())
    ret = _build_one("retour", base, upd, cfg, a.ret_version, out, None, None)
    write_manifest(out, {"installe": v["installed"], "ordre": [exp["version"], ret["version"]],
                         "versions": vc, "experimental": exp, "retour": ret,
                         "image_sha256": sha(a.image.read_bytes())})
    print("Suite : fwbuild.py g1 --out", out, "--dump <dump NAND>")
    return 0


def cmd_retour(a) -> int:
    v = versions()
    vc = P.check_versions(v["installed"], v["consumed"], None, a.version)
    if not report("versions", vc):
        return 1
    base, upd, cfg = load_fw(a.fw)
    out = a.out / f"retour-{a.version}"
    ret = _build_one("retour", base, upd, cfg, a.version, out, None, None)
    write_manifest(out, {"installe": v["installed"], "versions": vc, "retour": ret})
    return 0


RELANCES_MAX = 2   # relances d'une étape G1 NON CONCLUANTE (extinction tiède bloquée), décision du 2026-12-06 (docs/ETAT.md)


def cmd_g1(a) -> int:
    """Simulateur : installe le(s) .dat par l'updater Sony (USB virtuel) dans la machine complète, en reprenant la
    WBI comme le vrai boîtier, sur une COPIE du dump. Expérimental puis retour. Voir g1sim.py (attente bornée de
    l'updater, redémarrage par watchdog = essai invalide)."""
    man = json.loads((a.out / "manifest.json").read_text(encoding="utf-8"))
    py = REF / ".venv" / "bin" / "python"
    py = py if py.is_file() else Path(sys.executable)
    steps, nand_in, nand_opt = [], a.dump, "--dump"    # --dump : dump brut ; --nand : NAND émulée de l'étape précédente
    # Témoin (--temoin) : le retour (contenu Sony officiel 3.21 intact) installé seul sur le dump d'origine, AVANT
    # l'expérimental. Il mesure la fidélité du simulateur sur ce parcours : s'il échoue, l'échec vient du simulateur,
    # pas de notre paquet, et G1 n'est pas concluant.
    plan = ([("temoin", "retour")] if a.temoin and "retour" in man else []) + \
        [(r, r) for r in ("experimental", "retour") if r in man]
    for name, role in plan:
        tentatives = []
        for k in range(RELANCES_MAX + 1):
            # Relance seulement si l'essai est NON CONCLUANT (extinction tiède bloquée, défaut intermittent connu du
            # simulateur, docs/ETAT.md) : nouvelle copie, même entrée. Tout autre échec arrête G1.
            work = a.out / (f"g1-{name}" if k == 0 else f"g1-{name}-relance{k}")
            cmd = [str(py), str(HERE / "g1sim.py"), man[role]["dat"], str(work), nand_opt, str(nand_in),
                   "--minutes", str(a.minutes), "--updater-wait", str(a.updater_wait)]
            if a.updater_kmods:
                cmd += ["--updater-kmods", str(a.updater_kmods.resolve())]
            if a.machine:
                cmd += ["--machine", str(a.machine.resolve())]
            if man[role].get("sans_wbi"):
                cmd += ["--sans-wbi"]
            print("$", " ".join(cmd))
            rc = subprocess.run(cmd, cwd=REF, check=False).returncode
            res_file = work / "g1.json"
            res = json.loads(res_file.read_text(encoding="utf-8")) if res_file.is_file() else {}
            tentatives.append({"dossier": str(work), "ok": rc == 0 and bool(res.get("ok")),
                               "non_concluant": bool(res.get("non_concluant")), "erreur": res.get("erreur"),
                               "charge_hote": res.get("charge_hote")})
            if not res.get("non_concluant"):   # non concluant implique « pas ok »
                break
            print(f"{name} : NON CONCLUANT (extinction tiède bloquée, défaut connu du simulateur), relance "
                  f"{k + 1}/{RELANCES_MAX}" if k < RELANCES_MAX else f"{name} : extinction bloquée à chaque essai")
        ok = rc == 0 and bool(res.get("ok"))
        steps.append({"etape": name, "role": role, "version": man[role]["version"], "ok": ok, "rc": rc,
                      "installe": res.get("installe"), "sans_wbi": man[role].get("sans_wbi"),
                      "demarrage_1": res.get("demarrage_1"), "demarrage_2": res.get("demarrage_2"),
                      "sellada": res.get("sellada"),
                      "parcours_conforme": res.get("parcours_conforme"), "erreur": res.get("erreur"),
                      "evenements": res.get("evenements", []), "anomalies": res.get("anomalies"),
                      "pasos": res.get("pasos", []), "correctif_devinfo": res.get("correctif_devinfo"),
                      "correctif_timer": res.get("correctif_timer"), "relances": len(tentatives) - 1,
                      "tentatives": tentatives, "charge_hote": res.get("charge_hote"),
                      "captures": [str(work / "interface-1.png"), str(work / "interface-2.png")]})
        relances = f" (après {len(tentatives) - 1} relance(s) pour extinction bloquée)" if len(tentatives) > 1 else ""
        print(f"{name} {man[role]['version']} : " + ("installé, démarrages conformes, interface atteinte deux fois, "
                                                     "aucun watchdog" + relances if ok
                                                     else f"ÉCHEC — {res.get('erreur', 'voir ' + str(work))}"))
        if not ok:
            if name == "temoin":
                print("TÉMOIN EN ÉCHEC : le simulateur n'est pas fidèle sur ce parcours ; à corriger avant de juger "
                      "le paquet expérimental")
            break
        if name != "temoin":
            nand_in, nand_opt = Path(res["nand"]), "--nand"   # le retour s'installe sur l'état laissé par l'expérimental
    expected = len(plan)
    man["g1"] = {"date": time.strftime("%Y-%m-%d %H:%M:%S"), "etapes": steps,
                 "ok": len(steps) == expected and all(s["ok"] for s in steps)}
    (a.out / "manifest.json").write_text(json.dumps(man, indent=1, ensure_ascii=False), encoding="utf-8")
    print("G1", "OK : vérifier les captures, puis audit (audita_cfw.py), puis feu vert de l'utilisateur"
          if man["g1"]["ok"] else "EN ÉCHEC : ne pas flasher")
    return 0 if man["g1"]["ok"] else 1


def cmd_selftest(_a) -> int:
    import test_policy
    return test_policy.main()


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--fw", type=Path, default=DEFAULT_FW, help="firmware 3.21 officiel extrait")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("selftest")
    s = sub.add_parser("lint")
    s.add_argument("--tar", type=Path, required=True)
    s.add_argument("--change")
    s = sub.add_parser("pair")
    s.add_argument("--change", required=True)
    s.add_argument("--image", type=Path, required=True, help="nouvelle image du membre (ex. sortie de fwlab.py)")
    s.add_argument("--exp-version", required=True)
    s.add_argument("--ret-version", required=True)
    s.add_argument("--out", type=Path, default=DEFAULT_OUT)
    s = sub.add_parser("retour")
    s.add_argument("--version", required=True)
    s.add_argument("--out", type=Path, default=DEFAULT_OUT)
    s = sub.add_parser("g1")
    s.add_argument("--out", type=Path, required=True, help="dossier de la paire (avec manifest.json)")
    s.add_argument("--dump", type=Path, required=True)
    s.add_argument("--minutes", type=float, default=20, help="attente max. de l'interface après chaque démarrage")
    s.add_argument("--updater-wait", type=float, default=10,
                   help="attente max. de l'updater après SWITCH_MODE, en minutes (ensuite : échec net)")
    s.add_argument("--updater-kmods", type=Path,
                   help="devno/dmac/ldec/lld/nand.ko de l'updater d'usine (nflasha1 du dump) : correctif MUMIN du "
                        "simulateur (simloader.py)")
    s.add_argument("--temoin", action="store_true",
                   help="installer d'abord le retour (Sony officiel) seul sur le dump : contrôle de fidélité du "
                        "simulateur, exigé pour un G1 concluant")
    s.add_argument("--machine", type=Path,
                   help="machine complète avec le correctif 02 du simulateur (sim/montar-reva.sh, completo-reva)")
    a = ap.parse_args(argv)
    if a.cmd in ("pair", "retour") and a.out.resolve().is_relative_to(REPO.resolve()):
        raise SystemExit("--out dans le dépôt refusé : un paquet Sony ne doit jamais y être écrit")
    return {"selftest": cmd_selftest, "lint": cmd_lint, "pair": cmd_pair,
            "retour": cmd_retour, "g1": cmd_g1}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
