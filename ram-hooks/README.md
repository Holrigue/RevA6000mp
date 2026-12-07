# ram-hooks/

**Volatile (RAM-only)** memory hooks injected at boot to change the behaviour of the
video DSP and hardware management. Core of **Phases 2 and 3**.

## Absolute safety rule
Any change here must be:
1. **Validated first in `a6000-qemu`** (with the user's local NAND dump);
2. **100 % volatile in RAM** — reversible by simply removing the battery;
3. **Zero writes** to `nflasha` or any critical partition.

## Scope
- Hidden Picture Profiles (S-Log2, Cine4), S-Gamut / Cinema color spaces.
- Encoder allocation tables (80–100 Mbps 1080p bitrate), GOP structure.
- Disabling NR / artificial sharpening in the ISP pipeline.
- Silent electronic shutter (rolling-shutter test in RAM).
- Thermal thresholds, manual audio gain (AGC off), clean HDMI.

> Third-party firmware images must **never** be flashed: they only serve as a source of
> addresses/offsets for RAM injection in the emulator.
