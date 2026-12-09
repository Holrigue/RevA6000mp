#!/usr/bin/env python3
"""Tests for g1sim.py's bounded installation logic, with a fake machine (no QEMU). Pure stdlib."""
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
        self.mem = dict(mem or {})              # pa -> bytes; a reset clears the descriptor if it "reboots"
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
    """first = usb-1 log; then = successive retry logs (the last one repeats)."""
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
    assert s.keys >= 3, "OK not pressed again while waiting"
    assert "back after" in ev[-1]


def test_updater_never_comes_back_bounded():
    import time as real_time
    t0 = real_time.monotonic()
    r, ev, c, _ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=0.001)
    assert "did not reappear" in r and "0.001 min" in r, r
    assert real_time.monotonic() - t0 < 5


def test_qemu_died():
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE], alive=False)
    assert "QEMU stopped" in r, r


def test_darwin_ng_three_times():
    r, ev, c, s = run(SWITCH_TIMEOUT, ["Writing firmware\nResponse error: 0x1063\n"])
    assert "0x1063 three times" in r and s.resets == 2, (r, s.resets)


def test_back_in_normal_mode():
    r, *_ = run(SWITCH_TIMEOUT, [SWITCH_TIMEOUT])
    assert "normal mode" in r, r


def test_write_interrupted():
    r, *_ = run(SWITCH_TIMEOUT, ["Writing firmware\n42%\n"])
    assert "interrupted" in r, r


def test_no_switch():
    r, *_ = run(NO_DEVICE, [])
    assert "SWITCH_MODE" in r, r


def test_updater_mumin_incompatible_fails_fast():
    k = ["<3>[    2.140000] MMD_MUMINBLK(mumin_setup_partition) : Error : error unknown partition table",
         "<6>[    2.141000]  nflasha0: unknown partition table"]
    r, ev, c, _ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, dmesg=k)
    assert "simulator limit" in r and "nflasha1" in r and c.calls == 1, (r, c.calls)


def test_stage1_partitions_not_mistaken():
    k = ["<6>[    1.790000]  nflasha0: p1 p2 p3 p4 p5 p6 p7 p10 p11 p15 p16 p17 p18 p23"]
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE, DONE], dmesg=k)
    assert r == "ok", r


A6KB = (0x424B3641).to_bytes(4, "little")


def test_bis_stuck_descriptor_reset_once():
    r, ev, c, s = run(SWITCH_TIMEOUT, [NO_DEVICE, NO_DEVICE, NO_DEVICE, DONE], mem={0x80027000: A6KB})
    assert r == "ok" and s.resets == 1, (r, s.resets, ev)
    assert any("SoC reset through the monitor" in e for e in ev), ev


def test_bis_descriptor_never_consumed():
    r, ev, c, s = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, mem={0x80027000: A6KB}, reset_clears=False)
    assert "still in place" in r and s.resets == 2, (r, s.resets)


def test_bis_failure_marker():
    fail = (0x58425652).to_bytes(4, "little") + (3).to_bytes(4, "little")
    r, *_ = run(SWITCH_TIMEOUT, [NO_DEVICE], wait_min=10, mem={0x80027F00: fail})
    assert "bis step" in r and "step 3" in r, r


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
    assert G.boot_paths(LOG) == ["image", "froid"], "the updater's stage 2 (B @0x) is not a boot"
    assert G.boot_paths(lines) == ["froid"]
    assert G.check_first_boot(["froid"], True) is None
    assert "0/6" in G.check_first_boot(["image"], True)
    assert G.check_first_boot(["image"], False) is None
    assert "no system boot" in G.check_first_boot([], False)


def test_watchdog_split_at_install():
    class S:
        def qemu_log(self):
            return "\n".join(LOG)

        def klog(self):
            raise OSError
    a = G.anomalies(S(), debut=3)
    assert a["watchdog"] == [] and len(a["watchdog_avant_installation"]) == 1, a
    assert len(G.anomalies(S(), debut=0)["watchdog"]) == 1
    d = G.anomalies(S())                           # default: from the first updater kernel
    assert d["watchdog"] == [] and len(d["watchdog_avant_installation"]) == 1, d
    assert G.updater_start(LOG) == 3 and G.updater_start(LOG[:3]) == 3


def test_lit_pixels_dark_shooting_screen():
    w, h = 640, 480
    black = bytearray(w * h * 3)
    assert G.lit_pixels(bytes(black)) == 0
    for i in range(400):                         # orange "NO CARD": a few hundred pixels on black
        black[i * 3:i * 3 + 3] = b"\xff\x80\x00"
    rgb = bytes(black)
    assert sum(rgb) / len(rgb) < 8, "average luminance under negra()'s threshold"
    assert G.lit_pixels(rgb) == 400 >= G.UI_PIXELS_MIN
    assert G.lit_pixels(b"\x20\x20\x20" * 1000) == 0, "dark noise not counted"


class FakeCycle:
    """Session for power_cycle: apaga() succeeds or not; power-on added to the log after the "o" key."""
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
    assert G.non_concluant(base, ["warm shutdown did not complete"])
    assert not G.non_concluant(base, ["shutdown", "first boot not cold"]), "other error: failure"
    assert not G.non_concluant(base | {"anomalies": {"watchdog": ["x"]}}, ["e"]), "watchdog: failure"
    assert not G.non_concluant(base | {"demarrage_2": {"cycle": G.SANS_RALLUMAGE}}, ["e"]), "power-on: failure"
    assert not G.non_concluant(base | {"demarrage_1": {"interface": False}}, ["e"]), "UI: failure"
    assert not G.non_concluant(base | {"installe": False}, ["e"])
    assert G.host_load() is None or len(G.host_load()) == 3


def test_non_concluant_original_system_not_ready():
    """Fix 04: the original 3.21 system not ready before installation (simulator) = inconclusive, rerun."""
    lost = {"installe": False, "avant_installation": {"simulateur": True}, "anomalies": {"watchdog": []}}
    assert G.non_concluant(lost, ["pmca-console did not start SWITCH_MODE"])
    assert not G.non_concluant(lost | {"avant_installation": {"ecran": "dialogue"}}, ["e"]), "no flag: failure"


def test_wait_before_install():
    """Watches the screen after the 60 s: black while the resume goes on, then the date dialog; bounded."""
    G.time.sleep = lambda s: None   # noqa: E731

    class S:
        def __init__(self, screens):
            self.screens, self.n = list(screens), 0

        def vivo(self):
            return True

        def captura(self, png):
            self.n += 1
            return self.screens[min(self.n, len(self.screens)) - 1]

    class C:
        @staticmethod
        def dialogo(png):
            return png == "dialog"
    real = G.screen_state
    G.screen_state = lambda c, png: ("dialogue", -1) if c.dialogo(png) else ("noir", 0)   # noqa: E731
    try:
        info: dict = {}
        assert G.wait_before_install(C, S(["black", "black", "dialog"]), Path("."), info)
        assert info["ecran"] == "dialogue"
        clock = iter(range(0, 10 ** 6, 60))
        real_time = G.time.time
        G.time.time = lambda: next(clock)   # noqa: E731
        try:
            info = {}
            assert not G.wait_before_install(C, S(["black"]), Path("."), info), "bounded"
            assert info["ecran"] == "noir"
        finally:
            G.time.time = real_time
    finally:
        G.screen_state = real


def test_prepare_nand_chain_copies_emulated_nand():
    """Return chained on the experimental's emulated NAND: copy, no re-provisioning (overflow of 2026-12-06)."""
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
        assert out.read_bytes() == b"etat de l'experimental" and not C.calls, "copy without provisioning"
        assert prev.read_bytes() == b"etat de l'experimental", "the input is not modified"
        out2 = G.prepare_nand(C, w, t / "dump.bin", None)
        assert out2.read_bytes() == b"provisionnee" and C.calls == [t / "dump.bin"]
        for args in ((t / "dump.bin", prev), (None, None), (None, out)):
            try:
                G.prepare_nand(C, w, *args)
            except G.G1Error:
                continue
            raise AssertionError(f"wrongly accepted: {args}")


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
            print(f"  FAIL {name}: {e!r}")
    time.sleep = sleep
    print("All tests OK." if not bad else f"{bad} test(s) failed.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
