#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — tools/render-demo.sh
# Generates the monitoring demo PNGs by applying the REAL com.reva6000mp.monitor
# cores to a test image. Default output: docs/assets/monitor/.
# Desktop tool (JDK + AWT/ImageIO), nothing is embedded in the app.
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."            # -> pmca-app/
APP="$PWD"
OUT_DIR="${1:-$APP/../docs/assets/monitor}"
BUILD="$(mktemp -d)"
trap 'rm -rf "$BUILD"' EXIT

mkdir -p "$OUT_DIR"
echo "==> compiling (monitor cores + demo)"
javac -encoding UTF-8 -d "$BUILD" src/com/reva6000mp/monitor/*.java tools/MonitorDemo.java

echo "==> rendering -> $OUT_DIR"
java -Djava.awt.headless=true -cp "$BUILD" MonitorDemo "$OUT_DIR"
ls -1 "$OUT_DIR"/*.png
