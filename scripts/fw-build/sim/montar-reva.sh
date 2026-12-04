#!/bin/bash
# RevA6000mp — machine complète dédiée au G1 (completo-reva) : la machine d'a6000-fw-decomp (montar.sh, a6k-emulator
# 28455f9 + ses correctifs), puis le correctif 02 de RevA6000mp (dev-info NAND selon le chemin, devinfo_par_chemin.py),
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
A6000_COMPLETO="$MAQ" bash "$DEC/scripts/emu/montar.sh"
SRC="$MAQ/a6000-qemu/qemu/hw/arm/sony_a6000.c"
python3 -I "$HERE/devinfo_par_chemin.py" "$SRC"
echo "montar-reva : compilation de QEMU"
(cd "$MAQ/a6000-qemu/qemu/build" && ninja qemu-system-arm > "$MAQ/build-reva.log")
grep -q "RevA6000mp:02-devinfo-par-chemin" "$SRC"
echo "montar-reva : prêt dans $MAQ (fwbuild.py g1 … --machine $MAQ)"
