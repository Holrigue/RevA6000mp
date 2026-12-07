# Custom firmware — "gated" policy (IN FORCE)

> **Status: in force since 2026-12-03**, confirmed directly by the user. It replaces the
> former rule 4 ("never flash"). See `CLAUDE.md` rule 4 and `docs/safety-protocol.md`.
> Next step: G0 (safety net), then G1.

## Current facts (a6000-fw-decomp: g11 §11-13, g22-cfw-arnes-vs-camara, capture e26-r48/r49, e25-04)
- The "6/6 failures" are dated: the cause was **resuming the WBI** (`nflasha5`) with Sony's
  `/usr` table and caches. Packages **without** the `nflasha5` member (3.52, 3.53) booted on a
  real A6000, cold (BootMode 1). 3.38 (av-cam modified in `nflasha3`, TPZL table unchanged)
  booted too.
- The "3.25" brick came from a wrong TPZL alignment, which `hardware_violations()` now prevents.
- **Recovery** when a package installs but does not boot: **no button or USB fallback**.
  The only proven path (R49) requires **opening the camera**:
  - solder SWCLK/SWDIO to the BIONZ-side pads of R4911/R4912, plus GND;
  - use an RP2040 probe (debugprobe) with OpenOCD and halt the processor in Loader3;
  - force "chk updater" r0=0 (BootMode 3);
  - the factory updater (`nflasha1`) then installs a package with Sony content over USB.
- Versions only go **one way**: the updater only accepts a strictly higher version.
  Going back to stock requires a "Sony content, higher version" package prepared in advance.
- The emulator does **not** validate video recording (g79/E2E-15: no emulated encoder). A
  bitrate change can only be verified on the real camera.

## Gates
| Gate | Contents | Condition to move on |
|---|---|---|
| **G0 safety net** | 2 verified dumps (✅ done); recovery kit (SWD probe + soldering ability) **or** preferably a second-hand **donor camera** for the first flashes; for each experimental package, a "back to Sony" package (higher version, Sony content, audited) prepared **beforehand** | explicit agreement from the user |
| **G1 static + emulator** | static research; cold boot of each package in a6000-qemu (`fw-lab`); 25/25 audit (`audit_package` from a6000-fw-decomp); installation simulated by the dump's updater (`fwbuild.py g1 --temoin`): the official Sony **control** passes first, then experimental and return according to the criteria in `fw-build.md` | all green |
| **G2 real canary** | first real flash = a **harmless** change (text/html in `/usr`), **without WBI**: proves flash + boot + return package on the user's camera | boot OK **and** Sony return OK |
| **G3 functional** | **one single change per package**, with the user's explicit go-ahead **for each flash** | — |

G0 kit and pre-flash checklist: [`g0-swd-kit.md`](g0-swd-kit.md).
G1 tooling: [`fw-build.md`](fw-build.md) (experimental + return pair, `policy.py` guard, simulator).

Always forbidden, whatever the gate: bootloader (`loader_sum`/`pformat`), Darwin microcode,
partition table.

## Alternative to study BEFORE any flash: bitrate through a RAM patch
The H.264 encoder configuration lives in **`av-cam.bin`** (`nflasha3`):
- `ExCodecEncMp4::SetSeqPrmMp4Core` (sequence parameters);
- `GetFixQpVal`, `SetParamActEncMp4Core`, `BeginEncPrmMp4Core` (`ExcoCmd` commands to the
  MCAVC hardware encoder);
- and probably their AVCHD equivalents.

`av-cam.bin` is **loaded into RAM at boot** (PA `0x83541000`). recipe-lab already patches
functions there **in RAM**, volatile, validated on the user's camera, with a byte-signature
guard. If the bitrate is a computed field or a constant in these functions, a **RAM patch
reversible by removing the battery** could be enough. That would comply with the current
rule 4, with no brick risk. To be investigated first (static, then emulator for the
configuration part, then camera).
