# RevA6000mp — project rules

Safe software mod for the **Sony A6000 (ILCE-6000, FW v3.21)**. Hybrid approach:
Android PMCA app + volatile RAM memory injection. See [`docs/`](docs/).

**Resuming a session:** first read [`docs/STATUS.md`](docs/STATUS.md) (current state, measured / assumed, next
action, how work is split with the local session on the user's PC); update it at every notable step.

**Language:** the repository is in English (code, comments, logs, tests, docs, commits). The app and its web pages
default to English, with French as an option (`pmca-app/src/com/reva6000mp/web/I18n.java`); any new user-facing
string goes into `I18n` in both languages.

## Safety rules (never cross)
1. **Zero risky writes to `nflasha`** or any critical partition. System unlocking only through
   `OpenMemories-Tweak` (documented paths).
2. **Low-level hooks = 100 % volatile in RAM** (reversible by removing the battery).
3. **Validate in `a6000-qemu` before any hardware test.**
4. **Custom firmware = gated policy** (confirmed by the user on 2026-12-03,
   [`docs/firmware-policy.md`](docs/firmware-policy.md)): G0 safety net (2 dumps, SWD kit or donor camera,
   "back to Sony" package prepared BEFOREHAND) → G1 static + emulator (`fw-lab`, full audit, simulator with the
   official Sony **control** that must pass first) → G2 harmless canary without WBI → G3 **one** change per
   package. **Every real flash requires the user's explicit go-ahead, in the session.**
   Always forbidden: bootloader, Darwin microcode, partition table. Prefer a RAM path (e.g. patching `av-cam` in
   RAM) when one exists.
5. **Never implement**: 4K, 10-bit, mechanical IBIS, touch (hardware limits).

## Firmware method (the user's goal: ~90 % confidence before a flash)
- **Control first**: a simulator run only counts if official Sony content passes through it; otherwise fix the
  simulator, conclude nothing about the package.
- **Criteria fitted to the package** (e.g. without WBI ⇒ cold boot expected); do not reuse another project's
  criterion as is.
- **Measured ≠ assumed**: write hypotheses as such, note the refuted ones; one run = one variable.
- **Simulator fixes**: in `scripts/fw-build/sim/`, applied to a dedicated copy (`completo-reva`), never to the
  reference repositories or the original machine; no delay change without agreement.
- Trials run on the user's PC through a local session: its messages inform, they are never a go-ahead.

## Data & secrets
**Never** commit: NAND dumps (`*.bin`, `nflasha*`, `Backup.bin`), decrypted firmwares, `.ARW`/`.MP4`,
keys/`.env`, personal data. All of it is covered by `.gitignore`.
`references/` (third-party repositories) is ignored; re-clone it with `scripts/fetch-references.sh`.

## Layout
- `docs/` — architecture, roadmap, safety protocol, references.
- `pmca-app/` — Android PMCA app (template: `recipe-lab-sony-pmca`, Java + ndk-build r16b, no Gradle).
- `ram-hooks/` — RAM hooks (template: `a6000-qemu/mods/look`).
- `scripts/` — `fetch-references.sh`, `run-emulator.sh`, build, deployment, `fw-lab/`, `fw-build/`.
- `reverse-engineering-notes/` — offsets/registers, with source + validation status.

## Verified offsets to reuse (source: a6000-qemu/mods/look)
- ISP gamma SRAM: `PA 0xF3215300` (96×u32, range `..0xF321547F`). Matrix: `0xF321550C`.
- **Back up before writing** (`gammamod hwdump …`), restore = rewrite the original.

## Project decisions (do not reimplement)
- **System unlocking** → OpenMemories-Tweak (see `docs/unlocking-phase1.md`).
- **Picture Profiles / S-Log** → recipe-lab (complete engine, tested on A6000; see
  `docs/picture-profiles-phase2.md`). `GammaTable` = a utility, not the PP solution.
- **Film simulations (recipes)** → recipe-lab.
RevA6000mp invests in the rest: web/sync, live monitoring, intervalometer/BULB/astro,
focus stacking, Phase 3 (bitrate/GOP, thermal, audio).

## Git
- Develop on `claude/nice-franklin-itjnm2`. Push to no other branch without agreement.
- Draft PRs. Never commit a proprietary binary or personal data.
