# Silent electronic shutter (Phase 3.2) — RE notes & feasibility

Status: **[S]** static RE / third-party tests (sony-a6000-re ↔ nicolvus/a6000-fw-decomp).
Confirmed on hardware by the third-party authors, **not by us**.

## The central fact: it is NOT a BIONZ RAM patch
According to `sony-a6000-re` (`docs/en/13-darwin-shutter-patch.md`), the silent shutter
that works on a real A6000 comes down to **2 bytes in the firmware of the "Darwin" MCU**
(IC5700, Fujitsu FM3 Cortex-M3) that handles power/mirror/shutter — **not** in the
BIONZ. And the doc is explicit:

> **"there is no volatile shortcut"** — the config cell `0x20000050` has **no runtime
> writer**; the Darwin code (MCU flash) must be patched, or a complete `InitCom` block sent.

## A working route does exist, but it is heavy
`docs/en/14-efcs-selector.md`: an EFCS/Electronic selector was built (nicolvus);
**the electronic shutter works from firmware 3.30** (2026-11-04), by redirecting the
*send* constructor `0x438d0064` + reusing the EFCS setting (`+0x210` of block
`0x43edf684`: 0=EFCS, 1=electronic). But it combines **BIONZ code + a Darwin firmware
patch**, with real defects:
- EFCS **comes out black from 1/1000** even on stock (fixed by a calibration table in NVRAM).
- Actual spec (`docs/en/15`): **no rear curtain, fixed ~7 ms readout** (rolling
  shutter), fine for static subjects / moderate speeds.

## ⚠️ Feasibility conclusion for RevA6000mp
- Our constraints: **RAM-only, zero `nflasha` flashing, firmware 3.21**.
- The working route: **firmware patch (Darwin + BIONZ), targeting 3.30**, non-volatile.
- So **the silent shutter is NOT FEASIBLE within our safe scope** (it requires writing
  flash / patching an MCU, and it is shown on 3.30, not 3.21).
- **Reclassified: "low/experimental" feasibility**, not "medium". Do not attempt as it
  stands. At most: study the *capture path* in `a6000-qemu` (R54, selector `0x4099`)
  to document it, without flashing anything.

## Source & credit
`RafalB82/sony-a6000-re` (`docs/en/13`, `14`, `15`) summarising
`nicolvus/a6000-fw-decomp` (reports E25*, R52–R57, R66–R68, R84–R87). **Never flash
their images** (project rule) — offsets for study only.
