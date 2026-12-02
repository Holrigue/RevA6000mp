#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — vérification croisée du compteur de déclenchements avec ExifTool.
# Génère des fichiers Sony synthétiques (JPEG + ARW, A6000), les lit avec NOTRE code
# et avec ExifTool (référence), et échoue au moindre écart. Requiert `exiftool`
# (paquet libimage-exiftool-perl).
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")/.."            # -> pmca-app/
command -v exiftool >/dev/null || { echo "exiftool absent (apt install libimage-exiftool-perl)" >&2; exit 1; }
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/cls" "$WORK/files"
javac -encoding UTF-8 -d "$WORK/cls" src/com/reva6000mp/web/*.java src/com/reva6000mp/photo/*.java \
  tests/com/reva6000mp/test/SonyFixtures.java tests/com/reva6000mp/test/ShutterCrossCheck.java
java -cp "$WORK/cls" com.reva6000mp.test.SonyFixtures "$WORK/files"
rm -f "$WORK/files/a6300.jpg"      # autre table Sony : volontairement non pris en charge
java -cp "$WORK/cls" com.reva6000mp.test.ShutterCrossCheck "$WORK/files" > "$WORK/ours.tsv"
exiftool -m -q -T -FileName -ShutterCount -ShutterCount2 "$WORK/files"/* | sort > "$WORK/ref.tsv"
echo "== notre lecteur ==";  cat "$WORK/ours.tsv"
echo "== ExifTool $(exiftool -ver) =="; cat "$WORK/ref.tsv"
if diff -u "$WORK/ref.tsv" "$WORK/ours.tsv"; then
  echo "OK : identique à ExifTool"
else
  echo "ÉCART avec ExifTool" >&2; exit 1
fi
