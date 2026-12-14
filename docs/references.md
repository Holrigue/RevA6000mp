# Reference repositories

Fetched locally into `references/` (ignored by git) with
[`scripts/fetch-references.sh`](../scripts/fetch-references.sh). **Third-party code —
never re-committed.** They are used to inspect APIs, build structures, memory offsets
and tools. Status checked on 2026-11-30 (all cloned successfully).

| Repository | Default branch | Role in RevA6000mp |
|---|---|---|
| `ma1co/Sony-PMCA-RE` | `master` | USB Mass Storage, *updatershell* mode, `.dat` decryption, APK deployment. |
| `masterflai/pmca-re-reloaded` | `main` | Rust rewrite of PMCA-RE (CLI/desktop, memory extraction). |
| `ma1co/OpenMemories-Tweak` | — | `Backup.bin` unlocking: video limit, NTSC/PAL, languages, Wi-Fi + Telnet + ADB. |
| `ma1co/OpenMemories-Framework` | — | Framework + Java wrappers for the Scalar APIs `com.sony.scalar.*`. |
| `ma1co/openmemories-ci` | — | Automated QEMU emulation scripts for Sony firmwares. |
| `ma1co/OpenMemories-Platform` | `master` | (MIT) `shell_exec_async`: the OSAL message that runs a command as root; reused in `pmca-app/jni/revamp.c` for the mod loader. Pulled as recipe-lab's `jni/platform` submodule. |
| `voxivoid/a6000-qemu` | `main` | **Main test bench.** A6000 FW 3.21 system emulator (web LCD, shell, USB, RAM injection). |
| `voxivoid/recipe-lab-sony-pmca` | `main` | **Architecture template for the PMCA app.** Film recipes, QR, root helper. |
| `CliffVale/sony-a6000-firmware-research` | `main` | FW 3.21 decryption, `nflasha` dump. |
| `RafalB82/sony-a6000-re` | `master` | Partitioning, CRC32, DSP registers, lens control. |
| `nicolvus/a6000-fw-decomp` | `main` | FW decompilation (silent shutter). **Offsets for RAM only — never flash.** |
| `Kagander/a6000-Mods` | `main` | (MIT) On-camera RAM mods for 3.21: Setup-menu rows, ISP looks; `/proc/<pid>/mem` installer with rollback; source of our NEON rule. Read 2026-12-14. |
| `nathan-real/sony-a6000-open-gate` | `main` | (MIT) RAM-only `av-cam` patches (3:2 video), `av-cam` addresses and tools; source of the warm-shutdown guard and of the liveness/timed-restore practice. Read 2026-12-14. |
| `vasilylun/SonyA6000-MinSS-mod` | `main` | (**no licence**: ideas only) Min.SS through a kernel module that patches `av-cam` code with `stop_machine` + cache maintenance; boot re-apply after WBI. Read 2026-12-14. |
| `boraeresici/Darkroom01-superapp` | `main` | (GPL-3.0) All-in-one PMCA app (recipes, time-lapse, focus stack); nothing tested on a camera yet. Ideas for the app only. |
| `DavidPisces/Relay` | `main` | (GPL-3.0) Phone app pulling JPEGs from the A6000 over Wi-Fi (DLNA). Not used. |

## Key technical facts already extracted from these references

### Test bench: `a6000-qemu`
- QEMU **v10.1.0** + `sony-a6000` machine (rebuilt with `setup-qemu.sh`, not published).
- **Requires a NAND dump of the user's own camera** (`dumps/.../nflasha.bin`) +
  the official Sony 3.21 updater, unpacked. No generic NAND exists (`Backup.bin`,
  factory calibration, personal data). Every dump path is ignored by git.
- Interfaces: web camera-body UI (`tools/camui.py`, `http://localhost:8642`), guest shell
  (`A6K_SHELL=<port>` + `tools/a6kshell.py`), virtual USB for PMCA (`-M usb-socket=...`),
  emulated Wi-Fi/NFC/HDMI/SD.
- RAM injection tools: `mods/look/` (`gammamod`, `ispctl.py`, `look.sh`, `make_hwgamma.py`).

### PMCA app architecture: `recipe-lab-sony-pmca`
- **Java + native lib (`ndk-build`, NDK r16b), no Gradle.** Built with `build.sh` / `build.cmd`.
- Package metadata: `pmca-source.yaml` (`package: com.voxivoid.recipelab`).
- Targets Android 2.3.7 (`armeabi` lib, android-14 headers), `PLATFORM_JAR` android-28.
- Writes to the camera's *settings store*; static root helper `rlisp` (no libc) for
  Picture-Profile writes outside Android root.
- QR: `com.google.zxing` + `io.nayuki.qrcodegen` (reusable for recipe export/import).

### Verified hardware offsets (source: `a6000-qemu/mods/look`)
- **ISP gamma = memory-mapped SRAM at `PA 0xF3215300`** (96 × u32, locked range
  `0xF3215300..0xF321547F`). RAM writes only; **battery out = back to stock**.
- Color matrix (verified live) pushed with `gammamod -F hwwr 0xF321550C` (writer patch `0x83b675e0`).
- The old DDR tables (`0..1024` u16, 97-word Creative-Style curve) are **inert** — writing
  them does nothing (see `docs/A6000_LOOK_MOD_ISP.md` in that repository).

### ⚠️ Reality (Picture Profiles) + project decision
The A6000 has **no** hidden Picture-Profile / S-Log firmware to "enable": gamma + matrix
must be **written** into the ISP (RAM). **`recipe-lab` has already productised this
entirely** (S-Log2/3, Cine1-4 with real Sony tables, gamuts, PP settings, setter freezing,
persistence at boot, tested on A6000). **Decision: RevA6000mp uses recipe-lab and does not
duplicate it** — see [`picture-profiles-phase2.md`](picture-profiles-phase2.md).
