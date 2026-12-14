# Safety & validation protocol (MANDATORY)

Goal: **zero bricks.** No change touches the critical NAND irreversibly, and everything
low-level is volatile in RAM.

## The 4 rules

1. **Zero risky writes to `nflasha`** outside the gated firmware policy (rule 4), nor to any
   critical partition (boot, calibration, `Backup.bin` outside documented paths). System
   unlocking goes exclusively through the proven mechanisms of `OpenMemories-Tweak`.
2. **Every low-level hook is 100 % volatile in RAM** — reversible by simply removing the
   battery. Nothing is written to flash.
3. **Validation in `a6000-qemu` BEFORE any hardware test**, with the NAND dump of the
   user's own camera. Honest exception: the emulator does not run the ISP, so the
   *rendering* of a look can only be checked on the camera (see below).
4. **Custom firmware: gated only** (user decision, 2026-12-03; details in
   [`firmware-policy.md`](firmware-policy.md)):
   - **G0, safety net:**
     - 2 verified dumps;
     - a recovery kit (SWD probe + soldering) or a donor camera;
     - for each package, a "back to Sony" package (higher version, Sony content, audited) prepared **beforehand**;
   - **G1:** static + cold boot in `a6000-qemu` (`scripts/fw-lab/`) + full package audit;
   - **G2:** first real flash = harmless canary, **without WBI** (`nflasha5`), with a verified Sony return;
   - **G3:** one single functional change per package.

   **Every real flash requires the user's explicit go-ahead.** Never: bootloader, Darwin
   microcode, partition table. A reversible RAM path is always preferred when one exists.
   Reminder: without a prepared return package, a boot failure can only be repaired by opening
   the camera (SWD, a6000-fw-decomp R49).

## Hardware no-gos (physical limits of the sensor / BIONZ X bus)
**Never** try to implement: **4K** video, **10-bit** sampling, mechanical **IBIS**
stabilisation, **touch** support.

## Validation workflow per change

```
  Idea  ─▶  Documented offset/API (reverse-engineering-notes/ + references/)
        ─▶  Implementation
        ─▶  Test in a6000-qemu (local NAND dump)           ◀── mandatory
        ─▶  [if ISP rendering] controlled test on the camera, look backed up first
        ─▶  Document the result (status: theoretical / qemu-ok / hw-ok)
```

- **Back up before writing.** E.g. ISP gamma: `gammamod hwdump 0xF3215300 96 orig.bin`
  and pull the file to the PC *before* any write; restoring rewrites `orig.bin`.
- **Memory access locked by default.** `gammamod` restricts writes to
  `0xF3215300..0xF321547F` unless `-F`: only lift the lock with a verified address.
- **Worst case = battery removal.** A RAM glitch at worst freezes capture; the next boot
  is 100 % stock. No state is persistent. Two precisions (2026-12-14, from other A6000 RAM-mod
  projects, see [`mod-loader.md`](mod-loader.md)):
  - the **power switch is not a reset**: it suspends to RAM and RAM changes survive it. After a
    freeze, wait for the card lamp to go out and **pull the battery** (not the switch: a normal
    shutdown may save settings from RAM you no longer trust);
  - property `0x510023` of `Backup.bin` must not be 1 (it would select a warm shutdown that
    writes a RAM image to flash); the mod loader checks it before every write.
- **No NEON in native code.** An Advanced SIMD instruction in user space halts the camera
  (Sony's exception monitor); the native build refuses it.
- **Video-path RAM changes**: check live view is still alive after writing, and keep a timed
  restore guard while testing (a slightly wrong sensor window froze live view on another A6000).

## What the emulator does NOT guarantee
`a6000-qemu` validates boot, UI, USB/PMCA, buttons, the shell and memory search —
**not ISP rendering nor the video encoder**. Look, LUT and image-pipeline changes must
therefore go through a final controlled test on a camera the user owns, with a prior backup.

## Sensitive data — never commit
The NAND dump contains: serial number, device name, Wi-Fi settings, registered faces.
Together with proprietary firmware binaries, they are all covered by
[`.gitignore`](../.gitignore) (`*.bin`, `nflasha*`, `Backup.bin`, `*.ARW`, keys, `.env`…).
Dump paths are passed as arguments/environment variables, never hard-coded.
