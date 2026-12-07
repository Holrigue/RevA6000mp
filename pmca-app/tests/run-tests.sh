#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — tests du cœur Java (hors boîtier, aucune dépendance Android).
# Compile les packages com.reva6000mp.web et .sync + la suite de tests, puis
# l'exécute. Sortie non nulle si un test échoue.
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."           # -> pmca-app/
APP="$PWD"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

echo "==> compilation (web + sync + tests)"
javac -encoding UTF-8 -d "$OUT" \
  src/com/reva6000mp/web/*.java \
  src/com/reva6000mp/sync/*.java \
  src/com/reva6000mp/photo/*.java \
  src/com/reva6000mp/isp/*.java \
  src/com/reva6000mp/monitor/*.java \
  src/com/reva6000mp/audio/*.java \
  src/com/reva6000mp/diag/*.java \
  tests/com/reva6000mp/test/*.java

echo "==> exécution"
java -cp "$OUT" com.reva6000mp.test.Tests
