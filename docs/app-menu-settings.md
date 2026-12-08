# PMCA app menu (path 1): which settings the app can drive

> Inventory of 2026-12-07 for the menu redesign. The mockup validated by the user (vertical rail, 7
> categories, 6×2 quick Fn) stays private; a redrawn mockup is in
> [`assets/captures/mockup-app-menu.jpg`](assets/captures/mockup-app-menu.jpg). **Status: READ in the references, nothing measured on the camera.** Every
> line marked "to measure" is confirmed on the A6000 with the `getSupported…()` calls (the list actually accepted).

## 1. Two layers, two uses
| Layer | Effect | Lifetime | Source |
|---|---|---|---|
| **A. Runtime parameters**: `CameraEx.ParametersModifier`, `android.hardware.Camera.Parameters`, `MediaRecorder.Parameters`, `AudioManager.Parameters` | Changes the setting **while the app holds the camera** (preview, shooting, video started by the app) | Lost when the app exits | OpenMemories-Framework `stubs/…/com/sony/scalar/**` (Sony framework signatures) |
| **B. Sony settings memory (`Backup`)**: `NativeBackup.readByte/writeByte` + `sync` | Changes the **native menu** setting, persistently (after `sync`; sometimes a reboot) | Survives reboot, also applies outside the app | recipe-lab (`Params.java`, `DEVELOPMENT.md`), tested on A6000 |

Consequences for the app menu:
- layer A is enough if **stills and videos are taken from the app** (the menu is then the shooting interface
  itself);
- for the new menu to set **the camera itself** (like the Sony menu), layer B is needed. Each setting requires a
  **`Backup` identifier verified by menu diff** (setting changed in the Sony menu, then compared). Only those in
  §3 are so far.

Safeguards:
- Layer B writes to `Backup.bin`, a settings area, not the firmware; recipe-lab does it on A6000.
- Only a verified identifier is written, with the value read back first and a way back to the original.
- No write to `nflasha` (rule 1).

## 2. Layer A: what the API exposes (by mockup category)
| Category | Settings (`set…`/`get…` methods, with their `getSupported…`) |
|---|---|
| **Shooting** | drive mode (`DriveMode`), burst speed and count, self-timer (`SelfTimer`), bracketing (`BracketMode/Order/StepPeriod`, `ExposureBracket…`, `NumOfBracketPicture`), RAW/JPEG recording format (`PictureStorageFormat`, `RawRecMode`), image size and ratio, JPEG quality, long exposure NR (`LongExposureNR`), multi-shot NR, lens compensation, APS-C, interval shooting (`IntervalRec…`), IR remote (`RemoteControlMode`), red-eye reduction, silent shutter (`isSupportedSilentShutterMode`: **to measure**, probably absent on A6000) |
| **Exposure** | shutter speed (`adjust/increment/decrementShutterSpeed`), aperture (`adjust/…Aperture`), ISO, auto ISO min/max, auto ISO minimum shutter speed, exposure compensation (`Camera.Parameters`), metering (`MeteringMode`, spot point, spot size), AE/AWB locks, DRO (mode and level), auto HDR (mode and step), flash compensation, flash type |
| **Color / image** | white balance (mode, temperature, A-B and G-M shifts, custom white: capture and save), creative style (`ColorMode`), contrast, saturation, sharpness, sharpness gain, color space, picture effects (HDR painting, watercolor, miniature, partial color, posterization, toy camera…), soft skin, `CinemaTone`/`ProColorMode` (**to measure**), extended gamma table and RGB matrix (already used by recipe-lab) |
| **Focus** | AF mode (`AutoFocusMode`), AF area (`FocusAreaMode`, flexible spot and size), tracking (`TrackingFocus`), face detection, focus magnifier (`PreviewMagnification…`, MF magnifier duration), fast AF, focus hold, focus shift (`shiftFocusPosition`: already used for focus stacking) |
| **Movie** | `MediaRecorder.Parameters`: size, frame rate, **bitrate** (`setVideoEncodingBitRate`), output format, ratio, time code and user bit, loop recording; video stabilisation (`MovieAntiHandBlur…`). **To measure**: does the A6000 accept a recording started by the app, and which bitrate values? Unrelated to the RAM bitrate lead, which targets the native mode's encoder. |
| **Audio** | `AudioManager.Parameters`: mic enabled, reference level, wind noise reduction, volume, beep |
| **Network** | already in the app: web server, FTP/NTP (app layer, not the camera API) |
| **Setup** | `ScalarProperties`: model and firmware version (read); `TimeUtil`: date and time; display (`avio.DisplayManager`: HDMI output, rotation); the rest of the native Setup menu has no API equivalent → layer B or nothing |

## 3. Layer B: `Backup` identifiers already verified (recipe-lab, A6000)
| Setting | Identifier(s) |
|---|---|
| Creative style, contrast, saturation, sharpness, picture profile no. | `0x01070175`, `0x01070178`, `0x01070187`, `0x0107018a`, `0x0107031c` |
| White balance: mode, temperature, A-B, G-M (and per-mode copies) | `0x01070019`, `0x01070018`, `0x01070017`, `0x01070016` (+ `0x0107067e/7f`, `0x01070682/83`) |
| Picture effect | `0x010706f1` |
| Exposure compensation (and applied copy) | `0x010700b8`, `0x01070c7f` |
| DRO: mode and level | `0x01070104`, `0x01070775` |
| Recording format, JPEG quality (and copies) | `0x01070013`, `0x01070014` (+ `0x01070aa9`, `0x01070aaa`) |

Any other persistent menu setting (ISO, AF mode, AF area, drive, movie settings, Setup…) first needs its own
menu diff.

## 4. Proposed order
1. **Measurement on the camera (read-only)**: a diagnostic page in the app calls every `getSupported…()` and
   `is…Supported()` from §2, then saves them on the SD card. This gives the actual list of what the A6000
   accepts. **Built on 2026-12-07** (see §5): to try in the emulator, then on the camera.
2. App menu on **layer A** for the Shooting, Exposure, Color and Focus categories (stills taken from the app).
   **Built on 2026-12-07** (see §6): tried in the emulator, to try on the camera.
3. Layer B, one setting at a time, starting with those in §3. Each new identifier goes through a menu diff on
   the camera, with the user's agreement.

## 5. Diagnostic page: `GET /api/diag/supported`
- **Where to find it.** In the app, after PIN login: the "Supported settings (read-only)" link on the Remote
  page, or the `/api/diag/supported` address. A copy is written on the card, in `REVA/SUPnnnnn.JSN` (next to
  the log; 8.3 names are mandatory, see below).
- **What is read.** `Camera.Parameters` and `CameraEx.ParametersModifier`, through reflection. The code only
  calls public no-argument methods whose name is a read: `getSupported…`, `isSupported…`, `is…Supported`,
  `getMax…`, `getMin…`, `get…`, `is…`. It adds the raw `Camera.Parameters.flatten()` string.
- **What is never done.** No `set…`, no `setParameters`, no `start…`, `stop…` or `try…`, no method with
  arguments. The tests check these exclusions with a fake class. The camera is opened briefly, as for reading
  the shutter count.
- **Not covered.** `MediaRecorder.Parameters` and `AudioManager.Parameters`, which require an open recorder.
- **Format.** JSON `reva-supported-1`: model, firmware, notes, then per section `supported`, `limits` and
  `current`, each read giving its value or its error, then `raw`.
- **Code.** `pmca-app/src/com/reva6000mp/diag/SupportProbe.java` (pure Java, tested),
  `CameraExCapture.supportedJson()`, route in `WebServer`.

### Card rule: 8.3 names only (measured in the emulator, 2026-12-07)
The card is mounted by Sony's FUSE "FuFsys" (`fuse.FuFsys`), not as plain vfat.
- It only accepts **8.3** names: at most 8 characters, a 3-character extension. Case is converted to upper case.
- A long name fails with ENOENT ("No such file or directory"): `supported-1.json` and `sup1.json` fail,
  `SUP00001.JSN` succeeds.
- FuFsys is Sony firmware code: the same rule is expected on the camera (**inference, not measured**).

To revisit elsewhere in the app, **not fixed so far**:
- ~~`REVA/sync.conf`, `REVA/sync.state` and its `.tmp`~~: **renamed** to `REVA/SYNC.CFG`, `REVA/SYNC.STA` and
  `SYNC.TMP` (user agreement, 2026-12-07). To check on the camera when sync is tried there.
- `IspInjector` (`reva_gamma_orig.bin`…) is not wired anywhere for now.

## 6. App menu and quick Fn (built on 2026-12-07)
- **Where.** In the app, from the info screen: ◀▶▲ open the menu; ▼ or the Fn key opens the quick Fn screen
  (Fn again closes it). The control wheel walks the rail, the list, the values and the Fn tiles. OK still takes
  one photo, and so does the **shutter button**: half-press leaves the menu / quick Fn, full press also takes one
  photo; the outcome ("Photo taken." / "Photo refused: <reason>") replaces the previous one on the info screen.
  MENU still quits. Keys the app does not use are written to the log as
  `menu: key not used, code N, scan S`.
- **Menu.** Vertical rail with 7 categories, list of settings, value panel (pills, or a carousel for long
  lists), ★ to add a setting to "My menu" (saved in `REVA/FAVS.CFG`, 8.3 name).
- **Quick Fn.** 6 × 2 tiles over the live view, sharing the menu values. Zebras, peaking and bitrate are
  shown as coming next. If the camera's preview analysis sends its histogram (`AnalizedData.hist`, `short[]` R, G,
  B, Y), a small histogram sits in the top-right corner of the live view: luminance filled, R, G, B as lines, a red
  edge and percentage once 1 % of the pixels clip (last bin) or are crushed (first bin), "RGB ▲" if only a color
  channel clips. Redrawn at most 5 times a second. Nothing is drawn while the camera sends nothing (a6000-qemu).
  The log says `histogram: camera histogram shown in quick Fn (N bins, N pixels)` the first time.
- **Colors.** Pure black backgrounds (owner's choice, 2026-12-08, easier to read on the camera screen); graphite
  marks what stands out (selected row, tiles, pills, value box, dividers); brick orange for focus and values.
- **Reads and writes.** Layer A only, by reflection (`menu/SettingIO`): a read only calls the setting's getters;
  a write calls its setter, then `setParameters`, then reads the value back. The panel says "Applied" only if
  the value read back matches; if the camera kept its own value, it says **"Wrong photo mode"** (see below).
  Writes are refused during a remote series. Values are lost when the app quits
  (seen in the emulator).
- **Read-only on purpose.** File format (RAW only + a shot from an app reboots the A6000), image size, shutter
  speed.
- **Screen.** The app surface is 640 × 480 and the A6000 stretches it to its 16:9 screen (inferred from the
  emulator captures, where Sony's own menu looks squeezed the same way). The menu is drawn in a logical
  854 × 480 space; coordinates are converted to device pixels one by one and text is drawn at its real pixel
  size with `textScaleX`, which keeps it sharp. Small text is raised by 2 px (`menu/Legible`). Confirmed on the
  camera: the menu fills the 16:9 screen.
- **Code.** `pmca-app/src/com/reva6000mp/menu/` (pure Java, tested by `MenuTests`), `app/MenuView`,
  `CameraExCapture.menuRead/menuWrite`. Previews: `pmca-app/tools/render-menu.sh [folder] [fr|en]`.
- **Emulator (2026-12-07).** 23 then 24 settings read in about 1 s (6 s when the camera opens first); self-timer,
  ISO and WB written and read back; My menu saved; MENU quits. A few keys sent in quick bursts through QMP were
  lost, cause unknown; one at a time, every key went through.
- **On the real A6000 (2026-12-07, owner's camera, firmware 3.21).**
  - The menu fills the 16:9 screen. The first build's text was hard to read: fixed as above, "much better".
  - The Sony keys arrive with Android key code **0**: the app reads `KeyEvent.getScanCode()` (codes of
    `com.sony.scalar.sysutil.ScalarInput`). The control wheel works with the WHEEL/DIAL codes (522/523,
    525/526 …), Fn is 520. Also seen in the log: AEL = 532, mode dial = 572, shutter = 516 (half), 517, 518 (full), sent
    within 0.1 s of each other.
  - **Shutter button (2026-12-08):** two photos taken from the app with the shutter button (JPEG, single
    shooting): release + reopen + takePicture as RemoteShutter, photo back in 2 to 6 s, camera released, auto
    power-off restored. A photo refused at open (burst, RAW only) used to leave the session open (menu writes
    refused, auto power-off disabled): fixed in `CameraExCapture.open()`.
  - **The bracket type needs drive mode Bracketing.** With any other drive mode the camera reads back
    "exposure" whatever was written (A6000 in M, 2026-12-07; same in a6000-qemu, 2026-12-08, where white balance
    was taken once the drive mode was Bracketing). The app now says "Set Drive mode to Bracketing first".
  - Open questions: quick Fn opens by itself about 1 s after the app starts (10 launches out of 11 on
    2026-12-07/08); the app now ignores a key pressed before it was shown and logs the key that opens a menu, to
    check on the camera. The app is paused ("system taking over") a few seconds after each photo.
  - **The mode dial decides what can be written.** On Auto (iAuto / Superior Auto) the camera keeps its own ISO,
    white balance, creative style, exposure compensation, metering, bracket type, HDR and long-exposure NR: the
    write is read back unchanged, and the app shows "Wrong photo mode". On **M**, opened after the dial was set,
    every one of them was written and read back. Drive, burst speed, contrast, aspect ratio, AF mode and AF area
    are accepted on Auto too. In M, exposure compensation acts only with ISO on Auto (Sony's rule).
  - **Turning the mode dial while the app is open closes the app** (log: `activity paused (system taking
    over?)`): set the dial first, then open the app.
  - Same behaviour in the emulator with `-M mode-dial=1` (iAuto): EV and metering refused, "Wrong photo mode"
    shown.
  - Still to measure: whether opening the app makes one shutter click (seen on 2026-12-03 for one-off opens).
