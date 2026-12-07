# Video encoder (Phase 3.1) — RE notes & safety tension

Status: **[S]** static RE (sony-a6000-re) · **[?]** hypothesis. Not verified by us.

## Where the encoder lives
According to `sony-a6000-re` (`docs/en/06-av-dsp-scenario.md`), the A6000's AV codecs
are **files in `/usr` = partition `nflasha15`**:
- `sabin/`: 44 "SA DSP" programs + 24 data tables (PSF, coefficients…).
- `scenario/`: 35 `.so` plug-ins that drive the AV operations.
- The **AVC family = 3 encoders + 2 decoders** (class `0x010083`, names `SA_ZM_AVCEP/AVCEQ…`).
- Open question (`docs/en/10-open-questions.md`): **which AVC variant** the A6000 uses
  (`performance` / `quality`), the others possibly being dead. **[?]**

## ⚠️ Tension with the project's safety rules
These encoders/tables are **in flash** (`nflasha15`), replaceable only by **reflashing the
partition**. Yet `CLAUDE.md` requires **zero risky writes to `nflasha`** and **every
low-level hook volatile in RAM**. Therefore:

> **Raising the bitrate by replacing the DSP programs/tables = a flash write to
> `nflasha15`, outside the project's safe scope (brick risk).**

## What to investigate (once the dump is available, in `a6000-qemu`)
1. Is there a **bitrate allocation table / rate-control parameters in RAM** (DDR) that the
   encoder reads live, modifiable without touching flash? If yes → a compliant RAM-only
   candidate. If no → Phase 3.1 (80-100 Mbps) **falls outside the RAM-only scope** and must
   either be dropped or explicitly re-scoped with the user's agreement (and never on
   `nflasha` without a backup + CRC).
2. **Factual reminder** (to be confirmed): the A6000's native maximum is **AVCHD ~28 Mbps**,
   not XAVC S 50 Mbps (which arrived with the A6300). The brief's "50→80-100" target
   matches an A6300.
3. GOP structure / All-Intra: probably parameters of the AVC `.so` scenario — same flash
   tension.

## Source & credit
`RafalB82/sony-a6000-re` (`docs/en/06`, `09`, `10`). Not verified on a camera by us.

## Update 2026-12-03 — "bitrate through a RAM patch" lead (read-only, local session)
Status: **[S]** static observation on the user's local 3.21 `av-cam.bin` (never committed) ·
**[?]** interpretation. Nothing verified on the camera or in the emulator.

- The **bitrate constants found in `/usr` are display (UI) only**. Changing them does not
  change the encoder.
- H.264 configuration lives in **`av-cam.bin`** (`nflasha3`, loaded into RAM at PA `0x83541000`):
  `ExCodecEncMp4::SetSeqPrmMp4Core`, `BeginEncPrmMp4Core`, `SetParamActEncMp4Core`, `GetFixQpVal`.
  The encoder functions are around **VA `0x43612000–0x43614700`**, judging by the strings.
- A **`28000000` literal is at `0x43614654`**, near `SetSeqPrmMp4Core` / `BeginEncPrmMp4Core`.
  **[?]** It could be the 28 Mb/s AVCHD ceiling (the A6000's native maximum, see above), and
  so a RAM patch candidate. Neither its readers nor its use have been analysed.
- Next steps, when the lead resumes:
  1. Find the references to the literal (`ldr rX, =0x01AB3F00`), see whether it is a bound or
     a value, and look for the per-mode bitrate table (MP4 12M/6M, AVCHD 17/24/28M).
  2. Confirm the VA → PA mapping of the RAM copy of `av-cam`.
  3. Volatile RAM patch with a signature guard, modelled on recipe-lab. The result can **only
     be verified on the camera**: the emulator has no encoder.
  4. Caution: the actual bitrate is also limited by the hardware (MCAVC) and the SD card. A
     raised ceiling does not guarantee a valid stream.
- This lead is **paused**. The local session stopped the disassembly and will not resume it
  on its side.
