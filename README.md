# RevA6000mp

A complete and **safe** software mod for the **Sony A6000 (ILCE-6000, firmware v3.21)**.

**Hybrid** approach: an Android app deployed through Sony-PMCA + **volatile RAM** memory
injection / dynamic hooks. Hardware safety comes first: **zero risky writes** to the
critical NAND partition `nflasha`, to avoid any irreversible *brick*.

> ⚠️ **Reverse-engineering project for research and personal use.** Any low-level change
> is first validated in the `a6000-qemu` emulator and stays **100 % reversible**
> (volatile in RAM, undone by removing the battery).

The app and its web interface default to **English**, with **French** available as an option
(EN · FR switch on the web pages; the camera screen follows the camera's language).

## Preview

| Web interface (desktop) | Web interface (phone) |
|---|---|
| ![Gallery](docs/assets/captures/app-web-desktop-3-selection.jpg) | ![Remote](docs/assets/captures/app-web-phone-4-remote.jpg) |

### On the camera screen: new menu and quick Fn (app, built)

A modern menu that replaces Sony's maze, **inside the app** with no firmware change. It is driven by the
camera buttons and the control wheel, on a pure black background. Settings changed here last while the app is open.
**Tried on a real A6000:** settings are written in P/A/S/M (on Auto, Sony locks most of them and the app says
"Wrong photo mode"), and the shutter button takes a photo from the app.

![App menu: vertical rail, settings list, value panel](docs/assets/captures/app-menu-1-shooting.jpg)

The **quick Fn** screen has 12 tiles over the camera's **live view** (seen on the A6000). It shares the menu
values. Orange dots mark the RevA6000mp tiles that are still to come.

![Quick Fn: 6 × 2 tiles, value bar](docs/assets/captures/app-fn-1-iso.jpg)

**Live histogram (to measure on the camera).** The A6000 gives an app no live-view pixels as far as we know, so
zebras and peaking cannot be computed yet. Sony's own preview analysis carries an R/G/B/Y histogram: if the camera
sends it, quick Fn draws it over the live view with a clipping warning. The render below uses simulated data.

![Quick Fn with the camera histogram and clipping warning (simulated data)](docs/assets/captures/app-fn-3-histogram.jpg)

| Running in the `a6000-qemu` emulator: menu | Running in the `a6000-qemu` emulator: quick Fn |
|---|---|
| ![Menu in the emulator](docs/assets/captures/emu-app-menu.jpg) | ![Quick Fn in the emulator](docs/assets/captures/emu-app-fn.jpg) |

The top images are drawn by the app's real renderer. The bottom ones are screenshots of the app running in the
emulator, stretched to 16:9 like the camera screen; each one shows a setting written to the emulated camera and
read back.

### Firmware preview (planned, mockups)

The optional firmware path changes **one thing per package**, with a prepared way back to Sony every time.
These are drawings of the plan, not camera screenshots.

![Firmware roadmap](docs/assets/captures/mockup-fw-roadmap.jpg)

First visible change, package "A": the native menus keep their layout, text and icons; only the colors change.

![Native menu colors, before and after](docs/assets/captures/mockup-fw-colors.jpg)

How a package reaches a camera (gates G0 → G3):

![Gated firmware policy](docs/assets/captures/mockup-fw-gates.jpg)

All visuals, screenshots and mockups: [`docs/assets/captures/`](docs/assets/captures/README.md).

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

Custom firmware packages are a **separate, optional** research path, gated and not distributed with the app
([`docs/firmware-policy.md`](docs/firmware-policy.md)).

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
