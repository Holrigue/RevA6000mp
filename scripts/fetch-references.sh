#!/usr/bin/env bash
# ==========================================================================
# RevA6000mp — fetch-references.sh
# Clones / updates the open-source reference repositories into ./references/
# (ignored by git: see .gitignore). This third-party code is NEVER re-committed;
# it is only used to inspect APIs, builds, offsets and tools.
# ==========================================================================
set -euo pipefail

# Repository root (this script lives in scripts/)
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REF_DIR="${REPO_ROOT}/references"
# Clone depth (0 = full). Short history by default, for speed.
DEPTH="${REF_DEPTH:-1}"

mkdir -p "${REF_DIR}"

# Verified reference repositories (owner/repo  [branch]).
# Leave the branch empty to use the default branch.
REPOS=(
  # --- USB communication & PMCA deployment ------------------------------
  "ma1co/Sony-PMCA-RE"              # USB MSC, updatershell, .dat decryption, APK deployment
  "masterflai/pmca-re-reloaded"     # Rust rewrite of PMCA-RE (CLI/desktop)
  # --- System unlocking & Backup.bin / Java SDK -------------------------
  "ma1co/OpenMemories-Tweak"        # Backup.bin unlocking (video limit, NTSC/PAL, languages, dev mode)
  "ma1co/OpenMemories-Framework"    # Framework + Java wrappers for the Scalar API (com.sony.scalar.*)
  # --- Emulation / virtual test bench -----------------------------------
  "ma1co/openmemories-ci"           # Automated QEMU emulation scripts (Sony firmwares)
  "voxivoid/a6000-qemu"             # A6000 FW 3.21 system emulator (web LCD, RAM injection)
  # --- Recent PMCA apps (inspiration for Phases 1 & 2) ------------------
  "voxivoid/recipe-lab-sony-pmca"   # Film recipes, QR, Picture Profiles, on-camera UI
  # --- Low-level reverse engineering (Phases 2 & 3) ---------------------
  "CliffVale/sony-a6000-firmware-research"  # FW 3.21 decryption, nflasha dump
  "RafalB82/sony-a6000-re"                  # Partitioning, CRC32, DSP registers, lens
  "nicolvus/a6000-fw-decomp"                # FW decompilation (silent shutter) — RAM only
)

echo "==> references/: ${REF_DIR}"
echo "==> clone depth: ${DEPTH} (export REF_DEPTH=0 for full history)"
echo

for entry in "${REPOS[@]}"; do
  slug="${entry%% *}"                       # owner/repo
  branch="$(awk '{print $2}' <<<"${entry}")"  # optional branch
  name="${slug##*/}"
  dest="${REF_DIR}/${name}"
  url="https://github.com/${slug}.git"

  if [ -d "${dest}/.git" ]; then
    echo "--> UPDATE ${slug}"
    git -C "${dest}" fetch --all --prune --quiet || echo "    (fetch failed, keeping the local copy)"
    git -C "${dest}" pull --ff-only --quiet 2>/dev/null || echo "    (non-fast-forward pull ignored)"
  else
    echo "--> CLONE  ${slug}"
    # git refuses --depth 0: DEPTH=0 = full history (no --depth).
    args=(clone --quiet)
    [ "${DEPTH}" != "0" ] && args+=(--depth "${DEPTH}")
    [ -n "${branch}" ] && args+=(--branch "${branch}")
    git "${args[@]}" "${url}" "${dest}"
  fi
done

echo
echo "==> Done. Contents of references/:"
ls -1 "${REF_DIR}"
echo
echo "Safety reminder: never flash a third-party firmware image. Offsets/addresses are"
echo "only used for RAM injection validated in a6000-qemu."
