#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — deploy-app.sh
# Installe un APK PMCA sur le boîtier A6000 via Sony-PMCA-RE (mode App Installer,
# pilote USB Mass Storage — aucun pilote spécial requis).
#
#   scripts/deploy-app.sh                      # installe pmca-app/out/apk/RevA6000mp.apk
#   scripts/deploy-app.sh chemin/vers/app.apk  # installe un APK précis
#   scripts/deploy-app.sh -i                   # choisir une app dans la liste (ex. OpenMemories-Tweak)
#
# Prérequis (côté PC de déploiement) :
#   - Dépôts récupérés : scripts/fetch-references.sh
#   - Dépendances PMCA-RE : pip install -r references/Sony-PMCA-RE/requirements.txt
#   - Boîtier branché en USB, allumé, écran « USB Mode : Mass Storage ».
# Ce script n'écrit RIEN sur nflasha ; l'installation d'app passe par le canal
# PMCA documenté (réversible : désinstallation via « Application Management »).
# ==========================================================================
set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
PMCA_DIR="${REPO_ROOT}/references/Sony-PMCA-RE"
DEFAULT_APK="${REPO_ROOT}/pmca-app/out/apk/RevA6000mp.apk"

if [ ! -d "${PMCA_DIR}" ]; then
  echo "ERREUR : ${PMCA_DIR} absent. Lance d'abord : scripts/fetch-references.sh" >&2
  exit 1
fi

# Vérifie la dépendance de chiffrement de PMCA-RE sans l'installer d'office.
if ! python3 -c "import Cryptodome" >/dev/null 2>&1 && ! python3 -c "import Crypto" >/dev/null 2>&1; then
  echo "ERREUR : dépendances Sony-PMCA-RE manquantes." >&2
  echo "  pip install -r ${PMCA_DIR}/requirements.txt" >&2
  exit 1
fi

cd "${PMCA_DIR}"

if [ "${1:-}" = "-i" ]; then
  echo "==> Sélection interactive d'une app à installer (liste PMCA)…"
  exec python3 pmca-console.py install -i
fi

APK="${1:-$DEFAULT_APK}"
if [ ! -f "${APK}" ]; then
  echo "ERREUR : APK introuvable : ${APK}" >&2
  echo "Construis-le d'abord : (cd ${REPO_ROOT}/pmca-app && ./build.sh)" >&2
  exit 1
fi

echo "==> Installation de ${APK} sur le boîtier (USB Mass Storage)…"
exec python3 pmca-console.py install -f "${APK}"
