#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — pmca-app/build.sh
# Builds RevA6000mp.apk (Java-only path, no Gradle), inspired by the build.sh
# of recipe-lab-sony-pmca. The app itself is pure Java; only the SD-card mod
# loader has native parts, built when ANDROID_NDK points to an android-ndk-r16b
# (jni/build-native.sh), skipped otherwise.
#
# Toolchain (overridable through environment variables):
#   JAVA_HOME     JDK (javac + keytool)
#   ANDROID_SDK   Android SDK root (default: ~/Android/Sdk)
#   BUILD_TOOLS   build-tools version (default: 30.0.3)
#   PLATFORM_JAR  android.jar (default: $ANDROID_SDK/platforms/android-28/android.jar)
#
# Signing: set ANDROID_KEYSTORE / ANDROID_KEYSTORE_PASSWORD / ANDROID_KEY_ALIAS
#   / ANDROID_KEY_PASSWORD to sign with your key; otherwise a throwaway key is
#   generated (the camera accepts any self-signed v1 key, but an APK signed with
#   another key cannot be installed OVER an existing one).
# ==========================================================================
set -euo pipefail
cd "$(dirname "$0")"
ROOT="$PWD"
OUT="$ROOT/out"

: "${ANDROID_SDK:=${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Android/Sdk}}}"
# Fallback: SDK from the Ubuntu/Debian packages (apt install aapt zipalign apksigner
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

# Dexer: d8 (recent build-tools), otherwise dx (dalvik-exchange package).
if [ -f "$BT/lib/d8.jar" ]; then DEXER=d8
elif [ -x "$BT/dx" ]; then DEXER=dx
else DEXER=""; fi

MISSING=0
for f in "$PLATFORM_JAR" "$BT/aapt" "$BT/zipalign" "$BT/apksigner"; do
  if [ -z "$f" ] || [ ! -e "$f" ]; then echo "missing: ${f:-android.jar}" >&2; MISSING=1; fi
done
[ -n "$DEXER" ] || { echo "missing: d8.jar or dx in $BT" >&2; MISSING=1; }
command -v javac >/dev/null || { echo "missing: javac (set JAVA_HOME)" >&2; MISSING=1; }
if [ "$MISSING" = "1" ]; then
  echo "" >&2
  echo "Prerequisites missing. Either the official Android SDK (build-tools + platform), or on" >&2
  echo "Ubuntu/Debian: sudo apt install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 default-jdk-headless" >&2
  echo "NDK not needed for this version (no native code)." >&2
  exit 1
fi
echo "==> SDK: $ANDROID_SDK  build-tools: $BUILD_TOOLS  platform: $PLATFORM_JAR  dexer: $DEXER"

VERSION_NAME="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml | head -1)"
echo "==> build RevA6000mp $VERSION_NAME"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/stubs" "$OUT/dex" "$OUT/apk"

echo "[1/5] aapt — resources + R.java"
"$BT/aapt" package -f -m \
  -J "$OUT/gen" \
  -M AndroidManifest.xml \
  -S res \
  -I "$PLATFORM_JAR" \
  -F "$OUT/apk/resources.ap_"

echo "[2/5] javac — sources Java"
# The Sony classes (com.sony.scalar.*) are provided by the firmware: compile against
# stubs (stubs/) built SEPARATELY, never copied into out/classes or the APK.
javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -bootclasspath "$PLATFORM_JAR" \
  -d "$OUT/stubs" $(find stubs -name '*.java')
SRCS="$(find src "$OUT/gen" -name '*.java')"
javac -encoding UTF-8 -source 8 -target 8 \
  -bootclasspath "$PLATFORM_JAR" \
  -classpath "$PLATFORM_JAR:$OUT/stubs" \
  -d "$OUT/classes" $SRCS
if find "$OUT/classes" -path '*com/sony/*' | grep -q .; then
  echo "ERROR: com.sony.* classes would end up in the APK" >&2; exit 1
fi
# Android 2.3's Dalvik does not resolve an invokeinterface to an Object method
# (e.g. list.toString() -> NoSuchMethodError: java.util.List.toString), which recent javac emits.
# Write String.valueOf(x) / call through Object. The build fails if such a call remains.
BAD="$(for c in $(find "$OUT/classes" -name '*.class'); do
  "$JAVA/javap" -c -p "$c" | grep -E 'invokeinterface.*InterfaceMethod [^ ]+\.(toString|hashCode|equals|getClass):' \
    | sed "s|^ *|${c#$OUT/classes/}: |" || true
done)"
if [ -n "$BAD" ]; then
  echo "ERROR: Object method called through an interface (crashes on Android 2.3):" >&2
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

echo "[4/5] APK assembly (unaligned, unsigned)"
cp "$OUT/apk/resources.ap_" "$OUT/apk/unaligned.apk"
( cd "$OUT/dex" && "$BT/aapt" add "$OUT/apk/unaligned.apk" classes.dex >/dev/null )
# Mod loader (docs/mod-loader.md): its native parts need the NDK r16b (its gcc and android-14 platform; recent NDKs
# have neither). Without it the APK is built without them and the loader reports "native part missing" instead of
# running. Hosts that set ANDROID_NDK to a recent NDK (GitHub runners: r27) are skipped, not failed.
NDK_GCC="${ANDROID_NDK:-}/toolchains/arm-linux-androideabi-4.9/prebuilt/linux-x86_64/bin/arm-linux-androideabi-gcc"
if [ -n "${ANDROID_NDK:-}" ] && [ -x "$NDK_GCC" ] && [ -d "$ANDROID_NDK/platforms/android-14" ]; then
  echo "      native: librevamp.so (JNI root shell) + librevamod.so (mod helper)"
  mkdir -p "$OUT/apklib/lib/armeabi"
  "$ROOT/jni/build-native.sh" "$OUT/apklib/lib/armeabi" >/dev/null
  ( cd "$OUT/apklib" && "$BT/aapt" add "$OUT/apk/unaligned.apk" lib/armeabi/librevamp.so lib/armeabi/librevamod.so >/dev/null )
elif [ -n "${ANDROID_NDK:-}" ]; then
  echo "      native: skipped (ANDROID_NDK=$ANDROID_NDK is not an r16b with gcc) -> no mod loader in this APK"
else
  echo "      native: skipped (ANDROID_NDK not set) -> no mod loader in this APK"
fi

echo "[5/5] zipalign + signing"
"$BT/zipalign" -f 4 "$OUT/apk/unaligned.apk" "$OUT/apk/RevA6000mp.apk"

if [ -n "${ANDROID_KEYSTORE:-}" ]; then
  KS="$ANDROID_KEYSTORE"
  : "${ANDROID_KEYSTORE_PASSWORD:?ANDROID_KEYSTORE set: also set ANDROID_KEYSTORE_PASSWORD}"
  : "${ANDROID_KEY_ALIAS:?ANDROID_KEYSTORE set: also set ANDROID_KEY_ALIAS}"
  : "${ANDROID_KEY_PASSWORD:?ANDROID_KEYSTORE set: also set ANDROID_KEY_PASSWORD}"
else
  # Outside out/ (wiped on each build): same key from one build to the next, otherwise
  # reinstalling over the existing app is refused. *.keystore is ignored by git.
  KS="$ROOT/debug.keystore"
  if [ ! -f "$KS" ]; then
    echo "    (generating a throwaway key)"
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
echo "Deployment: pmca-console.py (Sony-PMCA-RE) in updatershell mode."
