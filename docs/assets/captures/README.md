# Project visuals

Two kinds of images, always labelled:
- **Screenshots** of the app's web interface: the app's real Java code (`WebServer`, `HtmlUi`, `RemoteJobs`) serves
  a **fake** SD card (synthetic landscapes, no real photo); the camera is simulated. Regenerate with
  `scripts/captures/run.sh` (`LANG_UI=fr scripts/captures/run.sh` for the French option).
- **Mockups** of what is planned (firmware, app menu): these are **not** camera screenshots.
  HTML sources in `scripts/captures/mockups/`, rendered with `node scripts/captures/capture-mockups.js docs/assets/captures`.

No screenshot of the camera's own screen yet: those will come from the `a6000-qemu` emulator.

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

## App menu (path 1): mockup
![](mockup-app-menu.jpg)
