#!/usr/bin/env python3
"""Tests for fix 03 (timer_no_drift.py). Pure stdlib + gcc (drift test skipped if gcc is missing).

The reference source is reproduced here (excerpt of the cxd4115_timer.c model, a6000-qemu qemu-overlay, identical to
the anchor): the original and the fixed versions are compiled with stubs, then ~800,000 CTRL rewrites are simulated
at arbitrary instants, like Sony's hwtimer driver on cpu0.
"""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import timer_no_drift as T  # noqa: E402

PRELUDE = r"""
#include <stdint.h>
#include <stdbool.h>
#include <stdio.h>
#define NANOSECONDS_PER_SECOND 1000000000LL
#define QEMU_CLOCK_VIRTUAL 0
#define CXD_BASE_HZ 4000000ULL
#define CTRL_START (1u << 12)
static int64_t fake_now;
static int64_t qemu_clock_get_ns(int c) { (void)c; return fake_now; }
static uint64_t muldiv64(uint64_t a, uint32_t b, uint32_t c) { return (uint64_t)((__uint128_t)a * b / c); }
typedef struct CXDChan { uint32_t ctrl, cmp, base_count; int64_t base_ns; bool running; } CXDChan;
static uint64_t chan_hz(CXDChan *c) { return CXD_BASE_HZ >> (c->ctrl & 3); }
static uint32_t chan_count(CXDChan *c)
{
    if (!c->running) {
        return c->base_count;
    }
    int64_t now = qemu_clock_get_ns(QEMU_CLOCK_VIRTUAL);
    uint64_t ticks = muldiv64(now - c->base_ns, chan_hz(c),
                              NANOSECONDS_PER_SECOND);
    return c->base_count + (uint32_t)ticks;
}
static void chan_update_irq(CXDChan *c) { (void)c; }
static void chan_rearm(CXDChan *c) { (void)c; }
"""

MAIN = r"""
int main(void)
{
    CXDChan a = {0}, b = {0};
    fake_now = 1000;
    chan_set_ctrl(&a, 0x1032); chan_set_ctrl(&b, 0x1032);     /* hwtimer_sync_timers: common start, 1 MHz */
    uint64_t x = 88172645463325252ull;
    for (int i = 0; i < 800000; i++) {                       /* ~2000 writes/s for 400 s on "cpu0" */
        x ^= x << 13; x ^= x >> 7; x ^= x << 17;
        fake_now += 100000 + (int64_t)(x % 800000);           /* 100 to 900 µs between two writes */
        chan_set_ctrl(&a, (i & 1) ? 0x1132 : 0x1032);         /* INT_ON / INT_OFF */
    }
    long skew = (long)(int32_t)(chan_count(&b) - chan_count(&a));
    chan_set_ctrl(&a, 0x0032);                                /* stop: the counter freezes */
    uint32_t frozen = chan_count(&a);
    fake_now += 5000000;
    int stop_ok = chan_count(&a) == frozen;
    chan_set_ctrl(&a, 0x1032);                                /* restart: continues from the frozen value */
    fake_now += 1000;
    int restart_ok = chan_count(&a) == frozen + 1;
    printf("%ld %d %d\n", skew, stop_ok, restart_ok);
    return 0;
}
"""


def _build_and_run(src_fn: str) -> tuple[int, int, int]:
    with tempfile.TemporaryDirectory() as t:
        c, exe = Path(t) / "t.c", Path(t) / "t"
        c.write_text(PRELUDE + src_fn + MAIN, encoding="utf-8")
        subprocess.run(["gcc", "-std=gnu11", "-O1", "-Wall", "-Werror", "-o", str(exe), str(c)], check=True)
        out = subprocess.run([str(exe)], check=True, capture_output=True, text=True).stdout.split()
        return int(out[0]), int(out[1]), int(out[2])


def test_patch_and_idempotence():
    src = "/* head */\n" + T.ANCHOR + "/* rest */\n"
    new, changed = T.patch(src)
    assert changed and T.MARK in new and T.ANCHOR not in new
    again, changed2 = T.patch(new)
    assert not changed2 and again == new


def test_refuses_unexpected_source():
    for bad in ("nothing", T.ANCHOR + T.ANCHOR, T.ANCHOR.replace("cnt", "count")):
        try:
            T.patch(bad)
        except T.PatchError:
            continue
        raise AssertionError("unexpected source accepted")
    try:
        T.patch(f"/* {T.MARK} */ /* {T.MARK} */")
    except T.PatchError:
        return
    raise AssertionError("double marker accepted")


def test_drift_removed():
    if not shutil.which("gcc"):
        print("    (gcc missing: drift test skipped)")
        return
    skew_orig, _, _ = _build_and_run(T.ANCHOR)
    skew_new, stop_ok, restart_ok = _build_and_run(T.REPLACEMENT)
    assert skew_orig > 100_000, f"the defect must reproduce (original drift {skew_orig} µs)"
    assert skew_new == 0, f"drift after fix: {skew_new} µs"
    assert stop_ok and restart_ok, "counter stop / restart"


def test_cli_check(tmp=None):
    with tempfile.TemporaryDirectory() as t:
        f = Path(t) / "cxd4115_timer.c"
        f.write_text(T.ANCHOR, encoding="utf-8")
        assert T.main([str(f), "--check"]) == 0 and T.MARK not in f.read_text()
        assert T.main([str(f)]) == 0 and T.MARK in f.read_text()
        assert T.main([str(f)]) == 0
        f.write_text("something else", encoding="utf-8")
        assert T.main([str(f)]) == 1


def main() -> int:
    bad = 0
    for name, fn in [(k, v) for k, v in globals().items() if k.startswith("test_")]:
        try:
            fn()
            print(f"  OK   {name}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"  FAIL {name}: {e!r}")
    print("All tests OK." if not bad else f"{bad} test(s) failed.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
