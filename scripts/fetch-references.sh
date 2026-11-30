#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — fetch-references.sh
# Clone / met à jour les dépôts de référence open-source dans ./references/
# (dossier ignoré par git : voir .gitignore). On NE re-versionne JAMAIS ce
# code tiers ; il sert uniquement à inspecter API, builds, offsets et outils.
# ==========================================================================
set -euo pipefail

# Racine du dépôt (ce script est dans scripts/)
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REF_DIR="${REPO_ROOT}/references"
# Profondeur de clone (0 = complet). Historique court par défaut pour aller vite.
DEPTH="${REF_DEPTH:-1}"

mkdir -p "${REF_DIR}"

# Dépôts de référence vérifiés (owner/repo  [branche]).
# Laisser la branche vide pour utiliser la branche par défaut.
REPOS=(
  # --- Communication USB & déploiement PMCA -----------------------------
  "ma1co/Sony-PMCA-RE"              # USB MSC, updatershell, déchiffrement .dat, déploiement APK
  "masterflai/pmca-re-reloaded"     # Réécriture Rust de PMCA-RE (CLI/desktop)
  # --- Débridage système & Backup.bin / SDK Java ------------------------
  "ma1co/OpenMemories-Tweak"        # Débridage Backup.bin (limite vidéo, NTSC/PAL, langues, dev mode)
  "ma1co/OpenMemories-Framework"    # Framework + wrappers Java API Scalar (com.sony.scalar.*)
  # --- Émulation / banc de test virtuel ---------------------------------
  "ma1co/openmemories-ci"           # Scripts d'émulation QEMU automatisés (firmwares Sony)
  "voxivoid/a6000-qemu"             # Émulateur système A6000 FW 3.21 (LCD web, injection RAM)
  # --- Applications PMCA récentes (inspiration Phases 1 & 2) ------------
  "voxivoid/recipe-lab-sony-pmca"   # Recettes pellicule, QR, Picture Profiles, UI embarquée
  # --- Rétro-ingénierie bas niveau (Phases 2 & 3) -----------------------
  "CliffVale/sony-a6000-firmware-research"  # Déchiffrement FW 3.21, dump nflasha
  "RafalB82/sony-a6000-re"                  # Partitionnement, CRC32, registres DSP, objectif
  "nicolvus/a6000-fw-decomp"                # Décompilation FW (obturateur silencieux) — RAM uniquement
)

echo "==> references/ : ${REF_DIR}"
echo "==> profondeur de clone : ${DEPTH} (export REF_DEPTH=0 pour l'historique complet)"
echo

for entry in "${REPOS[@]}"; do
  slug="${entry%% *}"                       # owner/repo
  branch="$(awk '{print $2}' <<<"${entry}")"  # branche optionnelle
  name="${slug##*/}"
  dest="${REF_DIR}/${name}"
  url="https://github.com/${slug}.git"

  if [ -d "${dest}/.git" ]; then
    echo "--> MAJ   ${slug}"
    git -C "${dest}" fetch --all --prune --quiet || echo "    (fetch échoué, on garde la copie locale)"
    git -C "${dest}" pull --ff-only --quiet 2>/dev/null || echo "    (pull non fast-forward ignoré)"
  else
    echo "--> CLONE ${slug}"
    if [ -n "${branch}" ]; then
      git clone --depth "${DEPTH}" --branch "${branch}" --quiet "${url}" "${dest}"
    elif [ "${DEPTH}" = "0" ]; then
      git clone --quiet "${url}" "${dest}"
    else
      git clone --depth "${DEPTH}" --quiet "${url}" "${dest}"
    fi
  fi
done

echo
echo "==> Terminé. Contenu de references/ :"
ls -1 "${REF_DIR}"
echo
echo "Rappel sécurité : ne jamais flasher d'image firmware tierce. Les offsets/adresses"
echo "servent uniquement à l'injection RAM validée dans a6000-qemu."
