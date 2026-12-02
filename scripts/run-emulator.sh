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

cd "${QEMU_DIR}"

# Le dump n'est requis que pour le premier provisioning (state/a6000.nand absent).
if [ ! -f "state/a6000.nand" ]; then
  : "${A6K_NAND_DUMP:?Définis A6K_NAND_DUMP vers le dump NAND de TON boîtier (ex: ~/dumps/nflasha.bin). Il ne sera ni copié ni committé dans le dépôt.}"
  if [ ! -f "${A6K_NAND_DUMP}" ]; then
    echo "ERREUR : dump NAND introuvable : ${A6K_NAND_DUMP}" >&2
    exit 1
  fi
fi

# 1) Provisionner la NAND émulée à partir du dump (idempotent : saute si déjà fait).
if [ ! -f "state/a6000.nand" ]; then
  if [ ! -x provision/a6kcopy ]; then
    echo "ERREUR : provision/a6kcopy absent. Lance d'abord : scripts/build-emulator.sh" >&2
    exit 1
  fi
  echo "==> Provisioning de la NAND émulée depuis le dump local…"
  ./provision.sh "${A6K_NAND_DUMP}"
  # Copie intacte AVANT le premier boot (un boot raté peut effacer la NAND émulée).
  if [ ! -f "state/a6000.nand.pristine" ]; then
    cp --reflink=auto state/a6000.nand state/a6000.nand.pristine
    chmod a-w state/a6000.nand.pristine
    echo "==> Copie intacte : state/a6000.nand.pristine (lecture seule)"
  fi
else
  echo "==> state/a6000.nand déjà présent, provisioning sauté."
  if [ ! -f "state/a6000.nand.pristine" ]; then
    echo "    ATTENTION : pas de state/a6000.nand.pristine. La NAND actuelle a peut-être déjà" >&2
    echo "    démarré : pour une copie vraiment intacte, refais un provisioning dans un autre" >&2
    echo "    fichier (./provision.sh <dump> state/a6000.nand.pristine)." >&2
  fi
fi

# 2) Lancer. Par défaut : shell invité + USB socket pour PMCA + socket QMP (UI web camui.py).
#    Surcharges : A6K_SHELL_PORT, A6K_USB_ADDR, A6K_QMP=0 (pas de QMP). Args en plus -> run.sh.
SHELL_PORT="${A6K_SHELL_PORT:-46310}"
USB_ADDR="${A6K_USB_ADDR:-127.0.0.1:7643}"
QMP_ARGS=()
if [ "${A6K_QMP:-1}" != "0" ]; then
  rm -f state/qmp.sock
  QMP_ARGS=(-qmp "unix:state/qmp.sock,server=on,wait=off")
fi
# Wi-Fi émulé (opt-in, A6K_WIFI=1) : point d'accès virtuel TestAP + redirection du serveur web
# de l'app (port 8080 du boîtier) vers 127.0.0.1:${A6K_WEB_PORT:-18080} sur l'hôte. Il faut
# ensuite associer le boîtier à TestAP (MENU -> Sans fil -> Réglage point d'accès).
WIFI_ARGS=()
WEB_PORT="${A6K_WEB_PORT:-18080}"
# A6K_WIFI_OPEN=1 : AP ouvert (sans mot de passe) pour isoler un souci de WPA2.
# Trace « air » du modèle (connected to / connect: no such network / EAPOL) sur stderr.
if [ "${A6K_WIFI:-0}" = "1" ]; then
  if [ "${A6K_WIFI_OPEN:-0}" = "1" ]; then AP_SPEC="ssid=TestAP"; else AP_SPEC="ssid=TestAP,psk=testpass123"; fi
  WIFI_ARGS=(-netdev "user,id=w0,net=192.168.77.0/24,hostfwd=tcp:127.0.0.1:${WEB_PORT}-:8080"
             -global ar6003-sdio.netdev=w0
             -global "ar6003-sdio.aps=${AP_SPEC}"
             -trace "ar6003_air")
fi

echo "==> Lancement de l'émulateur"
echo "    shell invité  : python3 tools/a6kshell.py --port ${SHELL_PORT}"
if [ ${#QMP_ARGS[@]} -gt 0 ]; then
  # camui.py SANS --launch : --launch démarrerait un second émulateur.
  echo "    UI web caméra : python3 tools/camui.py --qmp state/qmp.sock   (http://localhost:8642)"
fi
echo "    PMCA via USB  : pmca-console.py info -d socket  (A6K_USB=${USB_ADDR})"
if [ ${#WIFI_ARGS[@]} -gt 0 ]; then
  echo "    Wi-Fi émulé   : AP ${AP_SPEC} ; serveur web de l'app -> http://127.0.0.1:${WEB_PORT}/"
fi
echo

exec env A6K_SHELL="${SHELL_PORT}" ./run.sh -M "usb-socket=${USB_ADDR}" ${QMP_ARGS[@]+"${QMP_ARGS[@]}"} ${WIFI_ARGS[@]+"${WIFI_ARGS[@]}"} "$@"
