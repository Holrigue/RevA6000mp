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
- **Where.** In the app, from the info screen: ◀▶▲ open the menu, ▼ opens the quick Fn screen (until the real
  Fn key code is measured on the camera: unknown keys are written to the log as `menu: key not used, code N`).
  OK still takes one photo, MENU still quits.
- **Menu.** Vertical rail with 7 categories, list of settings, value panel (pills, or a carousel for long
  lists), ★ to add a setting to "My menu" (saved in `REVA/FAVS.CFG`, 8.3 name).
- **Quick Fn.** 6 × 2 tiles over the live-view area, sharing the menu values. Zebras, peaking and bitrate are
  shown as coming next; the live view is a placeholder (the app does not show the sensor image yet).
- **Reads and writes.** Layer A only, by reflection (`menu/SettingIO`): a read only calls the setting's getters;
  a write calls its setter, then `setParameters`, then reads the value back. The panel says "Applied" only if
  the value read back matches. Writes are refused during a remote series. Values are lost when the app quits
  (seen in the emulator).
- **Read-only on purpose.** File format (RAW only + a shot from an app reboots the A6000), image size, shutter
  speed.
- **Screen.** The app surface is 640 × 480 and the A6000 stretches it to its 16:9 screen (inferred from the
  emulator captures, where Sony's own menu looks squeezed the same way). The menu is drawn in a logical
  854 × 480 space squeezed in x. **To check on the camera first.**
- **Code.** `pmca-app/src/com/reva6000mp/menu/` (pure Java, tested by `MenuTests`), `app/MenuView`,
  `CameraExCapture.menuRead/menuWrite`. Previews: `pmca-app/tools/render-menu.sh [folder] [fr|en]`.
- **Emulator (2026-12-07).** 23 then 24 settings read in about 1 s (6 s when the camera opens first); self-timer,
  ISO and WB written and read back; My menu saved; MENU quits. A few keys sent in quick bursts through QMP were
  lost, cause unknown; one at a time, every key went through.
- **To measure on the camera.** Screen stretch; open = one shutter click (seen on 2026-12-03 for one-off opens);
  values accepted; key codes of Fn, the wheel and the other buttons.
