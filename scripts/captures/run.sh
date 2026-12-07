#!/usr/bin/env bash
# ==========================================================================
# JPEG screenshots of the app's web interface, for the repository docs.
# The app's real Java code serves a FAKE SD card (synthetic images);
# the camera is simulated. Output: docs/assets/captures/app-web-*.jpg
# LANG_UI=fr captures the French option (app-web-fr-*.jpg).
# Prerequisites: JDK, Python 3 + Pillow, Node + Playwright (Chromium).
# ==========================================================================
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../.." && pwd)"
APP="$REPO/pmca-app"
OUT_DIR="$REPO/docs/assets/captures"
WORK="$(mktemp -d)"
PORT="${PORT:-18765}"
trap 'kill "${PID:-0}" 2>/dev/null || true; rm -rf "$WORK"' EXIT
mkdir -p "$OUT_DIR"
python3 "$HERE/make-card.py" "$WORK/card" >/dev/null
javac -encoding UTF-8 -d "$WORK/cls" \
  "$APP"/src/com/reva6000mp/{web,sync,photo}/*.java "$HERE/DemoServer.java"
java -cp "$WORK/cls" DemoServer "$WORK/card" "$PORT" &
PID=$!
for _ in $(seq 50); do curl -fs "http://127.0.0.1:$PORT/" >/dev/null && break; sleep 0.2; done
node "$HERE/capture.js" "http://127.0.0.1:$PORT" "$OUT_DIR"
