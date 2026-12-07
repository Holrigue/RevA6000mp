# pmca-app/

Android app deployed through **Sony-PMCA-RE** to the camera (Android 2.3 / API 10),
architecture template: `recipe-lab-sony-pmca`. **GPLv3 licence** (see `../LICENSE`).

**Languages:** English by default, French as an option. On the web pages, the EN · FR switch
(cookie `reva_lang`) wins, then the browser's `Accept-Language`, then English. The camera
screen follows the camera's language. All strings live in `web/I18n.java`.

## Status (Phase 1)
- ✅ **Embedded web server (Phase 1.3)** — browse/download RAW `.ARW` + JPEG over Wi-Fi
  from a browser. Pure Java core, **tested off-camera**.
- ✅ **FTP sync + NTP (Phase 1.3)** — transfers photos to a NAS over FTP + computes the NTP
  clock offset. Pure Java core, **tested** (in-process fake servers).
  **SMB**: deferred (a full SMB stack is too much for a first safe module; `Uploader` is the
  planned extension interface).
- ✅ **Unlocking (Phase 1.1)** — guide + `scripts/deploy-app.sh` around OpenMemories-Tweak
  (see `../docs/unlocking-phase1.md`).
- ✅ **Photo tools (Phase 1.2)** — intervalometer/BULB/astro + focus stacking: pure Java
  cores, **tested** (`com.reva6000mp.photo`). Real shutter release through the
  `CameraExCapture` glue (Scalar API) **to be validated in `a6000-qemu`**. Film recipes:
  we recommend `recipe-lab`. See `../docs/photo-tools-phase1.md`.

## Layout
```
pmca-app/
  AndroidManifest.xml        package com.reva6000mp, minSdk/targetSdk 10
  pmca-source.yaml           PMCA deployment metadata
  build.sh                   Java-only APK build (aapt→javac→d8→zipalign→apksigner)
  res/values/strings.xml
  src/com/reva6000mp/
    web/                     CORE — pure Java, no android.* dependency:
      WebServer.java           accept loop, routing, Range, streaming, /thumb
      HttpRequest.java         HTTP head + query + %XX parsing
      StorageRoot.java         directory-traversal barrier
      MediaIndex.java          newest-first ARW/JPEG scan + JSON
      HtmlUi.java              browser gallery page (RAW thumbnails through /thumb)
      I18n.java                EN/FR strings (web pages + camera screen)
      DiagLog.java             in-memory log readable through /api/log
      ArwPreview.java          extracts the embedded JPEG of an .ARW (TIFF walker)
      ShutterCount.java        Sony shutter count (encrypted 0x9050 MakerNote)
      ZipExport.java           bulk download as ZIP (originals or JPEG previews)
      AccessControl.java       PIN shown on the camera, sessions, brute-force protection
      ByteRange.java  Mime.java  NetUtil.java  Utf8.java  HttpException.java
    sync/                    CORE — pure Java (Phase 1.3 sync):
      FtpClient.java           passive FTP client (login, MKD, STOR temp+rename)
      Uploader.java            destination interface (FTP; SMB to come)
      UploadState.java         memory of files already transferred (resume)
      NasSync.java             orchestration: scan card -> transfer what is new
      Sntp.java                NTP client (clock offset; does not set the time)
      SyncConfig.java          reads REVA/SYNC.CFG (key = value)
    photo/                   CORE — pure Java (Phase 1.2):
      IntervalPlan.java        intervalometer/astro plan (phases, cadence, BULB)
      FocusStackPlan.java      focus stacking plan (focus step, direction)
      Sequencer.java           runs a plan against Capture (cadence, minimal drift)
      Capture.java  FrameType.java   shutter abstraction + frame types
      BracketPlan.java         extended HDR bracketing: 3-15 frames, 1/3-3 EV step, order
      ShutterScale.java        A6000 shutter speed scale in 1/3 EV (1/4000 … 30 s)
      ShutterStepper.java      brings the speed to a target (adjustShutterSpeed, learned direction)
      ExposureControl.java     reads/sets the shutter speed (implemented by CameraExCapture)
      RemoteJobs.java          remote: one series at a time, state, stop, upfront validation
    diag/                    CORE — pure Java:
      SupportProbe.java        read-only probe of the supported camera settings (/api/diag/supported)
    isp/                     UTILITY — pure Java:
      GammaTable.java          generates a 96xu32 ISP gamma table (byte-identical port of
                               make_hwgamma.py). NB: turnkey Picture Profiles / S-Log
                               = recipe-lab (see ../docs/picture-profiles-phase2.md)
    monitor/                 CORE — pure Java (Phase 2.2):
      LumaFrame.java           luma plane (Y of the live view)
      Histogram.java  Zebra.java  FalseColor.java  Waveform.java
      Level.java               virtual horizon (roll/pitch from the accelerometer)
      FramingGuides.java  Desqueeze.java   2.39/1.85/9:16 cinema guides + anamorphic
      FocusPeaking.java        sharp-edge detection (luma gradient)
      LogDisplayAssist.java    viewing aid: Rec.709 view of an S-Log2/S-Log3 image (recipe-lab)
      RgbFrame.java  RgbHistogram.java  Parade.java   color monitoring (RGB + parade)
    audio/                   CORE — pure Java (Phase 3.3, the computable half):
      VuMeter.java             peak/RMS levels in dBFS from 16-bit PCM
    app/                     Android GLUE (android.* — compiled against stubs, to validate on the camera):
      MainActivity.java        web server + opt-in sync at startup
      CameraExCapture.java     Scalar CameraEx: photo/BULB/focus shutter release
      MonitorOverlayView.java  draws the overlays (histo/zebra/waveform/horizon/guides/peaking)
      LiveViewSource.java      abstraction of the live-view Y plane (uncertain hook)
      AudioVuSource.java       mic capture (AudioRecord) -> VuMeter
      IspInjector.java         injects the gamma table through gammamod (root required)
  tests/                     core test suite (off-camera): run-tests.sh
  SYNC.CFG.example           template to copy to REVA/SYNC.CFG on the card
```

## NAS sync + NTP (Phase 1.3)
Opt-in through a `REVA/SYNC.CFG` file on the card (see `SYNC.CFG.example`; 8.3 names are mandatory on the
A6000's card). If it is absent, only the web server runs. With `auto = true`, at startup the app:
1. queries the NTP server and shows the clock offset (actually **setting** the camera's time
   needs root/Scalar — wiring to come, non-destructive);
2. transfers new photos to the NAS over FTP (state in `REVA/SYNC.STA`, clean resume; remote
   write to a temporary file, then rename).

## Core tests (no SDK)
```bash
bash pmca-app/tests/run-tests.sh
```
In-process fake FTP and NTP servers; covers FTP + orchestration, resume/skip, NTP, config
parsing, the web server, i18n and the photo cores.

## Server routes
| Method | Path | Effect |
|---|---|---|
| GET/POST | `/login` | PIN form (public); POST checks the PIN and sets the session cookie. |
| GET | `/logout` | Closes the session. |
| GET | `/lang?l=en\|fr` | Switches the page language (cookie `reva_lang`). |
| GET | `/api/shutter` | Shutter count read from the most recent photo (JSON). |
| GET | `/api/log` | The app's log (remote, sync). |
| GET | `/api/diag/supported` | Read-only list of the supported camera settings (see `../docs/app-menu-settings.md`). |
| POST | `/zip` | Checked selection as a ZIP (streamed, no recompression): `mode=originals` or `mode=previews` (RAW -> embedded 1616 px JPEG; the camera's JPEG is kept for a RAW+JPEG shot). 4 GB limit (no ZIP64 on Android 2.3). |
| GET | `/thumb?path=…&dl=1` | Downloads a RAW's JPEG preview (`<name>-preview.JPG`). |
| GET/HEAD | `/` | HTML gallery (JPEG and RAW thumbnails); without a session: PIN form. |
| GET/HEAD | `/api/files` | All photos as JSON, newest first. |
| GET | `/remote` | **Remote** (page): photo, intervalometer, focus stacking, extended bracketing. |
| GET | `/api/remote/status` | Series state (JSON: state, type, current frame / total, errors). |
| POST | `/api/remote/{shoot,interval,focus,bracket,stop}` | Starts / stops a series. 400 = parameters refused (nothing is fired), 409 = series already running or camera not in M mode, 503 = unavailable. A request from another origin (different `Origin` header) → 403. |
| GET/HEAD | `/files/REL` | The file (RAW/JPEG). `Range` header supported (resume/stream). |

Security: paths are validated by `StorageRoot` (rejects `..`, absolute paths, backslashes,
escapes outside the card → 400). **Only ARW/JPEG photos are served**: any other file, and
anything under `PRIVATE/`, `AVF_INFO/`, `REVA/` (where `SYNC.CFG` with the FTP password lives)
or a dot-dir → **403**. **PIN access**: a 6-digit PIN is drawn at each start and shown on the
camera's screen; without a valid session, every route (except `/login`) answers 401.
Random 128-bit session cookie, HttpOnly, SameSite=Strict. After 5 wrong PINs, a 30 s lockout
that doubles on each new failure (capped at 15 min). Known limit: someone on the network can
trigger this lockout (a nuisance, not access); no HTTPS (local network).

## Testing the core off-camera (no SDK)
```bash
javac -d /tmp/webbuild pmca-app/src/com/reva6000mp/web/*.java pmca-app/src/com/reva6000mp/photo/*.java
java -cp /tmp/webbuild com.reva6000mp.web.WebServer /path/to/a/card 8080
# then open http://localhost:8080/
```

## Building the APK
Two options, auto-detected by `build.sh`:
```bash
# a) Ubuntu/Debian, without the official SDK (used by CI):
sudo apt install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 default-jdk-headless
./build.sh
# b) Official Android SDK:
ANDROID_SDK=~/Android/Sdk BUILD_TOOLS=30.0.3 ./build.sh
# -> out/apk/RevA6000mp.apk  (signed v1+v2; throwaway key if ANDROID_KEYSTORE is absent)
```
No NDK needed (no native code). The Sony classes (`com.sony.scalar.*`) are provided by the
camera: we compile against stubs (`stubs/`) that are **never** shipped (`build.sh` fails if
they end up in the APK). CI publishes the APK as an artifact (`RevA6000mp-apk`, throwaway key: for testing
only). **Releases** are built by `.github/workflows/release-app.yml` on a tag `app-vX.Y.Z[-beta.N]`
(must match `versionName`), signed with the project's stable key from repository secrets, and published
on the Releases page; user guide: [`docs/install-app.md`](../docs/install-app.md). Validated
off-camera: signature, manifest, and SPK round-trip conversion through Sony-PMCA-RE
(`apk2spk`/`spk2apk`). Deployment: Sony-PMCA-RE's `pmca-console.py install -f` (App Installer mode,
`scripts/deploy-app.sh`).

> No risky write to `nflasha`. The server only **reads** the card; no route writes or
> deletes a file in this version.

## Shutter count
The gallery shows the number of shutter actuations, read from the most recent photo (JPEG or
ARW): Sony MakerNote, encrypted `0x9050` block (substitution `b³ mod 249`), counter at `0x32`
(and `0x4C` when the flash was not used). Format taken from **ExifTool** (`Tag9050a` table, which
covers the A6000); `tests/exiftool-crosscheck.sh` automatically compares our reading with
ExifTool's (run in CI). Cameras from newer Sony tables (A6300, A6400…) are deliberately not
read: no wrong number. **Still to confirm on a real photo from your A6000** (possible counter
wrap-around).
