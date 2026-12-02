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
# Repli : SDK des paquets Ubuntu/Debian (apt install aapt zipalign apksigner
# dalvik-exchange android-sdk-platform-23) -> /usr/lib/android-sdk, build-tools "debian".
if [ ! -d "$ANDROID_SDK" ] && [ -d /usr/lib/android-sdk ]; then ANDROID_SDK=/usr/lib/android-sdk; fi
if [ -z "${BUILD_TOOLS:-}" ]; then
  if [ -d "$ANDROID_SDK/build-tools/30.0.3" ]; then BUILD_TOOLS=30.0.3
  else BUILD_TOOLS="$(ls -1 "$ANDROID_SDK/build-tools" 2>/dev/null | sort -V | tail -1)"; fi
fi
if [ -z "${PLATFORM_JAR:-}" ]; then
  PLATFORM_JAR="$ANDROID_SDK/platforms/android-28/android.jar"
  [ -f "$PLATFORM_JAR" ] || PLATFORM_JAR="$(ls -1 "$ANDROID_SDK"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)"
fi
BT="$ANDROID_SDK/build-tools/$BUILD_TOOLS"
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin"; else JAVA="$(dirname "$(command -v javac)")"; fi
export PATH="$JAVA:$PATH"

# Dexer : d8 (build-tools récents) sinon dx (paquet dalvik-exchange).
if [ -f "$BT/lib/d8.jar" ]; then DEXER=d8
elif [ -x "$BT/dx" ]; then DEXER=dx
else DEXER=""; fi

MISSING=0
for f in "$PLATFORM_JAR" "$BT/aapt" "$BT/zipalign" "$BT/apksigner"; do
  if [ -z "$f" ] || [ ! -e "$f" ]; then echo "manquant: ${f:-android.jar}" >&2; MISSING=1; fi
done
[ -n "$DEXER" ] || { echo "manquant: d8.jar ou dx dans $BT" >&2; MISSING=1; }
command -v javac >/dev/null || { echo "manquant: javac (pose JAVA_HOME)" >&2; MISSING=1; }
if [ "$MISSING" = "1" ]; then
  echo "" >&2
  echo "Prérequis absents. Soit le SDK Android officiel (build-tools + platform), soit sous" >&2
  echo "Ubuntu/Debian : sudo apt install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 default-jdk-headless" >&2
  echo "NDK non requis pour cette version (pas de code natif)." >&2
  exit 1
fi
echo "==> SDK: $ANDROID_SDK  build-tools: $BUILD_TOOLS  platform: $PLATFORM_JAR  dexer: $DEXER"

VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
echo "==> build RevA6000mp $VERSION_NAME"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/stubs" "$OUT/dex" "$OUT/apk"

echo "[1/5] aapt — ressources + R.java"
"$BT/aapt" package -f -m \
  -J "$OUT/gen" \
  -M AndroidManifest.xml \
  -S res \
  -I "$PLATFORM_JAR" \
  -F "$OUT/apk/resources.ap_"

echo "[2/5] javac — sources Java"
# Les classes Sony (com.sony.scalar.*) sont fournies par le firmware : on compile contre
# des stubs (stubs/) compilés À PART, jamais copiés dans out/classes ni dans l'APK.
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$PLATFORM_JAR" \
  -d "$OUT/stubs" $(find stubs -name '*.java')
SRCS="$(find src "$OUT/gen" -name '*.java')"
javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$PLATFORM_JAR" \
  -classpath "$PLATFORM_JAR:$OUT/stubs" \
  -d "$OUT/classes" $SRCS
if find "$OUT/classes" -path '*com/sony/*' | grep -q .; then
  echo "ERREUR : des classes com.sony.* se retrouveraient dans l'APK" >&2; exit 1
fi
# Le Dalvik d'Android 2.3 ne résout pas un invokeinterface vers une méthode d'Object
# (ex. list.toString() -> NoSuchMethodError: java.util.List.toString), que javac récent émet.
# Écrire String.valueOf(x) / appeler via Object. Le build échoue si un tel appel subsiste.
BAD="$(for c in $(find "$OUT/classes" -name '*.class'); do
  "$JAVA/javap" -c -p "$c" | grep -E 'invokeinterface.*InterfaceMethod [^ ]+\.(toString|hashCode|equals|getClass):' \
    | sed "s|^ *|${c#$OUT/classes/}: |" || true
done)"
if [ -n "$BAD" ]; then
  echo "ERREUR : appel d'une méthode d'Object via une interface (crash sur Android 2.3) :" >&2
  echo "$BAD" >&2; exit 1
fi

echo "[3/5] $DEXER — dex (minSdk 10)"
if [ "$DEXER" = "d8" ]; then
  "$JAVA/java" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
    --lib "$PLATFORM_JAR" \
    --min-api 10 \
    --output "$OUT/dex" \
    $(find "$OUT/classes" -name '*.class')
else
  "$BT/dx" --dex --min-sdk-version=10 --output="$OUT/dex/classes.dex" "$OUT/classes"
fi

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
  # Hors de out/ (effacé à chaque build) : même clé d'un build à l'autre, sinon une
  # réinstallation par-dessus l'app existante est refusée. *.keystore est ignoré par git.
  KS="$ROOT/debug.keystore"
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
