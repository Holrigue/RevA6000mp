#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — shutter count cross-check against ExifTool.
# Generates synthetic Sony files (JPEG + ARW, A6000), reads them with OUR code and
# with ExifTool (reference), and fails on any difference. Requires `exiftool`
# (package libimage-exiftool-perl).
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."            # -> pmca-app/
command -v exiftool >/dev/null || { echo "exiftool missing (apt install libimage-exiftool-perl)" >&2; exit 1; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/cls" "$WORK/files"
javac -encoding UTF-8 -d "$WORK/cls" src/com/reva6000mp/web/*.java src/com/reva6000mp/photo/*.java \
  tests/com/reva6000mp/test/SonyFixtures.java tests/com/reva6000mp/test/ShutterCrossCheck.java
java -cp "$WORK/cls" com.reva6000mp.test.SonyFixtures "$WORK/files"
rm -f "$WORK/files/a6300.jpg"      # other Sony table: deliberately unsupported
java -cp "$WORK/cls" com.reva6000mp.test.ShutterCrossCheck "$WORK/files" > "$WORK/ours.tsv"
exiftool -m -q -T -FileName -ShutterCount -ShutterCount2 "$WORK/files"/* | sort > "$WORK/ref.tsv"
echo "== our reader ==";  cat "$WORK/ours.tsv"
echo "== ExifTool $(exiftool -ver) =="; cat "$WORK/ref.tsv"
if diff -u "$WORK/ref.tsv" "$WORK/ours.tsv"; then
  echo "OK: identical to ExifTool"
else
  echo "MISMATCH with ExifTool" >&2; exit 1
fi
