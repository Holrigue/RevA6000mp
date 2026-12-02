#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — build-emulator.sh
# Pré-construit le binaire QEMU d'a6000-qemu (sans dump NAND) pour qu'il soit prêt
# à démarrer dès que l'utilisateur fournit son dump + l'updater 3.21.
#
# Étapes : references/a6000-qemu/setup-qemu.sh (clone QEMU v10.1.0 + overlay + patch),
# puis configure (arm-softmmu, gtk/sdl/slirp) + ninja qemu-system-arm.
#
# Dépendances (Ubuntu/Debian) : ninja-build pkg-config libglib2.0-dev libpixman-1-dev
#   libsdl2-dev libgtk-3-dev libslirp-dev flex bison python3-venv python3-tomli
#   gcc-arm-none-eabi
#
# NE télécharge aucun binaire propriétaire. Le dump NAND reste fourni séparément
# au lancement (voir scripts/run-emulator.sh).
# ==========================================================================
set -euo pipefail
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
QEMU_DIR="${REPO_ROOT}/references/a6000-qemu"

if [ ! -d "${QEMU_DIR}" ]; then
  echo "ERREUR : ${QEMU_DIR} absent. Lance d'abord : scripts/fetch-references.sh" >&2
  exit 1
fi

# setup-qemu.sh n'est PAS idempotent (il ré-applique le patch -> échec sur un arbre déjà
# patché). On ne le lance que si l'arbre QEMU n'a pas encore été préparé.
if [ -d "${QEMU_DIR}/qemu/build" ]; then
  echo "==> qemu/ déjà préparé : setup-qemu.sh sauté (reconstruction incrémentale)"
else
  echo "==> setup-qemu.sh (clone v10.1.0 + overlay + patch)"
  bash "${QEMU_DIR}/setup-qemu.sh"
fi

# Dossier de build (surchargeable pour tester un build vierge sans toucher l'actuel,
# ex. QEMU_BUILD_DIR=build-test).
BUILD_DIR="${QEMU_DIR}/qemu/${QEMU_BUILD_DIR:-build}"
echo "==> configure + ninja (arm-softmmu) dans ${BUILD_DIR}"
mkdir -p "${BUILD_DIR}"
cd "${BUILD_DIR}"
if [ ! -f build.ninja ]; then
  ../configure --target-list=arm-softmmu --enable-gtk --enable-sdl --enable-slirp --disable-werror
fi

# Avertissements non bloquants, appliqués aussi à un arbre DÉJÀ configuré (meson
# configure est idempotent). Nécessaire avec les toolchains récentes (ex. Ubuntu 26.04 :
# glibc fait renvoyer à memchr un pointeur const -> -Werror=discarded-qualifiers dans
# subprojects/dtc/libfdt/fdt_overlay.c). --disable-werror ne couvre que le projet racine :
# le sous-projet dtc a son propre réglage, ajouté seulement s'il est compilé (sinon la libfdt
# système est utilisée et l'option n'existe pas). Détection par le dossier subprojects/dtc du
# build : `meson introspect --buildoptions` ne liste PAS les options des sous-projets.
MESON=./pyvenv/bin/meson
MESON_OPTS=(-Dwerror=false)
if [ -d subprojects/dtc ]; then
  MESON_OPTS+=(-Ddtc:werror=false)
fi
"${MESON}" configure "${MESON_OPTS[@]}" >/dev/null
echo "    meson : ${MESON_OPTS[*]}"

ninja qemu-system-arm

# Assistant invité provision/a6kcopy (requis par provision.sh, absent du dépôt a6000-qemu) :
# binaire ARM freestanding, commande reprise de l'en-tête de provision/a6kcopy.c.
# -Ttext-segment : certaines toolchains lient à l'adresse 0, que le noyau refuse.
(
  cd "${QEMU_DIR}"
  if [ ! -x provision/a6kcopy ] || [ provision/a6kcopy.c -nt provision/a6kcopy ]; then
    command -v arm-none-eabi-gcc >/dev/null || {
      echo "ERREUR : arm-none-eabi-gcc absent (paquet gcc-arm-none-eabi)" >&2; exit 1; }
    echo "==> provision/a6kcopy (arm-none-eabi-gcc)"
    arm-none-eabi-gcc -march=armv7-a -marm -O2 -nostdlib -static \
      -ffreestanding -Wl,-Ttext-segment=0x10000 -o provision/a6kcopy provision/a6kcopy.c
  else
    echo "==> provision/a6kcopy à jour"
  fi
)

echo
echo "==> OK : $(pwd)/qemu-system-arm"
echo "Lancement (avec TON dump) : A6K_NAND_DUMP=/chemin/nflasha.bin scripts/run-emulator.sh"
