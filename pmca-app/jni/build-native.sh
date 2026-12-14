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

# -mfloat-abi=soft: no VFP/NEON code at all (see the NEON check below)
"$CC" -std=gnu11 -march=armv7-a -marm -mfloat-abi=soft -O2 -Wall -Werror -nostdlib -static -ffreestanding -fno-builtin -fno-pic \
  -fno-stack-protector -Wl,-Ttext-segment=0x10000 -Wl,-e,_start -s -o "$OUTLIB/librevamod.so" revamod/revamod.c
# NEON check. On the A6000 an Advanced SIMD instruction in user space raises an illegal-instruction fault and Sony's
# exception monitor then halts the camera (measured by Kagander/a6000-Mods, MIT, whose build refuses NEON the same way).
# Refuse any NEON instruction or NEON build attribute in what we ship (plain VFP is fine on this Cortex-A9).
OBJDUMP="$TC/arm-linux-androideabi-objdump"; READELF="$TC/arm-linux-androideabi-readelf"
NEON_RE='\b(vld[1-4]|vst[1-4]|vmov\.i[0-9]|vdup|vmovl|vmovn|vbsl|vtst|vceq|vcge|vcgt|vqadd|vqsub|vpadd|vmlal|vmull)\.|\bq[0-9]{1,2}\b'
neon_check() {  # <file> <objdump -M option or empty>
  if "$READELF" -A "$1" | grep -E -i 'Tag_(Advanced_SIMD_arch|NEON_arch)' >&2; then
    echo "native: NEON build attribute in $(basename "$1")" >&2; exit 1; fi
  if "$OBJDUMP" -d ${2:+-M "$2"} "$1" | grep -E "$NEON_RE" >&2; then
    echo "native: NEON instruction in $(basename "$1")" >&2; exit 1; fi
}
neon_check "$OUTLIB/librevamod.so" ""
neon_check "$OUTLIB/librevamp.so" force-thumb
echo "native: NEON check ok"
echo "native: $(ls "$OUTLIB")"
