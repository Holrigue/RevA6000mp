# reverse-engineering-notes/

Reverse-engineering notes: static analysis of firmware v3.21, partitioning,
CRC32 checks, video DSP registers, memory offsets, proprietary Sony APIs,
and a map of the addresses useful for RAM injection.

## Rules
- **Documentation and offsets only** — no proprietary Sony binary and no
  NAND dump under version control (see `.gitignore`).
- Every offset / address must state its **source** (reference repository, firmware
  version) and its **validation status** (theoretical / verified in `a6000-qemu`).
- Organised by subsystem: `isp/`, `encoder/`, `shutter/`, `thermal/`, `partitions/`.

## Current contents
- `isp/isp-register-map.md` — ISP register map (gamma `0xF3215300`, matrix
  `0xF321550C`, sharpness, 3D-LUT, writers to freeze), distilled and credited from
  `a6000-qemu` and `ivica00/bionz-x-research`. Basis of Phase 2.1.
- `encoder/encoder-notes.md` — Phase 3.1. **Finding**: the AVC encoders live in flash (`nflasha15`),
  in tension with "RAM-only / zero `nflasha`". A6000 native max = AVCHD ~28 Mbps (not XAVC S).
- `shutter/silent-shutter-notes.md` — Phase 3.2. **Finding**: silent shutter = a patch of the
  Darwin MCU firmware (not RAM), shown on FW 3.30 → **not feasible within the safe 3.21 scope**.
- *(to come, needs a dump + `a6000-qemu`)*: `thermal/` (thresholds — Phase 3.3), ISP/encoder validation.

## Main sources
- `CliffVale/sony-a6000-firmware-research` — FW 3.21 decryption, `nflasha` dump.
- `RafalB82/sony-a6000-re` — partitioning, CRC32, DSP registers, lens control.
