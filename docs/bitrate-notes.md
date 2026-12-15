# Video bitrate in `av-cam` — read-only notes (mod-loader plan step 4)

Status: **read only**. Nothing has been run on a camera, nothing was flashed, and no firmware byte is in this
repository. This is step 1 of the method in [`roadmap.md`](roadmap.md) §3.1. Earlier notes:
[`../reverse-engineering-notes/encoder/encoder-notes.md`](../reverse-engineering-notes/encoder/encoder-notes.md).

Labels (as in open-gate): **[measured]** on a real camera · **[emulated]** in an emulator · **[read]** read from
code or a third-party analysis of the 3.21 binaries · **[guess]** a hypothesis, not checked.

## The three questions

| Question | Answer today | Label |
|---|---|---|
| 1. Which AVC encoder program the camera loads (`sa_avce_performance` / `quality` / `performance_plus`) | Unknown. The `quality` variant has never been tested by anyone (sony-a6000-re). | open |
| 2. Where `av-cam` sets the rate (target/max bitrate, GOP) per record mode | Candidate area found (below); the readers of the values are not analysed yet. | [read] + [guess] |
| 3. Are the parameters keyed by mode number? | Some are: changing one mode-list byte alone gave a violet band and overexposure (open-gate). | [measured] by open-gate |

## What we know

### Real bitrate on a stock A6000 3.21
- **[measured] (open-gate)** clip `C0079.MP4`, XAVC S: H.264 High@4.1, 1920×1080 29.97p, 270 frames,
  **48.5 Mb/s**. So the camera already writes ~50 Mb/s XAVC S. The "AVCHD ~28 Mbps max" line in
  `roadmap.md` / `encoder-notes.md` is wrong for XAVC S; it only holds for AVCHD.
- To re-measure on our own camera with `ffprobe` before choosing any target.

### Where the encoder parameters are set (function ranges)
Function ranges in `av-cam` (VA = `0x43541000` + file offset), from the source-file string references in
a6000-fw-decomp `analysis/s123_camera_main_cc/source_files.json` **[read]**:

| Source file (string in av-cam) | Functions (VA) | Why it matters |
|---|---|---|
| `cdcIf/ExCodecEncMp4.cpp` | `0x43613402–0x43613480`, **`0x43614414–0x43614628`** | `SetSeqPrmMp4Core`, `BeginEncPrmMp4Core`, `GetFixQpVal` |
| `seqCtrl/mcAvcEncSeqCtrlParam.cpp` | `0x435d94f4–0x435d9532`, `0x435d9544–0x435d9592` | sequence parameters (`CMD_SET_SEQ_PARAM`) |
| `seqCtrl/mcAvcEncSeqCtrl.cpp` | from `0x435d6ad0` (55 references) | `ExecSeqApllyUserDataGop` (GOP) |
| `cdcMgr/cdcMgrEnc/CdcMgrEncParam.cpp` | `0x4360021c–0x436002d0` | codec-manager encode parameters |
| `video/enc/avcEncVideoParam.cpp` | `0x439169f0–0x43916ca4` (5 functions) | encoder-task video parameters |
| `mcAvcEncModeMgr.cpp` | `0x435d5608–0x435d5bd8` | encode mode manager |

- **[read, local 2026-12-03]** a `28000000` (`0x01AB3F00`) literal sits at VA **`0x43614654`**.
- **[guess]** it is in the literal pool of the function `0x43614414–0x43614628` (`ExCodecEncMp4`), just
  after its end. If so, it is a code constant (an immediate loaded from the pool), not a mode table entry.
  28 Mb/s matches the AVCHD PS (60p) ceiling, so it may be an AVCHD bound rather than the XAVC S rate.
- **[read]** rate-control vocabulary present in `av-cam` strings: `DefMcAvcCommon::MC_AVC_VIDEO_RC_METHOD`,
  `MC_AVC_FRAMERATE`, `MC_AVC_STREAM_TYPE`, `McAvcCmd::CMD_SET_SEQ_PARAM` / `CMD_BEGIN_ENC` /
  `CMD_APPLY_USER_DATA_GOP`. The rate reaches the DSP through these commands, so a RAM change has to land
  **before** `CMD_SET_SEQ_PARAM` is sent, i.e. before recording starts.
- **[read]** `MprCtrl::GetDualRecMovieMaxBitrate` (libObj.so `0xe1dbc`) and `ConvertQualityForBKID`:
  the recording quality the user picks is a `Backup.bin` property; the bitrate is derived from it.

### Mode-keyed parameters
- **[measured] (open-gate)** mode IDs `0x19` = 24p, `0x1a` = 30p. Changing the mode-list byte
  `0x43fea088` on its own broke the picture (violet band, overexposure): other parameters are looked up
  by mode number, so a bitrate table keyed by mode is plausible **[guess]**.
- Consequence: do **not** change a mode number to get another mode's bitrate. Change one rate value, for
  one mode, and nothing else.

### Encoder variant (question 1)
- **[read] (sony-a6000-re doc 06)** the AVC class `0x010083` in `/usr/sabin` has 3 encoders
  (`SA_ZM_AVCEP` `0x0200c001`, `SA_ZM_AVCEQ` `0x0200c101`, `SA_ZMAVCEPP` `0x0200c401`) and 2 decoders.
- A plain search for the ID bytes in `av-cam` gives false positives (the pattern straddles a table of
  32-bit IDs). The scanner below looks for string references instead.
- Swapping the sabin file is a `/usr` (`nflasha15`) write: **out of scope** (safety rule 1).

## Scanner (read only) — needs the user's own `av-cam.bin`

[`scripts/bitrate-scan/avcam_bitrate_scan.py`](../scripts/bitrate-scan/avcam_bitrate_scan.py) reads a local
copy of `av-cam.bin` and prints JSON (addresses, small words, disassembly text; no firmware blob):
1. aligned words equal to bitrate-like constants (bps and kbps), and the PC-relative `ldr`s that read them;
2. `movw`/`movt` pairs that build a bitrate in bps;
3. strings (`sa_avce_*`, `SA_ZM_AVCE*`, `MC_AVC_VIDEO_RC_METHOD`, …) and the strict PIC references to them
   (rule from a6000-fw-decomp `scan_pic_refs_strict.py`, MIT);
4. disassembly of the functions in the table above, including the pool that may hold `0x43614654`;
5. the bytes around open-gate's mode-list address (context only).

```bash
pip install capstone
```

```bash
python3 -I scripts/bitrate-scan/avcam_bitrate_scan.py /path/to/fw321/av-cam.bin > scan.json
```

`--self-test` checks the decoders on a synthetic image (no firmware needed). The output JSON is not to be
committed if it ever includes more than addresses and disassembly; share it in the session instead.

## Candidate RAM change

**None yet.** A candidate needs, at minimum: the reader of the value (so we know it is the rate and not a
bound or a UI number), the expected bytes at the address on 3.21, and proof that the value is read when
recording starts (so a change before REC takes effect and a restore after REC is clean). The scanner output
gives the first two; the third needs the emulator or the camera.

Shape it would take, once the scan confirms a reader **[guess]**:
- target: one 32-bit literal in `av-cam`'s RAM image (e.g. the pool slot at `0x43614654` if its reader
  turns out to be the rate setter), PA = VA + `0x40000000`;
- expected bytes `00 3F AB 01` (28 000 000), new bytes a modest step only (e.g. 32 000 000 =
  `00 48 E8 01`), guarded by a byte compare;
- applied through the mod loader with its guards, before REC, restored after; one change per run, a
  short clip against a stock clip with `ffprobe`; battery pull resets it (RAM only).
- Code literal pools are in the text segment: writing them may need cache maintenance (I-cache/D-cache),
  which the mod loader owns. Not for this doc to decide.

## Safety notes (unchanged rules)
- No write to `nflasha`; no `/usr` sabin swap; RAM only, reversible by battery pull.
- open-gate's rules apply too: check `Backup.bin` property `0x510023` is not 1 before any test; on a freeze,
  pull the battery, not the switch; human agreement before each test.
- Real-camera runs are the local session's and the user's. This doc proposes nothing to run on the camera.

## Sources
- nathan-real/sony-a6000-open-gate (MIT): measured clip, mode IDs, mode-list byte, safety rules.
- a6000-fw-decomp (MIT): s123 function ranges, s106 strict PIC rule.
- RafalB82/sony-a6000-re: doc 06 (AV DSP scenario), raw/09.
- Our local read of 3.21 `av-cam.bin` (2026-12-03), see `encoder-notes.md`.
