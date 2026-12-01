#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — pmca-app/build.sh
# Construit RevA6000mp.apk (chemin Java-only, sans Gradle), inspiré du build.sh
# de recipe-lab-sony-pmca. Le serveur web est du Java pur : aucune lib native
# (ndk-build) n'est requise pour cette version.
#
# Toolchain (surchargeable par variable d'environnement) :
#   JAVA_HOME     JDK (javac + keytool)
#   ANDROID_SDK   racine du SDK Android (défaut: ~/Android/Sdk)
#   BUILD_TOOLS   version des build-tools (défaut: 30.0.3)
#   PLATFORM_JAR  android.jar (défaut: $ANDROID_SDK/platforms/android-28/android.jar)
#
# Signature : pose ANDROID_KEYSTORE / ANDROID_KEYSTORE_PASSWORD / ANDROID_KEY_ALIAS
#   / ANDROID_KEY_PASSWORD pour signer avec ta clé ; sinon une clé jetable est
#   générée (le boîtier accepte toute clé v1 auto-signée, mais un APK signé d'une
#   autre clé ne peut pas être installé PAR-DESSUS un existant).
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
OUT="$ROOT/out"

: "${ANDROID_SDK:=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}}"
: "${BUILD_TOOLS:=30.0.3}"
: "${PLATFORM_JAR:=$ANDROID_SDK/platforms/android-28/android.jar}"
BT="$ANDROID_SDK/build-tools/$BUILD_TOOLS"
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin"; else JAVA="$(dirname "$(command -v javac)")"; fi
export PATH="$JAVA:$PATH"

MISSING=0
for f in "$PLATFORM_JAR" "$BT/aapt" "$BT/zipalign" "$BT/apksigner" "$BT/lib/d8.jar"; do
  if [ ! -e "$f" ]; then echo "manquant: $f" >&2; MISSING=1; fi
done
command -v javac >/dev/null || { echo "manquant: javac (pose JAVA_HOME)" >&2; MISSING=1; }
if [ "$MISSING" = "1" ]; then
  cat >&2 <<EOF

Prérequis absents. Installe un JDK + le SDK Android (build-tools $BUILD_TOOLS,
platform android-28). NDK non requis pour cette version (serveur web = Java pur).
EOF
  exit 1
fi

VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
echo "==> build RevA6000mp $VERSION_NAME"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex" "$OUT/apk"

echo "[1/5] aapt — ressources + R.java"
"$BT/aapt" package -f -m \
  -J "$OUT/gen" \
  -M AndroidManifest.xml \
  -S res \
  -I "$PLATFORM_JAR" \
  -F "$OUT/apk/resources.ap_"

echo "[2/5] javac — sources Java"
SRCS="$(find src "$OUT/gen" -name '*.java')"
javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$PLATFORM_JAR" \
  -classpath "$PLATFORM_JAR" \
  -d "$OUT/classes" $SRCS

echo "[3/5] d8 — dex"
"$JAVA/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$PLATFORM_JAR" \
  --min-api 10 \
  --output "$OUT/dex" \
  $(find "$OUT/classes" -name '*.class')

echo "[4/5] assemblage APK (non aligné, non signé)"
cp "$OUT/apk/resources.ap_" "$OUT/apk/unaligned.apk"
( cd "$OUT/dex" && "$BT/aapt" add "$OUT/apk/unaligned.apk" classes.dex >/dev/null )

echo "[5/5] zipalign + signature"
"$BT/zipalign" -f 4 "$OUT/apk/unaligned.apk" "$OUT/apk/RevA6000mp.apk"

if [ -n "${ANDROID_KEYSTORE:-}" ]; then
  KS="$ANDROID_KEYSTORE"
  : "${ANDROID_KEYSTORE_PASSWORD:?ANDROID_KEYSTORE défini : pose aussi ANDROID_KEYSTORE_PASSWORD}"
  : "${ANDROID_KEY_ALIAS:?ANDROID_KEYSTORE défini : pose aussi ANDROID_KEY_ALIAS}"
  : "${ANDROID_KEY_PASSWORD:?ANDROID_KEYSTORE défini : pose aussi ANDROID_KEY_PASSWORD}"
else
  KS="$OUT/debug.keystore"
  if [ ! -f "$KS" ]; then
    echo "    (génération d'une clé jetable)"
    "$JAVA/keytool" -genkeypair -keystore "$KS" -storepass reva6000 -keypass reva6000 \
      -alias reva -keyalg RSA -keysize 2048 -validity 10000 \
      -dname "CN=RevA6000mp" >/dev/null 2>&1
  fi
  ANDROID_KEYSTORE_PASSWORD=reva6000; ANDROID_KEY_ALIAS=reva; ANDROID_KEY_PASSWORD=reva6000
fi
"$BT/apksigner" sign \
  --ks "$KS" \
  --ks-pass "pass:${ANDROID_KEYSTORE_PASSWORD}" \
  --key-pass "pass:${ANDROID_KEY_PASSWORD}" \
  --ks-key-alias "${ANDROID_KEY_ALIAS}" \
  --v1-signing-enabled true --v2-signing-enabled true \
  "$OUT/apk/RevA6000mp.apk"

echo
echo "==> OK : $OUT/apk/RevA6000mp.apk"
echo "Déploiement : pmca-console.py (Sony-PMCA-RE) en mode updatershell."
