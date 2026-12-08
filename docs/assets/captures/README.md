# Project visuals

Four kinds of images, always labelled:
- **Screenshots** of the app's web interface: the app's real Java code (`WebServer`, `HtmlUi`, `RemoteJobs`) serves
  a **fake** SD card (synthetic landscapes, no real photo); the camera is simulated. Regenerate with
  `scripts/captures/run.sh` (`LANG_UI=fr scripts/captures/run.sh` for the French option).
- **Renders** of the camera-screen menu (`app-menu-*`, `app-fn-*`): the app's real renderer (`com.reva6000mp.menu`)
  drawn on the PC in 16:9 with values the emulator gave. Regenerate with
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
| PIN login (shown on the camera) | ![](app-web-phone-1-login.jpg) | ![](app-web-desktop-1-login.jpg) |
| RAW + JPEG gallery | ![](app-web-phone-2-gallery.jpg) | ![](app-web-desktop-2-gallery.jpg) |
| Selection and bulk download (ZIP) | ![](app-web-phone-3-selection.jpg) | ![](app-web-desktop-3-selection.jpg) |
| Remote: photo, intervalometer, focus stacking, bracketing | ![](app-web-phone-4-remote.jpg) | ![](app-web-desktop-4-remote.jpg) |
| Series running, with stop | ![](app-web-phone-5-series-running.jpg) | ![](app-web-desktop-5-series-running.jpg) |

### French option

| Screen | Phone | Desktop |
|---|---|---|
| Login | ![](app-web-fr-phone-1-login.jpg) | ![](app-web-fr-desktop-1-login.jpg) |
| Gallery | ![](app-web-fr-phone-2-gallery.jpg) | ![](app-web-fr-desktop-2-gallery.jpg) |
| Remote | ![](app-web-fr-phone-4-remote.jpg) | ![](app-web-fr-desktop-4-remote.jpg) |

## App: camera-screen menu and quick Fn (built 2026-12-07)

The validated mockup, inside the app with no firmware change. Camera buttons: ◀▶▲ open the menu and ▼ opens
quick Fn (so does the Fn key); the control wheel walks the menu. Settings are runtime parameters that last while
the app is open. Details: [`../../app-menu-settings.md`](../../app-menu-settings.md) §6.

| Screen | Render (16:9) |
|---|---|
| Menu: rail, list, value panel (carousel) | ![](app-menu-1-shooting.jpg) |
| ISO, long list | ![](app-menu-2-iso.jpg) |
| Metering, short list (pills) | ![](app-menu-3-metering.jpg) |
| My menu (favourites) | ![](app-menu-4-my-menu.jpg) |
| Quick Fn: editing ISO | ![](app-fn-1-iso.jpg) |
| Quick Fn: RevA6000mp tiles still to come | ![](app-fn-2-coming-next.jpg) |
| Quick Fn over the live view, camera histogram with clipping warning (simulated data, live view drawn as a gradient) | ![](app-fn-3-histogram.jpg) |

French option (follows the camera language):

| Menu | Quick Fn |
|---|---|
| ![](app-menu-fr-1-shooting.jpg) | ![](app-fn-fr-1-iso.jpg) |

In the `a6000-qemu` emulator, each with a setting written to the emulated camera and read back. The 640 × 480
capture is stretched to 16:9. These were captured before the switch to a pure black background (2026-12-08):

| Menu: self-timer set to 2 s | Quick Fn: white balance set to Shade |
|---|---|
| ![](emu-app-menu.jpg) | ![](emu-app-fn.jpg) |

## Monitoring (over the live view)
Rendered by the real monitoring cores: see [`../monitor/`](../monitor/).

![](../monitor/00-montage.png)

## Firmware: what is planned (mockups)

### Roadmap: canary, way back, package A, package B
![](mockup-fw-roadmap.jpg)

### Package "A": native menu colors, before / after (schematic)
![](mockup-fw-colors.jpg)

### Gated policy G0 → G3
![](mockup-fw-gates.jpg)

## App menu (path 1): the original mockup
Kept for history: the menu is now built (see above).

![](mockup-app-menu.jpg)
