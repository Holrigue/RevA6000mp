#!/usr/bin/env bash
# RevA6000mp — builds the mod loader's native parts with the Android NDK r16b (same as recipe-lab). GPLv3.
#   lib/armeabi/librevamp.so   JNI: NativeShell.exec -> the camera's root shell (links the camera's libosal_uipc.so)
#   lib/armeabi/librevamod.so  the root helper, a freestanding static executable (no libc, no linker)
# Usage: ANDROID_NDK=~/android-ndk-r16b jni/build-native.sh <out-lib-dir>
set -euo pipefail
cd "$(dirname "$0")"
OUTLIB="${1:?out lib dir}"
: "${ANDROID_NDK:?set ANDROID_NDK to an android-ndk-r16b installation}"
TC="$ANDROID_NDK/toolchains/arm-linux-androideabi-4.9/prebuilt/linux-x86_64/bin"
CC="$TC/arm-linux-androideabi-gcc"
SYSROOT="$ANDROID_NDK/platforms/android-14/arch-arm"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
mkdir -p "$OUTLIB"

# stub libosal_uipc.so: only to link against; the camera has the real one
"$CC" --sysroot="$SYSROOT" -march=armv5te -mthumb -shared -fPIC -nostdlib -Wl,-soname,libosal_uipc.so \
  -o "$TMP/libosal_uipc.so" stubs/osal_uipc.c

"$CC" --sysroot="$SYSROOT" -isystem "$ANDROID_NDK/sysroot/usr/include" -isystem "$ANDROID_NDK/sysroot/usr/include/arm-linux-androideabi" \
  -D__ANDROID_API__=14 -march=armv5te -mthumb -Os -Wall -Werror -std=gnu99 -fPIC -shared \
  -Wl,-soname,librevamp.so -Wl,--no-undefined -Wl,--gc-sections \
  -o "$OUTLIB/librevamp.so" revamp.c -L"$TMP" -losal_uipc -lc
"$TC/arm-linux-androideabi-strip" --strip-unneeded "$OUTLIB/librevamp.so"

"$CC" -std=gnu11 -march=armv7-a -marm -O2 -Wall -Werror -nostdlib -static -ffreestanding -fno-builtin -fno-pic \
  -fno-stack-protector -Wl,-Ttext-segment=0x10000 -Wl,-e,_start -s -o "$OUTLIB/librevamod.so" revamod/revamod.c
echo "native: $(ls "$OUTLIB")"
