#!/usr/bin/env python3
"""RevA6000mp — correctif 03 du simulateur : les compteurs du bloc timer CXD4115 ne dérivent plus quand on réécrit
CTRL.

Défaut (modèle hw/timer/cxd4115_timer.c de la machine complète) : `chan_set_ctrl` recale la base du compteur à CHAQUE
écriture de CTRL (`base_count = chan_count()`, puis `base_ns = maintenant`). Deux pertes s'accumulent :
- la fraction de tick tronquée par `muldiv64`, jusqu'à 1 µs à 1 MHz par écriture ;
- le temps écoulé entre les deux lectures de l'horloge (vCPU préempté par l'hôte).
Le pilote hwtimer de Sony (mach-cxd90014/hwtimer.c) réécrit CTRL à chaque armement et à chaque interruption, des
milliers de fois par seconde sur cpu0. Les quatre compteurs par CPU (ch5..8), synchronisés par
`hwtimer_sync_timers()` comme sur le silicium, divergent donc. Mesuré le 2026-12-06 (essai c2, blocage de
l'extinction) : ch5 en retard d'environ 200 ms sur ch6, et ch8 en retard de 3 ms sur ch7, stable sur deux relevés à
1 s d'écart. Sur le silicium, réécrire CTRL ne touche pas un compteur qui tourne (mode libre) : les quatre restent
alignés.

Correctif : quand le canal tourne avant et après l'écriture, à la même fréquence, la base n'est pas touchée. Dans les
autres cas (démarrage, arrêt, changement de fréquence), on recale avec UNE seule lecture de l'horloge.

Appliqué par ancre exacte à la COPIE dédiée (sim/montar-reva.sh), jamais aux dépôts de référence. Idempotent ; refuse
une source inattendue. Usage : timer_sans_derive.py <cxd4115_timer.c> [--check]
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
        raise PatchError(f"marqueur {MARK} trouvé {n_mark} fois (1 attendu) : source incohérente, rien n'est modifié")
    n = text.count(ANCHOR)
    if n != 1:
        raise PatchError(f"ancre « chan_set_ctrl » trouvée {n} fois (1 attendue) : source inattendue, rien n'est "
                         "modifié")
    return text.replace(ANCHOR, REPLACEMENT), True


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", type=Path, help="hw/timer/cxd4115_timer.c de la copie completo-reva")
    ap.add_argument("--check", action="store_true", help="vérifie seulement (code 0 : déjà appliqué ou applicable)")
    a = ap.parse_args(argv)
    text = a.source.read_text(encoding="utf-8")
    try:
        new, changed = patch(text)
    except PatchError as e:
        print(f"timer_sans_derive : {e}", file=sys.stderr)
        return 1
    if a.check:
        print("timer_sans_derive : " + ("applicable" if changed else "déjà appliqué"))
        return 0
    if changed:
        a.source.write_text(new, encoding="utf-8")
    print("timer_sans_derive : " + ("appliqué" if changed else "déjà appliqué"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
