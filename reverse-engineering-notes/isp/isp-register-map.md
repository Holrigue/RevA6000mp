# ISP (CamCore "CC") — map of the registers useful for looks (A6000 FW 3.21)

Notes **distilled** from the references (see *Sources & credits* at the bottom). Status:
**[V]** verified on a real camera · **[S]** static RE of av-cam 3.21 · **[?]** hypothesis.

> Everything is **RAM/register only**: battery out = stock, nothing in flash.
> To be handled with `a6000-qemu/mods/look/gammamod` (`-F hwrd|hwdump|hwwr`) on
> `/dev/mem`, and **validated in `a6000-qemu`, then on the camera** (safety protocol).

## Access
- CamCore CC block = PA **`0xF3200000`** (BIONZ X, CXD90014). **[V]**
- From Linux: `/dev/mem` + `mmap`, 32-bit accesses, one 4 KiB page per call.
  Without `-F`, only the gamma table is accessible (lock `0xF3215300..0xF321547F`). **[V]**
- Writes take effect **immediately** on the live pipeline. The camera **reprograms** its
  registers on certain **events** (video start, mode/style change, shutter release): for a
  write to "stick", freeze the *writer* (RAM patch `bx lr`, see below). **[V]**

## Key offsets (from `0xF3200000`)
| Offset | PA | Size | Contents | Status |
|---|---|---|---|---|
| `0x15300` | `0xF3215300` | 96×u32 | **Gamma (tone curve)**: output 0..1023 at 96 fixed input knots (11-bit linear). Live view + stills + video, global. | **[V]** |
| `0x15480..0x154b8` | `0xF3215480` | | gamma control words + metadata | [?] |
| `0x1550c..0x1552c` | `0xF321550C` | 3×3 | **Color matrix** s16 **Q10**, rows sum to 1024 (saturation, hue, mixing, primaries). 3×3 linear only (no per-hue control). | **[V]** |
| `0x156a4..0x156c0` | `0xF32156A4` | | **Saturation gains** (setter `43b69312`). | **[V]** |
| `0x15c14`, `0x15c18` | `0xF3215C14` | u16 (4 bits) | **Sharpness (edge enhancement)**: Standard=12, +3=14; writing 0 = visibly softer. | **[V]** |
| `0x15700` | `0xF3215700` | 0xa0 | decreasing curve | [?] (noise reduction / shading?) |
| `0x15d40` | `0xF3215D40` | | write-enable bracket of the **3D-LUT stage** | [S] |
| `0x17000..0x17800` | | 8 banks | **3D-LUT** (5×9×9 grid of YCbCr deltas, identity = 256/entry) | [S] |
| `0x16200..0x16dff` | | 12×0x100 | 27-bit triplets — **2D/hue LUT** candidate (`Copy2DLUT` strings) | [?] |

## Writers to freeze (reversible RAM patch, FW 3.21)
VA = PA − 0x40000000. Check the original bytes first, patch the first halfword to `70 47` (`bx lr`).
| What | PA | original bytes | patch |
|---|---|---|---|
| gamma writer | `0x83b67414` | `00 f5 a8 30` | `70 47 a8 30` | **[V]**
| matrix setter | `0x83b675e0` | `70 b5 0c 46` | `70 47 0c 46` | **[V]**

## Link with RevA6000mp (Phase 2.1)
- The app-side **table factory** is implemented and tested:
  `com.reva6000mp.isp.GammaTable` (byte-identical port of `make_hwgamma.py`,
  curves `SLOG2/SLOG3/LOGC3/REC709/CINE1..4/…`). It produces the 96×u32 to write
  at `0xF3215300`.
- **Injection = hardware step** (gammamod + writer freeze): to be validated in
  `a6000-qemu` with the NAND dump, then on the camera, with a prior backup
  (`gammamod hwdump 0xF3215300 96 orig.bin`). See [`../../ram-hooks/isp-gamma-inject.md`](../../ram-hooks/isp-gamma-inject.md).

## ⚠️ Reality (Picture Profiles)
The A6000 has **no** hidden S-Log/Picture-Profile firmware to "enable". We **bake** a
curve/look into the base develop path (gamma + matrix + LUT), injected in RAM. Sony's real
PP curves are not published: our `CINE*`/`SLOG*` are standard/approximate targets, to be
refined on a scope.

## Sources & credits
- **`voxivoid/a6000-qemu`** (GPLv3) — `docs/A6000_ISP_REGISTER_MAP.md`, `A6000_LOOK_MOD_ISP.md`,
  `mods/look/`: offsets **[V]** verified on A6000 3.21, `gammamod` tool, `make_hwgamma.py`.
- **`ivica00/bionz-x-research`** (MIT, © 2026 ivica00) — original CC layout (gamma `+0x15300`,
  matrix `+0x1550c`, 3D-LUT) documented for the A6400, then verified on A6000 by a6000-qemu.
- Raw data: `a6000-qemu/docs/data/isp_regs_static_live.tsv`.
