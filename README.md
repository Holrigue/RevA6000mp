# RevA6000mp

A complete and **safe** software mod for the **Sony A6000 (ILCE-6000, firmware v3.21)**.

**Hybrid** approach: an Android app deployed through Sony-PMCA + **volatile RAM** memory
injection / dynamic hooks. Hardware safety comes first: **zero risky writes** to the
critical NAND partition `nflasha`, to avoid any irreversible *brick*.

> ⚠️ **Reverse-engineering project for research and personal use.** Any low-level change
> is first validated in the `a6000-qemu` emulator and stays **100 % reversible**
> (volatile in RAM, undone by removing the battery).

## What the app does today

No custom firmware needed: one PlayMemories camera app, installed over USB.

- **A new menu on the camera screen.** A vertical rail, a settings list and a value panel, plus "My menu"
  favourites, on a pure black background. It is driven by the camera buttons and the control wheel and replaces
  Sony's maze for the settings an app can reach. Settings last while the app is open; on Auto, Sony locks most
  of them and the app says so.
- **Quick Fn over the live view.** 12 tiles over the camera image (ISO, EV, AF, white balance, style,
  bracketing…). The shutter button takes a photo from the app.
- **Live histogram** *(to measure on the camera)*. Drawn from the camera's own preview analysis, with a clipping
  warning.
- **Web remote and gallery from a phone.** PIN login, photo, intervalometer, bracketing and focus stacking. The
  RAW + JPEG gallery has bulk ZIP download.
- **Languages.** English by default, French as an option. The camera screen follows the camera's language.

| Camera menu | Quick Fn over the live view | Web remote |
|:---:|:---:|:---:|
| <img src="docs/assets/captures/app-menu-1-shooting.jpg" width="300" alt="App menu: rail, list, value panel"> | <img src="docs/assets/captures/app-fn-1-iso.jpg" width="300" alt="Quick Fn: 6 × 2 tiles"> | <img src="docs/assets/captures/app-web-desktop-4-remote.jpg" width="300" alt="Web remote"> |

<sub>The camera screens are drawn by the app's real renderer (the live view is stood in by a gradient); the web page
is the app's real code serving a fake card. More (histogram, emulator captures, French, desktop web): [`docs/assets/captures/`](docs/assets/captures/README.md).</sub>

## Install the app

**The app works on the stock Sony firmware 3.21. No custom firmware is needed**, and installing it writes
nothing to `nflasha`. It installs over USB with Sony-PMCA-RE and is removed from the camera's Application
Management, like any PlayMemories Camera App.

1. Download `RevA6000mp-<version>.apk` from [Releases](https://github.com/Holrigue/RevA6000mp/releases).
2. Camera in USB **Mass Storage** mode, then: `pmca-console install -f RevA6000mp-<version>.apk`.

Full guide (download check, update, uninstall): [`docs/install-app.md`](docs/install-app.md).

**Other cameras:** tested on the A6000. The A5000, A5100, A6300 and A6500 share its platform and should run the
app too, but are not tested yet; reports are welcome
([compatibility table](docs/install-app.md#compatible-cameras)). The A6100, A6400, A6600 and A6700 cannot run
camera apps. The RAM tools and firmware packages are for the A6000 only.

**What has been checked on a real A6000 so far** (releases stay *beta* until the second row is measured):

| Status | Features |
|---|---|
| ✅ Validated on the camera | bracketing, remote control (web), intervalometer, camera-screen menu and quick Fn (settings written in P/A/S/M), shutter button in the app, live view at launch |
| 🔬 Works in tests and the emulator, to validate on the camera | live view back after a photo, live histogram from the camera, focus stacking, BULB > 30 s, shutter count, FTP sync + NTP, monitoring overlays, web gallery / ZIP download / RAW previews, diagnostic page |

## Optional firmware path

Custom firmware packages are a **separate, optional** research path, gated and not distributed with the app
([`docs/firmware-policy.md`](docs/firmware-policy.md)). Each package makes one change and has a prepared way back
to Sony. Every real flash needs the owner's explicit go-ahead; nothing has been flashed yet.

<img src="docs/assets/captures/mockup-fw-roadmap.jpg" width="640" alt="Firmware roadmap (mockup)">

<sub>Mockup of the plan, not a camera screenshot. How a package reaches a camera (gates G0 → G3):
[mockup](docs/assets/captures/mockup-fw-gates.jpg).</sub>

## Layout

| Folder | Role |
|---|---|
| `docs/` | Architecture, roadmap, validation protocol, safety notes. Resume point: [`docs/STATUS.md`](docs/STATUS.md). |
| `pmca-app/` | Android PMCA app (Phase 1 + Phase 2 overlays). |
| `ram-hooks/` | Volatile memory hooks (Phases 2 & 3), validated in `a6000-qemu`. |
| `scripts/` | Build, emulation, PMCA deployment, firmware lab/builder, fetching the references. |
| `reverse-engineering-notes/` | Static analysis of FW v3.21, offsets, DSP registers. |
| `references/` | *(ignored by git)* source repositories cloned locally. |

## Roadmap (by priority / feasibility)

- **Phase 1 — Very high feasibility**: native software unlocking (29 min video limit,
  NTSC/PAL, languages, ADB/Telnet), photo tools (film recipes, intervalometer/astro,
  focus stacking), embedded web server (RAW/JPEG), FTP/SMB/NTP. *Without modifying the firmware.*
- **Phase 2 — High feasibility**: hidden Picture Profiles (S-Log2, Cine4), Rec.709
  preview LUT, monitoring (histogram, zebras, false color, waveform), focus aids,
  cinema guides / virtual horizon / anamorphic desqueeze.
- **Phase 3 — Medium feasibility**: 80–100 Mbps bitrate, short GOP, NR/sharpening off,
  silent electronic shutter, thermal thresholds, manual audio gain, clean HDMI.
- **Phase 4 — Experimental**: menu redesign / remappable `Fn` launcher.

Full details: [`docs/roadmap.md`](docs/roadmap.md).

## Strict hardware constraints
**Never** attempt: 4K, 10-bit, mechanical IBIS, touch support (physical limits of the
sensor / BIONZ X bus).

**Mandatory validation protocol**: any low-level or RAM change → validated first in
`a6000-qemu` (the user's local NAND dump), then volatile in RAM. Custom firmware follows the
[gated policy](docs/firmware-policy.md); every real flash needs the owner's explicit go-ahead.

## Reference repositories
Cloned into `references/` (ignored by git) — see [`docs/references.md`](docs/references.md).
Notably: `ma1co/Sony-PMCA-RE`, `ma1co/openmemories-ci`, `voxivoid/a6000-qemu`,
`voxivoid/recipe-lab-sony-pmca`, `CliffVale/sony-a6000-firmware-research`,
`RafalB82/sony-a6000-re`, `masterflai/pmca-re-reloaded`.

## Contributing
See [`CONTRIBUTING.md`](CONTRIBUTING.md).

## Data safety
No proprietary Sony binary, NAND dump (`*.bin`, `nflasha*`) or personal data may ever be
committed — see [`.gitignore`](.gitignore).
