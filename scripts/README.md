# scripts/

Tools and automation scripts: fetching/updating the reference repositories in
`/references`, building the PMCA app, launching the `a6000-qemu` emulator,
deployment through PMCA, and validation utilities.

## Contents
- `fetch-references.sh` — clones/updates the source repositories in `/references` (ignored by git).
- `build-emulator.sh` — pre-builds the a6000-qemu QEMU binary (no dump needed).
- `run-emulator.sh` — launches `a6000-qemu` with the local NAND dump (`$A6K_NAND_DUMP`).
- `deploy-app.sh` — installs a PMCA APK through Sony-PMCA-RE (`-f <apk>`, or `-i` to pick
  from the list, e.g. OpenMemories-Tweak). APK build: `pmca-app/build.sh`.
- `fw-lab/` — emulator-only firmware test bench (modifies a COPY of the dump).
- `fw-build/` — offline package builder, policy guard and G1 simulator driver.

> Scripts must never embed a proprietary binary or personal data. Paths to NAND dumps
> are passed as arguments/environment variables, never hard-coded.

## `captures/`
JPEG screenshots of the app's web interface (fake card, simulated camera) and rendering of the
mockups: `scripts/captures/run.sh` (add `LANG_UI=fr` for the French option) and
`node scripts/captures/capture-mockups.js docs/assets/captures`. Output in `docs/assets/captures/`.
