#!/usr/bin/env python3
"""RevA6000mp — installation simulée d'un .dat par l'updater Sony (machine complète d'a6000-fw-decomp).

Même parcours que `completa.py escalera --usb` (reprise de la WBI du dump, `pmca-console firmware` par l'USB virtuel,
SWITCH_MODE, ciclo d'alimentation, noyau de l'updater, Darwin, 100 %), avec des garde-fous ajoutés côté RevA6000mp,
sans toucher pmca-console ni a6000-fw-decomp :

1. Réapparition BORNÉE de l'updater. Après SWITCH_MODE, pmca-console n'attend l'appareil que 30 s (60 × 0,5 s), puis
   écrit « Operation timed out » et s'arrête. Il conseille alors de relancer `firmware` quand l'appareil est connecté.
   Ici, on le relance toutes les RETRY_S secondes, jusqu'à `--updater-wait` minutes (10 par défaut), puis échec net.
2. Parcours non conforme = G1 invalide. Le parcours mesuré par a6000-fw-decomp redémarre vers l'updater par le cycle
   d'alimentation du sous-micro (« factor 13 »). Un redémarrage par le WATCHDOG (`watchdog expired … resetting`) veut
   dire que le système s'est bloqué en route. L'essai est marqué invalide, même si la suite réussit. Seuls comptent
   les watchdogs à partir du premier démarrage du noyau de l'updater : avant, c'est le système 3.21 d'origine du
   boîtier (reprise du dump, bascule SWITCH_MODE), identique pour le témoin et l'expérimental, et le paquet n'est pas
   encore écrit. Ceux-là sont relevés à part (`watchdog_avant_installation`) comme défaut de fidélité du simulateur :
   le vrai boîtier reprend ce même système sans incident.
3. Vérification APRÈS l'installation, selon le paquet (et non plus « WBI scellée », qui suppose l'échelle BIS d'un
   CFW BIS : un paquet au /usr modifié est livré SANS WBI, politique R4, et démarre à froid comme les 3.52/3.53 sur
   un vrai A6000) :
   - premier démarrage après l'installation : à FROID pour un paquet sans WBI (une reprise d'image sur un /usr
     neuf est l'instantanée incohérente des 0/6 démarrages) ; chemin relevé tel quel pour un paquet avec WBI ;
   - interface atteinte (dialogues de première mise en route annulés, écran ni noir ni dialogue, stable) ;
   - puis un cycle d'alimentation (interrupteur OFF puis ON) et de nouveau l'interface.

Usage (avec le Python d'a6000-fw-decomp, appelé par fwbuild.py g1) :
  g1sim.py DAT DOSSIER --dump DUMP [--minutes 20] [--updater-wait 10] [--port 7643] [--updater-kmods DIR]
           [--machine DIR] [--sans-wbi]
--machine : copie de la machine complète avec le correctif 02 (sim/montar-reva.sh) ; sans elle, $A6000_COMPLETO ou
la machine d'origine d'a6000-fw-decomp.
Écrit DOSSIER/g1.json ; code 0 seulement si installation à 100 %, démarrages après l'installation conformes, interface
atteinte deux fois et aucun watchdog depuis le début de l'installation.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
REF = HERE.parents[1] / "references" / "a6000-fw-decomp"
RETRY_S = 20
WATCHDOG = re.compile(r"watchdog expired|wdt.*resetting", re.I)
FACTOR13 = re.compile(r"power cycle \(factor 13\)")
WBI_RESUME = re.compile(r"LD3: Load Image WBI")
COLD_STAGE2 = re.compile(r"stage 2 — kernel \d+ B, initrd \d+ B from NAND")   # stage 2 normal (l'updater a « B @0x »)
POWER_ON = re.compile(r"sony-a6000: power-on")
UPDATER_STAGE2 = re.compile(r"stage 2 — kernel \d+ B @0x")        # noyau de l'updater (descripteur A6KX)


def after_updater(lines: list[str]) -> list[str]:
    """Lignes qui suivent le dernier démarrage du noyau de l'updater (donc la fin de l'installation)."""
    idx = [i for i, ln in enumerate(lines) if UPDATER_STAGE2.search(ln)]
    return lines[idx[-1] + 1:] if idx else []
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


def timer_patched(machine: Path) -> bool:
    """La machine porte-t-elle le correctif 03 (compteurs du timer sans dérive, sim/timer_sans_derive.py) ?"""
    src = machine / "qemu" / "hw" / "timer" / "cxd4115_timer.c"
    return src.is_file() and "RevA6000mp:03-timer-sans-derive" in src.read_text(errors="replace")


class G1Error(Exception):
    pass


def _text(p: Path) -> str:
    return p.read_text(errors="replace") if p.is_file() else ""


def updater_start(lines: list[str]) -> int:
    """Index de la PREMIÈRE ligne du noyau de l'updater (le paquet n'est écrit qu'à partir d'ici) ; len(lines) sinon.
    Avant : reprise du dump d'origine et bascule SWITCH_MODE, c'est-à-dire le système 3.21 actuel du boîtier, le même
    pour le témoin et pour l'expérimental. Le paquet ne peut pas y jouer."""
    return next((i for i, ln in enumerate(lines) if UPDATER_STAGE2.search(ln)), len(lines))


def anomalies(s, debut: int | None = None) -> dict:
    """Watchdogs du qemu.log à partir de la ligne `debut` (par défaut : premier noyau de l'updater) ; ceux d'avant à
    part (`watchdog_avant_installation`, fidélité du simulateur sur le système d'origine, non bloquant)."""
    lines = s.qemu_log().splitlines()
    if debut is None:
        debut = updater_start(lines)
    try:
        k = [ln for ln in s.klog() if WATCHDOG.search(ln)]
    except Exception:  # noqa: BLE001 — le klog n'est lisible que quand le noyau principal tourne
        k = []
    avant = [ln for ln in lines[:debut] if WATCHDOG.search(ln)]
    apres = [ln for ln in lines[debut:] if WATCHDOG.search(ln)] + k
    return {"watchdog": apres[-5:], "watchdog_avant_installation": avant[-5:],
            "factor13": sum(bool(FACTOR13.search(ln)) for ln in lines)}


def boot_paths(lines: list[str]) -> list[str]:
    """Chemins de démarrage relevés dans des lignes de qemu.log : « image » (reprise WBI) ou « froid » (stage 2)."""
    out = []
    for ln in lines:
        if WBI_RESUME.search(ln):
            out.append("image")
        elif COLD_STAGE2.search(ln):
            out.append("froid")
    return out


def check_first_boot(paths: list[str], sans_wbi: bool) -> str | None:
    """Erreur sur le premier démarrage après l'installation, ou None."""
    if not paths:
        return "aucun démarrage du système relevé après l'installation"
    if sans_wbi and paths[0] != "froid":
        return ("paquet sans WBI mais premier démarrage par reprise d'image : instantanée de l'ancien /usr sur le "
                "nouveau (cas des 0/6 démarrages)")
    return None


UI_PIXELS_MIN = 150      # pixels allumés pour un écran « interface » (témoin du 2026-12-04 : « NO CARD » + icônes)
LIT = 48                 # seuil d'un pixel allumé (max des trois composantes)


def lit_pixels(rgb: bytes) -> int:
    """Pixels allumés d'une image RVB brute. Sans image capteur, l'écran de prise de vue est presque noir (« NO CARD »,
    quelques icônes) : sa luminance MOYENNE reste sous le seuil de completa.negra() alors que l'interface tourne."""
    return sum(1 for i in range(0, len(rgb) - 2, 3) if max(rgb[i], rgb[i + 1], rgb[i + 2]) > LIT)


def screen_state(C, png: Path) -> tuple[str, int]:
    """(« dialogue » | « interface » | « noir », pixels allumés)."""
    if C.dialogo(png):
        return "dialogue", -1
    from PIL import Image
    n = lit_pixels(Image.open(png).convert("RGB").tobytes())
    return ("interface" if n >= UI_PIXELS_MIN else "noir"), n


def reach_ui(C, s, work: Path, name: str, minutes: float, info: dict | None = None) -> bool:
    """Interface atteinte : dialogues de première mise en route annulés (bas, OK = Annuler, comme instala_usb), puis
    trois captures de suite avec l'interface affichée (pixels allumés, pas la luminance moyenne)."""
    fin, stable = time.time() + minutes * 60, 0
    info = info if info is not None else {}
    info.setdefault("dialogues", 0)
    while time.time() < fin and s.vivo():
        time.sleep(8)
        png = s.captura(work / f"{name}.png")
        etat, n = screen_state(C, png)
        info["dernier_ecran"], info["pixels_allumes"] = etat, n
        if etat == "dialogue":
            stable = 0
            info["dialogues"] += 1
            s.tecla("down")
            time.sleep(3)
            s.tecla("ret")
            time.sleep(12)
        elif etat == "noir":
            stable = 0
        else:
            stable += 1
            if stable >= 3:
                return True
    return False


CYCLE_OK, SANS_EXTINCTION, SANS_RALLUMAGE = "ok", "sans_extinction", "sans_rallumage"


def power_cycle(s) -> str:
    """Interrupteur OFF (Sesion.apaga), puis ON ; repli sur system_wakeup si aucun power-on n'est relevé.
    Renvoie CYCLE_OK, SANS_EXTINCTION (pas de « sub-micro power off » : défaut intermittent connu du simulateur,
    docs/ETAT.md) ou SANS_RALLUMAGE."""
    if not s.apaga():
        return SANS_EXTINCTION
    n = len(POWER_ON.findall(s.qemu_log()))
    time.sleep(5)
    s.tecla("o")
    for _ in range(10):
        time.sleep(3)
        if len(POWER_ON.findall(s.qemu_log())) > n:
            return CYCLE_OK
    s.hmp("system_wakeup")
    time.sleep(10)
    return CYCLE_OK if len(POWER_ON.findall(s.qemu_log())) > n else SANS_RALLUMAGE


def host_load() -> list[float] | None:
    """loadavg de l'hôte (1, 5, 15 min), consignée dans g1.json : les blocages d'extinction connus sont soupçonnés
    d'être liés à la charge de l'hôte."""
    try:
        return [round(x, 2) for x in os.getloadavg()]
    except OSError:
        return None


def non_concluant(res: dict, erreurs: list) -> bool:
    """Essai NON CONCLUANT (simulateur) et non en échec : installation, 1er démarrage et interface conformes, aucun
    watchdog, et la seule anomalie est l'extinction tiède qui n'aboutit pas. Ce blocage est intermittent et touche
    aussi le contenu Sony officiel (témoin) : fwbuild.py g1 relance alors l'étape (RELANCES_MAX fois au plus). Un
    paquet qui bloquerait l'extinction à chaque fois reste donc en échec."""
    d2 = res.get("demarrage_2") or {}
    return (bool(res.get("installe")) and bool((res.get("demarrage_1") or {}).get("interface"))
            and d2.get("cycle") == SANS_EXTINCTION and len(erreurs) == 1
            and not (res.get("anomalies") or {}).get("watchdog"))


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


def prepare_nand(C, work: Path, dump: Path | None, nand_base: Path | None) -> Path:
    """NAND émulée de l'essai. Depuis un dump brut (/dev/nflasha, 506 462 208 o) : provisionnée par la machine
    (completa.nand). Depuis la NAND émulée laissée par l'étape précédente (--nand, format de la machine, plus grande que
    le dump) : simple COPIE, car la reprovisionner déborde du périphérique (« a6kcopy: write failed », G1 du 2026-12-06)."""
    out = work / "escalera.nand"
    if nand_base is not None:
        if dump is not None:
            raise G1Error("--dump et --nand sont exclusifs")
        if nand_base.resolve() == out.resolve():
            raise G1Error("--nand ne peut pas être la NAND de sortie de l'essai")
        shutil.copyfile(nand_base, out)
        return out
    if dump is None:
        raise G1Error("--dump ou --nand requis")
    return C.nand(None, out, dump=dump)


def run(dat: Path, work: Path, dump: Path | None, minutes: float, updater_wait: float, port: int,
        updater_kmods: Path | None = None, machine: Path | None = None, sans_wbi: bool = False,
        nand_base: Path | None = None) -> dict:
    if machine:
        os.environ["A6000_COMPLETO"] = str(machine.resolve())    # lu par completa.py à l'import
    sys.path[:0] = [str(REF / "scripts"), str(REF / "scripts" / "emu")]
    import completa as C  # noqa: E402 (a6000-fw-decomp, MIT)

    work.mkdir(parents=True, exist_ok=True)
    res: dict = {"dat": str(dat), "dump": str(dump), "updater_wait_min": updater_wait, "evenements": [],
                 "machine": str(C.MAQ), "correctif_devinfo": devinfo_patched(Path(C.E)),
                 "correctif_timer": timer_patched(Path(C.E))}
    if updater_kmods:
        # correctif du simulateur : l'état MUMIN de l'updater est déposé par son propre nand.ko (simloader.py)
        import simloader
        res["chargeur_bis"] = simloader.build(Path(C.E), updater_kmods, work / "loader-bis.cpio")
        os.environ["A6K_LOADER"] = res["chargeur_bis"]["loader"]
    res["nand_base"] = str(nand_base) if nand_base else None
    n = prepare_nand(C, work, dump, nand_base)
    s = C.Sesion(n, work / "vm", ("-M", f"sony-a6000,rtc-lost=on,usb-socket=127.0.0.1:{port}"))
    res["sans_wbi"] = sans_wbi
    sealed, erreurs = False, []
    res["charge_hote"] = {"debut": host_load()}
    try:
        time.sleep(60)                           # reprise de la WBI jusqu'à l'écran de prise de vue
        try:
            install(C, s, dat, port, work, updater_wait, res["evenements"])
            res["installe"] = True
            res["charge_hote"]["installation"] = host_load()
        except G1Error as e:
            res["installe"], res["erreur"] = False, str(e)
            try:
                s.captura(work / "g1-blocage.png")
            except Exception:  # noqa: BLE001
                pass
        if res["installe"]:
            info1: dict = {}
            ui1 = reach_ui(C, s, work, "interface-1", minutes, info1)
            paths1 = boot_paths(after_updater(s.qemu_log().splitlines()))
            res["demarrage_1"] = {"chemins": paths1, "interface": ui1, "ecran": info1}
            err = check_first_boot(paths1, sans_wbi)
            if err:
                erreurs.append(err)
            if not ui1:
                erreurs.append(f"interface non atteinte en {minutes:g} min après l'installation (interface-1.png)")
            else:
                cycle_debut = len(s.qemu_log().splitlines())
                res["charge_hote"]["cycle"] = host_load()
                cycle = power_cycle(s)
                info2: dict = {}
                ui2 = cycle == CYCLE_OK and reach_ui(C, s, work, "interface-2", minutes, info2)
                res["demarrage_2"] = {"cycle": cycle, "interface": ui2, "ecran": info2,
                                      "chemins": boot_paths(s.qemu_log().splitlines()[cycle_debut:])}
                if cycle == SANS_EXTINCTION:
                    erreurs.append("extinction tiède non aboutie (pas de « sub-micro power off »)")
                elif cycle == SANS_RALLUMAGE:
                    erreurs.append("cycle d'alimentation : extinction relevée, rallumage non relevé")
                elif not ui2:
                    erreurs.append(f"interface non atteinte en {minutes:g} min après le cycle (interface-2.png)")
            try:
                sealed = any(C.SELLADO.decode() in ln for ln in s.klog())   # information seulement
            except Exception:  # noqa: BLE001
                pass
        res["anomalies"] = anomalies(s)
    finally:
        s.para()
    if erreurs:
        res["erreur"] = " ; ".join(erreurs)
    res["sellada"] = sealed
    res["nand"] = str(n)
    res["pasos"] = [ln.split("info: ")[-1] for ln in s.qemu_log().splitlines() if "LD3" in ln or "OFF_BY_BIS" in ln][-12:]
    res["parcours_conforme"] = not res["anomalies"]["watchdog"]
    if not res["parcours_conforme"]:
        res["erreur"] = (res.get("erreur", "") + " ; " if res.get("erreur") else "") + \
            "redémarrage par le watchdog depuis le début de l'installation : parcours non conforme, essai G1 invalide"
    res["ok"] = bool(res.get("installe")) and not erreurs and res["parcours_conforme"]
    res["non_concluant"] = non_concluant(res, erreurs)
    res["charge_hote"]["fin"] = host_load()
    (work / "g1.json").write_text(json.dumps(res, indent=1, ensure_ascii=False), encoding="utf-8")
    return res


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("dat", type=Path)
    ap.add_argument("dossier", type=Path)
    src = ap.add_mutually_exclusive_group(required=True)
    src.add_argument("--dump", type=Path, help="dump brut de la caméra (/dev/nflasha) : NAND provisionnée par la machine")
    src.add_argument("--nand", type=Path, help="NAND émulée laissée par l'étape précédente (copiée telle quelle)")
    ap.add_argument("--minutes", type=float, default=20, help="attente max. de l'interface après chaque démarrage")
    ap.add_argument("--updater-wait", type=float, default=10, help="attente max. de l'updater après SWITCH_MODE (min)")
    ap.add_argument("--port", type=int, default=7643)
    ap.add_argument("--updater-kmods", type=Path, help="modules NAND de l'updater d'usine (nflasha1 du dump) : "
                    "active l'étape bis du chargeur (simloader.py)")
    ap.add_argument("--machine", type=Path, help="machine complète à utiliser (copie montée par sim/montar-reva.sh)")
    ap.add_argument("--sans-wbi", action="store_true", help="paquet sans nflasha5 (/usr modifié, R4) : premier "
                    "démarrage à froid exigé")
    a = ap.parse_args(argv)
    res = run(a.dat, a.dossier, a.dump, a.minutes, a.updater_wait, a.port, a.updater_kmods, a.machine, a.sans_wbi, a.nand)
    print(json.dumps({k: res[k] for k in ("ok", "installe", "demarrage_1", "demarrage_2",
                                                        "parcours_conforme", "non_concluant", "charge_hote",
                                                        "correctif_devinfo", "correctif_timer", "evenements")
                                    if k in res}
                     | ({"erreur": res["erreur"]} if res.get("erreur") else {}), ensure_ascii=False, indent=1))
    return 0 if res["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
