#!/usr/bin/env bash
# Installs the Android NDK r16b (the only NDK with the gcc and android-14 platform the mod loader's native parts
# need, see pmca-app/jni/build-native.sh) and exports ANDROID_NDK for the next CI steps.
# Usage (GitHub Actions): bash scripts/ci/setup-ndk-r16b.sh "$RUNNER_TEMP/ndk"
# The archive comes from Google's official repository and is checked against the SHA-1 Google publishes for it;
# a mismatch stops the job. A cached install (actions/cache on the same directory) is reused as is.
set -euo pipefail
DEST="${1:?install directory}"
URL="https://dl.google.com/android/repository/android-ndk-r16b-linux-x86_64.zip"
SHA1="42aa43aae89a50d1c66c3f9fdecd676936da6128"
NDK="$DEST/android-ndk-r16b"
GCC="$NDK/toolchains/arm-linux-androideabi-4.9/prebuilt/linux-x86_64/bin/arm-linux-androideabi-gcc"

if [ ! -x "$GCC" ]; then
  mkdir -p "$DEST"
  zip="$DEST/ndk.zip"
  curl -fsSL --retry 4 -o "$zip" "$URL"
  echo "$SHA1  $zip" | sha1sum -c -
  unzip -q "$zip" -d "$DEST"
  rm -f "$zip"
fi
[ -x "$GCC" ] && [ -d "$NDK/platforms/android-14" ] || { echo "NDK r16b install incomplete" >&2; exit 1; }
"$GCC" --version | head -1
if [ -n "${GITHUB_ENV:-}" ]; then echo "ANDROID_NDK=$NDK" >> "$GITHUB_ENV"; else echo "ANDROID_NDK=$NDK"; fi
