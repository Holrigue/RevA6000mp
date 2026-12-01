#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — tools/render-demo.sh
# Génère les PNG de démonstration du monitoring en appliquant les VRAIS cœurs
# com.reva6000mp.monitor sur une image test. Sortie par défaut : docs/assets/monitor/.
# Outil de bureau (JDK + AWT/ImageIO), rien n'est embarqué dans l'app.
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."            # -> pmca-app/
APP="$PWD"
OUT_DIR="${1:-$APP/../docs/assets/monitor}"
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT

mkdir -p "$OUT_DIR"
echo "==> compilation (cœurs monitor + démo)"
javac -encoding UTF-8 -d "$BUILD" src/com/reva6000mp/monitor/*.java tools/MonitorDemo.java

echo "==> rendu -> $OUT_DIR"
java -Djava.awt.headless=true -cp "$BUILD" MonitorDemo "$OUT_DIR"
ls -1 "$OUT_DIR"/*.png
