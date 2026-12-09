#!/usr/bin/env python3
"""RevA6000mp — simulated installation of a .dat by the Sony updater (a6000-fw-decomp's complete machine).

Same path as `completa.py escalera --usb` (resume of the dump's WBI, `pmca-console firmware` over virtual USB,
SWITCH_MODE, power cycle, updater kernel, Darwin, 100 %), with guards added on the RevA6000mp side, without touching
pmca-console or a6000-fw-decomp:

1. BOUNDED reappearance of the updater. After SWITCH_MODE, pmca-console only waits 30 s for the device (60 × 0.5 s),
   then prints "Operation timed out" and stops, advising to rerun `firmware` once the device is connected.
   Here it is rerun every RETRY_S seconds, up to `--updater-wait` minutes (10 by default), then a clean failure.
2. Non-conforming path = invalid G1. The path measured by a6000-fw-decomp reboots into the updater through the
   sub-micro power cycle ("factor 13"). A reboot by the WATCHDOG (`watchdog expired … resetting`) means the system
   hung on the way. The trial is marked invalid, even if the rest succeeds. Only watchdogs from the first updater
   kernel boot onwards count: before that, it is the camera's original 3.21 system (dump resume, SWITCH_MODE switch),
   identical for the control and the experimental package, and the package is not written yet. Those are recorded
   separately (`watchdog_avant_installation`) as a simulator fidelity defect: the real camera resumes that same
   system without incident.
3. Check AFTER installation, according to the package (no longer "sealed WBI", which assumes the BIS ladder of a
   BIS CFW: a package with a modified /usr ships WITHOUT a WBI, policy R4, and cold-boots like the 3.52/3.53 on a
   real A6000):
   - first boot after installation: COLD for a package without WBI (an image resume over a new /usr is the
     inconsistent snapshot of the 0/6 boots); path recorded as is for a package with WBI;
   - UI reached (first-start dialogs cancelled, screen neither black nor a dialog, stable);
   - then a power cycle (switch OFF then ON) and the UI again.

Usage (with a6000-fw-decomp's Python, called by fwbuild.py g1):
  g1sim.py DAT FOLDER --dump DUMP [--minutes 20] [--updater-wait 10] [--port 7643] [--updater-kmods DIR]
           [--machine DIR] [--sans-wbi]
--machine: copy of the complete machine with fix 02 (sim/montar-reva.sh); without it, $A6000_COMPLETO or
a6000-fw-decomp's original machine.
Writes FOLDER/g1.json (keys kept in French for compatibility with existing reports); exit 0 only if installation
reached 100 %, boots after installation conform, UI reached twice and no watchdog since installation started.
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
COLD_STAGE2 = re.compile(r"stage 2 — kernel \d+ B, initrd \d+ B from NAND")   # normal stage 2 (the updater has "B @0x")
POWER_ON = re.compile(r"sony-a6000: power-on")
UPDATER_STAGE2 = re.compile(r"stage 2 — kernel \d+ B @0x")        # updater kernel (A6KX descriptor)


def after_updater(lines: list[str]) -> list[str]:
    """Lines following the last updater kernel boot (hence the end of installation)."""
    idx = [i for i, ln in enumerate(lines) if UPDATER_STAGE2.search(ln)]
    return lines[idx[-1] + 1:] if idx else []
# The dump's updater does not read back the MUMIN state laid out with the 4.11 NAND dev-info (4096 blocks) while the
# emulated NAND has 2048: no partition, then no USB gadget. A simulator limit, not the package's; fix 02:
# sim/montar-reva.sh then --machine (diagnosis 2026-12-04, docs/fw-build.md).
MUMIN_KO = re.compile(r"mumin_setup_partition.*unknown partition table", re.I)


def updater_mumin_error(s) -> str | None:
    """MUMIN error line of the updater kernel (log_buf read from DDR), or None."""
    try:
        lignes = s.dmesg()
    except Exception:  # noqa: BLE001 — memory read unavailable: conclude nothing
        return None
    return next((ln for ln in lignes if MUMIN_KO.search(ln)), None)


def devinfo_patched(machine: Path) -> bool:
    """Does the machine carry fix 02 (NAND dev-info by boot path, sim/devinfo_by_path.py)?"""
    src = machine / "qemu" / "hw" / "arm" / "sony_a6000.c"
    return src.is_file() and "RevA6000mp:02-devinfo-par-chemin" in src.read_text(errors="replace")


def timer_patched(machine: Path) -> bool:
    """Does the machine carry fix 03 (timer counters without drift, sim/timer_no_drift.py)?"""
    src = machine / "qemu" / "hw" / "timer" / "cxd4115_timer.c"
    return src.is_file() and "RevA6000mp:03-timer-sans-derive" in src.read_text(errors="replace")


class G1Error(Exception):
    pass


def _text(p: Path) -> str:
    return p.read_text(errors="replace") if p.is_file() else ""


def updater_start(lines: list[str]) -> int:
    """Index of the FIRST updater kernel line (the package is only written from here on); len(lines) otherwise.
    Before: resume of the original dump and SWITCH_MODE switch, i.e. the camera's current 3.21 system, the same for
    the control and the experimental package. The package cannot play a part there."""
    return next((i for i, ln in enumerate(lines) if UPDATER_STAGE2.search(ln)), len(lines))


def anomalies(s, debut: int | None = None) -> dict:
    """Watchdogs in qemu.log from line `debut` (default: first updater kernel); earlier ones separately
    (`watchdog_avant_installation`, simulator fidelity on the original system, non-blocking)."""
    lines = s.qemu_log().splitlines()
    if debut is None:
        debut = updater_start(lines)
    try:
        k = [ln for ln in s.klog() if WATCHDOG.search(ln)]
    except Exception:  # noqa: BLE001 — klog is only readable while the main kernel runs
        k = []
    avant = [ln for ln in lines[:debut] if WATCHDOG.search(ln)]
    apres = [ln for ln in lines[debut:] if WATCHDOG.search(ln)] + k
    return {"watchdog": apres[-5:], "watchdog_avant_installation": avant[-5:],
            "factor13": sum(bool(FACTOR13.search(ln)) for ln in lines)}


def boot_paths(lines: list[str]) -> list[str]:
    """Boot paths found in qemu.log lines: "image" (WBI resume) or "froid" (cold, stage 2)."""
    out = []
    for ln in lines:
        if WBI_RESUME.search(ln):
            out.append("image")
        elif COLD_STAGE2.search(ln):
            out.append("froid")
    return out


def check_first_boot(paths: list[str], sans_wbi: bool) -> str | None:
    """Error on the first boot after installation, or None."""
    if not paths:
        return "no system boot recorded after installation"
    if sans_wbi and paths[0] != "froid":
        return ("package without WBI but first boot by image resume: snapshot of the old /usr over the "
                "new one (the 0/6 boots case)")
    return None


UI_PIXELS_MIN = 150      # lit pixels for a "UI" screen (control of 2026-12-04: "NO CARD" + icons)
LIT = 48                 # threshold of a lit pixel (max of the three components)


def lit_pixels(rgb: bytes) -> int:
    """Lit pixels of a raw RGB image. Without a sensor image, the shooting screen is almost black ("NO CARD", a few
    icons): its AVERAGE luminance stays under completa.negra()'s threshold while the UI is running."""
    return sum(1 for i in range(0, len(rgb) - 2, 3) if max(rgb[i], rgb[i + 1], rgb[i + 2]) > LIT)


def screen_state(C, png: Path) -> tuple[str, int]:
    """("dialogue" | "interface" | "noir" (black), lit pixels)."""
    if C.dialogo(png):
        return "dialogue", -1
    from PIL import Image
    n = lit_pixels(Image.open(png).convert("RGB").tobytes())
    return ("interface" if n >= UI_PIXELS_MIN else "noir"), n


def reach_ui(C, s, work: Path, name: str, minutes: float, info: dict | None = None) -> bool:
    """UI reached: first-start dialogs cancelled (down, OK = Cancel, like instala_usb), then three captures in a row
    showing the UI (lit pixels, not the average luminance)."""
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


# Simulator fix 04 (2026-12-08). Before the installation, the dump's own 3.21 system resumes and shows its date
# dialog (rtc-lost=on); instala_usb cancels it blindly (down, OK) after the fixed 60 s, and the USB gadget only starts
# once it is gone. On 2026-12-08 a watchdog during that resume (simulator defect, already seen on the control) made a
# second resume: the keys came before the dialog, which stayed, and pmca-console never saw the camera. The 60 s are
# kept; then the screen is watched (every 8 s, as reach_ui) until the dialog or the shooting screen shows, at most
# PRE_INSTALL_MAX_MIN. A step lost this way (original system not ready, or a dialog still up when pmca-console gave
# up) is INCONCLUSIVE: it is the camera's current Sony system, identical for every package, not the package.
PRE_INSTALL_MAX_MIN = 5


def wait_before_install(C, s, work: Path, info: dict) -> bool:
    """True once the original system shows its date dialog (or directly the shooting screen)."""
    t0 = time.time()
    fin = t0 + PRE_INSTALL_MAX_MIN * 60
    while time.time() < fin and s.vivo():
        png = s.captura(work / "avant-installation.png")
        etat, _ = screen_state(C, png)
        info["ecran"], info["attente_s"] = etat, round(time.time() - t0)
        if etat in ("dialogue", "interface"):
            return True
        time.sleep(8)
    return False


CYCLE_OK, SANS_EXTINCTION, SANS_RALLUMAGE = "ok", "sans_extinction", "sans_rallumage"


def power_cycle(s) -> str:
    """Switch OFF (Sesion.apaga), then ON; falls back to system_wakeup if no power-on is recorded.
    Returns CYCLE_OK, SANS_EXTINCTION (no "sub-micro power off": known intermittent simulator defect,
    docs/STATUS.md) or SANS_RALLUMAGE (no power-on)."""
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
    """Host loadavg (1, 5, 15 min), recorded in g1.json: the known shutdown hangs are suspected to be tied to the
    host load."""
    try:
        return [round(x, 2) for x in os.getloadavg()]
    except OSError:
        return None


def non_concluant(res: dict, erreurs: list) -> bool:
    """INCONCLUSIVE trial (simulator), not a failure: installation, 1st boot and UI conform, no watchdog, and the
    only anomaly is the warm shutdown that does not complete. This hang is intermittent and also hits official Sony
    content (the control): fwbuild.py g1 then reruns the step (RELANCES_MAX times at most). A package that blocked
    the shutdown every time therefore stays a failure."""
    if (res.get("avant_installation") or {}).get("simulateur"):
        return True
    d2 = res.get("demarrage_2") or {}
    return (bool(res.get("installe")) and bool((res.get("demarrage_1") or {}).get("interface"))
            and d2.get("cycle") == SANS_EXTINCTION and len(erreurs) == 1
            and not (res.get("anomalies") or {}).get("watchdog"))


BIS_RESETS_MAX = 2


def watch_bis(s, state: dict, events: list) -> None:
    """Loader bis step (simloader.py): failure flagged by "RVBX" at 0x80027F00 → G1Error; "A6KB" descriptor still
    in place over two readings → the updater kernel's reboot -f did not complete: SoC reset through the monitor, as
    the loader would do (at most BIS_RESETS_MAX times)."""
    from simloader import DESC_MAGIC, DESC_PA, FAIL_MAGIC, FAIL_PA
    try:
        desc = int.from_bytes(s.memoria(DESC_PA, 4), "little")
        fail = s.memoria(FAIL_PA, 8)
    except Exception:  # noqa: BLE001 — memory unreadable: conclude nothing
        return
    if int.from_bytes(fail[:4], "little") == FAIL_MAGIC:
        raise G1Error(f"simulator bis step (MUMIN state by the updater's nand.ko) failed at step "
                      f"{int.from_bytes(fail[4:], 'little')} (1 modules, 2 MUMIN layout, 3 nflasha1 mount, "
                      "4 updater preparation, 5 reboot)")
    if desc != DESC_MAGIC:
        state["desc"] = 0
        return
    state["desc"] = state.get("desc", 0) + 1
    if state["desc"] >= 2:
        state["resets"] = state.get("resets", 0) + 1
        if state["resets"] > BIS_RESETS_MAX:
            raise G1Error("loader descriptor still in place after two SoC resets: the simulator does not "
                          "reboot into the updater")
        events.append(f"A6KB descriptor pending: reboot -f not followed, SoC reset through the monitor ({state['resets']})")
        s.hmp("system_reset")
        state["desc"] = 0


def install(C, s, dat: Path, port: int, work: Path, updater_wait: float, events: list) -> None:
    """Raises G1Error with a clear message if the installation does not complete."""
    log = work / "usb-1.log"
    if C.instala_usb(s, dat, port, log):
        events.append("usb-1: 100 %")
        return
    t = _text(log)
    switched = "Switching to updater mode" in t
    events.append("usb-1: " + ("pmca-console timed out after SWITCH_MODE" if "Operation timed out" in t
                               else "NG Darwin 0x1063" if "0x1063" in t else "failed"))
    if "Writing firmware" in t and "0x1063" not in t:
        raise G1Error(f"writing started then interrupted (see {log})")
    if not switched and "0x1063" not in t:
        raise G1Error(f"pmca-console did not start SWITCH_MODE (see {log})")
    deadline = time.time() + updater_wait * 60
    resets, switches, i, bis = 0, 1, 1, {}
    while time.time() < deadline:
        if not s.vivo():
            raise G1Error("QEMU stopped while waiting for the updater (see vm/qemu.log)")
        # Like instala_usb: after SWITCH_MODE, the camera asks to confirm the reboot with OK. If pmca-console stopped
        # after 30 s, nobody presses any more: keep doing it (no effect in updater mode).
        try:
            s.tecla("ret")
        except OSError:
            pass
        watch_bis(s, bis, events)
        time.sleep(RETRY_S)
        i += 1
        li = work / f"usb-{i}.log"
        ok = C._firmware(s, dat, port, li, minutos=40)   # 40 min: max duration of a full write
        ti = _text(li)
        if ok:
            events.append(f"usb-{i}: 100 % (updater back after {i - 1} retry(ies))")
            return
        if "0x1063" in ti:                       # like instala_usb_reintentos: power cycle, then retry
            resets += 1
            events.append(f"usb-{i}: NG Darwin 0x1063 (reset {resets})")
            if resets >= 3:
                raise G1Error("NG Darwin 0x1063 three times in a row")
            s.hmp("system_reset")
            time.sleep(90)
            continue
        if "Writing firmware" in ti:
            raise G1Error(f"writing started then interrupted (see {li})")
        mumin = updater_mumin_error(s)
        if mumin:
            raise G1Error("simulator limit: MUMIN state incompatible with the dump's factory updater (nflasha1), "
                          f"the updater sees no partition and does not start its USB gadget ({mumin.strip()}); "
                          "machine with fix 02: sim/montar-reva.sh then --machine")
        if "Switching to updater mode" in ti:    # the device came back in normal mode, not updater
            switches += 1
            events.append(f"usb-{i}: device back in normal mode, SWITCH_MODE rerun ({switches})")
            if switches > 2:
                raise G1Error("the device returns to normal mode instead of the updater (3 SWITCH_MODE)")
    raise G1Error(f"the updater did not reappear on USB {updater_wait:g} min after SWITCH_MODE "
                  f"({i - 1} pmca-console retry(ies); logs usb-*.log, screenshot g1-blocage.png)")


def prepare_nand(C, work: Path, dump: Path | None, nand_base: Path | None) -> Path:
    """Emulated NAND of the trial. From a raw dump (/dev/nflasha, 506,462,208 B): provisioned by the machine
    (completa.nand). From the emulated NAND left by the previous step (--nand, machine format, larger than the dump):
    a plain COPY, since re-provisioning it overflows the device ("a6kcopy: write failed", G1 of 2026-12-06)."""
    out = work / "escalera.nand"
    if nand_base is not None:
        if dump is not None:
            raise G1Error("--dump and --nand are mutually exclusive")
        if nand_base.resolve() == out.resolve():
            raise G1Error("--nand cannot be the trial's output NAND")
        shutil.copyfile(nand_base, out)
        return out
    if dump is None:
        raise G1Error("--dump or --nand required")
    return C.nand(None, out, dump=dump)


def run(dat: Path, work: Path, dump: Path | None, minutes: float, updater_wait: float, port: int,
        updater_kmods: Path | None = None, machine: Path | None = None, sans_wbi: bool = False,
        nand_base: Path | None = None) -> dict:
    if machine:
        os.environ["A6000_COMPLETO"] = str(machine.resolve())    # read by completa.py on import
    sys.path[:0] = [str(REF / "scripts"), str(REF / "scripts" / "emu")]
    import completa as C  # noqa: E402 (a6000-fw-decomp, MIT)

    work.mkdir(parents=True, exist_ok=True)
    res: dict = {"dat": str(dat), "dump": str(dump), "updater_wait_min": updater_wait, "evenements": [],
                 "machine": str(C.MAQ), "correctif_devinfo": devinfo_patched(Path(C.E)),
                 "correctif_timer": timer_patched(Path(C.E))}
    if updater_kmods:
        # simulator fix: the updater's MUMIN state is laid out by its own nand.ko (simloader.py)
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
        time.sleep(60)                           # WBI resume up to the shooting screen
        avant: dict = {}
        res["avant_installation"] = avant
        try:
            if not wait_before_install(C, s, work, avant):
                avant["simulateur"] = True
                raise G1Error(f"simulator: the original 3.21 system showed neither its date dialog nor the shooting "
                              f"screen {PRE_INSTALL_MAX_MIN} min after the 60 s (avant-installation.png)")
            install(C, s, dat, port, work, updater_wait, res["evenements"])
            res["installe"] = True
            res["charge_hote"]["installation"] = host_load()
        except G1Error as e:
            res["installe"], res["erreur"] = False, str(e)
            try:
                png = s.captura(work / "g1-blocage.png")
                if "did not start SWITCH_MODE" in str(e) and screen_state(C, png)[0] == "dialogue":
                    avant["simulateur"] = True     # the date dialog was never cancelled: USB gadget never started
                    res["erreur"] += " ; simulator: date dialog still up, USB gadget not started (g1-blocage.png)"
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
                erreurs.append(f"UI not reached within {minutes:g} min after installation (interface-1.png)")
            else:
                cycle_debut = len(s.qemu_log().splitlines())
                res["charge_hote"]["cycle"] = host_load()
                cycle = power_cycle(s)
                info2: dict = {}
                ui2 = cycle == CYCLE_OK and reach_ui(C, s, work, "interface-2", minutes, info2)
                res["demarrage_2"] = {"cycle": cycle, "interface": ui2, "ecran": info2,
                                      "chemins": boot_paths(s.qemu_log().splitlines()[cycle_debut:])}
                if cycle == SANS_EXTINCTION:
                    erreurs.append("warm shutdown did not complete (no \"sub-micro power off\")")
                elif cycle == SANS_RALLUMAGE:
                    erreurs.append("power cycle: shutdown recorded, power-on not recorded")
                elif not ui2:
                    erreurs.append(f"UI not reached within {minutes:g} min after the cycle (interface-2.png)")
            try:
                sealed = any(C.SELLADO.decode() in ln for ln in s.klog())   # information only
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
            "watchdog reboot since installation started: non-conforming path, G1 trial invalid"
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
    src.add_argument("--dump", type=Path, help="raw camera dump (/dev/nflasha): NAND provisioned by the machine")
    src.add_argument("--nand", type=Path, help="emulated NAND left by the previous step (copied as is)")
    ap.add_argument("--minutes", type=float, default=20, help="max wait for the UI after each boot")
    ap.add_argument("--updater-wait", type=float, default=10, help="max wait for the updater after SWITCH_MODE (min)")
    ap.add_argument("--port", type=int, default=7643)
    ap.add_argument("--updater-kmods", type=Path, help="NAND modules of the factory updater (the dump's nflasha1): "
                    "enables the loader bis step (simloader.py)")
    ap.add_argument("--machine", type=Path, help="complete machine to use (copy built by sim/montar-reva.sh)")
    ap.add_argument("--sans-wbi", action="store_true", help="package without nflasha5 (modified /usr, R4): cold "
                    "first boot required")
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
