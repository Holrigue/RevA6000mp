#!/usr/bin/env python3
"""RevA6000mp — simulator fix 03: the CXD4115 timer block counters no longer drift when CTRL is rewritten.

Defect (model hw/timer/cxd4115_timer.c of the complete machine): `chan_set_ctrl` re-bases the counter on EVERY
CTRL write (`base_count = chan_count()`, then `base_ns = now`). Two losses add up:
- the tick fraction truncated by `muldiv64`, up to 1 µs at 1 MHz per write;
- the time elapsed between the two clock reads (vCPU preempted by the host).
Sony's hwtimer driver (mach-cxd90014/hwtimer.c) rewrites CTRL on every arming and every interrupt, thousands of
times per second on cpu0. The four per-CPU counters (ch5..8), synchronised by `hwtimer_sync_timers()` as on the
silicon, therefore diverge. Measured on 2026-12-06 (trial c2, shutdown hang): ch5 about 200 ms behind ch6, and ch8
3 ms behind ch7, stable over two readings 1 s apart. On the silicon, rewriting CTRL does not touch a running counter
(free-running mode): the four stay aligned.

Fix: when the channel runs before and after the write, at the same frequency, the base is left alone. In the other
cases (start, stop, frequency change), it is re-based with a SINGLE clock read.

Applied through an exact anchor to the DEDICATED COPY (sim/montar-reva.sh), never to the reference repos.
Idempotent; refuses an unexpected source. The inserted C code and the marker are kept byte-identical to the first
version, so an already-patched copy is recognised. Usage: timer_no_drift.py <cxd4115_timer.c> [--check]
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MARK = "RevA6000mp:03-timer-sans-derive"

ANCHOR = """static void chan_set_ctrl(CXDChan *c, uint32_t v)
{
    uint32_t cnt = chan_count(c);
    c->ctrl = v;
    c->base_count = cnt;
    c->base_ns = qemu_clock_get_ns(QEMU_CLOCK_VIRTUAL);
    c->running = !!(v & CTRL_START);
    chan_update_irq(c);
    chan_rearm(c);
}
"""

REPLACEMENT = f"""static void chan_set_ctrl(CXDChan *c, uint32_t v)
{{
    /* {MARK} : sur le silicium, réécrire CTRL ne touche pas un compteur qui tourne. Recaler la base à chaque
     * écriture perdait la fraction de tick et le temps entre deux lectures de l'horloge : les compteurs par CPU
     * (ch5..8, hwtimer Sony) dérivaient de centaines de ms. */
    int64_t now = qemu_clock_get_ns(QEMU_CLOCK_VIRTUAL);
    bool was_running = c->running;
    uint64_t old_hz = chan_hz(c);
    uint32_t cnt = was_running ?
        c->base_count + (uint32_t)muldiv64(now - c->base_ns, old_hz, NANOSECONDS_PER_SECOND) : c->base_count;
    c->ctrl = v;
    c->running = !!(v & CTRL_START);
    if (!(was_running && c->running && chan_hz(c) == old_hz)) {{
        c->base_count = cnt;
        c->base_ns = now;
    }}
    chan_update_irq(c);
    chan_rearm(c);
}}
"""


class PatchError(Exception):
    pass


def patch(text: str) -> tuple[str, bool]:
    n_mark = text.count(MARK)
    if n_mark == 1:
        return text, False
    if n_mark:
        raise PatchError(f"marker {MARK} found {n_mark} times (1 expected): inconsistent source, nothing changed")
    n = text.count(ANCHOR)
    if n != 1:
        raise PatchError(f"anchor \"chan_set_ctrl\" found {n} times (1 expected): unexpected source, nothing "
                         "changed")
    return text.replace(ANCHOR, REPLACEMENT), True


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", type=Path, help="hw/timer/cxd4115_timer.c of the completo-reva copy")
    ap.add_argument("--check", action="store_true", help="check only (exit 0: already applied or applicable)")
    a = ap.parse_args(argv)
    text = a.source.read_text(encoding="utf-8")
    try:
        new, changed = patch(text)
    except PatchError as e:
        print(f"timer_no_drift: {e}", file=sys.stderr)
        return 1
    if a.check:
        print("timer_no_drift: " + ("applicable" if changed else "already applied"))
        return 0
    if changed:
        a.source.write_text(new, encoding="utf-8")
    print("timer_no_drift: " + ("applied" if changed else "already applied"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
