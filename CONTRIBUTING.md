# Contributing to RevA6000mp

Thanks for your interest. The project is public so anyone can read, clone and learn from it. Issues and pull
requests are welcome, but they are reviewed by the maintainer, and anything that touches the camera's firmware is
held to the safety rules below.

## Before you start
- Read [`CLAUDE.md`](CLAUDE.md) (the project rules) and [`docs/safety-protocol.md`](docs/safety-protocol.md).
- Current state and next steps: [`docs/STATUS.md`](docs/STATUS.md).
- Reference repositories are not vendored: fetch them with `scripts/fetch-references.sh`.

## Safety rules (non-negotiable)
- **No risky write to `nflasha`** or any critical partition. Low-level hooks must be **volatile in RAM**.
- **Validate in `a6000-qemu` first**, then on a camera you own, with a backup.
- Custom firmware follows the [gated policy](docs/firmware-policy.md). Never touch the bootloader, the Darwin
  microcode, the partition table or the factory updater.
- Out of scope (hardware limits): 4K, 10-bit, mechanical IBIS, touch.

## Never commit
NAND dumps (`*.bin`, `nflasha*`, `Backup.bin`), decrypted or extracted Sony firmware, photos and videos
(`.ARW`, `.JPG` from a camera, `.MP4`), keys, keystores, `.env` files, or any personal data (serial numbers, Wi-Fi
settings…). `.gitignore` covers these, but please check your diff.

## Code
- English for code, comments, logs, tests, docs and commit messages.
- User-facing text in the app goes through `pmca-app/src/com/reva6000mp/web/I18n.java`, in English **and** French.
- The app targets Android 2.3 (Java 6 level APIs, no Gradle). Keep the pure-Java cores (`web/`, `photo/`,
  `monitor/`, `sync/`…) free of `android.*` so they stay testable off-camera.
- Reuse before rewriting: Picture Profiles and film recipes belong to recipe-lab, system unlocking to
  OpenMemories-Tweak.
- Every offset or register in `reverse-engineering-notes/` states its source and its validation status.

## Tests
```bash
bash pmca-app/tests/run-tests.sh
```
```bash
python3 scripts/fw-build/test_policy.py
```
CI (`.github/workflows/tests.yml`) runs the core tests, the firmware policy guard, the simulator-fix tests, the
ExifTool cross-check and an APK build. A pull request should keep both jobs (`core-tests`, `apk-build`) green.

## Pull requests
- One topic per pull request, with a short description of what changed and how it was tested (unit tests,
  emulator, real camera).
- Say plainly what is **measured** and what is **assumed**.
- Hardware results are welcome. Describe them, but never attach dumps or personal photos.

## Licence
GPLv3 (see [`LICENSE`](LICENSE) and [`CREDITS.md`](CREDITS.md)). By contributing you agree that your contribution
is released under the same licence.
