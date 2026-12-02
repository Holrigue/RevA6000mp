#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — banc d'essai firmware : démarre une COPIE MODIFIÉE du dump dans a6000-qemu.
# ÉMULATEUR UNIQUEMENT. Ne touche jamais state/a6000.nand, state/a6000.nand.pristine ni le dump.
#
#   A6K_MOD_DUMP=/chemin/NAND-mod.BIN scripts/fw-lab/run-mod.sh
#
# 1er lancement : provisioning d'une NAND émulée séparée (state/a6000-mod.nand, + copie
# intacte state/a6000-mod.nand.pristine). Ensuite : démarrage de cette NAND, avec les mêmes
# options que scripts/run-emulator.sh (shell invité, QMP, USB, A6K_WIFI/A6K_WIFI_OPEN, A6K_SD).
# Variables : A6K_MOD_NAND (défaut state/a6000-mod.nand).
# ==========================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
QEMU_DIR="${REPO_ROOT}/references/a6000-qemu"
cd "${QEMU_DIR}"

MOD_NAND="${A6K_MOD_NAND:-state/a6000-mod.nand}"
case "$(basename "${MOD_NAND}")" in
  a6000.nand|a6000.nand.pristine)
    echo "REFUS : ${MOD_NAND} est la NAND émulée de référence. Utilise un autre nom." >&2; exit 1 ;;
esac

if [ ! -f "${MOD_NAND}" ]; then
  : "${A6K_MOD_DUMP:?Définis A6K_MOD_DUMP vers la copie modifiée produite par fwlab.py patch}"
  [ -f "${A6K_MOD_DUMP}" ] || { echo "ERREUR : ${A6K_MOD_DUMP} introuvable" >&2; exit 1; }
  [ -x provision/a6kcopy ] || { echo "ERREUR : lance d'abord scripts/build-emulator.sh" >&2; exit 1; }
  echo "==> Provisioning d'une NAND émulée SÉPARÉE : ${MOD_NAND}"
  ./provision.sh "${A6K_MOD_DUMP}" "${MOD_NAND}"
  cp --reflink=auto "${MOD_NAND}" "${MOD_NAND}.pristine"
  chmod a-w "${MOD_NAND}.pristine"
fi

SHELL_PORT="${A6K_SHELL_PORT:-46310}"
USB_ADDR="${A6K_USB_ADDR:-127.0.0.1:7643}"
rm -f state/qmp.sock
ARGS=(-M "usb-socket=${USB_ADDR}" -qmp "unix:state/qmp.sock,server=on,wait=off")
if [ "${A6K_WIFI:-0}" = "1" ]; then
  if [ "${A6K_WIFI_OPEN:-0}" = "1" ]; then AP="ssid=TestAP"; else AP="ssid=TestAP,psk=testpass123"; fi
  ARGS+=(-netdev "user,id=w0,net=192.168.77.0/24,hostfwd=tcp:127.0.0.1:${A6K_WEB_PORT:-18080}-:8080"
         -global ar6003-sdio.netdev=w0 -global "ar6003-sdio.aps=${AP}" -trace ar6003_air)
fi

echo "==> Démarrage de la NAND modifiée ${MOD_NAND}"
echo "    shell invité : python3 tools/a6kshell.py --port ${SHELL_PORT}"
echo "    UI caméra    : python3 tools/camui.py --qmp state/qmp.sock"
exec env A6K_SHELL="${SHELL_PORT}" A6K_NAND="${MOD_NAND}" ./run.sh "${ARGS[@]}" "$@"
