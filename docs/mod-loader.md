# Mod loader from the SD card — design (step 1)

Status: 🟡 design only, nothing implemented. Decided 2026-12-08 (Gabriel): load mods from the card
at every start-up, in RAM, through the RevA6000mp app, instead of flashing (G2 stays prepared but
optional).

## Why this shape

- **No real boot from the card on the A6000.** Loader3 reads only the NAND; changing it is a
  hard no-go (see [`safety-protocol.md`](safety-protocol.md), rule 4). So "loading from the card"
  means: the already-installed app reads the card at each start-up and patches **RAM only**.
- **Reversible by design.** Every change lives in DDR or ISP MMIO. Taking the battery out (or the
  card out, see *Bypass*) gives the stock camera back. Rules 1 and 2 of the safety protocol hold.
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
  <mod>/MOD.TXT        manifest (below)
  <mod>/PATCH.TXT      declarative patches (below)
  <mod>/*.bin          optional data blobs referenced by PATCH.TXT (≤ 64 KiB each)
```

`MOD.TXT` (key=value, ASCII):

```
id=ping
version=1
model=ILCE-6000
firmware=3.21
kind=ping | patch
title=Root ping
reapply=0          # seconds of keep-alive loop, 0 = apply once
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

## Guards (all must pass, else `RESULT REFUSE <why>` and nothing is written)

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
5. **Journal**: before writing, the helper saves the original bytes to an `undo.bin` in the app's
   private work dir (RAM disk), so `off` can restore without a reboot. The card never holds the
   undo (it can be swapped).
6. **One patcher at a time**: if `RECIPLAB/ISP/look.txt` exists (a recipe-lab picture profile is
   active), any mod touching the gamma/matrix setters or ISP tables is refused
   (`REFUSE recipe-lab active`). Two patchers fighting over the same setters is a known trap.

## Bypass (start without mods)

In order of reliability:

1. **Take the card out** (or start without it): no `REVA/MODS`, nothing loads. Always works.
2. `REVA/MODS/DISABLE` file.
3. Menu entries *Mods → Off now* (helper `off`: restore from the journal) and *Disable at start*.
4. *Key held at start-up* (e.g. AEL, scan code 532): **to verify**. The receiver runs without an
   activity; reading a held key from there is not proven. Not relied on for safety.

And always: battery out = stock camera.

## Start-up sequence

1. `BootCompleted` → receiver (skip if the app is in front: static flag).
2. The app reads `REVA/MODS`, parses manifests in Java (pure, unit-tested), drops mods for other
   bodies, writes a compact `plan.bin` + `body` to its work dir, deletes `stop`/`log`.
3. `NativeShell.exec("/android<lib>/librevamod.so apply /android<dir>")`.
4. The helper re-checks everything itself (it never trusts the Java side), applies, and writes
   `log` ending with `RESULT OK n=<mods>` / `REFUSE …` / `ERR …`.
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

## Plan

1. ✅ (this doc) Study and design.
2. ⬜ Loader + `ping` mod in `a6000-qemu`: JNI lib, helper (`ping`, `probe`, `apply`, `off`),
   receiver, Java manifest parser with tests; check that the emulator sends `BootCompleted`.
   Expected: `RESULT PONG uid=0` in `LOADER.LOG`, and a `REFUSE` for a mod with a wrong body or
   wrong bytes.
3. ⬜ First harmless RAM mod, emulator first, then the real camera **with Gabriel's go-ahead**.
4. ⬜ Picture-profile and video-bitrate mods (bitrate only if a RAM rate-control table exists,
   see roadmap 3.1).
