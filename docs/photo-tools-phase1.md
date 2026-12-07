# Phase 1.2 — Photo tools

## Film simulations → recipe-lab (no duplication)
Color recipes (curves, WB, contrast, saturation, saving, **QR** export/import) are already
handled completely by **`recipe-lab-sony-pmca`** (voxivoid, GPLv3 — 76 recipes, Studio, QR).
As with unlocking, RevA6000mp **recommends recipe-lab** rather than reimplementing it, and
focuses its `pmca-app` on what recipe-lab does not do: **intervalometer / astro / BULB** and
**focus stacking**.

Installing recipe-lab: `scripts/deploy-app.sh -i` (PMCA list) or its APK.

## Intervalometer · BULB exposures >30 s · astro series
Core: `com.reva6000mp.photo` (pure Java, **tested**). The real execution goes through the
Scalar `CameraEx` API via the `CameraExCapture` adapter (Android glue, **to be validated in
`a6000-qemu`, then on the camera**).

- `IntervalPlan`: a sequence of **phases**, each = N frames of a `FrameType`
  (LIGHT/DARK/BIAS/FLAT), with an exposure (BULB if > 0) and a cadence. Computes the
  timestamped schedule and total duration, and **warns** if the cadence is shorter than
  exposure + settling (it is then raised).
- `Sequencer`: runs the plan against a `Capture`, keeping the cadence relative to the start
  (minimal drift); a failed frame does not stop the series.
- BULB: `CameraExCapture.bulb(ms)` = `startDirectShutter()` → wait → `stopDirectShutter(cb)`
  (waits for the end), allowing exposures > 30 s **without a remote**.

Example (astro: 3 LIGHT frames of 120 s every 125 s, then 5 DARK frames of 120 s):
```java
List<IntervalPlan.Phase> phases = new ArrayList<IntervalPlan.Phase>();
phases.add(new IntervalPlan.Phase(FrameType.LIGHT, 3, 120.0, 125000));
phases.add(new IntervalPlan.Phase(FrameType.DARK,  5, 120.0, 125000));
IntervalPlan plan = new IntervalPlan(phases, /*startDelay*/ 2000, /*settle*/ 1000);
new Sequencer().run(plan, new CameraExCapture(camera), Sequencer.SYSTEM_SLEEPER, listener);
```

## Focus stacking
- `FocusStackPlan`: N frames, relative focus step (`stepSize`), direction (+1/−1).
  Produces the shifts to apply **between** shots and the total travel.
- `Sequencer.run(FocusStackPlan, …)`: takes the frame, then shifts focus with
  `CameraEx.shiftFocusPosition(steps)` (verified API), with settling.

```java
FocusStackPlan plan = new FocusStackPlan(/*frames*/ 20, /*step*/ 8, /*dir*/ +1, /*settle*/ 300);
new Sequencer().run(plan, new CameraExCapture(camera), Sequencer.SYSTEM_SLEEPER, listener);
```

## Status & validation
- ✅ `IntervalPlan`, `FocusStackPlan`, `Sequencer` cores: implemented and **tested**
  (`pmca-app/tests`, sequencer driven by a fake `Capture`).
- 🟡 `CameraExCapture` (real shutter release): **to be validated** in `a6000-qemu` (NAND dump
  required), then by a controlled test on the camera. API mapping traced from the
  `OpenMemories-Framework` stubs (`burstableTakePicture`, `startDirectShutter`/`stopDirectShutter`,
  `shiftFocusPosition`).
- ⬜ On-camera settings UI (parameter entry, buttons): to be wired (the button mapping is
  documented in `a6000-qemu`).

## Extended bracketing (HDR) — backlog #6

The A6000's native bracketing is limited to 3 frames (3 EV at most). RevA6000mp takes
**3 to 15 frames** (odd number), centred on the set shutter speed, with a free step of
**1/3 to 3 EV**, in the chosen order: centre first (0, −, +…), dark → bright or bright → dark.

- **M mode**: only the shutter speed varies; aperture and ISO stay fixed (identical depth of
  field and noise, ideal for HDR merging).
- **Control**: the Scalar API has no shutter-speed setter. `ShutterStepper` sends
  `CameraEx.adjustShutterSpeed(±1)` (one click = 1/3 EV) and reads `getShutterSpeed()` back after
  each click, like a6000-fw-decomp's RemoteShutter, **validated on A6000** (test log T025). The
  direction of a click is learned from the first move. If the speed does not move (not in M mode),
  it stops with a clear message.
- **Safety**: plan checked **before** the first frame (bounds 1/4000 … 30 s, message explaining
  what to change); an error during the series **stops** it (one badly exposed frame would spoil the
  merge); the original shutter speed is **always** restored. Nothing is written outside the card:
  only the camera's normal settings, as with the dial.
- **Beyond 30 s** (BULB): deliberately refused for now (not validated for this use).
- **State**: core tested off-camera (fake camera with both click directions, blocking, restore);
  **validated on the real A6000** (2026-12-03, RAW+JPEG, M mode): 5 frames in ≈ 29 s (≈ 6 s from
  one frame to the next), different exposures, 5 ARW+JPG pairs, original speed restored (checked on
  screen). Started from the web remote. The log (`/api/log`) records the speed read at the start,
  each click and the final read-back.

## Remote in the browser — backlog #1

From the gallery, the **Remote** link (`/remote`, same PIN). On the phone:
- **Photo**: one shot with the camera's settings (≈ 2–3 s until it comes back, measured on the
  real A6000 in RAW+JPEG as in JPEG; occasionally longer on the first shot of a session).
- **Intervalometer**: number of frames, interval (≥ 1 s), start delay. At the shutter speed set
  on the camera; BULB (> 30 s) is not offered remotely until it is validated.
- **Focus stacking**: number of frames, focus step, direction (MF, focus set on the starting plane).
- **Extended bracketing**: 3 to 15 frames, 1/3 to 3 EV step, order (see above).
- **Stop the series** at any time (takes effect between two frames; the original speed is restored).

**Prerequisites on the camera (checked by the app, which refuses otherwise, without changing the setting):**
**RAW+JPEG or JPEG** quality — in **RAW only**, a shutter release by an app **reboots** the A6000
(recipe-lab, issue #100; reproduced on the user's camera) — and **single shooting** drive mode
(in Continuous, one release gives a burst).

One series at a time; parameters are checked **before** the first release (clear message
otherwise). Commands require the PIN session and refuse a request coming from another page
(different origin).

Camera glue (`CameraExCapture`) modelled on a6000-fw-decomp's **RemoteShutter**, run on a real
A6000: `CameraEx.open` (retried), `Camera.takePicture` without preview, release after each series.
**Validated on the real A6000** (2026-12-03): Photo, intervalometer (3 × 5 s, measured spacing
5.0 s), bracketing, refusal in RAW only; the photos are saved in DCIM by the camera. Practical
minimum interval in RAW+JPEG: ≈ 5–6 s. **Still to validate**: `shiftFocusPosition` (focus stacking)
and long series. The camera's **auto power-off** (1 min by default) closes the app and stops the
server after about a minute without activity. Two countermeasures (user agreement, 2026-12-03): the
app **disables auto power-off during a series** and restores it at the end (`APO/NO` then
`APO/NORMAL` announcement, as recipe-lab does; logged in `/api/log`, **to validate on the camera**);
between series, set a longer delay in the Sony menus for a long session.
