# ISP gamma table injection (Phase 2.1) — RAM procedure

Connects the **table factory** (`com.reva6000mp.isp.GammaTable`, tested) to the
**hardware injection**. Everything is in RAM: **battery out = stock**.

> ℹ️ **For turnkey Picture Profiles, the project's solution is recipe-lab**
> (`rlisp` helper: gamma + matrix + setter freezing + persistence at boot, tested on A6000 —
> see [`../docs/picture-profiles-phase2.md`](../docs/picture-profiles-phase2.md)). What
> follows is a **low-level experimentation** procedure (gammamod), useful to test a single
> curve in `a6000-qemu`, not the productised path.

> ⚠️ To be **validated first in `a6000-qemu`** (NAND dump required), then on a camera
> you own, **with a prior backup**. The emulator does not run the ISP: the *rendering*
> can only be checked on the camera.

## 1. Build the table (PC or camera)
```java
int[] t = GammaTable.build(GammaTable.Look.SLOG2, 76.0, GammaTable.Range.LEGAL);
byte[] bin = GammaTable.toBytes(t);   // 96 little-endian u32 = 384 bytes
// -> write bin to a slog2.bin file
```
(Reference PC equivalent: `mods/look/make_hwgamma.py slog2`.)

## 2. Back up the original (mandatory)
```sh
gammamod hwdump 0xF3215300 96 /android/hw_orig.bin   # KEEP THIS (also pull it to the PC)
```

## 3. Write + freeze the writer (otherwise the camera rewrites the curve on the next event)
```sh
# writes once, then rewrites for 60 s on every stock restore (~50x/s)
gammamod hwwr 0xF3215300 /android/slog2.bin 60000
```
To make it stick: freeze the gamma writer (RAM patch `bx lr` at PA `0x83b67414`,
see `reverse-engineering-notes/isp/isp-register-map.md`). Reversible.

## 4. Restore
```sh
gammamod hwwr 0xF3215300 /android/hw_orig.bin        # back to stock
# or simply: remove the battery
```

## Rec.709 preview LUT (Gamma Display Assist)
Goal: show a "normal" image on the LCD/EVF while shooting in S-Log2.
Two leads to investigate in `a6000-qemu`: (a) apply the LUT only to the
**display overlay** (without touching the recorded stream), (b) the 3D-LUT stage
`0x17000..0x17800`. Not implemented yet — `GammaTable.Look.REC709` already provides
the base curve on the factory side.
