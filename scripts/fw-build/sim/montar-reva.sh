#!/bin/bash
# RevA6000mp — complete machine dedicated to G1 (completo-reva): a6000-fw-decomp's machine (montar.sh, a6k-emulator
# 28455f9 + its fixes), then RevA6000mp's fixes: 02 (NAND dev-info by boot path, devinfo_by_path.py) and 03
# (timer counters without drift, timer_no_drift.py),
# then rebuild. Touches neither ~/.cache/a6000-emu/completo nor the reference repos. Idempotent.
#   REVA_COMPLETO=<dir>  folder of the copy (default ~/.cache/a6000-emu/completo-reva)
# Then: fwbuild.py g1 … --machine <dir>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
DEC="$REPO/references/a6000-fw-decomp"
BASE="${XDG_CACHE_HOME:-$HOME/.cache}/a6000-emu"
MAQ="${REVA_COMPLETO:-$BASE/completo-reva}"
[ "$(realpath -m "$MAQ")" != "$(realpath -m "$BASE/completo")" ] ||
  { echo "montar-reva: refused, $MAQ is the original machine" >&2; exit 1; }
[ -f "$DEC/scripts/emu/montar.sh" ] || { echo "montar-reva: $DEC missing (scripts/fetch-references.sh)" >&2; exit 1; }
# 1st pass: on a recent gcc, QEMU's dtc subproject fails with -Werror (fdt_overlay.c, discarded-qualifiers,
# seen on the user's PC on 2026-12-04). This third-party -Werror is lifted in THIS copy, then the build is rerun.
if ! A6000_COMPLETO="$MAQ" bash "$DEC/scripts/emu/montar.sh"; then
  B="$MAQ/a6000-qemu/qemu/build"
  [ -f "$B/build.ninja" ] && [ -x "$B/pyvenv/bin/meson" ] || { echo "montar-reva: montar.sh failed" >&2; exit 1; }
  echo "montar-reva: retrying with -Ddtc:werror=false (dedicated copy only)"
  (cd "$B" && pyvenv/bin/meson configure -Ddtc:werror=false > /dev/null)
  A6000_COMPLETO="$MAQ" bash "$DEC/scripts/emu/montar.sh"
fi
# pmca/firmware (.dat reading by pmca-console) is missing from montar.sh's copy: a6000-fw-decomp's .gitignore
# excludes any firmware/ path. It is taken from Sony-PMCA-RE (docs/fw-build.md, environment setup).
if [ ! -d "$MAQ/pmca/pmca/firmware" ]; then
  PF="$REPO/references/Sony-PMCA-RE/pmca/firmware"
  [ -d "$PF" ] || { echo "montar-reva: $PF missing (scripts/fetch-references.sh)" >&2; exit 1; }
  cp -r "$PF" "$MAQ/pmca/pmca/firmware"
  echo "montar-reva: pmca/firmware taken from Sony-PMCA-RE"
fi
SRC="$MAQ/a6000-qemu/qemu/hw/arm/sony_a6000.c"
TIM="$MAQ/a6000-qemu/qemu/hw/timer/cxd4115_timer.c"
python3 -I "$HERE/devinfo_by_path.py" "$SRC"
python3 -I "$HERE/timer_no_drift.py" "$TIM"     # fix 03: timer counters without drift
echo "montar-reva: building QEMU"
(cd "$MAQ/a6000-qemu/qemu/build" && ninja qemu-system-arm > "$MAQ/build-reva.log")
grep -q "RevA6000mp:02-devinfo-par-chemin" "$SRC"
grep -q "RevA6000mp:03-timer-sans-derive" "$TIM"
echo "montar-reva: ready in $MAQ (fwbuild.py g1 … --machine $MAQ)"
