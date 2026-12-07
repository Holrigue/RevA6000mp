#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — build-emulator.sh
# Pre-builds the a6000-qemu QEMU binary (without a NAND dump) so it is ready to boot
# as soon as the user provides their dump + the 3.21 updater.
#
# Steps: references/a6000-qemu/setup-qemu.sh (clones QEMU v10.1.0 + overlay + patch),
# then configure (arm-softmmu, gtk/sdl/slirp) + ninja qemu-system-arm.
#
# Dependencies (Ubuntu/Debian): ninja-build pkg-config libglib2.0-dev libpixman-1-dev
#   libsdl2-dev libgtk-3-dev libslirp-dev flex bison python3-venv python3-tomli
#   gcc-arm-none-eabi
#
# Downloads NO proprietary binary. The NAND dump is still provided separately
# at launch (see scripts/run-emulator.sh).
# ==========================================================================
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
QEMU_DIR="${REPO_ROOT}/references/a6000-qemu"

if [ ! -d "${QEMU_DIR}" ]; then
  echo "ERROR: ${QEMU_DIR} missing. Run first: scripts/fetch-references.sh" >&2
  exit 1
fi

# setup-qemu.sh is NOT idempotent (it re-applies the patch -> fails on an already patched
# tree). It only runs if the QEMU tree has not been prepared yet.
if [ -d "${QEMU_DIR}/qemu/build" ]; then
  echo "==> qemu/ already prepared: setup-qemu.sh skipped (incremental rebuild)"
else
  echo "==> setup-qemu.sh (clone v10.1.0 + overlay + patch)"
  bash "${QEMU_DIR}/setup-qemu.sh"
fi

# Build directory (overridable to test a clean build without touching the current one,
# e.g. QEMU_BUILD_DIR=build-test).
BUILD_DIR="${QEMU_DIR}/qemu/${QEMU_BUILD_DIR:-build}"
echo "==> configure + ninja (arm-softmmu) in ${BUILD_DIR}"
mkdir -p "${BUILD_DIR}"
cd "${BUILD_DIR}"
if [ ! -f build.ninja ]; then
  ../configure --target-list=arm-softmmu --enable-gtk --enable-sdl --enable-slirp --disable-werror
fi

# Non-fatal warnings, also applied to an ALREADY configured tree (meson configure is
# idempotent). Needed with recent toolchains (e.g. Ubuntu 26.04: glibc makes memchr return
# a const pointer -> -Werror=discarded-qualifiers in subprojects/dtc/libfdt/fdt_overlay.c).
# --disable-werror only covers the root project: the dtc subproject has its own setting,
# added only if it is compiled (otherwise the system libfdt is used and the option does not
# exist). Detected through the build's subprojects/dtc directory: `meson introspect
# --buildoptions` does NOT list subproject options.
MESON=./pyvenv/bin/meson
MESON_OPTS=(-Dwerror=false)
if [ -d subprojects/dtc ]; then
  MESON_OPTS+=(-Ddtc:werror=false)
fi
"${MESON}" configure "${MESON_OPTS[@]}" >/dev/null
echo "    meson: ${MESON_OPTS[*]}"

ninja qemu-system-arm

# Guest helper provision/a6kcopy (needed by provision.sh, not in the a6000-qemu repo):
# freestanding ARM binary, command taken from the header of provision/a6kcopy.c.
# -Ttext-segment: some toolchains link at address 0, which the kernel refuses.
(
  cd "${QEMU_DIR}"
  if [ ! -x provision/a6kcopy ] || [ provision/a6kcopy.c -nt provision/a6kcopy ]; then
    command -v arm-none-eabi-gcc >/dev/null || {
      echo "ERROR: arm-none-eabi-gcc missing (gcc-arm-none-eabi package)" >&2; exit 1; }
    echo "==> provision/a6kcopy (arm-none-eabi-gcc)"
    arm-none-eabi-gcc -march=armv7-a -marm -O2 -nostdlib -static \
      -ffreestanding -Wl,-Ttext-segment=0x10000 -o provision/a6kcopy provision/a6kcopy.c
  else
    echo "==> provision/a6kcopy up to date"
  fi
)

echo
echo "==> OK: $(pwd)/qemu-system-arm"
echo "Launch (with YOUR dump): A6K_NAND_DUMP=/path/nflasha.bin scripts/run-emulator.sh"
