#!/usr/bin/env python3
"""Tests de la logique d'installation bornée de g1sim.py, avec une fausse machine (pas de QEMU). Pur stdlib."""
from __future__ import annotations

import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import g1sim as G  # noqa: E402

SWITCH_TIMEOUT = "Switching to updater mode\nWaiting for camera to switch...\nOperation timed out.\n"
NO_DEVICE = "No devices found. Please make sure that the camera is connected.\n"
DONE = "Writing firmware\n100%\nDone\n"


class FakeSession:
    def __init__(self, alive=True, dmesg=(), mem=None):
        self.alive, self.keys, self.resets, self._dmesg = alive, 0, 0, list(dmesg)
        self.mem = dict(mem or {})              # pa -> octets ; un reset efface le descripteur s'il « redémarre »
        self.reset_clears = True

    def memoria(self, pa, n):
        return (self.mem.get(pa, b"") + bytes(n))[:n]

    def dmesg(self):
        return self._dmesg

    def vivo(self):
        return self.alive

    def tecla(self, k):
        self.keys += 1

    def hmp(self, cmd):
        self.resets += 1
        if self.reset_clears:
            self.mem.pop(0x80027000, None)


class FakeC:
    """first = log de usb-1 ; then = logs successifs des relances (le dernier se répète)."""
    def __init__(self, first, then):
        self.first, self.then, self.calls = first, list(then), 0

    def instala_usb(self, s, dat, port, log):
        log.write_text(self.first)
        return "100%" in self.first

    def _firmware(self, s, dat, port, log, minutos=40):
        self.calls += 1
        t = self.then[min(self.calls, len(self.then)) - 1]
        log.write_text(t)
        return "100%" in t


def run(first, then, wait_min=0.02, alive=True, dmesg=(), mem=None, reset_clears=True):
    G.RETRY_S = 0
    G.time.sleep = lambda s: None   # noqa: E731
    ev: list = []
    with tempfile.TemporaryDirectory() as t:
        s = FakeSession(alive, dmesg, mem)
        s.reset_clears = reset_clears
        c = FakeC(first, then)
        try:
            G.install(c, s, Path("x.dat"), 7643, Path(t), wait_min, ev)
            return "ok", ev, c, s
        except G.G1Error as e:
            return str(e), ev, c, s


def test_first_try_ok():
    r, ev, c, _ = run(DONE, [])
    assert r == "ok" and c.calls == 0, (r, ev)


def test_updater_comes_back():
    r, ev, c, s = run(SWITCH_TIMEOUT, [NO_DEVICE, NO_DEVICE, DONE])
    assert r == "ok" and c.calls == 3, (r, ev)
    assert s.keys >= 3, "OK pas réappuyé pendant l'attente"
    assert "réapparu" in ev[-1]


def test_updater_never_comes_back_bounded():
    import time as real_time
    t0 = real_time.monotonic()
    r, ev, c, _ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=0.001)
    assert "n'est pas réapparu" in r and "0.001 min" in r, r
    assert real_time.monotonic() - t0 < 5


def test_qemu_died():
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE], alive=False)
    assert "QEMU s'est arrêté" in r, r


def test_darwin_ng_three_times():
    r, ev, c, s = run(SWITCH_TIMEOUT, ["Writing firmware\nResponse error: 0x1063\n"])
    assert "0x1063 trois fois" in r and s.resets == 2, (r, s.resets)


def test_back_in_normal_mode():
    r, *_ = run(SWITCH_TIMEOUT, [SWITCH_TIMEOUT])
    assert "mode normal" in r, r


def test_write_interrupted():
    r, *_ = run(SWITCH_TIMEOUT, ["Writing firmware\n42%\n"])
    assert "interrompue" in r, r


def test_no_switch():
    r, *_ = run(NO_DEVICE, [])
    assert "SWITCH_MODE" in r, r


def test_updater_mumin_incompatible_fails_fast():
    k = ["<3>[    2.140000] MMD_MUMINBLK(mumin_setup_partition) : Error : error unknown partition table",
         "<6>[    2.141000]  nflasha0: unknown partition table"]
    r, ev, c, _ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, dmesg=k)
    assert "limite du simulateur" in r and "nflasha1" in r and c.calls == 1, (r, c.calls)


def test_stage1_partitions_not_mistaken():
    k = ["<6>[    1.790000]  nflasha0: p1 p2 p3 p4 p5 p6 p7 p10 p11 p15 p16 p17 p18 p23"]
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE, DONE], dmesg=k)
    assert r == "ok", r


A6KB = (0x424B3641).to_bytes(4, "little")


def test_bis_stuck_descriptor_reset_once():
    r, ev, c, s = run(SWITCH_TIMEOUT, [NO_DEVICE, NO_DEVICE, NO_DEVICE, DONE], mem={0x80027000: A6KB})
    assert r == "ok" and s.resets == 1, (r, s.resets, ev)
    assert any("reset SoC par le moniteur" in e for e in ev), ev


def test_bis_descriptor_never_consumed():
    r, ev, c, s = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, mem={0x80027000: A6KB}, reset_clears=False)
    assert "toujours en place" in r and s.resets == 2, (r, s.resets)


def test_bis_failure_marker():
    fail = (0x58425652).to_bytes(4, "little") + (3).to_bytes(4, "little")
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, mem={0x80027F00: fail})
    assert "étape bis" in r and "étape 3" in r, r


LOG = [
    "info: sony-a6000: RevA6000mp dev-info NAND froid (fw-lab)",
    "info: sony-a6000: LD3: Load Image WBI1 MODE#11 (RMEM lost): 1164 sections, 0xa4fc000 bytes",
    "qemu-system-arm: warning: cxd4115-wdt: watchdog expired at 48445 ms, resetting system",
    "info: sony-a6000: stage 2 — kernel 977836 B @0x81528000, initrd 3813376 B @0x80628000 from NAND",
    "info: sony-a6000: power-on",
    "info: sony-a6000: stage 2 — kernel 3478912 B, initrd 4079616 B from NAND",
]


def test_boot_paths_after_updater():
    lines = G.after_updater(LOG)
    assert G.boot_paths(LOG) == ["image", "froid"], "le stage 2 de l'updater (B @0x) n'est pas un démarrage"
    assert G.boot_paths(lines) == ["froid"]
    assert G.check_first_boot(["froid"], True) is None
    assert "0/6" in G.check_first_boot(["image"], True)
    assert G.check_first_boot(["image"], False) is None
    assert "aucun" in G.check_first_boot([], False)


def test_watchdog_split_at_install():
    class S:
        def qemu_log(self):
            return "\n".join(LOG)

        def klog(self):
            raise OSError
    a = G.anomalies(S(), debut=3)
    assert a["watchdog"] == [] and len(a["watchdog_avant_installation"]) == 1, a
    assert len(G.anomalies(S(), debut=0)["watchdog"]) == 1
    d = G.anomalies(S())                           # par défaut : à partir du premier noyau de l'updater
    assert d["watchdog"] == [] and len(d["watchdog_avant_installation"]) == 1, d
    assert G.updater_start(LOG) == 3 and G.updater_start(LOG[:3]) == 3


def test_lit_pixels_dark_shooting_screen():
    w, h = 640, 480
    black = bytearray(w * h * 3)
    assert G.lit_pixels(bytes(black)) == 0
    for i in range(400):                         # « NO CARD » orange : quelques centaines de pixels sur fond noir
        black[i * 3:i * 3 + 3] = b"\xff\x80\x00"
    rgb = bytes(black)
    assert sum(rgb) / len(rgb) < 8, "luminance moyenne sous le seuil de negra()"
    assert G.lit_pixels(rgb) == 400 >= G.UI_PIXELS_MIN
    assert G.lit_pixels(b"\x20\x20\x20" * 1000) == 0, "bruit sombre non compté"


class FakeCycle:
    """Session pour power_cycle : apaga() réussit ou non ; power-on ajouté au log après la touche « o »."""
    def __init__(self, off_ok, on_ok):
        self.off_ok, self.on_ok, self.log = off_ok, on_ok, "sony-a6000: power-on\n"

    def apaga(self):
        return self.off_ok

    def qemu_log(self):
        return self.log

    def tecla(self, k):
        if self.on_ok:
            self.log += "sony-a6000: power-on\n"

    def hmp(self, cmd):
        pass


def test_power_cycle_states():
    G.time.sleep = lambda s: None   # noqa: E731
    assert G.power_cycle(FakeCycle(False, True)) == G.SANS_EXTINCTION
    assert G.power_cycle(FakeCycle(True, True)) == G.CYCLE_OK
    assert G.power_cycle(FakeCycle(True, False)) == G.SANS_RALLUMAGE


def test_non_concluant_only_for_blocked_power_off():
    base = {"installe": True, "demarrage_1": {"interface": True}, "anomalies": {"watchdog": []},
            "demarrage_2": {"cycle": G.SANS_EXTINCTION}}
    assert G.non_concluant(base, ["extinction tiède non aboutie"])
    assert not G.non_concluant(base, ["extinction", "premier démarrage pas à froid"]), "autre erreur : échec"
    assert not G.non_concluant(base | {"anomalies": {"watchdog": ["x"]}}, ["e"]), "watchdog : échec"
    assert not G.non_concluant(base | {"demarrage_2": {"cycle": G.SANS_RALLUMAGE}}, ["e"]), "rallumage : échec"
    assert not G.non_concluant(base | {"demarrage_1": {"interface": False}}, ["e"]), "interface : échec"
    assert not G.non_concluant(base | {"installe": False}, ["e"])
    assert G.host_load() is None or len(G.host_load()) == 3


def test_prepare_nand_chain_copies_emulated_nand():
    """Retour chaîné sur la NAND émulée de l'expérimental : copie, pas de reprovisionnement (débordement du 2026-12-06)."""
    class C:
        calls = []

        @staticmethod
        def nand(paquete, salida, dump=None):
            C.calls.append(dump)
            salida.write_bytes(b"provisionnee")
            return salida
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        prev = t / "prev.nand"
        prev.write_bytes(b"etat de l'experimental")
        w = t / "w"
        w.mkdir()
        out = G.prepare_nand(C, w, None, prev)
        assert out.read_bytes() == b"etat de l'experimental" and not C.calls, "copie sans provisionnement"
        assert prev.read_bytes() == b"etat de l'experimental", "l'entrée n'est pas modifiée"
        out2 = G.prepare_nand(C, w, t / "dump.bin", None)
        assert out2.read_bytes() == b"provisionnee" and C.calls == [t / "dump.bin"]
        for args in ((t / "dump.bin", prev), (None, None), (None, out)):
            try:
                G.prepare_nand(C, w, *args)
            except G.G1Error:
                continue
            raise AssertionError(f"accepté à tort : {args}")


def test_watchdog_detection():
    assert G.WATCHDOG.search("cxd4115-wdt: watchdog expired at 123462 ms ... resetting system")
    assert G.FACTOR13.search("a6000: sub-micro power cycle (factor 13)")


def main() -> int:
    import time
    sleep = time.sleep
    bad = 0
    for name, fn in [(k, v) for k, v in globals().items() if k.startswith("test_")]:
        try:
            fn()
            print(f"  OK   {name}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"  FAIL {name} : {e!r}")
    time.sleep = sleep
    print("Tous les tests OK." if not bad else f"{bad} test(s) en échec.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
