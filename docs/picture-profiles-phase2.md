# Phase 2.1 — Picture Profiles / S-Log: we use recipe-lab

**Project decision: RevA6000mp does NOT reimplement Picture Profiles.** They are already
handled, completely and **validated on hardware**, by **`recipe-lab-sony-pmca`**
(voxivoid, GPLv3). We build on it, as we do with OpenMemories-Tweak for unlocking.

## Reality check
The A6000 has **no** hidden Picture-Profile / S-Log firmware to "enable". The solution
is to **write** a gamma curve + a color matrix into the ISP, in RAM. recipe-lab has
productised exactly that.

## What recipe-lab already does (its `IspProfiles` + root helper `rlisp`)
- **Curves**: S-Log2, S-Log3, ITU709, HLG, **Movie, Still, Cine1-4**, ITU709(800%).
  For Movie/Still/Cine these are the **real Sony firmware tables** (extracted from the
  A6500) — not approximations.
- **Gamuts (color matrices)**: S-Gamut3, S-Gamut3.Cine, BT.2020.
- **Sony PP settings**: black level, black gamma, knee, slope, saturation, phase, contrast.
- **ISP writes** at `0xF3215300` (gamma 96×u32) + `0xF321550C` (3×3 Q10 matrix),
  with **freezing of the camera's setters** through `/dev/mem` and **re-application at boot**
  (RAM only: battery out = stock, so it is re-applied at every boot).
- **Tested on a real A6000** + unit tests without a camera.

It is a **superset** of what `com.reva6000mp.isp.GammaTable` did (gamma curve only,
approximated). Hence the decision not to duplicate it.

## How to use it
```bash
scripts/deploy-app.sh -i        # pick "Recipe Lab" in the PMCA list
```
On the camera: Recipe Lab app → **GAMMA** chip (S-Log2, Cine4…) + GAMUT + PP settings.
Applied in live view, stills and **video** (the ISP gamma is global). Persistent at boot.

## Where GammaTable fits in RevA6000mp
`com.reva6000mp.isp.GammaTable` **stays** as a **standalone utility** (generates a 96×u32
gamma table without root, byte-identical port of `make_hwgamma.py`, useful for
experimentation and as a computation base). It is **not** the project's Picture Profile
solution: that is recipe-lab. `IspInjector`/`isp-gamma-inject.md` remain low-level
experimentation tools (gammamod), recipe-lab's **`rlisp`** helper being the productised
reference (setter freezing + boot).

## Where RevA6000mp adds value (what recipe-lab does not do)
Web server + sync (Phase 1.3), live monitoring (histogram/zebra/false color/waveform/
horizon/guides/peaking, Phase 2.2), intervalometer/BULB/astro + focus stacking (Phase 1.2),
and Phase 3 (bitrate/GOP, thermal, audio). That is where we invest.
