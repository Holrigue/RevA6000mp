#!/usr/bin/env python3
"""RevA6000mp — installation simulée d'un .dat par l'updater Sony (machine complète d'a6000-fw-decomp).

Même parcours que `completa.py escalera --usb` (reprise de la WBI du dump, `pmca-console firmware` par l'USB virtuel,
SWITCH_MODE, ciclo d'alimentation, noyau de l'updater, Darwin, 100 %, échelle BIS, WBI scellée), avec deux garde-fous
ajoutés côté RevA6000mp, sans toucher pmca-console ni a6000-fw-decomp :

1. Réapparition BORNÉE de l'updater. Après SWITCH_MODE, pmca-console n'attend l'appareil que 30 s (60 × 0,5 s), puis
   écrit « Operation timed out » et s'arrête. Il conseille alors de relancer `firmware` quand l'appareil est connecté.
   Ici, on le relance toutes les RETRY_S secondes, jusqu'à `--updater-wait` minutes (10 par défaut), puis échec net.
2. Parcours non conforme = G1 invalide. Le parcours mesuré par a6000-fw-decomp redémarre vers l'updater par le cycle
   d'alimentation du sous-micro (« factor 13 »). Un redémarrage par le WATCHDOG (`watchdog expired … resetting`) veut
   dire que le système s'est bloqué en route. L'essai est marqué invalide, même si la suite réussit.

Usage (avec le Python d'a6000-fw-decomp, appelé par fwbuild.py g1) :
  g1sim.py DAT DOSSIER --dump DUMP [--minutes 20] [--updater-wait 10] [--port 7643] [--updater-kmods DIR]
           [--machine DIR]
--machine : copie de la machine complète avec le correctif 02 (sim/montar-reva.sh) ; sans elle, $A6000_COMPLETO ou
la machine d'origine d'a6000-fw-decomp.
Écrit DOSSIER/g1.json ; code 0 seulement si installation à 100 %, WBI scellée et parcours conforme.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
REF = HERE.parents[1] / "references" / "a6000-fw-decomp"
RETRY_S = 20
WATCHDOG = re.compile(r"watchdog expired|wdt.*resetting", re.I)
FACTOR13 = re.compile(r"power cycle \(factor 13\)")
# L'updater du dump ne relit pas l'état MUMIN déposé avec la dev-info NAND 4.11 (4096 blocs) alors que la NAND émulée
# en a 2048 : aucune partition, puis aucun gadget USB. Limite du simulateur, pas du paquet ; correctif 02 :
# sim/montar-reva.sh puis --machine (diagnostic 2026-12-04, docs/fw-build.md).
MUMIN_KO = re.compile(r"mumin_setup_partition.*unknown partition table", re.I)


def updater_mumin_error(s) -> str | None:
    """Ligne d'erreur MUMIN du noyau de l'updater (log_buf lu en DDR), ou None."""
    try:
        lignes = s.dmesg()
    except Exception:  # noqa: BLE001 — lecture mémoire indisponible : on ne conclut rien
        return None
    return next((ln for ln in lignes if MUMIN_KO.search(ln)), None)


def devinfo_patched(machine: Path) -> bool:
    """La machine porte-t-elle le correctif 02 (dev-info NAND selon le chemin, sim/devinfo_par_chemin.py) ?"""
    src = machine / "qemu" / "hw" / "arm" / "sony_a6000.c"
    return src.is_file() and "RevA6000mp:02-devinfo-par-chemin" in src.read_text(errors="replace")


class G1Error(Exception):
    pass


def _text(p: Path) -> str:
    return p.read_text(errors="replace") if p.is_file() else ""


def anomalies(s) -> dict:
    log = s.qemu_log()
    try:
        k = "\n".join(s.klog())
    except Exception:  # noqa: BLE001 — le klog n'est lisible que quand le noyau principal tourne
        k = ""
    wd = [ln for ln in (log + "\n" + k).splitlines() if WATCHDOG.search(ln)]
    return {"watchdog": wd[-5:], "factor13": len(FACTOR13.findall(log))}


BIS_RESETS_MAX = 2


def watch_bis(s, state: dict, events: list) -> None:
    """Étape bis du chargeur (simloader.py) : échec signalé par « RVBX » à 0x80027F00 → G1Error ; descripteur « A6KB »
    resté en place sur deux relevés → le reboot -f du noyau de l'updater n'a pas abouti : reset SoC par le moniteur,
    comme le ferait le chargeur (au plus BIS_RESETS_MAX fois)."""
    from simloader import DESC_MAGIC, DESC_PA, FAIL_MAGIC, FAIL_PA
    try:
        desc = int.from_bytes(s.memoria(DESC_PA, 4), "little")
        fail = s.memoria(FAIL_PA, 8)
    except Exception:  # noqa: BLE001 — mémoire illisible : on ne conclut rien
        return
    if int.from_bytes(fail[:4], "little") == FAIL_MAGIC:
        raise G1Error(f"étape bis du simulateur (état MUMIN par le nand.ko de l'updater) en échec à l'étape "
                      f"{int.from_bytes(fail[4:], 'little')} (1 modules, 2 dépôt MUMIN, 3 montage nflasha1, "
                      "4 préparation de l'updater, 5 reboot)")
    if desc != DESC_MAGIC:
        state["desc"] = 0
        return
    state["desc"] = state.get("desc", 0) + 1
    if state["desc"] >= 2:
        state["resets"] = state.get("resets", 0) + 1
        if state["resets"] > BIS_RESETS_MAX:
            raise G1Error("descripteur du chargeur toujours en place après deux resets SoC : le simulateur ne "
                          "redémarre pas sur l'updater")
        events.append(f"descripteur A6KB en attente : reboot -f non suivi, reset SoC par le moniteur ({state['resets']})")
        s.hmp("system_reset")
        state["desc"] = 0


def install(C, s, dat: Path, port: int, work: Path, updater_wait: float, events: list) -> None:
    """Lève G1Error avec un message clair si l'installation n'aboutit pas."""
    log = work / "usb-1.log"
    if C.instala_usb(s, dat, port, log):
        events.append("usb-1 : 100 %")
        return
    t = _text(log)
    switched = "Switching to updater mode" in t
    events.append("usb-1 : " + ("délai pmca-console dépassé après SWITCH_MODE" if "Operation timed out" in t
                                else "NG Darwin 0x1063" if "0x1063" in t else "échec"))
    if "Writing firmware" in t and "0x1063" not in t:
        raise G1Error(f"écriture commencée puis interrompue (voir {log})")
    if not switched and "0x1063" not in t:
        raise G1Error(f"pmca-console n'a pas lancé SWITCH_MODE (voir {log})")
    deadline = time.time() + updater_wait * 60
    resets, switches, i, bis = 0, 1, 1, {}
    while time.time() < deadline:
        if not s.vivo():
            raise G1Error("QEMU s'est arrêté pendant l'attente de l'updater (voir vm/qemu.log)")
        # Comme instala_usb : après SWITCH_MODE, la caméra demande de confirmer le redémarrage par OK. Si pmca-console
        # s'est arrêté au bout de 30 s, plus personne n'appuie : on continue de le faire (sans effet en mode updater).
        try:
            s.tecla("ret")
        except OSError:
            pass
        watch_bis(s, bis, events)
        time.sleep(RETRY_S)
        i += 1
        li = work / f"usb-{i}.log"
        ok = C._firmware(s, dat, port, li, minutos=40)   # 40 min : durée max. d'une écriture complète
        ti = _text(li)
        if ok:
            events.append(f"usb-{i} : 100 % (updater réapparu après {i - 1} relance(s))")
            return
        if "0x1063" in ti:                       # comme instala_usb_reintentos : cycle d'alimentation, puis relance
            resets += 1
            events.append(f"usb-{i} : NG Darwin 0x1063 (reset {resets})")
            if resets >= 3:
                raise G1Error("NG Darwin 0x1063 trois fois de suite")
            s.hmp("system_reset")
            time.sleep(90)
            continue
        if "Writing firmware" in ti:
            raise G1Error(f"écriture commencée puis interrompue (voir {li})")
        mumin = updater_mumin_error(s)
        if mumin:
            raise G1Error("limite du simulateur : état MUMIN incompatible avec l'updater d'usine du dump (nflasha1), "
                          f"l'updater ne voit aucune partition et ne lance pas son gadget USB ({mumin.strip()}) ; "
                          "machine avec le correctif 02 : sim/montar-reva.sh puis --machine")
        if "Switching to updater mode" in ti:    # l'appareil est revenu en mode normal, pas en updater
            switches += 1
            events.append(f"usb-{i} : appareil revenu en mode normal, SWITCH_MODE relancé ({switches})")
            if switches > 2:
                raise G1Error("l'appareil revient en mode normal au lieu de l'updater (3 SWITCH_MODE)")
    raise G1Error(f"l'updater n'est pas réapparu sur l'USB {updater_wait:g} min après SWITCH_MODE "
                  f"({i - 1} relance(s) de pmca-console ; journaux usb-*.log, capture g1-blocage.png)")


def run(dat: Path, work: Path, dump: Path, minutes: float, updater_wait: float, port: int,
        updater_kmods: Path | None = None, machine: Path | None = None) -> dict:
    if machine:
        os.environ["A6000_COMPLETO"] = str(machine.resolve())    # lu par completa.py à l'import
    sys.path[:0] = [str(REF / "scripts"), str(REF / "scripts" / "emu")]
    import completa as C  # noqa: E402 (a6000-fw-decomp, MIT)

    work.mkdir(parents=True, exist_ok=True)
    res: dict = {"dat": str(dat), "dump": str(dump), "updater_wait_min": updater_wait, "evenements": [],
                 "machine": str(C.MAQ), "correctif_devinfo": devinfo_patched(Path(C.E))}
    if updater_kmods:
        # correctif du simulateur : l'état MUMIN de l'updater est déposé par son propre nand.ko (simloader.py)
        import simloader
        res["chargeur_bis"] = simloader.build(Path(C.E), updater_kmods, work / "loader-bis.cpio")
        os.environ["A6K_LOADER"] = res["chargeur_bis"]["loader"]
    n = C.nand(None, work / "escalera.nand", dump=dump)
    s = C.Sesion(n, work / "vm", ("-M", f"sony-a6000,rtc-lost=on,usb-socket=127.0.0.1:{port}"))
    sealed = False
    try:
        time.sleep(60)                           # reprise de la WBI jusqu'à l'écran de prise de vue
        try:
            install(C, s, dat, port, work, updater_wait, res["evenements"])
            res["installe"] = True
        except G1Error as e:
            res["installe"], res["erreur"] = False, str(e)
            try:
                s.captura(work / "g1-blocage.png")
            except Exception:  # noqa: BLE001
                pass
        if res["installe"]:
            fin = time.time() + minutes * 60
            while time.time() < fin and s.vivo():
                time.sleep(15)
                if any(C.SELLADO.decode() in ln for ln in s.klog()):
                    sealed = True
                    time.sleep(20)
                    s.captura(work / "pantalla.png")
                    break
            if not sealed:
                res["erreur"] = f"WBI non scellée en {minutes:g} min après l'installation"
        res["anomalies"] = anomalies(s)
    finally:
        s.para()
    res["sellada"] = sealed
    res["nand"] = str(n)
    res["pasos"] = [ln.split("info: ")[-1] for ln in s.qemu_log().splitlines() if "LD3" in ln or "OFF_BY_BIS" in ln][-12:]
    res["parcours_conforme"] = not res["anomalies"]["watchdog"]
    if not res["parcours_conforme"]:
        res["erreur"] = (res.get("erreur", "") + " ; " if res.get("erreur") else "") + \
            "redémarrage par le watchdog : parcours non conforme, essai G1 invalide"
    res["ok"] = bool(res.get("installe")) and sealed and res["parcours_conforme"]
    (work / "g1.json").write_text(json.dumps(res, indent=1, ensure_ascii=False), encoding="utf-8")
    return res


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dat", type=Path)
    ap.add_argument("dossier", type=Path)
    ap.add_argument("--dump", type=Path, required=True)
    ap.add_argument("--minutes", type=float, default=20, help="attente de la WBI scellée après l'installation")
    ap.add_argument("--updater-wait", type=float, default=10, help="attente max. de l'updater après SWITCH_MODE (min)")
    ap.add_argument("--port", type=int, default=7643)
    ap.add_argument("--updater-kmods", type=Path, help="modules NAND de l'updater d'usine (nflasha1 du dump) : "
                    "active l'étape bis du chargeur (simloader.py)")
    ap.add_argument("--machine", type=Path, help="machine complète à utiliser (copie montée par sim/montar-reva.sh)")
    a = ap.parse_args(argv)
    res = run(a.dat, a.dossier, a.dump, a.minutes, a.updater_wait, a.port, a.updater_kmods, a.machine)
    print(json.dumps({k: res[k] for k in ("ok", "installe", "sellada", "parcours_conforme", "correctif_devinfo",
                                                        "evenements")}
                     | ({"erreur": res["erreur"]} if res.get("erreur") else {}), ensure_ascii=False, indent=1))
    return 0 if res["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
