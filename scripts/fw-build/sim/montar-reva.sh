#!/bin/bash
# RevA6000mp — machine complète dédiée au G1 (completo-reva) : la machine d'a6000-fw-decomp (montar.sh, a6k-emulator
# 28455f9 + ses correctifs), puis les correctifs de RevA6000mp : 02 (dev-info NAND selon le chemin, devinfo_par_chemin.py) et 03
# (compteurs du timer sans dérive, timer_sans_derive.py),
# puis recompilation. Ne touche ni ~/.cache/a6000-emu/completo ni les dépôts de référence. Idempotent.
#   REVA_COMPLETO=<dir>  dossier de la copie (par défaut ~/.cache/a6000-emu/completo-reva)
# Ensuite : fwbuild.py g1 … --machine <dir>
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
DEC="$REPO/references/a6000-fw-decomp"
BASE="${XDG_CACHE_HOME:-$HOME/.cache}/a6000-emu"
MAQ="${REVA_COMPLETO:-$BASE/completo-reva}"
[ "$(realpath -m "$MAQ")" != "$(realpath -m "$BASE/completo")" ] ||
  { echo "montar-reva : refus, $MAQ est la machine d'origine" >&2; exit 1; }
[ -f "$DEC/scripts/emu/montar.sh" ] || { echo "montar-reva : $DEC absent (scripts/fetch-references.sh)" >&2; exit 1; }
# 1er passage : sur un gcc récent, le sous-projet dtc de QEMU échoue en -Werror (fdt_overlay.c, discarded-qualifiers,
# constaté sur le PC de l'utilisateur le 2026-12-04). On lève ce -Werror tiers dans CETTE copie, puis on relance.
if ! A6000_COMPLETO="$MAQ" bash "$DEC/scripts/emu/montar.sh"; then
  B="$MAQ/a6000-qemu/qemu/build"
  [ -f "$B/build.ninja" ] && [ -x "$B/pyvenv/bin/meson" ] || { echo "montar-reva : montar.sh en échec" >&2; exit 1; }
  echo "montar-reva : nouvel essai avec -Ddtc:werror=false (copie dédiée seulement)"
  (cd "$B" && pyvenv/bin/meson configure -Ddtc:werror=false > /dev/null)
  A6000_COMPLETO="$MAQ" bash "$DEC/scripts/emu/montar.sh"
fi
# pmca/firmware (lecture du .dat par pmca-console) manque dans la copie de montar.sh : le .gitignore d'a6000-fw-decomp
# exclut tout chemin firmware/. On le reprend de Sony-PMCA-RE (docs/fw-build.md, préparation de l'environnement).
if [ ! -d "$MAQ/pmca/pmca/firmware" ]; then
  PF="$REPO/references/Sony-PMCA-RE/pmca/firmware"
  [ -d "$PF" ] || { echo "montar-reva : $PF absent (scripts/fetch-references.sh)" >&2; exit 1; }
  cp -r "$PF" "$MAQ/pmca/pmca/firmware"
  echo "montar-reva : pmca/firmware repris de Sony-PMCA-RE"
fi
SRC="$MAQ/a6000-qemu/qemu/hw/arm/sony_a6000.c"
TIM="$MAQ/a6000-qemu/qemu/hw/timer/cxd4115_timer.c"
python3 -I "$HERE/devinfo_par_chemin.py" "$SRC"
python3 -I "$HERE/timer_sans_derive.py" "$TIM"     # correctif 03 : compteurs du timer sans dérive
echo "montar-reva : compilation de QEMU"
(cd "$MAQ/a6000-qemu/qemu/build" && ninja qemu-system-arm > "$MAQ/build-reva.log")
grep -q "RevA6000mp:02-devinfo-par-chemin" "$SRC"
grep -q "RevA6000mp:03-timer-sans-derive" "$TIM"
echo "montar-reva : prêt dans $MAQ (fwbuild.py g1 … --machine $MAQ)"
