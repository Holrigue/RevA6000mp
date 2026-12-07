# Phase 1.1 — System unlocking (through OpenMemories-Tweak)

**Principle: we do not reimplement writing `Backup.bin`.** These unlocks already exist,
proven, in **OpenMemories-Tweak** (ma1co, GPLv3). RevA6000mp builds on it and focuses its
own code on what Tweak does not cover (web server, sync, Phases 2-3). This document
describes how to apply these settings safely and how to get the NAND dump needed by
`a6000-qemu`.

> ⚠️ Unofficial, found through reverse engineering. For a camera **you own**.
> The settings are written to `Backup.bin` through Tweak's documented mechanism
> (reversible), **never** by raw writes to `nflasha`.

## What OpenMemories-Tweak covers (A6000)
| Tab | Setting | Phase 1.1 goal |
|---|---|---|
| **Video** | "Disable video recording limit" | Removes the 29 min 59 s limit. |
| **Region** | "Unlock all languages" | Unlocks 30+ languages. |
| **Region** | PAL/NTSC selector on/off | Enables PAL/NTSC **or** removes the NTSC nag at boot. |
| **Protection** | Disable/re-enable protection | Only use if a setting fails (locked file). Re-enable afterwards. |
| **Developer** | Permanent Wi-Fi + **Telnet** (port 23) + **ADB** (port 5555) | Developer access / root shell / `adb connect`. |

The tweaks are switches on entries already present in the settings store
(`NativeTweak.Key.*` keys, e.g. `REC_LIMIT`). Tweak also writes a `TWEAKLOG.TXT` log on
the card.

## Deployment
1. Fetch the references and install the PMCA-RE dependencies:
   ```bash
   scripts/fetch-references.sh
   pip install -r references/Sony-PMCA-RE/requirements.txt
   ```
2. Plug the camera in over USB, screen showing **"USB Mode: Mass Storage"**.
3. Install OpenMemories-Tweak (interactive choice in the PMCA list):
   ```bash
   scripts/deploy-app.sh -i
   ```
4. On the camera: **Application List → OpenMemories Tweak**, then apply the tabs you
   want. **MENU** button to quit.

## Reversibility & robustness (Tweak reminders)
- Uninstalling the app does **not** undo the settings (they stay in `Backup.bin`).
- A **factory reset** may erase some settings and keep others; at worst, reinstall the
  app and apply them again.
- After tweaking, **re-enabling protection** (Protection tab) is recommended.

## Getting the NAND dump for `a6000-qemu` (unlocks Phase 2)
Reference procedure: `references/a6000-qemu/data/README.md` (step 3). **Read-only.**

Once **Telnet** is enabled (Developer tab) and the camera is on Wi-Fi:
```bash
telnet <camera-ip>
# On the camera (busybox shell). The A6000 runs Android 2.3: the SD card is only
# visible through the FUSE mount /android/mnt/sdcard, with DOS 8.3 names.
dd if=/dev/nflasha of=/android/mnt/sdcard/NAND.BIN bs=131072
busybox md5sum /dev/nflasha /android/mnt/sdcard/NAND.BIN    # both sums must match
```
### USB alternative (no Tweak, no Wi-Fi) — the method used and validated
Sony-PMCA-RE's *updater* shell: the camera reboots into update mode (the firmware is
**not** modified) and the NAND is **read** over USB.
```
pmca-console updatershell -m ILCE-6000
pull /dev/nflasha <folder>\nflasha.bin
```
- **Windows**: pass `-m ILCE-6000`. Without it, if the camera is already in updater mode
  (when "OK" has to be confirmed on screen after the 30 s delay), you get
  "Cannot determine camera model".
- No `md5sum` on the camera in this mode: **read twice** (`pull` twice into two files)
  and check they are identical (`Get-FileHash` / `md5sum`).
- Validated with pmca-console v0.18 on an A6000 on 3.21: two identical reads,
  506,462,208 bytes.

- Size ≈ **483 MiB** (506,462,208 bytes). The camera has little free RAM (≈ 20 MB): close
  other apps, do not run the dump during an app installation.
- **Never** run a command with `of=/dev/nflasha*`: writing the NAND can brick the camera.
- Copy `NAND.BIN` to the computer and **re-check its MD5**: it must be identical.

Prepare the emulator once: `scripts/build-emulator.sh` (QEMU + the guest helper
`provision/a6kcopy`, needed for provisioning). On the first launch, `run-emulator.sh`
provisions `state/a6000.nand` and immediately makes a read-only intact copy
(`state/a6000.nand.pristine`), before any boot.

The raw dump is given **as is** to the emulator (no `fwtool`: `fwtool.py` is used to unpack
the **Sony 3.21 updater**, the other required input — `data/README.md` steps 1-2):
```bash
A6K_NAND_DUMP=/path/to/NAND.BIN scripts/run-emulator.sh
```
> The dump contains personal data (serial number, device name, Wi-Fi, registered faces).
> It is covered by `.gitignore` (case-insensitive patterns: `*.BIN`/`*.bin`, `DUMP.DAT`,
> `nflasha*`/`NFLASHA*`): **never commit or share it**.

## Where RevA6000mp fits
RevA6000mp does **not** duplicate these tweaks. Its `pmca-app` brings the web server,
sync, and the Phase 2-3 tools. For basic unlocking, we recommend and deploy the official
OpenMemories-Tweak app.
