#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — run-emulator.sh
# Wrapper around references/a6000-qemu to launch the test bench.
#
# PREREQUISITES (provided by the user, NEVER committed — see .gitignore):
#   - NAND dump of YOUR OWN A6000               -> via $A6K_NAND_DUMP
#   - Official Sony ILCE-6000 3.21 updater unpacked (fwtool) into a6000-qemu/firmware/unpacked
#   - QEMU rebuilt (setup-qemu.sh)              -> see a6000-qemu/README.md "Getting QEMU"
#
# This script downloads NO proprietary binary and commits none.
# It only orchestrates the documented a6000-qemu steps.
# ==========================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
QEMU_DIR="${REPO_ROOT}/references/a6000-qemu"

if [ ! -d "${QEMU_DIR}" ]; then
  echo "ERROR: ${QEMU_DIR} missing. Run first: scripts/fetch-references.sh" >&2
  exit 1
fi

cd "${QEMU_DIR}"

# The dump is only needed for the first provisioning (state/a6000.nand missing).
if [ ! -f "state/a6000.nand" ]; then
  : "${A6K_NAND_DUMP:?Set A6K_NAND_DUMP to the NAND dump of YOUR camera (e.g. ~/dumps/nflasha.bin). It is never copied into or committed to the repository.}"
  if [ ! -f "${A6K_NAND_DUMP}" ]; then
    echo "ERROR: NAND dump not found: ${A6K_NAND_DUMP}" >&2
    exit 1
  fi
fi

# 1) Provision the emulated NAND from the dump (idempotent: skipped if already done).
if [ ! -f "state/a6000.nand" ]; then
  if [ ! -x provision/a6kcopy ]; then
    echo "ERROR: provision/a6kcopy missing. Run first: scripts/build-emulator.sh" >&2
    exit 1
  fi
  echo "==> Provisioning the emulated NAND from the local dump…"
  ./provision.sh "${A6K_NAND_DUMP}"
  # Intact copy BEFORE the first boot (a failed boot can wipe the emulated NAND).
  if [ ! -f "state/a6000.nand.pristine" ]; then
    cp --reflink=auto state/a6000.nand state/a6000.nand.pristine
    chmod a-w state/a6000.nand.pristine
    echo "==> Intact copy: state/a6000.nand.pristine (read-only)"
  fi
else
  echo "==> state/a6000.nand already present, provisioning skipped."
  if [ ! -f "state/a6000.nand.pristine" ]; then
    echo "    WARNING: no state/a6000.nand.pristine. The current NAND may already have" >&2
    echo "    booted: for a truly intact copy, provision again into another file" >&2
    echo "    (./provision.sh <dump> state/a6000.nand.pristine)." >&2
  fi
fi

# 2) Launch. Default: guest shell + USB socket for PMCA + QMP socket (camui.py web UI).
#    Overrides: A6K_SHELL_PORT, A6K_USB_ADDR, A6K_QMP=0 (no QMP). Extra args -> run.sh.
SHELL_PORT="${A6K_SHELL_PORT:-46310}"
USB_ADDR="${A6K_USB_ADDR:-127.0.0.1:7643}"
QMP_ARGS=()
if [ "${A6K_QMP:-1}" != "0" ]; then
  rm -f state/qmp.sock
  QMP_ARGS=(-qmp "unix:state/qmp.sock,server=on,wait=off")
fi
# Emulated Wi-Fi (opt-in, A6K_WIFI=1): virtual access point TestAP + forwarding of the app's
# web server (camera port 8080) to 127.0.0.1:${A6K_WEB_PORT:-18080} on the host. Then join
# the camera to TestAP (MENU -> Wireless -> Access Point Set.).
WIFI_ARGS=()
WEB_PORT="${A6K_WEB_PORT:-18080}"
# A6K_WIFI_OPEN=1: open AP (no password) to isolate a WPA2 issue.
# The model's "air" trace (connected to / connect: no such network / EAPOL) goes to stderr.
if [ "${A6K_WIFI:-0}" = "1" ]; then
  if [ "${A6K_WIFI_OPEN:-0}" = "1" ]; then AP_SPEC="ssid=TestAP"; else AP_SPEC="ssid=TestAP,psk=testpass123"; fi
  WIFI_ARGS=(-netdev "user,id=w0,net=192.168.77.0/24,hostfwd=tcp:127.0.0.1:${WEB_PORT}-:8080"
             -global ar6003-sdio.netdev=w0
             -global "ar6003-sdio.aps=${AP_SPEC}"
             -trace "ar6003_air")
fi

echo "==> Launching the emulator"
echo "    guest shell   : python3 tools/a6kshell.py --port ${SHELL_PORT}"
if [ ${#QMP_ARGS[@]} -gt 0 ]; then
  # camui.py WITHOUT --launch: --launch would start a second emulator.
  echo "    camera web UI : python3 tools/camui.py --qmp state/qmp.sock   (http://localhost:8642)"
fi
echo "    PMCA over USB : pmca-console.py info -d socket  (A6K_USB=${USB_ADDR})"
if [ ${#WIFI_ARGS[@]} -gt 0 ]; then
  echo "    emulated Wi-Fi: AP ${AP_SPEC}; app web server -> http://127.0.0.1:${WEB_PORT}/"
fi
echo

exec env A6K_SHELL="${SHELL_PORT}" ./run.sh -M "usb-socket=${USB_ADDR}" ${QMP_ARGS[@]+"${QMP_ARGS[@]}"} ${WIFI_ARGS[@]+"${WIFI_ARGS[@]}"} "$@"
