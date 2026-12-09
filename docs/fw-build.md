# Building firmware packages (G1) — `scripts/fw-build/`

> Gated policy in force ([`firmware-policy.md`](firmware-policy.md)).
> These tools **build and simulate, they never flash**. Every real flash requires the user's explicit
> go-ahead in the session (rule 4), and G0 must be complete beforehand: SWD kit or donor camera, plus the
> "back to Sony" package built and run through the simulator.

## The "simulator": what exists and what it proves
There are **no public datasheets** for the BIONZ X (CXD90014), its video encoder (MCAVC) or the Darwin
microcontroller. So a faithful simulator cannot be written "from the datasheets". However, a much more faithful
simulator already exists, built through reverse engineering and **calibrated on real flashes**: a6000-fw-decomp's
**full machine** (`scripts/emu/completa.py`, on a6000-qemu). On the **user's NAND dump**, it runs:
- Sony's real kernel and userland;
- a Loader3 substitute, the BIS boot ladder and the **WBI** (warm-boot image);
- **Sony's updater itself**, which receives the `.dat` over the virtual USB (`escalera --usb`), as on the camera.

Resuming the WBI is the mechanism that made 6 flashes out of 6 fail in the past. The simulator runs that resume and
the sealing of a WBI, which the older `fw-lab` bench (cold boot only) did not. It is still a simulator. That it
reproduces **each** of the past real failures is not demonstrated here. A G1 success is a necessary condition, not
a proof.

| Question | Does the simulator answer it? |
|---|---|
| Is the package accepted by Sony's updater (format, CRC, version)? | ✅ yes (real Sony updater) |
| Does the camera reboot up to the sealed WBI and the shooting screen? | ✅ yes (BIS ladder + WBI) |
| Does the "back to Sony" package install **on top of** the experimental one? | ✅ yes (g1 chains both) |
| Does a `/usr` change (menu, text, setting) show up? | ✅ yes (screenshots) |
| Does the **video bitrate** really change? | ❌ no: the encoder is not emulated (g79/E2E-15) |
| The Darwin microcode, the shutter, the real sensor? | ❌ no (Darwin is forbidden anyway) |

For what the simulator does not cover, we take the G2/G3 route: one single change, a return package ready, and the
explicit go-ahead.

## Chain
```
fwlab.py patch --member-out IMG   modify /usr (same size, Sony's TPZL table kept if possible)
        │
fwbuild.py pair                   pair: experimental (1 change) + Sony return (official 3.21 tar, intact)
        │   ├─ policy.py guard on the tar (R1–R6), then .dat packaging (fwtool)
        │   └─ .dat read-back: the extracted tar = the built tar, and policy.py runs again
        │
fwbuild.py g1 --dump DUMP         simulator: Sony updater over virtual USB, experimental THEN return,
        │                         on a copy of the dump; sealed WBI + screenshot at each step
        │
audita_cfw.py (a6000-fw-decomp)   independent audit of the .dat (container, /usr vs Sony, boot)
        │
G2: the user's explicit go-ahead → real flash of the canary, then of the return
```

## Guard (`policy.py`, tested in CI on synthetic tars)
| Rule | Contents |
|---|---|
| R1 | **one single** change per package, only in `nflasha15` (`/usr`) or `nflasha3` (kernel, av-cam; the modified 3.38 booted) |
| R2 | always identical to Sony: Darwin, partition table, bootloader, **factory updater `nflasha1`** (the only proven recovery path, R49) |
| R3 | every other member byte-identical to Sony; nothing added or removed |
| R4 | WBI (`nflasha5`). If `/usr` changes: package **without** `nflasha5` or its line, otherwise Sony's snapshot is inconsistent with the new `/usr` (0/6 boots). If `nflasha3` (av-cam) changes: **Sony's WBI kept** (av-cam has no page in the WBI). The return: official tar **intact**, WBI included |
| R5 | consistent `part_image.sum` (CRC-32 and size of each image) |
| R6 | version strictly higher than the installed one, never already consumed, at most 3.99 (`versions.json`) |

In addition, for `/usr`: the TPZL must respect the hardware constraints (`hardware_violations`, the cause of the
"3.25" brick) and contain a valid ext2.

The check IDs in the manifest are `R1.allowed_member`, `R1.change_effective`, `R2.intact`, `R3.added`,
`R3.identical`, `R3.others_identical`, `R3.present`, `R4.no_nflasha5`, `R4.wbi_sony`, `R5.sum_present`,
`R5.sum_readable`, `R5.sum_consistent`, `R6.higher`, `R6.not_consumed`, `R6.ceiling`; the read-back of the `.dat`
repeats them with the `relu.` prefix.

## ⚠️ Known effect of a `/usr` package (a6000-fw-decomp, FILM-PB-1 report of 2026-11-28)
A package without WBI boots **cold**. But the camera **no longer rebuilds a WBI**: a gate in `im.elf` compares a
persistent counter (Backup `0x940004`) with a limit. Consequences:
- the camera stays on cold boot, so it is slower;
- **video playback no longer works** as long as that package stays installed (seen by a6000-fw-decomp on a real
  A6000).

For stills, this does not matter. **For video, it is a deal-breaker** beyond the canary. They have a fix (4 bytes in
`im.elf`, in `/usr`) that lets the camera recreate its WBI at power-off. It is verified statically, but not yet on a
real camera. The G2 canary is precisely there to check, on the user's A6000, that the Sony return (official tar with
WBI) gives back a normal camera, video playback included.

**Versions**: the updater only accepts a strictly higher version. Each real flash therefore **consumes** a version,
at most 3.99. `scripts/fw-build/versions.json` keeps the register. It is only updated after a real flash. Example
pair: canary 3.30, return 3.31. After that, any new pair must start from 3.32.

## Usage (user's PC; nothing from Sony in the repository)
Inputs: the extracted official 3.21 firmware (`references/a6000-fw-decomp/firmware/extracted/fw321/`:
`firmware.tar`, `updater.img`, `config.yaml`) and the NAND dump. Outputs go to `~/.cache/reva6000mp/fw-build/`.
An `--out` inside the repository is refused. Subcommand and flag names (`retour`, `--temoin`, …) are kept as they
were for compatibility with existing scripts and manifests.
```bash
python3 scripts/fw-build/fwbuild.py selftest
```
```bash
python3 scripts/fw-lab/fwlab.py patch --dump ~/a6000/dev_nflasha.bin --out ~/a6000/canari.nand --file <file> --find "<text>" --replace "<text of the same length>" --member-out ~/a6000/nflasha15-canari.img
```
```bash
python3 scripts/fw-build/fwbuild.py pair --change nflasha15 --image ~/a6000/nflasha15-canari.img --exp-version 3.30 --ret-version 3.31
```
```bash
python3 scripts/fw-build/fwbuild.py g1 --out ~/.cache/reva6000mp/fw-build/paire-3.30-3.31 --dump ~/a6000/dev_nflasha.bin
```
The manifest (`manifest.json`) holds the hashes, every check and the G1 result. It holds no Sony byte.

### Preparing the environment (observed on the user's PC, 2026-12-03)
- **`pmca/firmware/` is missing from a6000-fw-decomp's copy of Sony-PMCA-RE.** Its `.gitignore` excludes every
  `firmware/` path, including this Python module (reading the `.dat`, used by `pmca-console firmware`). It has to
  be copied from Sony-PMCA-RE (`references/Sony-PMCA-RE/pmca/firmware/`) into
  `references/a6000-fw-decomp/references/pmca/pmca/firmware/`, before `completa.py montar`.
- **clang and lld** are needed by `completa.py montar` (building the machine):
  `sudo apt-get install -y clang lld`.
- For fwtool: `pip install pycryptodomex pyyaml`.

### What `g1` does (`g1sim.py`)
For each package, the path is the one measured by a6000-fw-decomp:
1. resume of the dump's WBI;
2. `pmca-console firmware` over the virtual USB;
3. SWITCH_MODE, then OK confirmation;
4. power cycle of the sub-micro ("factor 13");
5. updater kernel, then Darwin;
6. 100 %;
7. BIS ladder, then sealed WBI.

Two guards are added, without modifying pmca-console or a6000-fw-decomp:
- **Bounded wait for the updater.** After SWITCH_MODE, pmca-console only waits 30 s for the device, then stops
  ("Operation timed out"). g1 keeps pressing OK and restarts `firmware` every 20 s, for at most `--updater-wait`
  minutes (10 by default). After that, a clean failure: "the updater did not reappear on USB 10 min after
  SWITCH_MODE", with the `usb-*.log` files and a `g1-blocage.png` screenshot. No endless wait.
  Other clean failures: QEMU stopped, Darwin NG `0x1063` three times, device back in normal mode three times,
  write started then interrupted.
- **Reboot by the watchdog = invalid run.** The measured path reboots into the updater through the "factor 13"
  power cycle. A `watchdog expired … resetting` means the system hung on the way. The run is marked
  `parcours_conforme: false`, and G1 fails even if the rest succeeds.

### Confidence method (goal: 90 % before a flash, user decision of 2026-12-04)
A G1 is only conclusive if the simulator is first faithful **on the same path**:
1. **Control** (`g1 --temoin`): the return, official Sony content intact, installed alone on the original dump. It
   must meet every criterion below. If it fails, it is the simulator that gets fixed, not the package.
2. **Experimental**, then **return** installed on the state left by the experimental one: same criteria.
3. Criteria for each step (`g1sim.py`):
   - installation to 100 % by the dump's updater;
   - first boot after installation: **cold** for a package without WBI (`/usr` modified, R4), like 3.52/3.53 which
     booted on a real A6000; resuming an image at that point is a failure (a snapshot of the old `/usr`, the 0/6
     case). For a package with WBI (Sony return), the path is recorded;
   - UI reached (first-start dialogs dismissed), then a power cycle (switch OFF then ON) and the UI reached again;
   - no watchdog from the first updater kernel onwards (writing the package, then everything after). Those before
     (resume of the original dump, SWITCH_MODE switch-over) concern the camera's current 3.21 system, identical for
     the control and the experimental package, which the real camera resumes without incident: recorded separately
     (`watchdog_avant_installation`) as a simulator fidelity defect, non-blocking;
   - paths (`demarrage_1`, `demarrage_2`, `LD3`) identical to the control's, apart from the expected cold/image
     difference due to the WBI.
4. **Blocked warm shutdown = INCONCLUSIVE, rerun** (decision of 2026-12-06). The simulator sometimes blocks the
   shutdown: no "sub-micro power off", 3 runs out of 15, official Sony content included (control 4). See
   [`STATUS.md`](STATUS.md). If it is the **only** anomaly (installation, first boot, UI and watchdogs compliant),
   `g1sim` marks the run `non_concluant` and `fwbuild.py g1` reruns the step on a new copy, at most
   `RELANCES_MAX` = 2 times (folders `g1-<step>-relance<k>`). The manifest records `relances` and each
   `tentatives[]`. A package that blocked the shutdown every time stays failed. Each `g1.json` records the host's
   loadavg (`charge_hote`: start, installation, cycle, end).

   "Sealed WBI" is no longer a criterion: the BIS ladder that seals it within 20 min belongs to a6000-fw-decomp's
   BIS CFWs (markers set by their installation), not to a Sony package or a canary without WBI. After installing
   3.30, the simulator did exactly what is expected of the real camera: cold boot, p1…p23, first-start dialog.
5. Then the static audit (fw-lab, `audita_cfw.py`), then **G0** (hardware safety net), then the user's go-ahead.

Every simulator fix is documented with its evidence, and the control is rerun after each one.

### Known simulator limit: NAND geometry depending on the path (diagnosis of 2026-12-04)
**Symptom.** The updater that receives the `.dat` (the camera's own, in the dump's `nflasha1`) starts, then
`MMD_MUMINBLK(mumin_setup_partition) : Error : error unknown partition table`: no partition, never a USB gadget.
g1 detects it and fails at once with "simulator limit: MUMIN state incompatible…", instead of waiting 10 min. It is a
defect of the **simulator**, not of the package.

**Cause (runs D1 to D5 on copies of the machine, nothing flashed).** The full machine's `sony-a6000` board places at
SRAM `+0x3F00` the 13 NAND dev-info words read from a 4.11 WBI of a real A6000: a **4096-block** chip (`0x1000`). The
emulated NAND and the IRAM init_param describe **2048 blocks** (`0x800`).
- Resuming an image (WBI, HOT) needs the 4.11 values: that is the path verified by a6000-fw-decomp
  (D2: with the emulator's original values, the WBI1 resume loops on the watchdog).
- Stage 1, the updater and the bis loader lay out the MUMIN state again with that geometry. With the 4.11 values,
  the partition table becomes unreadable. With the emulator's original values (fw-lab): cold boot up to the
  shooting screen (D1), updater that sees p1…p23 (D4).
- Ruled out: the `nand.ko` version (the state laid down by the 2015 module is identical), the IRAM (D3: the scan
  fails), re-provisioning with 4096 blocks (D5: the emulator's NAND model would have to be redone).

**Simulator fix 02: `sim/devinfo_by_path.py` and `sim/montar-reva.sh`.** At each reset, once the path is known in
`a6k_boot_reset`, the board rewrites the `a6k.nand-devinfo` ROM blob (which `rom_reset` copies to SRAM after this
handler, like `a6k_handoff_keep_live`):
- resumed image (HOT, `A6KW` descriptor) → 4.11 values, original behaviour unchanged;
- stage 1 and stage 2 (NAND, `A6KB`, updater) → the emulator's original values.

The fix is applied through exact anchors (refused if the source does not match a6k-emulator `28455f9` + 01) and only
to a **dedicated copy** of the machine, `~/.cache/a6000-emu/completo-reva`. The original `completo` and the reference
repositories stay untouched. g1 selects it with `--machine`; `g1.json` records `correctif_devinfo`.
```bash
bash scripts/fw-build/sim/montar-reva.sh
```
```bash
python3 scripts/fw-build/fwbuild.py g1 --out ~/.cache/reva6000mp/fw-build/paire-3.30-3.31 --dump ~/a6000/dev_nflasha.bin --machine ~/.cache/a6000-emu/completo-reva
```
On a recent gcc, building QEMU's `dtc` subproject fails with `-Werror` (`fdt_overlay.c`); `montar-reva.sh` then
reruns with `meson configure -Ddtc:werror=false`, in the copy only.

Status (2026-12-04, copies on the user's PC):
- WBI1 resume: a single `LD3 … WBI1`, dev-info "image (4.11)", no watchdog, same screen as the original machine;
- updater, **without** the bis loader: p1…p23, `sony_usb_init`, UDC registered;
- cold boot: p1…p23, then power-off "sub-micro off data: factor 8" at about 45 s. The machine without the fix
  (completo-D) does the same since the same night, while it reached the shooting screen the day before: cause
  outside the fix, to be clarified (host clock suspected);
- full g1 (canary 3.30, without the bis loader): the updater installs the `.dat` to 100 %, and 3.30 boots and mounts
  p1…p23. **G1 still fails** for two reasons, to be clarified:
  - the step-1 WBI1 resume suffered two watchdogs (same PCs as the D2 failure of the machine without the fix)
    before holding on the 3rd entry, so the path is not compliant;
  - after installation, no `OFF_BY_BIS`, and no sealed WBI within 20 min.

**Bis loader (`simloader.py`, `--updater-kmods`), first lead.** In updater mode, the loader first boots the updater
kernel with a small "bis" initramfs that loads the updater's NAND modules (`nand.ko boot_mode=1`), lays down the MUMIN
state with that module, prepares the real updater, then `reboot -f`. It does not fix the cause above on its own; it
stays available until the runs on completo-reva show whether it is still useful.
It goes through `A6K_LOADER`, which `run.sh` accepts. Guards in g1:
- failure of the bis step (`RVBX` marker at PA `0x80027F00`, with the step number) → clean failure;
- `A6KB` descriptor still in place (the updater kernel's `reboot -f` did not complete) → SoC reset through the
  monitor, like the loader, at most twice, then a clean failure.

The modules come from the `nflasha1` **of the user's dump** and never go into the repository:
1. extract `nflasha1` from a copy of the dump (FAT, offset given by `partinf.conf`);
2. pull `/boot/initrd.img` from it (`mcopy -i nflasha1.img ::/boot/initrd.img .`);
3. decompress it (`fsck.cramfs -x initrd initrd.img`);
4. pass `initrd/kmod` to g1 (`devno`, `dmac`, `ldec`, `lld`, `nand`) with `--updater-kmods`.

### Simulator fix 03: timer counters without drift (2026-12-06)
Measured during a blocked shutdown (run c2, QEMU confined to 2 cores): the 4 CPUs are idle (`cpu_v7_do_idle`,
called by `default_idle`), none is stuck in `hwtimer_on`. However, the per-CPU counters of Sony's hwtimer (ch5..8,
PA `0xF2403500 + 0x100·n`, +0xC) are offset in a stable way: ch5 is about 200 ms behind ch6, and ch8 3 ms behind
ch7. On silicon, `hwtimer_sync_timers()` starts them together and they stay aligned.

Cause, in the `hw/timer/cxd4115_timer.c` model: `chan_set_ctrl` resets the counter base on every CTRL write, which
loses the tick fraction (`muldiv64`) and the time between two clock reads. The driver rewrites CTRL at each arming,
which amounts to about 0.4 s of drift per 400 s at 2,000 writes/s (reproduced by the test).

`sim/timer_no_drift.py` no longer resets the base of a channel that runs before and after, at the same frequency. It
is applied by `montar-reva.sh`, and `g1.json` records it in `correctif_timer`. The link between this drift and the
blocked shutdown **is still to be measured**: c2 without, then with the fix.

Gap noted, not fixed (one variable at a time): according to Sony's `regs-timer.h`, the interrupt enable is
TMINT = bit 8, and the mode is in bits 5:4. The model takes bit 1 (which is part of the divider) as the enable, and
bit 8 as "reload". For the hwtimer, INT_OFF (0x1032) therefore does not mask the interrupt there.

The fix markers inserted into the machine's C source (`RevA6000mp:02-devinfo-par-chemin`,
`RevA6000mp:03-timer-sans-derive`) keep their original spelling: copies already patched on the user's PC are
recognised as such, and are never patched twice.

### Simulator fix 04: wait for the original system before installing (2026-12-08)
Before installing, the dump's own 3.21 system resumes its WBI and shows its date dialog (`rtc-lost=on`). The USB gadget
only starts once that dialog is cancelled. `completa.instala_usb` cancels it blindly (down, OK) after `g1sim`'s fixed
60 s. On 2026-12-08, a watchdog during that resume (31.9 s, the known `watchdog_avant_installation` defect, also seen
on the control) forced a second, slower resume. The keys came before the dialog, which stayed up; pmca-console
reported "No devices found", and the step failed with "pmca-console did not start SWITCH_MODE". The canary had not
even been transferred.

Fix, in `g1sim.py` only (the machine and the packages are untouched):
- the 60 s are kept; the screen is then watched every 8 s (like `reach_ui`) until the date dialog or the shooting
  screen shows, for at most `PRE_INSTALL_MAX_MIN` = 5 min (`avant-installation.png`, `avant_installation` in
  `g1.json`);
- a step lost before installation for that reason (system not ready in time, or the date dialog still up when
  pmca-console gave up) is **inconclusive** and rerun, like a blocked shutdown: it is the camera's current Sony system,
  identical for every package. Every success criterion is unchanged.

## Tests
- `scripts/fw-build/sim/test_timer_no_drift.py`: fix 03. It compiles the original and the fixed version with stubs,
  then checks the drift (reproduced, then zero), counter stop/restart, idempotence and refusals. It runs in CI.
- `scripts/fw-build/sim/test_devinfo_by_path.py`: fix 02 on a source reduced to the anchors (placement after the
  `hot` decision, idempotence, refusal of an unexpected source or of a partial fix, values, compilation of the
  inserted code if gcc is present). It runs in CI.
- `scripts/fw-build/test_simloader.py`: bis loader on a synthetic loader (cpio, insertion of the bis step, updater
  modules, refusal of an unexpected `loader.sh`, shell syntax). It runs in CI.
- `scripts/fw-build/test_policy.py`: 19 cases. It covers:
  - Darwin, the partition table, the bootloader, the factory updater;
  - two changes, an undeclared change;
  - a modified `/usr` with WBI, a return without WBI;
  - a stale `part_image.sum`, its directory lines (type 5, like `dev` at Sony), a member added or removed;
  - versions.

  It runs in CI.
- `scripts/fw-build/test_build_e2e.py`: full chain on a synthetic firmware (ext2 → TPZL → tar → encrypted `.dat` →
  read-back → policy). It also checks that the return reuses the official tar byte for byte, and tests the refusal of
  an invalid `/usr` image, of a modified Darwin and of an already passed version. It needs a6000-fw-decomp,
  pycryptodomex and pyyaml; otherwise it is skipped.
- `scripts/fw-build/test_g1sim.py`: 22 cases of the installation logic, on a fake machine:
  - the updater comes back, or never comes back (bounded failure);
  - the updater refuses the MUMIN state (immediate failure), without confusion with the stage-1 partitions;
  - bis step: descriptor stuck (one reset, then bounded failure), failure marker;
  - QEMU stopped, `0x1063` three times, back to normal mode, interrupted write, no SWITCH_MODE;
  - watchdog and factor 13 patterns;
  - fix 04: bounded wait for the original system before installing, and the inconclusive classification.

  It runs in CI.
