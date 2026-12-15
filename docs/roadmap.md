# Roadmap & requirements

Ordered by priority and feasibility. The "🔎 Reality" notes include what was extracted
from the reference repositories (see [`references.md`](references.md)) and may rephrase a
goal from the brief to stay honest about what is feasible.

Statuses: ⬜ to do · 🟡 in progress · ✅ done · ⛔ blocked/not feasible.

---

## PHASE 1 — Very high feasibility (critical priority)
*Scalar API / Android PMCA + `Backup.bin`, without modifying the firmware binary.*

### 1.1 Basic system unlocking ✅ (documented + tooled)
- Removal of the 29 min 59 s video recording limit.
- Disabling the NTSC/PAL warning at boot.
- Unlocking all languages + permanent developer access (ADB / Wi-Fi Telnet).
- 🔎 Reality: covered by `OpenMemories-Tweak`. We build on it (no rewriting of
  `Backup.bin`). Guide + deployment: [`unlocking-phase1.md`](unlocking-phase1.md)
  and `scripts/deploy-app.sh -i`. The guide also describes the `dd` of `nflasha` that
  feeds `a6000-qemu`.

### 1.2 Photography — creative & automation tools (PMCA app) 🟡
- **Film simulations**: 🔎 already complete in `recipe-lab` (76 recipes, QR) →
  **we recommend recipe-lab**, no duplication. Details: [`photo-tools-phase1.md`](photo-tools-phase1.md).
- ✅ **Intervalometer & astro**: `IntervalPlan` + `Sequencer` (Lights/Darks/Bias phases,
  BULB exposures > 30 s via `startDirectShutter`/`stopDirectShutter`), pure Java core, **tested**.
- ✅ **Focus stacking**: `FocusStackPlan` + `Sequencer` (focus step via `shiftFocusPosition`),
  **tested**. 🟡 `CameraExCapture` glue (real shutter release): **to validate in `a6000-qemu`**.
  On-camera settings UI: to be wired.

### 1.3 Connectivity & modern workflow 🟡
- ✅ **Embedded web server** (lightweight HTTP): browse/download RAW `.ARW` + JPEG over Wi-Fi,
  **RAW thumbnails** (embedded JPEG extracted by `ArwPreview`, `/thumb` route). `com.reva6000mp.web`,
  pure Java core tested off-camera. English by default, French as an option.
- 🟡 **Auto sync**: lightweight **FTP** client + **NTP** clock sync done and tested
  (`com.reva6000mp.sync`, opt-in through `REVA/SYNC.CFG`). **SMB deferred** (`Uploader` interface
  ready). Actually setting the camera's time (root/Scalar): to be wired.

---

## PHASE 2 — High feasibility (high priority)
*Color pipeline & monitoring UI.*

### 2.1 Picture Profiles / S-Log → **we use recipe-lab** ✅ (project decision)
- 🔎 Reality: no hidden S-Log firmware → gamma + matrix must be written into the ISP (RAM).
- ✅ **Already done, complete and hardware-validated by `recipe-lab`** (S-Log2/3, Cine1-4 with
  real Sony tables, gamuts, PP settings, setter freezing, persistent at boot). **We do not
  duplicate it.** Details: [`picture-profiles-phase2.md`](picture-profiles-phase2.md).
- ℹ️ `com.reva6000mp.isp.GammaTable` kept as a curve-generation **utility** (byte-identical
  port of `make_hwgamma.py`), not as the PP solution.
- ✅ **RE notes**: [`reverse-engineering-notes/isp/isp-register-map.md`](../reverse-engineering-notes/isp/isp-register-map.md).
- ✅/🟡 **Log viewing aid (Gamma Display Assist)** — RevA6000mp's own contribution:
  `LogDisplayAssist` exactly inverts the S-Log2/S-Log3 curves written by recipe-lab and shows a
  Rec.709 view (highlight roll-off) on the overlay only; recording stays in log. Core **tested**;
  wired into `MonitorOverlayView` (to validate in `a6000-qemu`: range of the live-view Y plane,
  availability of a color image).

### 2.2 Exposure & framing tools (graphic overlay) 🟡
- ✅ **Monitoring**: `com.reva6000mp.monitor` — `Histogram`, `Zebra` (100+ threshold / skin band),
  `FalseColor` (10-band scale), `Waveform`. Pure Java cores **tested** on synthetic buffers.
- ✅ **Virtual horizon** (`Level`), **cinema guides** (`FramingGuides` 2.39/1.85/9:16),
  anamorphic **desqueeze** (`Desqueeze` 1.33x/1.5x), **Focus Peaking** (`FocusPeaking`):
  pure Java cores **tested**. The live-view hook + overlay drawing = glue to validate in `a6000-qemu`.
- ⬜ Focus magnifier **during** recording: to investigate (live view).

---

## PHASE 3 — Medium feasibility (secondary priority)
*RAM hooks & encoder parameters. `a6000-qemu` validation first.*

### 3.1 Image quality & codec ⚠️ (safety tension — to re-scope)
- 🔎 **RE finding**: the AVC encoders/tables live in `/usr` = **`nflasha15` (flash)**,
  replaceable only by **reflashing** → **conflict with "zero `nflasha` writes / RAM-only"**.
  Reminder: A6000 native max = **AVCHD ~28 Mbps**, not XAVC S 50. Details:
  [`reverse-engineering-notes/encoder/encoder-notes.md`](../reverse-engineering-notes/encoder/encoder-notes.md).
- ⬜ To investigate in `a6000-qemu`: is there a **rate-control table in RAM**? If not,
  3.1 leaves the safe scope (user decision required). ISP NR/sharpness: through ISP registers (RAM, OK).
- ⚠️ The "AVCHD ~28 Mbps max" above is contradicted by a third-party measurement: open-gate recorded
  a 1920×1080 29.97p clip at about 48 Mb/s on a stock-mode A6000 3.21 (XAVC S). To re-check on our
  camera before setting a target.
- **Method (2026-12-14)**, via the mod loader ([`mod-loader.md`](mod-loader.md), plan step 4):
  1. read only: which of the three AVC encoder programs (`sa_avce_performance` / `quality` /
     `performance_plus`, RafalB82 doc 06) the camera loads, and where `av-cam` sets the rate
     (open-gate's addresses and tools as a starting point);
  2. one small RAM change at a time, measured on a short clip against a stock clip (`ffprobe`),
     with a liveness check and a timed restore; a code hook may need the kernel-module path
     (cache maintenance, as MinSS does);
  3. a G3 firmware package only if no RAM path exists.
  Nobody has published a bitrate change on a Sony body yet (Panasonic: PTool).
- Step 1 findings and a read-only scanner: [`bitrate-notes.md`](bitrate-notes.md) (2026-12-15).

### 3.2 Silent electronic shutter ⛔ (not feasible within the safe scope)
- 🔎 **RE finding**: it is **not** a BIONZ RAM patch — it is **2 bytes of the Darwin MCU
  firmware** (+ a BIONZ redirection), shown on **FW 3.30**, "**no volatile shortcut**". Rolling
  shutter ~7 ms, EFCS black >1/1000. Details:
  [`reverse-engineering-notes/shutter/silent-shutter-notes.md`](../reverse-engineering-notes/shutter/silent-shutter-notes.md).
- ⛔ **RAM-only + zero flash + FW 3.21 → not feasible as it stands.** Reclassified "low/experimental".
  At most: document the capture path under `a6000-qemu`, without flashing anything.

### 3.3 Ergonomics & thermal ⬜
- Safely raising the thermal warning thresholds.
- Manual audio gain (AGC off) + accurate VU meter. 🟡 **VU meter** done and tested
  (`com.reva6000mp.audio.VuMeter`, peak/RMS dBFS); audio capture + AGC off = glue/register to validate.
- Simultaneous SD recording + clean HDMI output (OSD off on HDMI, on on the LCD).

---

## PHASE 4 — Low feasibility / experimental (low priority)
*System UI redesign.*

### 4.1 Menu redesign ⬜
- Alternative launcher (vertical UI like the A6700 / A7 IV) or a fully remappable `Fn` menu.
- 🔎 Button mapping documented in `a6000-qemu` (`input.ko` table of `Backup.bin`).
- Path chosen on 2026-12-07: a menu inside the PMCA app (see [`app-menu-settings.md`](app-menu-settings.md)).

---

## Cross-cutting dependencies
- **The user's NAND dump** required for `a6000-qemu` (Phases 2-4) — never committed.
- **Android toolchain** (NDK r16b, etc.) required for `pmca-app` (Phases 1-2).
- See [`architecture.md`](architecture.md) and [`safety-protocol.md`](safety-protocol.md).

---

## Backlog — validated feature ideas (kept for later)
Proposed and retained with the user. **Agreed order:** 4 → 7 (done), then **6**, then **1**.

| # | Feature | Status | Dependencies |
|---|---|---|---|
| 4 | Shutter count (Sony MakerNote 0x9050) | ✅ done, checked against ExifTool, validated in the emulator (emulated SD card) | to confirm on a real A6000 photo |
| 7 | Bulk ZIP download + JPEG previews of RAW files | ✅ done | — |
| 6 | **Extended bracketing (HDR)**: 3–15 frames, 1/3–3 EV step | ✅ **validated on the real A6000** (2026-12-03, RAW+JPEG, M mode): 5 frames in ≈ 29 s, visibly different exposures, 5 ARW+JPG pairs. Original speed **restored** (confirmed on screen); the log now records the speed read, the clicks and the read-back | speed via `adjustShutterSpeed` (validated on A6000 by a6000-fw-decomp T025) |
| 1 | **Remote through the browser** (shoot, intervalometer, focus stack, bracketing) | ✅ **validated on the real A6000** (2026-12-03, abdf976): Photo, intervalometer (3 × 5 s, measured spacing 5.0 s), bracketing; clean refusal in RAW only. Photo comes back in ≈ 2–3 s (RAW+JPEG and JPEG); one isolated case at ~40 s (first shot of a session). Lessons learned: **RAW-only quality → the camera reboots** (recipe-lab #100) → refused by the app; **Continuous mode → burst** → refused; fire on a fresh CameraEx instance, as RemoteShutter does. Remaining: focus stacking on the camera; auto power-off (1 min by default) stops the app and the server | existing server + `Sequencer` |
| 2 | Smart triggering: motion / lightning detection | 💡 later | testable computation; shutter release (dump) |
| 3 | Day → night timelapse ("holy grail"): shutter/ISO ramp | 💡 later | exposure API (dump) |
| 5 | Astro calculators (500/NPF rule, 3.9 µm pixels) + ND → BULB | 💡 later | none (pure computation) |
| 8 | Geotagging through the phone (GPX track on the card) | 💡 later | none (browser + server) |
| — | NAS upload over SMB (besides FTP) | 💡 later | SMB library |

## Custom firmware — gated policy IN FORCE (confirmed on 2026-12-03)
See [`firmware-policy.md`](firmware-policy.md): G0 safety net → G1 static + emulator
→ G2 canary without WBI → G3 one change per package, with the user's go-ahead for each flash.
First priority: the **RAM bitrate lead** (patching `av-cam` in RAM, as recipe-lab does for gamma),
which flashes nothing.

**G1 tooling (2026-12-03, user request)**: [`fw-build.md`](fw-build.md). `fwbuild.py pair` builds the
experimental package and its Sony return together. `policy.py` refuses any package outside the policy
(Darwin, partition table, bootloader, factory updater, more than one change, inconsistent WBI,
versions); it runs in CI. `fwbuild.py g1` runs the pair through the simulator (a6000-fw-decomp's full
machine: Sony updater over the virtual USB, BIS ladder, WBI) on a copy of the dump. Limit: the video
encoder is not emulated.

**State on 2026-12-07**: G1 complete (simulator OK with the control, static audit OK; recovery after a
power cut at 50 % measured in the simulator). G2 (canary 3.30 then return 3.31 on the real camera) awaits
the user's go-ahead. Then G3: one feature per package, in the order set by the feature inventory.
Detailed plan: [`STATUS.md`](STATUS.md), section "Plan for what comes next".

## History: future firmware lead (user decision of 2026-12-02)
**We continue with the PMCA app + RAM approach** (it works). The user is **open** to a custom firmware
later, if it unlocks big gains the app cannot offer. Rule 4 of `CLAUDE.md` ("never flash") **stays in
force** until an explicit decision to really flash.

- **Feasibility** (sony-a6000-re, doc 03): CXD90014 firmware **unsigned**, only CRC32s; the 3.21 update
  repacks byte for byte (fwtool). The updater only checks the CRCs, the power-chip type and the NAND size.
- **Risk**: low for `/usr` (nflasha15) and Android (nflasha16), medium for `/system` (nflasha3),
  **critical** for the bootloader and the Darwin microcode. A real brick (Nov. 2026) was only repaired by
  micro-soldering on the SWD port (sony-a6000-re, doc 11).
- **Candidate gains**: video bitrate/GOP (tables in nflasha15, Phase 3.1). Out of reach whatever happens:
  4K, 10-bit, IBIS, touch (hardware).
- **Emulator test bench, before any real flash**:
  1. boot of a modified `/usr` or `/system` image (provisioning from the modified unpacked updater);
  2. rehearsal of flashing in updater mode over the virtual USB, then back to the official firmware
     (A6000 updater mode still "to re-check" in a6000-qemu);
  3. not coverable: bootloader and Darwin → **stay forbidden**.
- ⚠️ **a6000-fw-decomp finding (g11/g22)**: on a real camera, **6/6** rebuilt `/usr` images did not boot,
  even with identical contents. Normal boot resumes the warm-boot image (WBI, `nflasha5`), which keeps the
  table and caches of Sony's `/usr`. Only a package **without** WBI booted, cold. a6000-qemu always boots
  cold: it does not detect this trap. A real `/usr` flash would therefore also need to deal with the WBI,
  an area we cannot validate. One more reason to keep rule 4.
- `/usr` is a 155,516,928-byte **ext2**, not a cramfs as sony-a6000-re says (verified on the dump).

## To do — pending checks (state on 2026-12-02)
Done from the local session (the user's PC). Dumps, personal photos and the signing key stay
**outside the repository**.

| # | Check | State / note |
|---|---|---|
| 1 | **Installation on the real camera** (`pmca-console` v0.18 Windows, `install -f`) | ⏸️ attempted: "Switching to app install mode" then timeout, the camera disappeared from USB (no `VID_054C` for more than 90 s). Look at the **camera screen** (confirmation prompt? power-off?), then retry. Then: start the app, PIN, web server on the real Wi-Fi, `/api/shutter` |
| 2 | Shutter count on a **real photo** (JPEG + ARW) | ⬜ compare with ExifTool; photos outside the repository |
| 3 | Backup of the NAND dumps (NAS / external drive), then deletion of duplicate copies | ⬜ outside the repository |
| 4 | **Reproducibility from scratch**: `build-emulator.sh` on a clean tree, then `run-emulator.sh` with `A6K_WIFI_OPEN=1`, `A6K_SD`, QMP/camui, **without any manual step** | ⬜ |
| 5 | WPA2 in the emulator (optional): `A6K_WIFI=1`, note the `air …` lines when confirming the password | ⬜ |
| 6 | Extended bracketing (#6) | ✅ on the real A6000 (2026-12-03), original speed restored (confirmed on screen) |
| 10 | **Firmware test bench, emulator only** (user agreement): `docs/fw-lab.md` — `fwlab.py check` (byte-identical rebuild), patch of a harmless `/usr` text, boot of a separate emulated NAND | ✅ in the emulator (cold boot): patch of a `/usr` text, 1 ext2 block / 1 TPZL block, TPZL table identical to Sony's, e2fsck OK, boot up to the shooting screen, change visible, binaries intact. **No real flash** (rule 4, the WBI trap) |
| 9 | **Remote (#1) in the emulator** — page, PIN, state and Wi-Fi ✅; shutter release **impossible in a6000-qemu**: **RemoteShutter control (a tool validated on a real A6000): same CameraEx error** → emulator limit confirmed, remote photo is validated **only on the camera**. Clean failure validated in the emulator (a84f236): 45 s timeout → FAILED + 409 with the reason, responsive screen, MENU quits; the guest freezes afterwards, since the native camera is not emulated. On the camera: single photo, short intervalometer, focus, bracketing; check the photo **appears in DCIM** (does the camera save it itself?), and the logs | ⬜ |
| 7 | Reinstallation on the real camera with the **same key** (`debug.keystore` backed up outside the repository) | reminder: otherwise uninstall first through Application Management |
| 8 | OpenMemories-Tweak unlocking (writes to `Backup.bin`) | separate user decision, later |

## Validation in `a6000-qemu` (NAND dump of the user's camera, FW 3.21)
| Step | Status |
|---|---|
| a) Boot up to the shooting screen | ✅ validated (WSL2 Ubuntu 26.04, 3.21 dump read 2× identical) |
| b) Installing the RevA6000mp APK over the virtual USB (pmca-socket) | ✅ "Task completed successfully", com.reva6000mp 0.1.0 |
| c) App started: screen + PIN shown, server listening on 8080, `GET /` -> login page | ✅ (from inside the emulator) |
| c') Access from the host through emulated Wi-Fi, PIN login, gallery | ✅ open AP: IP 192.168.77.x, `/login` (wrong PIN 401, right PIN 303 + cookie), gallery 200, `/api/shutter` 200; from WSL **and** Windows (`127.0.0.1:18080`). WPA2 AP: "Cannot find the access point", cause to isolate (`ar6003_air` trace) |
| d) Logs (logcat / klog) | ✅ `wifi on: true`, `serving /mnt/sdcard on port 8080`, no FATAL |
| e) Shutter count on an emulated SD card (**synthetic** `SonyFixtures` files) | ✅ `/api/shutter` = 23456 / 23450, identical to ExifTool 13.50; gallery lists JPG + ARW |
