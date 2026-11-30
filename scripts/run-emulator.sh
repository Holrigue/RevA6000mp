#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — run-emulator.sh
# Enveloppe autour de references/a6000-qemu pour lancer le banc de test.
#
# PRÉREQUIS (fournis par l'utilisateur, JAMAIS committés — voir .gitignore) :
#   - Dump NAND de VOTRE propre A6000           -> via $A6K_NAND_DUMP
#   - Updater officiel Sony ILCE-6000 3.21 déballé (fwtool) dans a6000-qemu/firmware/unpacked
#   - QEMU reconstruit (setup-qemu.sh)          -> voir a6000-qemu/README.md "Getting QEMU"
#
# Ce script NE télécharge aucun binaire propriétaire et n'en versionne aucun.
# Il se contente d'orchestrer les étapes documentées d'a6000-qemu.
# ==========================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
QEMU_DIR="${REPO_ROOT}/references/a6000-qemu"

if [ ! -d "${QEMU_DIR}" ]; then
  echo "ERREUR : ${QEMU_DIR} absent. Lance d'abord : scripts/fetch-references.sh" >&2
  exit 1
fi

: "${A6K_NAND_DUMP:?Définis A6K_NAND_DUMP vers le dump NAND de TON boîtier (ex: ~/dumps/nflasha.bin). Il ne sera ni copié ni committé dans le dépôt.}"
if [ ! -f "${A6K_NAND_DUMP}" ]; then
  echo "ERREUR : dump NAND introuvable : ${A6K_NAND_DUMP}" >&2
  exit 1
fi

cd "${QEMU_DIR}"

# 1) Provisionner la NAND émulée à partir du dump (idempotent : saute si déjà fait).
if [ ! -f "state/a6000.nand" ]; then
  echo "==> Provisioning de la NAND émulée depuis le dump local…"
  ./provision.sh "${A6K_NAND_DUMP}"
else
  echo "==> state/a6000.nand déjà présent, provisioning sauté."
fi

# 2) Lancer. Par défaut : shell invité + USB socket pour PMCA + UI web corps caméra.
#    Surcharge possible : A6K_SHELL_PORT, A6K_USB_ADDR. Args supplémentaires transmis à run.sh.
SHELL_PORT="${A6K_SHELL_PORT:-46310}"
USB_ADDR="${A6K_USB_ADDR:-127.0.0.1:7643}"

echo "==> Lancement de l'émulateur"
echo "    shell invité  : python3 tools/a6kshell.py --port ${SHELL_PORT}"
echo "    UI web caméra : python3 tools/camui.py --launch  (http://localhost:8642)"
echo "    PMCA via USB  : pmca-console.py info -d socket  (A6K_USB=${USB_ADDR})"
echo

exec env A6K_SHELL="${SHELL_PORT}" ./run.sh -M "usb-socket=${USB_ADDR}" "$@"
