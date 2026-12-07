#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — deploy-app.sh
# Installs a PMCA APK on the A6000 through Sony-PMCA-RE (App Installer mode,
# USB Mass Storage driver — no special driver needed).
#
#   scripts/deploy-app.sh                      # installs pmca-app/out/apk/RevA6000mp.apk
#   scripts/deploy-app.sh path/to/app.apk      # installs a specific APK
#   scripts/deploy-app.sh -i                   # pick an app from the list (e.g. OpenMemories-Tweak)
#
# Prerequisites (on the deployment PC):
#   - References fetched: scripts/fetch-references.sh
#   - PMCA-RE dependencies: pip install -r references/Sony-PMCA-RE/requirements.txt
#   - Camera plugged in over USB, powered on, showing "USB Mode: Mass Storage".
# This script writes NOTHING to nflasha; app installation uses the documented PMCA
# channel (reversible: uninstall through "Application Management").
# ==========================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PMCA_DIR="${REPO_ROOT}/references/Sony-PMCA-RE"
DEFAULT_APK="${REPO_ROOT}/pmca-app/out/apk/RevA6000mp.apk"

if [ ! -d "${PMCA_DIR}" ]; then
  echo "ERROR: ${PMCA_DIR} missing. Run first: scripts/fetch-references.sh" >&2
  exit 1
fi

# Checks PMCA-RE's crypto dependency without installing it automatically.
if ! python3 -c "import Cryptodome" >/dev/null 2>&1 && ! python3 -c "import Crypto" >/dev/null 2>&1; then
  echo "ERROR: Sony-PMCA-RE dependencies missing." >&2
  echo "  pip install -r ${PMCA_DIR}/requirements.txt" >&2
  exit 1
fi

cd "${PMCA_DIR}"

if [ "${1:-}" = "-i" ]; then
  echo "==> Interactive selection of an app to install (PMCA list)…"
  exec python3 pmca-console.py install -i
fi

APK="${1:-$DEFAULT_APK}"
if [ ! -f "${APK}" ]; then
  echo "ERROR: APK not found: ${APK}" >&2
  echo "Build it first: (cd ${REPO_ROOT}/pmca-app && ./build.sh)" >&2
  exit 1
fi

echo "==> Installing ${APK} on the camera (USB Mass Storage)…"
exec python3 pmca-console.py install -f "${APK}"
