# Testing RevA6000mp in the `a6000-qemu` emulator

Procedure **validated** on Windows 11 + WSL2 Ubuntu 26.04 with the 3.21 dump of an A6000
(see the validation table in [`roadmap.md`](roadmap.md)). The dump and everything derived
from it (`state/`, `firmware/`, `data/`) stay **on the local PC**, never in git.

## 1. Prepare (once)
```bash
scripts/fetch-references.sh
sudo apt install ninja-build pkg-config libglib2.0-dev libpixman-1-dev libsdl2-dev libgtk-3-dev \
  libslirp-dev flex bison python3-venv python3-tomli gcc-arm-none-eabi
scripts/build-emulator.sh          # QEMU (+ werror/dtc fixes) and provision/a6kcopy
```
Sony 3.21 updater (`Update_ILCE6000V321.exe`) to unpack following
`references/a6000-qemu/data/README.md` steps 1-2 (fwtool + `tools/mkdata.py`). An active VPN
can make the Sony site refuse the download ("Access Denied").

Dump: see [`unlocking-phase1.md`](unlocking-phase1.md) (validated USB method).

## 2. Launch
```bash
A6K_NAND_DUMP=/path/to/NAND.BIN A6K_WIFI=1 scripts/run-emulator.sh
```
- First launch: provisioning, then an intact copy `state/a6000.nand.pristine` (read-only)
  **before** booting. After that the dump is no longer asked for.
- `A6K_WIFI=1`: virtual access point **TestAP / testpass123**, and the app's port 8080
  forwarded to `http://127.0.0.1:18080/` (`A6K_WEB_PORT` to change it).
- Camera-body UI: `python3 tools/camui.py --qmp state/qmp.sock` → http://localhost:8642
  (**not** `--launch`, which would start a second emulator).
- Shooting screen reached in ~3-4 min.

## 3. Install the app
```bash
(cd pmca-app && ./build.sh)        # apt: aapt zipalign apksigner dalvik-exchange
                                    #      android-sdk-platform-23 default-jdk-headless
# Sony-PMCA-RE + a6000-qemu's socket backend (references/a6000-qemu/tools/pmca-socket),
# dependencies: pip install -r requirements.txt in a venv
A6K_USB=127.0.0.1:7643 python pmca-console.py install -d socket -f RevA6000mp.apk
```
- Expected: "Task completed successfully".
- Run `pmca-console.py` **without** `python -I`, otherwise "No module named pmca".
- On the camera: **MENU → Application → Application List → RevA6000mp**. The screen shows the
  server state, the **access PIN** and the served folder (`/mnt/sdcard`).

## 4. Reach the web server from the host
1. Register TestAP: **MENU → Wireless → Access Point Set.**, password `testpass123`. Like the
   real camera, it connects, gets an IP (DHCP), then **disconnects** and shows "Registered":
   that is normal (RE_WIFI.md §11).
2. Start the RevA6000mp app: it **turns Wi-Fi on** itself (`setWifiEnabled(true)`, as recipe-lab
   does), the camera reconnects to TestAP and the screen shows the IP as soon as it arrives.
   Wi-Fi is turned off when the app exits if the app turned it on.
3. Open `http://127.0.0.1:18080/` and enter the PIN shown.

Diagnostics: with `A6K_WIFI=1`, the emulator's terminal shows the `ar6003_air` trace.
- `air connected to vif 0 0`: association happened (then the WPA2 handshake).
- `air connect: no such network`: the requested SSID matches no virtual AP.
- **No line at all** after confirming the password: the CONNECT command never reached the model
  (or was ignored, too short) → the refusal comes from the camera's interface.
- `A6K_WIFI_OPEN=1` starts TestAP **without** a password, to separate a WPA2 problem from an
  association problem.

Validated state: with **`A6K_WIFI_OPEN=1`** (TestAP without a lock, automatic IP) everything
works end to end, from WSL and from Windows. With the password, the camera answers "Cannot find
the access point" (cause not isolated yet: keyboard input through QMP, or the handshake) →
**use the open AP** for tests in the meantime.

## 5. Emulated SD card (test files)
With **synthetic** files only (no personal photos in shared logs):
```bash
python3 tools/mksd.py state/sd.img 1                      # 1 GB FAT image
mmd   -i state/sd.img@@4194304 ::DCIM ::DCIM/100MSDCF
mcopy -i state/sd.img@@4194304 a6000.jpg ::DCIM/100MSDCF/DSC00001.JPG
A6K_SD=state/sd.img A6K_WIFI=1 A6K_WIFI_OPEN=1 scripts/run-emulator.sh
```
On the first boot: "Image Database File not found. Create?" → OK. Validated: `/api/shutter`
returns the same count as ExifTool (`SonyFixtures` fixtures, `tests/exiftool-crosscheck.sh`).

## 6. Logs
Guest shell: `python3 tools/a6kshell.py --port 46310`. Android runs in a `/android` chroot:
```sh
LD_LIBRARY_PATH=/system/lib busybox chroot /android /system/bin/logcat -d | grep -i reva
```
Expected: `wifi on: true state 2`, `serving /mnt/sdcard on port 8080`, no `FATAL`.

**Do not use `am start`** from the guest shell: it hangs (the `ANDROID_PROPERTY_WORKSPACE`
property points to a descriptor only `init` provides), but still starts an instance of the app.
A later launch from the menu then fails with "port 8080 already in use". Launch **only from the
menu** (MENU → Application); if there is a duplicate, restart the emulated camera.

## Known pitfalls
- **Keys through QMP** (`input-send-event`): MENU only reacts to a **long press (~900 ms)**;
  150-250 ms are ignored. The first press only wakes the display. Arrows and OK: 600 ms. Send one
  key at a time and wait a few seconds.
- **Power saving**: with no key press for ~5 min, the camera powers off then restarts (guest shell
  and app cut). Press keys regularly, or lengthen "Power Saving Start Time" in the emulated
  camera's menu.
- The camera's busybox has neither `wget` nor `nc`: to test internally, push a small ARM client
  (and delete it afterwards).
- Always restart from `state/a6000.nand.pristine` if the emulated NAND is damaged.
- **Never kill QEMU during an APK installation, or right after.** `packages.xml` then stays stale,
  followed by "Not granting CAMERA… previously installed without" and a refused installation
  (`-104`). In that case, restore `state/a6000.nand.pristine`.
- **PMCA apps' camera not emulated**: a6000-qemu's README marks "Android/PMCA app runtime" and
  "live view" ⬜. In the emulator, `CameraEx` does not load ("Could not load classes associated with
  CameraEx", "recursive native library load attempt (libcameraex_jni.so)"). Remote shooting can
  therefore not be validated there. The app detects this at startup and the remote answers
  "camera unavailable" instead of hanging.
  **Control (2026-12-02)**: a6000-fw-decomp's RemoteShutter, which fires a real A6000, gives exactly
  the same error in the emulator. It is an emulator limit, not our code.
- **After a remote photo in the emulator**: the photo never comes back. The app reports it after
  45 s ("unavailable", 409), keeps the camera open (releasing it would freeze the camera) and exits
  normally through MENU. But the guest freezes **afterwards**, since the native camera stays "taking
  a photo", as with RemoteShutter. Restart the emulator, from `.pristine` if in doubt.
- **Reinstall refused** (APK signed with another key): uninstall once through MENU → Application →
  Application Management → Manage and Remove → Delete key → OK. Since 32d934f the throwaway key
  (`pmca-app/debug.keystore`) stays the same from one build to the next.
- **Android 2.3 / Dalvik**: an `x.toString()` on an interface type (e.g. `List`) compiled by a
  recent JDK crashes (`NoSuchMethodError: java.util.List.toString`). Write `String.valueOf(x)`.
  `pmca-app/build.sh` now refuses to build an APK containing this pattern.
