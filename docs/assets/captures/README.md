# Project visuals

Four kinds of images, always labelled:
- **Screenshots** of the app's web interface: the app's real Java code (`WebServer`, `HtmlUi`, `RemoteJobs`) serves
  a **fake** SD card (synthetic landscapes, no real photo); the camera is simulated. Regenerate with
  `scripts/captures/run.sh` (`LANG_UI=fr scripts/captures/run.sh` for the French option).
- **Renders** of the camera-screen menu (`app-menu-*`, `app-fn-*`): the app's real renderer (`com.reva6000mp.menu`)
  drawn on the PC in 16:9 with values the emulator gave. In quick Fn renders, a grey-to-sand gradient stands in for the camera's
  live view. Regenerate with
  `pmca-app/tools/render-menu.sh <folder> [en|fr]` (PNG), then convert to JPEG.
- **Emulator screenshots** (`emu-*`): the app running in `a6000-qemu`. They are captured at 640 × 480 and
  stretched to 16:9 like the camera screen. Not a real camera.
- **Mockups** of what is planned (firmware): these are **not** camera screenshots.
  HTML sources in `scripts/captures/mockups/`, rendered with `node scripts/captures/capture-mockups.js docs/assets/captures`.

No photo of a real camera screen yet. The menu has been tried on a real A6000 (2026-12-07); these images still
come from the renderer and the emulator.

## App: web interface (phone and desktop)

English is the default; French is one click away (EN · FR switch, or the browser language).

| Screen | Phone | Desktop |
|---|---|---|
| PIN login (shown on the camera) | <img src="app-web-phone-1-login.jpg" width="160"> | <img src="app-web-desktop-1-login.jpg" width="380"> |
| RAW + JPEG gallery | <img src="app-web-phone-2-gallery.jpg" width="160"> | <img src="app-web-desktop-2-gallery.jpg" width="380"> |
| Selection and bulk download (ZIP) | <img src="app-web-phone-3-selection.jpg" width="160"> | <img src="app-web-desktop-3-selection.jpg" width="380"> |
| Remote: photo, intervalometer, focus stacking, bracketing | <img src="app-web-phone-4-remote.jpg" width="160"> | <img src="app-web-desktop-4-remote.jpg" width="380"> |
| Series running, with stop | <img src="app-web-phone-5-series-running.jpg" width="160"> | <img src="app-web-desktop-5-series-running.jpg" width="380"> |

### French option

| Screen | Phone | Desktop |
|---|---|---|
| Login | <img src="app-web-fr-phone-1-login.jpg" width="160"> | <img src="app-web-fr-desktop-1-login.jpg" width="380"> |
| Gallery | <img src="app-web-fr-phone-2-gallery.jpg" width="160"> | <img src="app-web-fr-desktop-2-gallery.jpg" width="380"> |
| Remote | <img src="app-web-fr-phone-4-remote.jpg" width="160"> | <img src="app-web-fr-desktop-4-remote.jpg" width="380"> |

## App: camera-screen menu and quick Fn (built 2026-12-07)

The validated mockup, inside the app with no firmware change. Camera buttons: ◀▶▲ open the menu and ▼ opens
quick Fn (so does the Fn key); the control wheel walks the menu. Settings are runtime parameters that last while
the app is open. Details: [`../../app-menu-settings.md`](../../app-menu-settings.md) §6.

| Screen | Render (16:9) |
|---|---|
| Menu: rail, list, value panel (carousel) | <img src="app-menu-1-shooting.jpg" width="380"> |
| ISO, long list | <img src="app-menu-2-iso.jpg" width="380"> |
| Metering, short list (pills) | <img src="app-menu-3-metering.jpg" width="380"> |
| My menu (favourites) | <img src="app-menu-4-my-menu.jpg" width="380"> |
| Quick Fn: editing ISO | <img src="app-fn-1-iso.jpg" width="380"> |
| Quick Fn: RevA6000mp tiles still to come | <img src="app-fn-2-coming-next.jpg" width="380"> |
| Quick Fn over the live view, camera histogram with clipping warning (simulated data, live view drawn as a gradient) | <img src="app-fn-3-histogram.jpg" width="380"> |

French option (follows the camera language):

| Menu | Quick Fn |
|---|---|
| <img src="app-menu-fr-1-shooting.jpg" width="380"> | <img src="app-fn-fr-1-iso.jpg" width="380"> |

In the `a6000-qemu` emulator, each with a setting written to the emulated camera and read back. The 640 × 480
capture is stretched to 16:9. These were captured before the switch to a pure black background (2026-12-08):

| Menu: self-timer set to 2 s | Quick Fn: white balance set to Shade |
|---|---|
| <img src="emu-app-menu.jpg" width="380"> | <img src="emu-app-fn.jpg" width="380"> |

## Monitoring (over the live view)
Rendered by the real monitoring cores: see [`../monitor/`](../monitor/).

<img src="../monitor/00-montage.png" width="640">

## Firmware: what is planned (mockups)

### Roadmap: canary, way back, package A, package B
Package A (native menu colors) has no palette yet: its first mockup proposed graphite backgrounds, and the
owner now prefers black (2026-12-08), so that mockup was removed.

<img src="mockup-fw-roadmap.jpg" width="640">

### Gated policy G0 → G3
<img src="mockup-fw-gates.jpg" width="640">

## App menu (path 1): the original mockup
Kept for history: the menu is now built (see above).

<img src="mockup-app-menu.jpg" width="640">
