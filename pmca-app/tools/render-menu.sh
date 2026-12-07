#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — tools/render-menu.sh
# Draws the app menu with the REAL com.reva6000mp.menu renderer (Java2D) and
# writes PNG previews in 16:9. Usage: render-menu.sh [output-folder] [fr|en]
# Desktop tool (JDK + AWT/ImageIO), nothing is embedded in the app.
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."            # -> pmca-app/
APP="$PWD"
OUT_DIR="${1:-$APP/out/menu-preview}"
LANG_CODE="${2:-fr}"
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT
mkdir -p "$OUT_DIR"
javac -encoding UTF-8 -d "$BUILD" -sourcepath src \
  src/com/reva6000mp/menu/*.java tools/MenuDemo.java
java -Djava.awt.headless=true -cp "$BUILD" MenuDemo "$OUT_DIR" "$LANG_CODE"
