# Mod loader from the SD card

Status: 🟡 step 2 done **in `a6000-qemu` only** (2026-12-10); nothing run on a real camera yet.
Decided 2026-12-08 (Gabriel): load mods from the card at every start-up, in RAM, through the
RevA6000mp app, instead of flashing (G2 stays prepared but optional).

Code: `pmca-app/jni/revamod/revamod.c` (root helper), `pmca-app/jni/revamp.c` (JNI root shell),
`pmca-app/jni/build-native.sh`, `com.reva6000mp.mods.ModPlan` (card reading + `plan.bin`, tested
in `ModTests`), `com.reva6000mp.app.ModLoader` / `ModBootReceiver` (Android glue). Building the
native parts needs the **Android NDK r16b** (`ANDROID_NDK=… pmca-app/build.sh`); without it the APK
is built as before, with no mod loader.

## Why this shape

- **No real boot from the card on the A6000.** Loader3 reads only the NAND; changing it is a
  hard no-go (see [`safety-protocol.md`](safety-protocol.md), rule 4). So "loading from the card"
  means: the already-installed app reads the card at each start-up and patches **RAM only**.
- **Reversible by design.** Every change lives in DDR or ISP MMIO. Taking the battery out (or the
  card out, see *Bypass*) gives the stock camera back. Rules 1 and 2 of the safety protocol hold.
  **The power switch is not a reset**: switching off only suspends to RAM, so the writes (and the
  journal) survive it; after a battery pull the camera resumes from Sony's factory snapshot (WBI)
  and the writes are gone (vasilylun/SonyA6000-MinSS-mod and nathan-real/sony-a6000-open-gate, both
  measured on their A6000 3.21). One exception guarded below: the *warm shutdown* setting.
- Same idea as Magic Lantern / AlphaPrism, with the RevA6000mp app as the single entry point.

## What we reuse (and credit)

From recipe-lab (`references/recipe-lab-sony-pmca`, **GPLv3**, same licence as this project; credit
in the source headers and in [`references.md`](references.md)):

| Piece | recipe-lab | Use here |
|---|---|---|
| Root | `NativeShell.exec` → OpenMemories-Platform `shell_exec_async` (JNI). Runs as root **outside** the Android chroot: every path gets the `/android` prefix. Async, no output, **one command at a time**, ≤ 255 chars. | Same, through our own small JNI lib (`librevamp.so`) built against OpenMemories-Platform. |
| Helper | `rlisp`: freestanding (no libc) ARM binary shipped as `lib/armeabi/librlisp.so` so the installer unpacks it executable; writes through `/dev/mem`; always ends its log with one `RESULT …` line. | Our own helper `librevamod.so`, same packaging and result protocol, own code. |
| Guards | `bodies.h`: model + firmware row, and the **32 bytes** at each patched address must match the original (or our own patch), otherwise `RESULT REFUSE` and nothing is touched; a permanent refusal drops `stop` to end the boot loop. | Same rule, per patch (see *Guards*). |
| Start-up | Receiver for `com.android.server.DAConnectionManagerService.BootCompleted` (ScalarA's own event, ~20–25 s after power-on, card mounted), needs `RECEIVE_BOOT_COMPLETED`. The event is **sent again each time the app opens**: guard with a static flag. | Same receiver in our app. |
| RAM map | `/proc/iomem` "System RAM" ranges; `/dev/mem` is read only inside them. | Same, plus an explicit write allow-list. |

The approach itself (ISP tables through `/dev/mem` by a freestanding helper) goes back to
ivica00/bionz-x-research `mods/arri_isp` (MIT), which targets CXD90045 (A6400/A6100), not the
A6000's CXD90014.

## Card layout

```
REVA/MODS/
  DISABLE              (optional, any content) → the loader does nothing at all
  ORDER.TXT            (optional) one mod folder per line; default = alphabetical
  LOADER.LOG           written by the app/helper, one block per start-up
  _WORK/               the loader's work files (body, plan.bin, the helper's log); not a mod
  <mod>/MOD.TXT        manifest (below)
  <mod>/PATCH.TXT      declarative patches (below)
  <mod>/*.bin          optional data blobs referenced by PATCH.TXT (≤ 64 KiB each)
```

Folder names: the camera mounts the card with 8.3 short names (`20-gamma-hold` is seen as
`20-GAM~1`). Use **short upper-case names** (`20-GAMMA`) so `ORDER.TXT` and the log match what
you see on a computer.

`MOD.TXT` (key=value, ASCII):

```
id=ping
version=1
model=ILCE-6000
firmware=3.21
kind=ping | patch
title=Root ping
reapply=0          # keep-alive loop: not implemented yet, any value but 0 is refused
```

`PATCH.TXT`, one line per write, applied in order, all-or-nothing:

```
# region  address      expect (32 bytes hex, "-" for MMIO tables)   data
ddr       +0x626414    00f5a8304ff4c07200f540...                    hex:7047      # bx lr
mmio      0xF3215300   -                                            file:gamma.bin
```

`ddr` addresses are offsets into av-cam's image (its base is found by signature at run time, as
`rlisp probe` does), never absolute.

**No scripts, no executables on the card.** The helper only understands `ping` and declarative
writes. A mod cannot ask for a shell command; this keeps "what a card can do" small and auditable.

## Guards (all must pass, else the mod is refused, `MOD <id> REFUSE <why>`, and none of its bytes is written)

1. **Body**: `MOD.TXT` model and firmware equal the camera's (`model.name` property and firmware
   read by the app, written to `body` like recipe-lab). First supported row: ILCE-6000 3.21.
2. **Region allow-list** compiled into the helper, per body row:
   - `ddr`: inside av-cam's code image only;
   - `mmio`: named ISP blocks only (gamma 0xF3215300 × 384 B, matrix 0xF321550C × 36 B to start).
   Anything else (other RAM, other MMIO, any `/dev/mtd*`, `/dev/block/*`, Backup.bin) is
   refused. The helper never opens a flash device.
3. **Expect bytes**: for `ddr`, the 32 bytes at the address must equal `expect` (stock) or the
   mod's own result (already applied). Any third state → refuse the **whole** mod.
4. **Size caps**: ≤ 64 writes per mod, ≤ 64 KiB per blob, ≤ 16 mods.
5. **Journal**: before each `ddr` write, the helper saves the original 32 bytes to
   `/android/revamod/undo.bin`, so `off` can restore without a reboot (only where our bytes are
   still there). That path is on the chroot's root, a **tmpfs**: the journal disappears with the
   RAM writes at a battery pull, and survives with them across the power switch (suspend to RAM),
   where the next start-up's `apply` reports `ALREADY`. Not on the card (it can be swapped), and **not in the
   app's data dir nor in `/tmp`: on the A6000 both are vfat on flash** (`/android/data` =
   `nflasha17`, `/tmp` = `nflasha10`, seen in the emulator's `/proc/mounts`). `mmio` writes are
   not journalled: the camera writes its own tables back at its next event.
6. **One patcher at a time**: if `RECIPLAB/ISP/look.txt` exists (a recipe-lab picture profile is
   active), any mod touching the ISP tables or overlapping recipe-lab's two setters is refused by
   the app; the helper refuses `mmio` writes on its own when a setter is patched by someone else
   (not by a write in our journal). Two patchers fighting over the same setters is a known trap.
7. **Warm shutdown off** (added 2026-12-14): before any write, `apply` reads property `0x510023`
   of `/setting/Backup.bin` (read only; format and checksum as Sony-PMCA-RE's parser) and refuses
   everything (`RESULT REFUSE warm shutdown set`) when it is 1, or when the file cannot be read
   cleanly (`REFUSE backup unreadable`). Source: open-gate's `SAFETY.md` rule 4 (static analysis
   there: 1 selects a "warm" shutdown that writes a RAM image to flash, which could make a RAM mod
   outlive a battery pull). `probe` and `revamod warm <dir>` print `WARM <value>`.
8. **No NEON in what we ship** (added 2026-12-14): an Advanced SIMD instruction in user space
   raises an illegal-instruction fault and Sony's exception monitor then halts the camera
   (Kagander/a6000-Mods, measured). `jni/build-native.sh` builds the helper with
   `-mfloat-abi=soft` and refuses any NEON instruction or NEON build attribute in both native
   libraries (`objdump` + `readelf -A`); a NEON test object is caught by the same check.

## Bypass (start without mods)

In order of reliability:

1. **Take the card out** (or start without it): no `REVA/MODS`, nothing loads. Always works.
2. `REVA/MODS/DISABLE` file.
3. Menu entries *Mods → Off now* (helper `off`: restore from the journal) and *Disable at start*:
   **not wired yet** (the helper's `off` works, see the validation below).
4. *Key held at start-up* (e.g. AEL, scan code 532): **to verify**. The receiver runs without an
   activity; reading a held key from there is not proven. Not relied on for safety.

And always: battery out = stock camera (not the power switch, see *Why this shape*).

## Start-up sequence

1. `BootCompleted` → receiver. One run per process (static flag): opening the app also runs the
   loader once if no boot run happened in that process, and the event Sony re-sends when the app
   opens is then ignored.
2. The app reads `REVA/MODS`, parses manifests in Java (pure, unit-tested), drops mods for other
   bodies, writes `plan.bin` + `body` to `REVA/MODS/_WORK`.
3. `NativeShell.exec("/android<lib>/librevamod.so apply /android/mnt/sdcard/REVA/MODS/_WORK")`.
4. The helper re-checks everything itself (it never trusts the Java side), applies mod by mod
   (each mod checked whole before any of its bytes is written), and writes `log`: one
   `MOD <id> OK | ALREADY | REFUSE <why>` line per mod, then `RESULT OK` / `REFUSE …` / `ERR …`.
5. The app appends the outcome to `REVA/MODS/LOADER.LOG`. If the log never appears (shell busy,
   e.g. recipe-lab's 2-minute boot loop), resend like recipe-lab (`RESEND_POLLS`, `RESENDS`).

Re-application: some RAM values are rewritten by the camera (recipe-lab sees the ISP init rewrite
gamma 30–60 s after boot). Patching a **setter** to `bx lr` sticks; writing a **table** alone does
not. A mod sets `reapply=` if it needs the recipe-lab-style keep-alive loop.

## Known traps

- Settings Sony saves itself (Backup.bin): a mod must not change something the camera then
  persists. RAM patches of code/ISP only.
- The OSAL shell runs one command at a time and drops the others silently.
- The emulator has **no sensor and no encoder**: it can prove the loader, the guards and code
  patches, not an image look or a bitrate.
- `am start` in the emulator does not give the real camera hand-off: start the app from the menu.

## Validation in `a6000-qemu` (2026-12-10)

Emulated card with test mods: `ping`; `gammahold` (`ddr +0x626414`, `bx lr` on the gamma setter,
recipe-lab's own patch); `gammaword` (`mmio 0xF3215300`, two words; the emulator's `0xF0000000`
region is a register file that reads back what is written, there is no ISP behind it); `wrong`
(32 wrong expected bytes); `outside` (`mmio` past the gamma block).

- ScalarA's `BootCompleted` **does reach the receiver in the emulator** (~30 s guest time after
  power-on), and the loader runs through Sony's root shell: `REVAMOD 1 apply uid=0`.
- `ping` OK, `gammahold` OK, `gammaword` OK (read back), `wrong` → `REFUSE ddr bytes differ`
  with nothing written. The app refuses `outside` (`mmio outside the allowed ISP blocks`) before
  the helper sees it.
- `probe` finds av-cam at `0x83541000` (the row's base), System RAM `80000000-bfffffff`.
- Applying again: `MOD gammahold ALREADY`, nothing rewritten. `off`: `RESTORED 1`, the
  anchor reads stock again, journal empty.
- Cold-boot runs with nothing but `ping`, with `bx lr` only, with `mmio` only, and with both,
  then the app opened from the menu: no fault, card still mounted, ~90 s guest time watched for
  the combined case.
- ⚠️ Seen once, **not reproduced**: right after a PMCA reinstall (the camera restarts) the app was
  opened while root-shell writes were made to the card; ~20 s later Sony's `im.elf`
  (Appframework) aborted itself (`SIGABRT`, console in `Exception>`) and the card was lost
  (`Transport endpoint is not connected`). The same mods from a cold boot never did it. Keep an
  eye on it; on the camera, never open the app during an installation.
- Emulator time runs slower than the wall clock (about 1 guest second for 3 to 4 real ones):
  wait on `/proc/uptime`, not on `sleep`.

## Lessons from other A6000 RAM-mod projects (read on 2026-12-14)

All on firmware 3.21; details and licences in [`references.md`](references.md).

| Project | What it proves on a real A6000 | What we take |
|---|---|---|
| `Kagander/a6000-Mods` (MIT) | An app installs mods in RAM from the camera itself: rows in Sony's own Setup menu (page 6), ISP looks (LogC3, S-Log2, B&W, Classic Chrome). Writes `im.elf` through `/proc/<pid>/mem`, checks every region's original bytes, reads each write back, rolls everything back on any failure; payloads relocated per boot. | Guard 8 (NEON). Their failure-path tests (forced short write → full rollback; second install refused) as the model for ours. Native Setup-menu rows as an **option** for the "Mods" menu. |
| `nathan-real/sony-a6000-open-gate` (MIT) | `av-cam` bytes changed in RAM through `/dev/mem` take effect (3:2 video recorded); a slightly wrong sensor window **froze live view** twice (battery pull recovered it). | Guard 7 (warm shutdown). For any video-path mod: a **liveness check** after writing (their first tool printed "finished" on a frozen image) and **timed restore guards** while testing. Some parameters are keyed by mode number: change one table, check the others. Their `av-cam` addresses and analysis tools (Ghidra scripts, unicorn emulation of Sony functions) for the bitrate search. |
| `vasilylun/SonyA6000-MinSS-mod` (**no licence: ideas only, no code**) | A **code** hook in `av-cam` (Min.SS) through a kernel module (`insmod`, exact `vermagic` `3.0.27_nl-rt106 SMP preempt mod_unload ARMv7 `): `stop_machine()` + ARMv7 cache maintenance while patching. Re-applied after a battery pull by the app's boot receiver. | When a `ddr` **code** patch on a hot path does not take (stale instruction cache) or must be atomic, add a kernel-module path (`stop_machine` + cache flush) behind the same guards. Not needed for data tables (open-gate) or a cold setter (`bx lr`, recipe-lab). |

## Plan

1. ✅ Study and design.
2. ✅ Loader + helper (`ping`, `probe`, `apply`, `off`) + receiver + Java parser with tests,
   validated in `a6000-qemu` (above).
2b. ✅ Safety additions of 2026-12-14: guard 7 (warm shutdown), guard 8 (no NEON), `llseek`
   result buffer fixed (the kernel writes a 64-bit offset; the helper gave it 32 bits).
3. ⬜ First harmless RAM mod (`ping`, then `gammahold`), emulator first, then the real camera
   **with Gabriel's go-ahead**. Check on the camera: `WARM 0`, `RESULT OK`, live view still live,
   then a battery pull gives stock back.
4. ⬜ Video bitrate (priority no. 1): read-only search in `av-cam` for the encoder configuration
   (which of the three AVC encoder programs in `/usr/sabin` is used, where the rate is set), from
   open-gate's addresses and tools and RafalB82's notes. Then one small RAM change, measured on the
   camera on a short clip (`ffprobe` bitrate against a stock clip; open-gate measured ~48 Mb/s for
   1080/30p), with a liveness check and a timed restore. A firmware package only if no RAM path.
5. ⬜ Code-patch path with cache maintenance (kernel module), only if step 4 needs a code hook that a
   plain `/dev/mem` write does not make effective.
6. ⬜ "Mods" menu: in the app (chosen path for menus), or later as native Setup rows like
   a6000-Mods (user's choice).
7. ⬜ Looks as declarative mods (LogC3, S-Log2…): after a licence check of their source (voxivoid's
   look kit, licence "see upstream").
