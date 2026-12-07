# G0: SWD recovery kit and pre-flash checklist

> Guide prepared on 2026-12-06 for the first real flash (G2, 3.30 canary). The user has **only one camera**:
> this kit is their only safety net if a package installs but the camera no longer boots. Source:
> a6000-fw-decomp reports `docs/capture/e26-r46` (physical procedure), `r47` (first contact), `r48` (plan) and
> `r49` (successful recovery of a real A6000, 2026-11-03). This guide summarises them, it does not replace them:
> re-read them before any intervention.

## 1. What the kit is for
- **The problem.** If a package installs but the camera no longer boots (error LED), there is **no button or USB
  fallback**. Sony's Loader3 only starts the factory updater (`nflasha1`) if it finds a `\updater\mode` file.
- **The proven solution (r49).** Through the processor's (BIONZ X) SWD debug port, Loader3 is halted when it looks
  for that file, and the answer "present" is forced (register `r0 = 0`, twice). The factory updater then starts
  and waits for a firmware over USB. The **Sony return package** is installed. **Nothing is written to the NAND
  by hand**: Sony's updater does the writing.
- This path brought a stuck A6000 (faulty 3.25 package) back to the official 3.26 firmware. The camera then
  booted normally.

## 2. Shopping list (about €40 to €120)
| # | Item | Note |
|---|---|---|
| 1 | **SWD probe**: RP2040 Zero or Raspberry Pi Pico with the `debugprobe` firmware (CMSIS-DAP) | The one in r49: RP2040 Zero, `debugprobe-zero` v2.3.0. It works at a fixed 3.3 V: only valid if the pads measure 3.0 to 3.3 V (r49: 3.09 V). A J-Link EDU Mini, which adapts to the voltage, is safer but more expensive |
| 2 | Multimeter (continuity, 20 V DC) | Essential |
| 3 | Temperature-controlled soldering iron, fine tip (≤ 0.5 mm); 0.3 to 0.5 mm solder with flux | |
| 4 | Enamelled copper wire 0.1 to 0.2 mm (30 to 38 AWG wrapping wire) | Wires to the pads |
| 5 | Fine antistatic tweezers | |
| 6 | 10× jeweller's loupe or USB microscope | Highly recommended: the pads are tiny (0402/0603) |
| 7 | Gel flux, desoldering braid | |
| 8 | Phillips 00 and 000 precision screwdrivers, plastic spudger | To open the camera |
| 9 | Charged NP-FW50 battery (or a 3.8 to 4.2 V supply limited to 1 A) | |
| 10 | Antistatic mat and wrist strap | |
| 11 | Kapton tape, small labelled bags | Screws by area, holding the wires |
| 12 | On the PC: OpenOCD 0.12.0 (free) | Check the probe is recognised **before** touching the camera |

Optional: a cheap 8-channel logic analyser, only useful if SWD does not answer.

## 3. Skills needed (or to outsource)
- Open the camera following the service manual, keep the screws sorted by area and unplug the ribbons without pulling.
- **Micro-soldering**: solder 3 enamelled wires.
  - BIONZ side of **R4911** (SWCLK);
  - BIONZ side of **R4912** (SWDIO);
  - a ground.
  R4911 and R4912 are not fitted, nor is connector CN4906: solder onto their empty pads (option "5a" in r46).
- If that is beyond you, an **electronics repair shop** or a **fablab** can do the soldering. We then do the
  software part together.
- Recommended now: **practise** soldering enamelled wire on an old circuit board.

## 4. When to use it
**Only if** a package flash completes (or is interrupted) and the camera no longer boots: error LED, black screen,
no reaction to a normal power-on. **Do not open the camera as a precaution.**

Before getting the soldering iron out, try in order:
1. Remove the battery for 10 s, put it back, power on.
2. If the camera shows up in updater mode over USB (`054c:03e2`), install the return package directly
   (`pmca-console firmware -f retour-3.31/…`): no SWD needed.
3. On a `0x1063` error (Darwin NG) during an installation: power off, power on, try once more (r49 §8: the second
   try succeeded).

## 5. SWD recovery: the steps (summary of r46 to r49)
Each step has its stop criterion: if it is not met, **stop and talk about it**.

1. **Preparation, camera closed.**
   - Return package ready and audited: `retour-3.31` (Sony's tar byte for byte, see `STATUS.md`).
   - Probe recognised by OpenOCD.
   - Script `references/a6000-fw-decomp/analysis/e26-recovery/r48_updater_swd.cfg` re-read, in its version fixed
     for the single boot (r49 §7.1).
2. **Check the addresses on OUR camera (do this first, on the dump).** The script halts at Sony Loader3 addresses:
   - entry `0xc01f0000`;
   - "chk updater" `0xc01f15c0`;
   - BootMode choice `0xc01f1e16`;
   - updater entry `0xc01f1378`.
   r47 showed that this Loader3 is byte-identical to the `bootloader.bin` of an updater dump. **To be confirmed**
   for the user's dump: compare their loader to r47's before trusting these addresses.
   *Not verified so far.* The user's dumps (images of `/dev/nflasha`, MUMIN logical space) do not contain Loader3
   (checked on 2026-12-07). Possible read-only path: `pmca-console updatershell`, then the `bootloader` (BLDR)
   command; compare to the reference sha256
   `eb420385120f2cd7c9b071f67ce5808721b7de44fb78e2884a856e3c438a327f` (`analysis/camera-dumps/updater-20261020-175427`).
   Postponed by the user on 2026-12-07 (choice "B for now").
3. **Open and photograph**, battery out for 5 min. Locate R4911, R4912 and a ground (schematic: pages 50 and 51 of
   the service manual).
4. **Measurements, camera off**: no short between the pads and ground; ground continuity.
5. **Measurements, camera on, probe unplugged**: the pads must read **3.0 to 3.3 V**. If it is 1.8 V or anything
   else, do **not** connect a 3.3 V probe.
6. **Solder** the 3 wires (≤ 15 cm), hold them with Kapton, then re-check there is no short.
7. **First contact** at 100 kHz: `DPIDR = 0x3ba02477` expected (r47). Connect ground first.
8. **Force the updater** (r49 §7.2):
   1. Battery out, then back in with the switch on OFF.
   2. Start the script, then power on **with the switch**.
   3. The script forces `r0 = 0` on both "chk updater" calls.
   4. Expected: the message "actualizador en marcha" (updater running).
9. **Install the return**: `pmca-console firmware -f <retour-3.31>/firmware_packed.dat`, until "100 %" and "Done".
10. **Check**: battery out for 10 s, normal boot without OpenOCD. Expected: Mass Storage mode, and a version at
    least equal to the return's.
11. **Close up**: desolder the wires, clean with flux, reassemble in reverse order.

Pitfalls noted in r49 §3 and §11:
- OpenOCD's `sp`/`lr` aliases are misleading: read `sp_svc`/`lr_svc`;
- never two OpenOCD instances at once;
- no `kill -9` in the middle of a transaction;
- a breakpoint only re-arms after a `step`.

## 6. Checklist before the canary flash (G2)
- [ ] 2 verified dumps, kept **off the PC** (external drive) ✅ dumps made (2 identical reads per version); external copy: the user is handling it
- [ ] G1 complete: simulator (control, canary, return) and static audit ✅ 2026-12-06 (`STATUS.md`)
- [ ] Return package 3.31 ready, audited, at hand **before** the flash ✅ built and audited
- [ ] SWD kit bought, probe tested with OpenOCD (without the camera), **or** a soldering workshop identified
- [ ] Loader3 addresses confirmed on the user's camera (§5, step 2) — postponed by the user; the dumps do not contain Loader3
- [ ] Battery charged; camera without SD card; reliable USB cable plugged in directly (no hub)
- [ ] **The user's explicit go-ahead, in the session**, for THIS flash

After the canary flash, G2 only succeeds if **the canary boots AND the Sony return installs** on the camera.

## 7. Safety reminders
- Forbidden forever: bootloader, Darwin microcode, partition table, factory updater.
- One change per package; strictly increasing versions: the return (3.31) must be higher than the canary (3.30).
- Nothing touching the camera goes into the repository: dumps, RAM copies read through SWD, decrypted firmwares.
