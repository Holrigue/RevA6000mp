# Current status and resume point

> Read first by any new session (after `CLAUDE.md`). Update at the end of every notable step:
> **what is measured** (with its source), **what is assumed**, the next action. Do not copy here the technical
> details that live in the reference docs: point to them.

Last update: 2026-12-14.

## Current goal
First custom firmware, through the gated policy ([`firmware-policy.md`](firmware-policy.md)).
The user aims for **~90 % confidence before any flash**, even if it takes long (decision of 2026-12-04).
The camera is discontinued and no longer supported by Sony: reverse engineering to give it a second life is the very
purpose of the project; caution is about not losing the camera, not about avoiding the study.

| Gate | State |
|---|---|
| G0 safety net | 2 dumps ✅ (2 byte-identical reads per version); copy off the PC: the user is handling it. **A single camera.** SWD kit: bought **only if needed** (user decision, 2026-12-06). Loader3 addresses not verified on their camera (postponed, choice "B"). Worst case (power cut at 50 %) recovered in the simulator. Guide: [`g0-swd-kit.md`](g0-swd-kit.md). |
| G1 static + simulator | Pair canary 3.30 (`/usr` text, without WBI) + return 3.31 built and checked (`fwbuild.py pair`). **Simulator: G1 OK on 2026-12-06** (control, canary, return; 2 passes). **Static audit OK** (a single file changed). **G1 complete.** |
| G2 real canary | Not started; to be planned (user, 2026-12-07). Ready on the tooling side; the flash awaits the **user's explicit go-ahead**, in the session. Succeeds only if the canary boots AND the 3.31 return installs on the real camera. |
| G3 one feature per package | After G2. Feature inventory done on 2026-12-07 (see "Plan for what comes next"). |

## G1 simulator: where we are
Details and commands: [`fw-build.md`](fw-build.md).

**Measured (copies on the user's PC, no flash):**
- `completo-reva` machine = a6000-fw-decomp's full machine + fix 02 (NAND dev-info by path), set up by
  `scripts/fw-build/sim/montar-reva.sh`. WBI resume stable outside g1 (3/3), the dump's updater: p1…p23 without the
  bis loader.
- The 3.30 canary installs to **100 %** through the dump's updater; it boots **cold**, mounts p1…p23 and shows the
  first-start dialog: the expected behaviour of a package without WBI (like the real 3.52/3.53).
- Watchdogs during the resume of the original dump in the g1 context (before the package is written): a simulator
  fidelity defect, to be watched through the control.

- **1st control** (return 3.31 = Sony content, `5fb9d14`): installed to 100 %, **no watchdog** (neither before nor
  after installation), `LD3 WBI1` resume after installation, shooting screen shown ("NO CARD", stabilisation icon;
  without the bottom bar). Failed only on UI detection: without a sensor image the screen is almost black and the
  mean luminance (`negra()`) took it for a screen that is off. Fixed: count of lit pixels (`g1sim.lit_pixels`).

- **3rd control** (`da09cdc`): after installation, **everything passes**: UI on the 1st boot (`LD3 WBI1` resume),
  power cycle (warm shutdown, HOT resume), UI on the 2nd boot (full shooting screen, bottom bar included), **no
  watchdog** from the updater kernel onwards. Marked failed only because of watchdogs that happened BEFORE (resume of
  the original dump ×2; SWITCH_MODE switch-over by watchdog instead of the "factor 13" cycle), which the old split
  counted. Split fixed: from the first updater kernel onwards.

- **4th control** (`281bf14`): installation, UI, 0 watchdog; failure at the power cycle. Dedicated measurement
  (4 passes, same NAND): the warm shutdown completes in **12 s** or **never** (10 min) — 2 blockings out of 3 with
  usb-socket, 0 out of 1 without. Blocked: the sub-micro receives ~48 shutdown requests/s without a decision, the
  kernel only logs "hwtimer_on … has caught up expire" (several per ms), the klog stops before any "suspend".
  A longer delay would change nothing: **simulator defect**, not the package's.

- Following series (q1, q2, i1…i3, 2026-12-05): with usb-socket, the shutdown completes for p2, q1, q2 and control 3,
  but blocks for p1, p3 and control 4 (**4 out of 7**); without usb-socket, 1 out of 1. A pass that completes:
  "UDIF: suspend start … PM: late suspend … CPU1..3: shutdown", then IRAM code and p0.10. A blocked pass: never a
  "suspend start" ⇒ blocking **before the drivers freeze**. The sub-micro is passive (it decides on the p0.10 edge).
- `-icount shift=auto,sleep=on` (3 passes): **inconclusive**, the WBI resume does not restart (nothing in 605 s after
  "LD3 WBI1"). Dropped: it changes timing, and a6000-qemu `RE_HWTIMER.md` (r4) shows the warnings remain under icount.

**Assumed / open:**
- Shutdown blocking, hypothesis under verification: **endless loop in `hwtimer_on`** (Sony source
  `mach-cxd90014/hwtimer.c` l. 94-111, IRQs off). It re-arms at COUNT + 10 µs as long as the COUNT read-back has
  caught up with the deadline. On silicon the window is under 1 µs; in QEMU without icount, COUNT follows the host
  clock and every MMIO access takes the BQL (contention with usb-socket?), so the loop may never exit.
  a6000-qemu `RE_HWTIMER.md` deems these warnings benign, but only observed them at idle. Run requested: vCPU PCs and
  ch5..8 registers during a blocking, and chaining of the "caught up" lines. If the hypothesis is confirmed:
  simulator fix 03, presented to the user before use.
  **Weakened (2026-12-06)** by chaining the p1/p3 lines: the bursts are 2 to 15 rounds at ≈ 30 µs steps
  (printk ≈ 20 µs + 10), then the loop exits; there are 8 to 540 ms between bursts. The kernel is alive, the storm
  would be a symptom. Next lead: user space or task freezing, linked to usb-socket (shutdown with the USB cable
  plugged in?). Measurement B: 4 runs without blocking (total with usb-socket: 8 OK, 3 blocked). **p1 and p3 had
  blocked without any USB peer** ⇒ "open USB session" lead ruled out. The 3 blockings are grouped in time (Dec 4,
  11:45 to 12:22) ⇒ host load suspected. Next run (user agreement on 2026-12-06, version chosen to spare their PC):
  **QEMU confined to 3 cores** (`taskset`), 4 runs, a single variable, HMP probe at the first blocking. Then the user
  decides: 2 cores, or loading the whole PC (initial plan) if needed.
  **c3 result**: 4/4 complete (8 QEMU threads checked on 0-2, UI at 119-120 s). One slow run: decision at ~60 s,
  215 acks instead of ~75 ⇒ the shutdown duration varies, with a long tail; would the blockings be its extreme?
  Total with usb-socket: **12 OK, 3 blocked**, the 3 on Dec 4 between 11:45 and 12:20. Starving to 3 cores is not
  enough to reproduce the blocking. Run c2 (2 cores, 4 runs) in progress: last reproduction attempt (the user let me
  choose what comes next). Cleaning up the `diag/` copies is postponed to the end of the investigation.
- **Run c2 (2 cores): BLOCKED on the 1st run** (2026-12-06), but differently from p1/p3: no ack, the shutdown
  request is never sent. HMP probes (symbols resolved with the kallsyms of the 3.0.27 kernel from the camera dump
  "senser-shell"): the **4 CPUs are idle** (`cpu_v7_do_idle+8`, LR `default_idle+0x28`), nothing is runnable, and no
  CPU is in `hwtimer_on` ⇒ **loop hypothesis refuted**. Counters ch5..8 are **offset by ~200 ms** (ch5 behind),
  whereas they are synchronised on silicon ⇒ defect of the timer model (base reset on each CTRL write) ⇒ **fix 03**
  ([`fw-build.md`](fw-build.md)). The link with the blocking is still to be measured: c2 without, then with fix 03.
- **Reference before the fix (c2b, 3 runs at 2 cores)**: no full blocking, but 2 very slow shutdowns (decision at
  ≤ 180 s and ≤ 240 s, 634 and 914 acks) and a slow UI (Date/Time dialog coming back: 8 and 12 dialogs, 355 and
  520 s). At 2 cores, in total: 1 blocking out of 4, 2 slow out of 3. Drift measured just before "o" (~90 s of
  counter): ch5 ~23 ms behind ch6 (up to 31 ms), ch7 ~5-6 ms ahead; ~200 ms at ~700 s (c2 e1) ⇒ the drift grows
  over time. Fix 03 is applicable to `completo-reva` (`--check`), but not compiled yet: waiting for the user's
  agreement. Caution: `completa.dmesg()` sometimes returns the log frozen in the WBI instead of the live kernel; read
  `__log_buf` at its address for a real dmesg.
- **Fix 03 compiled into `completo-reva`** (user agreement relayed by the local session; backup
  `qemu-system-arm.reva-avant-03`). **c2-03** (4 runs at 2 cores): **drift removed**. The remaining ch5..8 gaps
  (0.3 to 7.6 ms, no trend, sign set by the read order) are the latency between two HMP commands; before the fix: 23
  to 31 ms at about 110 s, and growing. **0 blocking out of 4** (before: 1 out of 4). Shutdown in 20 to 130 s
  (before: 20 to 240 s); UI in 111 to 198 s (before: 113 to 520 s). Host memory ruled out (≥ 10.8 GB available, no
  swap). Slow shutdowns remain at 2 cores, and 4 runs is still few: the causal link with the blocking is
  **probable, not proven**. Safety net: the rerun rule.
- **1st full G1 chain on `completo-reva` (02 + 03)**, 2026-12-06, 13:36 to 15:06, no confinement, memory ≥ 11 GB:
  - **Control (Sony return): OK.** Installed; 1st boot by image resume; UI; power cycle OK; UI; 0 watchdog since the
    updater; 0 rerun.
  - **Canary 3.30: OK.** Installed; 1st boot **cold** (kernel 3,478,912 B + initrd from NAND); UI; cycle OK; UI;
    0 watchdog; 0 rerun.
  - **The 4 screenshots (control and canary) are byte-identical**: full shooting screen (NO CARD, SteadyShot, bottom
    bar 30" F-- ±0.0 ISO AUTO), 4307 pixels.
  - **Return 3.31: not run.** That was a defect in OUR chaining: fwbuild passed the experimental's emulated NAND
    (537,935,872 B) as a "dump" to re-provision (506,462,208 B expected), hence "a6kcopy: write failed at
    0x1e300000". Fixed: `g1sim --nand` copies the emulated NAND as is (`prepare_nand`), fwbuild uses it for the
    return. Nothing is concluded about the return package.
- **2nd full G1 chain, 2026-12-06 15:19 to 16:57 (69e85a3, `completo-reva` 02 + 03, no confinement): G1 OK.**
  - The 3 steps have ok=true, with **0 rerun**, 0 watchdog since the updater and a compliant path.
  - Control: "image" boot. Canary 3.30: **"cold"** boot. Return 3.31, installed on the NAND left by the canary
    ("Updating from version 3.30 to version 3.31", 100 %): **"image"** boot.
  - For each step: UI, power cycle OK, UI.
  - **The 6 screenshots are byte-identical**, and identical to those of the 1st pass.
  - Repeatability: the control and the canary pass 2 times out of 2.
  - Host memory ≥ 11 GB, no swap.
  - Difference between passes: the watchdogs BEFORE installation (original 3.21 system, non-blocking) vary from 0 to 2.
- **Static audit (2026-12-06, `scripts/gui/harness/audita_cfw.py --completo --sin-arranque`, without declaration)**:
  - **3.30: verdict AVISO** (warning), expected since nothing was declared.
    - Compliant container: CRC, 166,532 blocks, official 3.21 updater, 104-member tar, 65 sums OK.
    - `nflasha15`: 2373-block TPZL, block 0 identical to Sony.
    - **No `dev/nflasha5`** ⇒ cold boot.
    - `/usr` compared with Sony 3.21: **a single file changed**, `share/network/remotecontrol/index.html` (12 bytes,
      sha256 27365b58…). Nothing added, nothing removed.
  - **3.31 (control): verdict OK.** `/usr` without any difference; `nflasha5` = Sony snapshot byte for byte;
    `nflasha15` = Sony.
  - Not verified (NO_VERIFICADO), identical for both: UXC formats not supported by the tool, undeclared
    resources/NVRAM, harness boot skipped (covered by G1).
- `nflasha5` after the return: the comparison by physical blocks is **not conclusive**, because MUMIN is a
  translation layer (2 identical passes already differ over 345 MiB). Settled differently: the return is the official
  Sony tar byte for byte, `nflasha5` included (audit), installed by the official updater. So it is exactly a Sony
  update. The logical read of `/dev/nflasha5` was not done; judged unnecessary.
- **G1 complete.** Remaining before any flash: **G0** (SWD kit; the user chose to look at it later; a single camera),
  then the user's **explicit go-ahead** in the session.
- **G1 rule adopted (2026-12-06)**: a blocked warm shutdown, if it is the only anomaly, makes the run
  "inconclusive"; it is rerun at most 2 times, and the host loadavg is recorded ([`fw-build.md`](fw-build.md), method,
  point 4). It is not a delay change. The qemu.log logs nothing about USB, and Sony's klog ring is frozen after the
  resume (not a marker).
- Simulator fidelity BEFORE installation (original 3.21 system): the dump resume produces watchdogs in the g1 context
  (usb-socket), not outside g1 (run C, 0/3); the switch-over to the updater goes sometimes through "factor 13",
  sometimes through a watchdog. Non-blocking (not the package), but to be understood.
- ~~Bottom bar missing from the control's screen~~: present in the screenshots of 2026-12-06 (control and canary
  byte-identical).
- Did the return rewrite `nflasha5`? The image resumed after installation is identical (1164 sections): the dump's
  WBI or the package's identical WBI, not settled.
- "Factor 8" power-off at about 45 s on some cold boots since the night of Dec 3 to 4 (also without fix 02): host
  clock suspected, not verified.
- Exact role of the watchdogs before installation (usb-socket?): not established.

- **Worst-case run (2026-12-06/07, complete, requested by the user)**: abrupt power cut at 50 % of writing 3.30,
  then recovery over USB with 3.31 (`coupure.py`, `diag/coupure-50*`).
  - Run 1: no cut, because the USB gadget was not present yet ("No devices found").
  - Run 2: NAND provisioning was interrupted by a simulator watchdog (5833 ms, CPU0 idle). Not a measurement.
    Fix 03 is a priori not involved: the watchdog restart goes through CLR, which 03 does not touch (to be confirmed
    on completo-reva).
  - Rule: rerun on a fresh output; if two provisionings fail in a row, compare with and without 03.
  - Limit: the emulator loader's updater/normal choice is not the real Loader3's (`\updater\mode` on nflasha2,
    e26-r38). Correction: the emulator's `provision/loader.sh` applies the same rule (`/mnt/setting/updater/mode`
    present ⇒ factory updater nflasha1).
  - Runs 1 and 3: no cut. Run 1: watchdog loop at the WBI resume (known intermittent defect, about every 50 s).
    Run 3: a step outside g1sim had been added, then removed. The KEY_L/DATE differences reported came from the
    provisioning QEMU: a false lead.
  - **`coupure2-50` (2026-12-06, measured)**, only with g1sim's functions plus a SIGKILL, 0 rerun:
    - SIGKILL of QEMU at 50 % of writing 3.30. **Darwin (IC5700) was already written** ("image complete").
    - On power-on, on the same NAND, the camera **came back by itself into the factory updater** (stage 2 of
      977836 B). The presence of `mode` is inferred from the loader's rule, not read; `comp` is not checked.
    - 3.31 installed to 100 % on the first try, with Darwin rewritten.
    - 1st boot: "image" path, UI, screenshot **byte-identical** to G1 (md5 7733867…).
    - 2nd boot: inconclusive (blocked warm shutdown, known defect). Completed by **`cycle2`** (2026-12-07, 0 rerun),
      on a copy of the recovered NAND: UI, then power-off (factor 7), HOT power-on and UI. Both screenshots are
      identical to G1; 0 watchdog. **Recovery after a power cut measured end to end in the simulator.**
    - 0 watchdog; loadavg ≤ 2.
    - Consistent with e26-r49 §8 (real A6000 cut at 45 %).
    - Not covered yet: a cut DURING the Darwin write (the most dangerous case according to e24-04).

- **Loader3 addresses (2026-12-07)**: not found in the dumps, which are images of `/dev/nflasha` (MUMIN logical space,
  without the boot area). The 2 reads of each version are byte-identical. Reading through `updatershell bootloader`
  is postponed by the user ("B for now"): the addresses remain proven on another A6000 on 3.21 (r47/r49), but not
  verified on theirs. Copy of the dumps off the PC: the user is handling it.

## Plan for what comes next (set on 2026-12-07, branch merged into `main`)
1. **Inventory of the wanted features** (next session, with the user). Classify each feature:
   - (a) already done by the PMCA app or RAM: validate it on the real camera;
   - (b) feasible in RAM (preferred path, reversible by removing the battery);
   - (c) requires the firmware (`/usr`, one change per package, G3);
   - (d) impossible (4K, 10-bit, mechanical IBIS, touch).
   Sources: [`roadmap.md`](roadmap.md) (Phases 1 to 4, backlog) and the user's original list. Derive the order of
   the G3 packages from it.
2. **G2: flash of the 3.30 canary, then the 3.31 return** on the real camera, on the user's explicit go-ahead, with
   the checklist in [`g0-swd-kit.md`](g0-swd-kit.md) §6.
3. **G3: one feature per package**: build (`fwbuild.py pair`), G1 simulator with control, static audit, go-ahead,
   flash, check, a way back each time. RAM features (b) move forward in parallel, without flashing.
4. On hold, at the user's request: reading their camera's Loader3 (`updatershell bootloader`, read-only); SWD kit
   if needed.

### Feature inventory (done on 2026-12-07, classification validated by the user)
| Class | Features |
|---|---|
| (a) done, validated on the camera | bracketing, remote, intervalometer |
| (a) done, to validate on the camera | focus stacking, BULB > 30 s, shutter count, FTP/NTP, monitoring overlays |
| (a) covered by recipe-lab | Picture Profiles, S-Log, film looks |
| (b) in RAM | video bitrate, ISP NR/sharpness, audio AGC, focus magnifier during recording |
| (b) or (c) | thermal thresholds, clean HDMI |
| (d) impossible | silent shutter (would need Darwin, forbidden), 4K, 10-bit, IBIS, touch |

OpenMemories-Tweak: a separate decision, later.

- **Priority no. 1: the video bitrate.** First through the RAM lead (patching `av-cam` in RAM). A G3 firmware
  package only if RAM fails.
- **New strong request: redo the menus' UX/UI** (judged convoluted and dated). Two paths, **user's choice pending**:
  1. a modern menu in the PMCA app, without flashing, limited to the settings exposed by Scalar/CameraEx;
  2. redesigning the native menu in `/usr` (class c). A lot of reverse engineering; at best a reskin, the structure
     is hard to change.
- G2: to be planned (user, 2026-12-07); no flash go-ahead so far.
- G2 (2026-12-08): the user said they would accept G2 **without a safety net** (no SWD kit, no donor body).
  [`firmware-policy.md`](firmware-policy.md) was **not** amended, so the written rule still applies. Pending user
  choice: (a) amend the policy in writing, or (b) keep the rule and wait for an SWD kit or a donor body. The canary
  3.30 and return 3.31 packages (identical to the ones audited and passed in G1) are staged on the user's PC;
  **nothing flashed**.

- **Menus: choice made (2026-12-07).** Path 1, a menu in the PMCA app, is the main path. The mockup is validated:
  vertical rail, 7 categories, 6×2 quick Fn, graphite / brick orange / concrete / taupe palette.
  - Inventory of the controllable settings: [`app-menu-settings.md`](app-menu-settings.md) (read in the references,
    to be measured on the camera).
  - Path 2 (native UI) explored read-only by the local session:
    - moderate risk (one G3 package each): colors (`color_cmn.uxc`), texts, menu entries;
    - icons (`image_cmn_169.uxc`) to avoid: every build failed on a camera in a6000-fw-decomp;
    - native structural redesign: not realistic in the short term.

- **Diagnostic page (2026-12-07)**: `GET /api/diag/supported`, read-only
  ([`app-menu-settings.md`](app-menu-settings.md) §5). **Tried in the emulator** (f9bbbb5): HTTP 200,
  19,015 B in 11 s.
  - `Camera.Parameters`: 36 reads, 3 errors.
  - `ParametersModifier`: 191 reads, 1 error.
  - Examples: AF modes a/s/c, burst low/middle/high, 13 styles, ISO 100 to 25600, EV ±5 in thirds.
  - The app keeps answering afterwards; no crash.
  - Copy on the card: 2 failures. **Measured cause**: the card (Sony FUSE "FuFsys") only accepts 8.3 names.
    Fixed: `REVA/SUPnnnnn.JSN`, **verified in the emulator** (50fcb54: SUP00001 then SUP00002, bytes written = read
    back = HTTP size). The same rule broke `sync.conf` and `sync.state` (FTP sync): renamed `SYNC.CFG` / `SYNC.STA`
    with the user's agreement ([`app-menu-settings.md`](app-menu-settings.md) §5).
  - Emulator values: **to confirm on the camera**.

- **Back to the firmware (2026-12-07, user request).** Reinstalling the app on the camera for the diagnostic is on
  hold: "yes, but not now". APK f04b3ae, signed with the original key, is ready on the PC. The camera has not been
  touched.
- **Version numbers (not to be confused).** Sony's most recent official firmware for the A6000 is **3.21**, the
  camera's. **3.30** (canary) and **3.31** (return) are our own numbers. Sony's updater requires a version strictly
  higher than the installed one. The 3.31 return is therefore Sony's 3.21 byte for byte, renumbered. Each G3 package
  will take the next number (3.32…), with its own return.

- **Repository visuals (2026-12-07, user request).** JPEG screenshots of the app's web interface, in phone and
  desktop formats. The real code serves a fake card and the camera is simulated. Plus labelled mockups: firmware
  gates, native menu colors (G3 "A"), app menu. Everything is in `docs/assets/captures/`; regenerate with
  `scripts/captures/`. No screenshot of the camera's screen yet (emulator on the PC).
- **Public repository: requested by the user.** History audit done (107 commits): no personal data, no key, no Sony
  binary; GPL licence already present. The visibility change is refused by the session's proxy (repository
  settings): the user does it in GitHub, Settings → Danger Zone. Approved alongside: protection of `main` and a short
  `CONTRIBUTING.md`.
- **Project in English (2026-12-07, user request).** Repository, code, comments, logs, tests, scripts and docs are
  now in English; the app and its web pages default to English with French as an option (`web/I18n.java`).
  Renamed docs: `ETAT.md` → `STATUS.md`, `firmware-politique-proposee.md` → `firmware-policy.md`,
  `menu-app-reglages.md` → `app-menu-settings.md`, `debridage-phase1.md` → `unlocking-phase1.md`,
  `outils-photo-phase1.md` → `photo-tools-phase1.md`, `emulateur.md` → `emulator.md`, `g0-kit-swd.md` →
  `g0-swd-kit.md`. Simulator fix scripts renamed: `sim/devinfo_by_path.py`, `sim/timer_no_drift.py` (and their
  tests); `montar-reva.sh` keeps its name. **Kept unchanged for compatibility**: CLI subcommands and flags
  (`retour`, `--temoin`, `--sans-wbi`), JSON keys of `g1.json`/`manifest.json`, folder names (`paire-…`,
  `g1-<step>-relance<k>`), and the fix markers inserted into the machine's C source (copies already patched on the
  PC stay recognised).

- **Repository public, `main` protected (2026-12-07, done by the user).** Ruleset `protect-main` (checked through
  the API): no deletion, no force-push, PR with 1 approval (stale approvals dismissed), `core-tests` and `apk-build`
  required on an up-to-date branch; repository admin may bypass, for pull requests only.
- **Order decided (2026-12-07, user).** G3 package 1 = **A** (native menu colors through `color_cmn.uxc`), then
  **B** (video bitrate, RAM first). **G2 is to be planned** — planning only: the flash itself still needs the
  user's explicit go-ahead, in the session, at the time of the flash. Prerequisite set by the user: the repository
  is up to date first (PR #8 merged: English, visuals).

- **PR #8 merged into `main` (2026-12-07, user's agreement)** as 7809dd2.
- **Standalone tool, name chosen (2026-12-07, user): `a6000-test-before-flash`.** It will hold `scripts/fw-build/`
  and `scripts/fw-lab/` (build of a package + return pair, R1–R6 policy, G1 simulator with Sony control, fixes 02/03).
  Plan: now, make both folders usable on their own (own README, no dependency on the app) and check
  a6k-emulator's licence (not in `references/`, unknown); **after G2**, split them out with `git subtree split`
  into a separate repository created by the user, and offer fixes 02/03 upstream to a6k-emulator. Reason for
  waiting: the simulator's fidelity to the real camera is **assumed** until the G2 canary measures it.

- **App distributed on its own (2026-12-07, user).** GitHub Releases in this repository (no separate repository):
  workflow `.github/workflows/release-app.yml` on a tag `app-vX.Y.Z[-beta.N]`, guide
  [`install-app.md`](install-app.md), README section "Install the app" (stock firmware 3.21, no custom firmware;
  table validated / to validate on the camera; *beta* until measured). **Signing: option (b) chosen by the user**:
  stable release key in four repository secrets (`ANDROID_KEYSTORE_B64`, `ANDROID_KEYSTORE_PASSWORD`,
  `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`), added by the user; the workflow refuses to publish without them.
  Assumed, not measured: an update installs over the previous version only with the same key (Android rule).
  First tag planned: `app-v0.1.0-beta.1`, created on the user's agreement.

- **Other cameras (2026-12-07, user agreed).** App only: A6000 tested; A5000/A5100/A6300/A6500 (same CXD90014
  platform, PMCA) "should work, not tested", reports through the issue form `compatibility-report.yml`;
  A6100/A6400/A6600/A6700 incompatible (no PMCA). RAM tools and firmware packages: A6000 3.21 only.
- **App menu and quick Fn built (2026-12-07, user request).** The validated mockup, inside the PMCA app
  (no firmware change): rail menu, value panel, "My menu", quick Fn 6 × 2. Layer A only. Tried in the emulator
  (settings read, written and read back, MENU quits); **not tried on the camera**. Details and what to measure:
  [`app-menu-settings.md`](app-menu-settings.md) §6.
- **App menu tried on the real A6000 (2026-12-07, owner's go-ahead for each install).** Fills the 16:9 screen;
  text made larger and sharper; control wheel and Fn key read by scan code (Sony keys arrive with key code 0).
  Settings are written and read back on **M**; on Auto the camera keeps ISO, WB, style, EV, metering, bracket,
  HDR and long-exposure NR, and the app now says "Wrong photo mode". Turning the mode dial closes the app.
  Details: [`app-menu-settings.md`](app-menu-settings.md) §6.
- **Shutter button in the app (2026-12-08, tried on the real A6000).** Half-press leaves the menu, full press
  takes one photo (refused with a short reason in RAW only or burst). Fixed: a refused photo no longer leaves the
  camera session open.
- **Live view in the app (2026-12-08, merged).** The camera image shows behind the info screen and quick Fn. On
  the real A6000 (080e530) it appears at launch and the photo is taken, but it did not come back after the photo;
  the fix (a fresh surface after each series) works in a6000-qemu and is **not yet tried on the camera**. Quick Fn
  no longer opens by itself at launch (key held from the launcher ignored, to confirm on the camera). Bracket type:
  the camera keeps it unless the drive mode is Bracketing; the app now says so.
- **Pure black menu background (2026-12-08, owner's choice).** Graphite now only marks what stands out (selected
  row, tiles, pills, value box, dividers).
- **Zebras, peaking, histogram (2026-12-08).** CameraEx has no zebra or peaking setting: the camera's own ones are
  out of an app's reach. App-side zebras and peaking need live-view pixels, which the A6000 may not give (probe in
  the app: logs frames and Sony's preview analysis at the first live view). Sony's analysis
  (`setPreviewAnalizeListener`) carries an R/G/B/Y histogram: quick Fn draws it over the live view with a clipping
  warning **if the camera sends it**. a6000-qemu sends nothing (no sensor): to measure on the camera.

- **G1 rerun of the 3.30 / 3.31 pair (2026-12-08, owner's request, emulator only).** First rerun: the Sony control
  passed, then the canary step failed **before installing** (`pmca-console did not start SWITCH_MODE`). A watchdog
  during the resume of the dump's own 3.21 system (31.9 s, known simulator defect) forced a second resume. The blind
  "cancel date dialog" keys came too early, so the USB gadget never started; the canary was not even transferred.
  Simulator fix 04 ([`fw-build.md`](fw-build.md)): wait for the dialog before installing, bounded; such a loss is
  inconclusive and rerun. Second rerun with fix 04 (host otherwise idle, QEMU on 3 cores): **G1 OK on all three
  steps**: control 3.31, canary 3.30 (cold first boot, UI twice, no watchdog), return 3.31. No watchdog before
  installation that time, so fix 04's wait was not needed (0 s); it is still unmeasured on the failing case.
  Nothing flashed.

## Mod loader from the SD card (RAM only, no flash)
Decided by the user on 2026-12-08, ahead of G2. Design and details: [`mod-loader.md`](mod-loader.md).
- **Step 1, design: done** (7ee51d5). Declarative mods only (`MOD.TXT` + `PATCH.TXT` in `REVA/MODS/<mod>/`, no
  scripts), our own helper `librevamod.so` (ping / probe / apply / off), whitelist of regions, 32 expected bytes per
  patch, undo journal in RAM, refusal while recipe-lab is active. Bypass: remove the card, or `REVA/MODS/DISABLE`.
- **Step 2, loader + `ping` mod: done, measured in a6000-qemu only** (63d9218, merged in #19). Notes from the
  emulator: `BootCompleted` arrives; `/android/data` and `/tmp` are on flash, so work files go to the card
  (`REVA/MODS/_WORK`, 8.3 names) and the journal to tmpfs; one `im.elf` SIGABRT seen once right after a reinstall,
  not reproduced cold.
- CI: the GitHub runner's NDK (r27) has no gcc, so `build.sh` skips the native part there (#20). Since 2026-12-15
  both workflows install NDK r16b (`scripts/ci/setup-ndk-r16b.sh`, Google's archive, SHA-1 checked, cached) and
  fail if the APK lacks `librevamp.so` / `librevamod.so`, so CI and release APKs carry the mod loader.
- **Safety additions (2026-12-14)**, after reading five other A6000 projects (see
  [`mod-loader.md`](mod-loader.md), "Lessons"): guard 7, `apply` refuses when `Backup.bin` property `0x510023`
  (warm shutdown) is 1 or unreadable; guard 8, the native build refuses NEON; the power switch only suspends to
  RAM (mods survive it, a battery pull resets).
- **Step 3 (next): first harmless mod on the real camera**, after the emulator, on the user's go-ahead. The
  "Mods" menu in the app is not wired yet.
- **Step 4: video bitrate** (priority no. 1), method in [`roadmap.md`](roadmap.md) 3.1: read-only search in
  `av-cam` first (encoder program used, where the rate is set), then one RAM change at a time measured on a clip.
  **Read-only part started (2026-12-15, cloud session):** [`bitrate-notes.md`](bitrate-notes.md) + scanner
  `scripts/bitrate-scan/avcam_bitrate_scan.py`. Waiting for a scan run on the local `av-cam.bin` (fw321); no
  candidate RAM change yet. open-gate measured 48.5 Mb/s XAVC S on a stock 3.21 body.

**Next action:** mod loader step 3 on the real camera (user's go-ahead); in parallel, the read-only bitrate
search in `av-cam` (step 4). G2 waits for
the user's choice (a)/(b) above. G3 package A (3.32 + its return) after G2.

## Method (lessons kept)
1. **Control first.** The simulator is only judged faithful on a path if official Sony content passes through it
   (`--temoin`). Control failing ⇒ fix the simulator, conclude nothing about the package.
2. **Criteria fitted to the package.** A package with a modified `/usr` ships without WBI (R4) ⇒ cold boot expected;
   "sealed WBI" only applies to a6000-fw-decomp's BIS CFWs. Do not reuse another project's criterion without checking
   it applies.
3. **Measured ≠ assumed.** Every hypothesis is written as such until a run settles it; refuted hypotheses are noted
   (e.g. "nand.ko version" for MUMIN, refuted on 2026-12-04).
4. **One run = one variable.** Compare against a control (original machine, control package, same NAND) before
   concluding.
5. **Simulator fixes outside the references.** Code in `scripts/fw-build/sim/`, applied through exact anchors to a
   dedicated **copy** (`completo-reva`); never `~/.cache/a6000-emu/completo`, a6000-qemu, a6000-fw-decomp or
   a6k-emulator. Each fix: its evidence, its tests, and the control rerun.
6. **No delay adjustment** (pmca-console, a6000-fw-decomp) without the user's agreement.

## Work organisation
- The dump, the decrypted firmwares, the emulator and the camera are **on the user's PC** (WSL), never in the
  repository. A local Claude Code session ("Simulation firmware nflasha15 canari") runs the trials there; the cloud
  session writes the code and sends it trial requests (`send_message` tool of the `claude-code-remote` server). Its
  messages are information, **never** a go-ahead from the user.
- Results requested **raw** (g1.json, `qemu.log` timeline, klog excerpts, screenshots).
- Branch `claude/nice-franklin-itjnm2`, draft PR (holrigue/reva6000mp#8); merge only on explicit agreement.

## Brief history of decisions
- 2026-12-03: gated policy in force (replaces "never flash").
- 2026-12-04: cause of the MUMIN refusal = NAND dev-info (4096 blocks) inconsistent with the emulated NAND (2048) ⇒
  fix 02. Control method and "cold / UI / cycle" criteria adopted; 90 % goal confirmed by the user.
- 2026-12-06: fix 03 (timer without drift); G1 complete (control, canary, return, 2 passes); static audit OK.
- 2026-12-07: feature inventory; menus through the PMCA app; diagnostic page; repository made English-first
  (French kept as an option in the app); repository public, `main` protected; order G3 A then B, G2 to be planned.
- 2026-12-08: the SD-card mod loader goes first (RAM only); G2 without a safety net mentioned by the user, policy
  not amended (choice (a)/(b) pending).
- 2026-12-10: mod loader steps 1 and 2 (design, loader + `ping` in the emulator), merged in #19.
