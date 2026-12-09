#!/usr/bin/env python3
"""RevA6000mp — builds firmware packages in pairs, under the tiered policy.

FLASHES NOTHING. Produces .dat files outside the repo and runs them through the simulator
(a6000-fw-decomp's complete machine: Loader3, BIS ladder, WBI, Sony kernel, Sony updater over
virtual USB). Every real flash needs the user's explicit go-ahead (CLAUDE.md rule 4).

A PAIR = an experimental package (ONE change; without WBI if /usr changes) + its "Sony return"
package (untouched official 3.21 tar, WBI included, higher version), built together: the return exists BEFORE
the experimental one can be installed (G0).

Inputs (on the user's PC, never in the repo): the official 3.21 firmware folder extracted by
a6000-fw-decomp (firmware.tar, updater.img, config.yaml) and, for g1, the NAND dump.

Commands:
  selftest                                    policy rules on synthetic tars
  lint  --tar T [--change M]                  checks a firmware.tar against Sony 3.21
  pair  --change M --image F --exp-version V --ret-version W [--out D]
                                              builds experimental + return, checks both
  retour --version W [--out D]                Sony return package only
  g1    --out D --dump DUMP [--minutes N] [--updater-wait M] [--updater-kmods DIR] [--machine DIR] [--temoin]
                                              simulator: installs exp then return through the Sony
                                              updater in the complete machine, on a copy of the dump
                                              (--temoin = control run with official Sony content first)
Changeable members (--change): nflasha15 (/usr), nflasha3 (kernel/av-cam).
Subcommand, flag and manifest key names are kept as they were (French) for compatibility.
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
        raise SystemExit(f"--change {short} refused: only {', '.join(sorted(P.CHANGEABLE))} (rule R1)")
    return name


def ref_modules():
    """a6000-fw-decomp modules (MIT): byte-exact tar, Sony sums, fwtool."""
    if not (REF / "scripts").is_dir():
        raise SystemExit("a6000-fw-decomp not found: run scripts/fetch-references.sh")
    sys.path.insert(0, str(REF / "scripts"))
    from e25_05 import build_packages as B  # noqa: E402
    from e25_27 import build, sums, tarball  # noqa: E402
    return B, build, sums, tarball


def load_fw(fw: Path) -> tuple[bytes, Path, str]:
    tar, upd, cfg = fw / "firmware.tar", fw / "updater.img", fw / "config.yaml"
    for p in (tar, upd, cfg):
        if not p.is_file():
            raise SystemExit(f"missing: {p} (official 3.21 firmware extracted by a6000-fw-decomp)")
    return tar.read_bytes(), upd, cfg.read_text()


def versions() -> dict:
    return json.loads(VERSIONS.read_text(encoding="utf-8"))


def build_tar(base: bytes, change: str | None, image: bytes | None) -> bytes:
    """Sony return (change None): the UNTOUCHED official tar, WBI included (only the .dat header
    version changes), like a6000-fw-decomp's validated rollback (package "B")."""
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
            raise SystemExit("dev/nflasha5 line not found in part_image.sum")
        text = "".join(kept)
        repl[P.NFLASHA5] = None
    repl[P.PART_SUM] = text.encode("ascii")
    out, _ = tarball.rebuild(base, repl)
    return out


def lint(base: bytes, new: bytes, change: str | None) -> list[dict]:
    return P.check_tar(P.read_tar(base), P.read_tar(new), change)


def pack(tar_bytes: bytes, updater: Path, cfg_text: str, version: str, out: Path,
         base: bytes, change: str | None) -> dict:
    """firmware.tar → .dat (fwtool), then the .dat is read back and the policy checked again."""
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
    checks.append({"id": "pack.relecture_tar", "ok": back == tar_bytes, "detail": ".dat tar = built tar"})
    checks += [dict(c, id="relu." + c["id"]) for c in lint(base, back, change)]
    dat = pkg / "firmware_packed.dat"
    return {"version": version, "dat": str(dat), "dat_sha256": sha(dat.read_bytes()),
            "tar_sha256": sha(tar_bytes), "checks": checks}


def report(name: str, checks: list[dict]) -> bool:
    bad = P.failed(checks)
    print(f"{name}: {len(checks) - len(bad)}/{len(checks)} checks OK")
    for c in bad:
        print(f"  FAILED {c['id']}: {c['detail']}")
    return not bad


def cmd_lint(a) -> int:
    base, _, _ = load_fw(a.fw)
    return 0 if report("lint", lint(base, a.tar.read_bytes(), member(a.change) if a.change else None)) else 1


def image_checks(change: str, image: bytes) -> list[dict]:
    """/usr member: valid TPZL, hardware constraints met (the "3.25" brick came from a wrong
    TPZL alignment), readable ext2."""
    if change != P.PART_DIR + "dev/nflasha15":
        return []
    sys.path.insert(0, str(REF / "scripts"))
    from e25_27 import tpzl  # noqa: E402
    try:
        img = tpzl.TpzlImage.parse(image)
        viol = tpzl.hardware_violations(img)
        ext2_ok = img.decompressed()[1080:1082] == b"\x53\xef"
    except Exception as e:  # noqa: BLE001
        return [{"id": "image.tpzl", "ok": False, "detail": f"unreadable TPZL: {e}"}]
    return [{"id": "image.tpzl_contraintes", "ok": not viol, "detail": str(viol)[:300] or "no violation"},
            {"id": "image.ext2", "ok": ext2_ok, "detail": "superblock ext2 signature"}]


def _build_one(role: str, base: bytes, upd: Path, cfg: str, version: str, out: Path,
               change: str | None, image: bytes | None) -> dict:
    tar_bytes = build_tar(base, change, image)
    pre = (image_checks(change, image) if change else []) + lint(base, tar_bytes, change)
    if not report(f"{role} {version} (tar)", pre):
        raise SystemExit(f"{role} refused by the policy: nothing is packaged")
    res = pack(tar_bytes, upd, cfg, version, out / f"{role}-{version}", base, change)
    res.update(role=role, change=change, sans_wbi=P.wbi_dropped_for(change), checks=pre + res["checks"])
    if not report(f"{role} {version} (.dat)", res["checks"]):
        raise SystemExit(f"{role}: .dat check failed")
    return res


def write_manifest(out: Path, payload: dict) -> Path:
    payload = dict(payload, statut="BUILT OFFLINE — INSTALLATION NOT AUTHORISED without an explicit go-ahead",
                   genere=time.strftime("%Y-%m-%d %H:%M:%S"))
    p = out / "manifest.json"
    p.write_text(json.dumps(payload, indent=1, ensure_ascii=False), encoding="utf-8")
    print(f"manifest: {p}")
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
    print("Next: fwbuild.py g1 --out", out, "--dump <NAND dump>")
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


RELANCES_MAX = 2   # reruns of an INCONCLUSIVE G1 step (warm shutdown hang), decision of 2026-12-06 (docs/STATUS.md)


def cmd_g1(a) -> int:
    """Simulator: installs the .dat(s) through the Sony updater (virtual USB) in the complete machine, resuming the
    WBI like the real camera, on a COPY of the dump. Experimental then return. See g1sim.py (bounded wait for the
    updater, watchdog reboot = invalid trial)."""
    man = json.loads((a.out / "manifest.json").read_text(encoding="utf-8"))
    py = REF / ".venv" / "bin" / "python"
    py = py if py.is_file() else Path(sys.executable)
    steps, nand_in, nand_opt = [], a.dump, "--dump"    # --dump: raw dump; --nand: emulated NAND of the previous step
    # Control (--temoin): the return (untouched official Sony 3.21 content) installed alone on the original dump,
    # BEFORE the experimental one. It measures the simulator's fidelity on this path: if it fails, the failure comes
    # from the simulator, not from our package, and G1 is not conclusive.
    plan = ([("temoin", "retour")] if a.temoin and "retour" in man else []) + \
        [(r, r) for r in ("experimental", "retour") if r in man]
    for name, role in plan:
        tentatives = []
        for k in range(RELANCES_MAX + 1):
            # Rerun only if the trial is INCONCLUSIVE (warm shutdown hang, known intermittent simulator defect,
            # docs/STATUS.md): new copy, same input. Any other failure stops G1.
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
            if not res.get("non_concluant"):   # inconclusive implies "not ok"
                break
            print(f"{name}: INCONCLUSIVE (simulator: warm shutdown hang, or original system not ready before "
                  f"the installation), rerun "
                  f"{k + 1}/{RELANCES_MAX}" if k < RELANCES_MAX else f"{name}: inconclusive on every trial")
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
        relances = f" (after {len(tentatives) - 1} rerun(s) for a shutdown hang)" if len(tentatives) > 1 else ""
        print(f"{name} {man[role]['version']}: " + ("installed, boots conform, UI reached twice, "
                                                    "no watchdog" + relances if ok
                                                    else f"FAILED — {res.get('erreur', 'see ' + str(work))}"))
        if not ok:
            if name == "temoin":
                print("CONTROL FAILED: the simulator is not faithful on this path; fix it before judging "
                      "the experimental package")
            break
        if name != "temoin":
            nand_in, nand_opt = Path(res["nand"]), "--nand"   # the return installs on the state left by the experimental one
    expected = len(plan)
    man["g1"] = {"date": time.strftime("%Y-%m-%d %H:%M:%S"), "etapes": steps,
                 "ok": len(steps) == expected and all(s["ok"] for s in steps)}
    (a.out / "manifest.json").write_text(json.dumps(man, indent=1, ensure_ascii=False), encoding="utf-8")
    print("G1", "OK: check the screenshots, then audit (audita_cfw.py), then the user's go-ahead"
          if man["g1"]["ok"] else "FAILED: do not flash")
    return 0 if man["g1"]["ok"] else 1


def cmd_selftest(_a) -> int:
    import test_policy
    return test_policy.main()


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--fw", type=Path, default=DEFAULT_FW, help="extracted official 3.21 firmware")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("selftest")
    s = sub.add_parser("lint")
    s.add_argument("--tar", type=Path, required=True)
    s.add_argument("--change")
    s = sub.add_parser("pair")
    s.add_argument("--change", required=True)
    s.add_argument("--image", type=Path, required=True, help="new image of the member (e.g. fwlab.py output)")
    s.add_argument("--exp-version", required=True)
    s.add_argument("--ret-version", required=True)
    s.add_argument("--out", type=Path, default=DEFAULT_OUT)
    s = sub.add_parser("retour")
    s.add_argument("--version", required=True)
    s.add_argument("--out", type=Path, default=DEFAULT_OUT)
    s = sub.add_parser("g1")
    s.add_argument("--out", type=Path, required=True, help="pair folder (with manifest.json)")
    s.add_argument("--dump", type=Path, required=True)
    s.add_argument("--minutes", type=float, default=20, help="max wait for the UI after each boot")
    s.add_argument("--updater-wait", type=float, default=10,
                   help="max wait for the updater after SWITCH_MODE, in minutes (then: clean failure)")
    s.add_argument("--updater-kmods", type=Path,
                   help="devno/dmac/ldec/lld/nand.ko of the factory updater (the dump's nflasha1): simulator MUMIN "
                        "fix (simloader.py)")
    s.add_argument("--temoin", action="store_true",
                   help="first install the return (official Sony) alone on the dump: simulator fidelity "
                        "control, required for a conclusive G1")
    s.add_argument("--machine", type=Path,
                   help="complete machine with simulator fix 02 (sim/montar-reva.sh, completo-reva)")
    a = ap.parse_args(argv)
    if a.cmd in ("pair", "retour") and a.out.resolve().is_relative_to(REPO.resolve()):
        raise SystemExit("--out inside the repo refused: a Sony package must never be written there")
    return {"selftest": cmd_selftest, "lint": cmd_lint, "pair": cmd_pair,
            "retour": cmd_retour, "g1": cmd_g1}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
