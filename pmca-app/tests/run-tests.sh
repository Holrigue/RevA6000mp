#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — Java core tests (off-camera, no Android dependency).
# Compiles the core packages + the test suite, then runs it.
# Non-zero exit if a test fails.
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."           # -> pmca-app/
APP="$PWD"
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT

echo "==> compiling (core + tests)"
javac -encoding UTF-8 -d "$OUT" \
  src/com/reva6000mp/web/*.java \
  src/com/reva6000mp/sync/*.java \
  src/com/reva6000mp/photo/*.java \
  src/com/reva6000mp/isp/*.java \
  src/com/reva6000mp/monitor/*.java \
  src/com/reva6000mp/audio/*.java \
  src/com/reva6000mp/diag/*.java \
  src/com/reva6000mp/menu/*.java \
  src/com/reva6000mp/mods/*.java \
  tests/com/reva6000mp/test/*.java

echo "==> running"
java -cp "$OUT" com.reva6000mp.test.Tests
java -cp "$OUT" com.reva6000mp.test.MenuTests
java -cp "$OUT" com.reva6000mp.test.ModTests
