#!/usr/bin/env bash
# ==========================================================================
# Captures JPEG de l'interface web de l'app, pour la documentation du dépôt.
# Le vrai code Java de l'app sert une carte SD FACTICE (images synthétiques) ;
# le boîtier est simulé. Sortie : docs/assets/captures/app-web-*.jpg
# Prérequis : JDK, Python 3 + Pillow, Node + Playwright (Chromium).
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
