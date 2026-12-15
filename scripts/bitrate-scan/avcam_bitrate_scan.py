#!/usr/bin/env python3
"""Read-only bitrate scan of the A6000 3.21 av-cam.bin (see docs/bitrate-notes.md).

Reads a local copy of av-cam.bin given on the command line and prints JSON on stdout.
It never writes the input, never talks to a camera and never stores firmware bytes in
the repository: the JSON holds addresses, small words and disassembly text only.

Run on your own extracted fw321 copy, e.g.:
    python3 -I scripts/bitrate-scan/avcam_bitrate_scan.py /path/to/av-cam.bin > scan.json
Self-test (no firmware needed):
    python3 -I scripts/bitrate-scan/avcam_bitrate_scan.py --self-test

PIC reference rule ("strict": each `add rX, pc` pairs with the nearest preceding
`ldr rX, [pc, #imm]` of the same register within 4 KB) follows
a6000-fw-decomp analysis/s106_imaging_cap/scan_pic_refs_strict.py (MIT).
Function ranges come from a6000-fw-decomp analysis/s123 source_files.json (MIT).
Mode-list address from nathan-real/sony-a6000-open-gate (MIT).
"""
import argparse
import json
import struct
import sys

BASE = 0x43541000  # av-cam VA of file offset 0 (PA 0x83541000)

# Bitrate-like constants: bits/s and kbit/s values used by AVCHD / XAVC S / MP4 modes.
BPS = [3_000_000, 6_000_000, 9_000_000, 12_000_000, 16_000_000, 17_000_000,
       24_000_000, 25_000_000, 28_000_000, 50_000_000, 60_000_000]
KBPS = [3000, 6000, 9000, 12000, 16000, 17000, 24000, 25000, 28000, 50000]

# Functions to disassemble: (label, start VA, end VA), read from a6000-fw-decomp s123.
FUNCS = [
    ("ExCodecEncMp4 #1", 0x43613402, 0x43613480),
    ("ExCodecEncMp4 #2 (pool holds 0x43614654?)", 0x43614414, 0x43614670),
    ("mcAvcEncSeqCtrlParam #1", 0x435d94f4, 0x435d9532),
    ("mcAvcEncSeqCtrlParam #2", 0x435d9544, 0x435d9592),
    ("mcAvcEncSeqCtrl #1", 0x435d6ad0, 0x435d6b2c),
    ("mcAvcEncSeqCtrl #2", 0x435d6b3c, 0x435d6bba),
    ("mcAvcEncSeqCtrl #3", 0x435d6bc8, 0x435d6c78),
    ("CdcMgrEncParam", 0x4360021c, 0x436002d0),
    ("avcEncVideoParam #1", 0x439169f0, 0x43916a5c),
    ("avcEncVideoParam #2", 0x43916a70, 0x43916aee),
    ("avcEncVideoParam #3", 0x43916b00, 0x43916b7e),
    ("avcEncVideoParam #4", 0x43916b90, 0x43916c04),
    ("avcEncVideoParam #5", 0x43916c18, 0x43916ca4),
]

STRINGS = [b"sa_avce_performance_zma", b"sa_avce_quality_zma",
           b"sa_avce_performance_plus_zma", b"SA_ZM_AVCEP", b"SA_ZM_AVCEQ",
           b"SA_ZMAVCEPP", b"MC_AVC_VIDEO_RC_METHOD", b"SetSeqPrmMp4Core",
           b"BeginEncPrmMp4Core", b"GetFixQpVal", b"CMD_SET_SEQ_PARAM",
           b"ExecSeqApllyUserDataGop", b"Bitrate", b"BitRate", b"bitrate"]

MODE_LIST_VA = 0x43fea088  # open-gate: mode-list byte (do not write; read context only)


def va(off):
    return BASE + off


def off(v):
    return v - BASE


def h16(d, o):
    return struct.unpack_from("<H", d, o)[0] if 0 <= o <= len(d) - 2 else None


def u32(d, o):
    return struct.unpack_from("<I", d, o)[0] if 0 <= o <= len(d) - 4 else None


def pic_refs(d):
    """Yield (add_va, target_va, ldr_va) for every strict PIC pair."""
    last_ldr = {}  # reg -> (ldr_off, literal value)
    o = 0
    n = len(d) - 4
    while o < n:
        h = h16(d, o)
        if (h & 0xF800) == 0x4800:  # ldr rT, [pc, #imm8*4]
            rt = (h >> 8) & 7
            lit = ((o + 4) & ~3) + (h & 0xFF) * 4
            w = u32(d, lit)
            if w is not None:
                last_ldr[rt] = (o, w)
            o += 2
            continue
        if (h & 0xFF7F) == 0xF85F:  # ldr.w rT, [pc, #+/-imm12]
            h2 = h16(d, o + 2)
            imm12 = h2 & 0xFFF
            rt = h2 >> 12
            sign = 1 if (h & 0x80) else -1
            lit = ((o + 4) & ~3) + sign * imm12
            w = u32(d, lit)
            if w is not None:
                last_ldr[rt] = (o, w)
            o += 4
            continue
        if (h & 0xFF00) == 0x4400 and ((h >> 3) & 0xF) == 15:  # add rD, pc
            rd = ((h >> 7) & 1) << 3 | (h & 7)
            if rd in last_ldr:
                lo, w = last_ldr.pop(rd)
                if o - lo <= 4096:
                    yield va(o), (w + va(o) + 4) & 0xFFFFFFFF, va(lo)
        o += 2


def literal_hits(d):
    """Aligned 32-bit words equal to a bitrate-like constant."""
    want = set(BPS) | set(KBPS)
    out = []
    for o in range(0, len(d) - 3, 4):
        w = u32(d, o)
        if w in want:
            out.append({"va": hex(va(o)), "value": w})
    return out


def movw_movt_hits(d):
    """movw/movt pairs (same register, within 8 bytes) loading a bitrate constant."""
    want = set(BPS)
    out = []

    def dec(o, top):
        a, b = h16(d, o), h16(d, o + 2)
        if a is None or b is None:
            return None
        if (a & 0xFBF0) != (0xF2C0 if top else 0xF240) or (b & 0x8000):
            return None
        imm = ((a & 0xF) << 12) | (((a >> 10) & 1) << 11) | (((b >> 12) & 7) << 8) | (b & 0xFF)
        return (b >> 8) & 0xF, imm

    for o in range(0, len(d) - 12, 2):
        lo = dec(o, False)
        if not lo:
            continue
        for k in (4, 8):
            hi = dec(o + k, True)
            if hi and hi[0] == lo[0]:
                v = (hi[1] << 16) | lo[1]
                if v in want:
                    out.append({"va": hex(va(o)), "reg": "r%d" % lo[0], "value": v})
    return out


def literal_readers(d, targets):
    """16-bit and .w PC-relative loads whose literal slot is one of the target VAs."""
    tset = {off(t) for t in targets}
    out = []
    for o in range(0, len(d) - 4, 2):
        h = h16(d, o)
        if (h & 0xF800) == 0x4800:
            lit = ((o + 4) & ~3) + (h & 0xFF) * 4
            if lit in tset:
                out.append({"ldr_va": hex(va(o)), "slot": hex(va(lit)), "reg": "r%d" % ((h >> 8) & 7)})
        elif (h & 0xFF7F) == 0xF85F:
            h2 = h16(d, o + 2)
            sign = 1 if (h & 0x80) else -1
            lit = ((o + 4) & ~3) + sign * (h2 & 0xFFF)
            if lit in tset:
                out.append({"ldr_va": hex(va(o)), "slot": hex(va(lit)), "reg": "r%d" % (h2 >> 12)})
    return out


def disasm(d, start, end):
    try:
        import capstone
    except ImportError:
        return ["capstone not installed (pip install capstone)"]
    md = capstone.Cs(capstone.CS_ARCH_ARM, capstone.CS_MODE_THUMB)
    code = d[off(start):off(end)]
    return ["%08x  %-8s %s" % (i.address, i.mnemonic, i.op_str) for i in md.disasm(code, start)]


def string_hits(d):
    out = {}
    for s in STRINGS:
        hits, i = [], d.find(s)
        while i != -1 and len(hits) < 20:
            hits.append(hex(va(i)))
            i = d.find(s, i + 1)
        out[s.decode()] = hits
    return out


def scan(d):
    strings = string_hits(d)
    str_vas = {int(v, 16) for vs in strings.values() for v in vs}
    refs = [(a, t, l) for a, t, l in pic_refs(d)
            if any(0 <= t - s < 64 for s in str_vas)]
    lits = literal_hits(d)
    return {
        "tool": "avcam_bitrate_scan v1 (read only)",
        "base": hex(BASE),
        "size": len(d),
        "strings": strings,
        "pic_refs_to_strings": [{"add_va": hex(a), "target": hex(t), "ldr_va": hex(l)} for a, t, l in refs],
        "literal_hits": lits,
        "literal_readers": literal_readers(d, [int(x["va"], 16) for x in lits]),
        "movw_movt_hits": movw_movt_hits(d),
        "word_at_0x43614654": u32(d, off(0x43614654)),
        "mode_list_context": [h16(d, off(MODE_LIST_VA) + i) for i in range(-16, 32, 2)]
        if 0 <= off(MODE_LIST_VA) < len(d) else "outside file (BSS/data set at runtime)",
        "functions": {f"{lbl} {s:#x}-{e:#x}": disasm(d, s, e) for lbl, s, e in FUNCS
                      if 0 <= off(s) < off(e) <= len(d)},
    }


def self_test():
    """Synthetic image: a string, a strict PIC pair to it, a 28e6 literal and its reader."""
    d = bytearray(0x400)
    s_off = 0x300
    d[s_off:s_off + 19] = b"sa_avce_quality_zma"
    # 0x100: ldr r1,[pc,#8] (literal at 0x10c); 0x102: add r1,pc  -> r1 = W + 0x102 + 4
    struct.pack_into("<H", d, 0x100, 0x4900 | 2)
    struct.pack_into("<H", d, 0x102, 0x4479)
    struct.pack_into("<I", d, 0x10C, (s_off - (0x102 + 4)) & 0xFFFFFFFF)
    # 0x200: ldr r0,[pc,#4] -> literal at 0x208 = 28_000_000
    struct.pack_into("<H", d, 0x200, 0x4801)
    struct.pack_into("<I", d, 0x208, 28_000_000)
    # 0x220: movw r2,#0x3f00 ; 0x224: movt r2,#0x1ab  -> 28_000_000
    struct.pack_into("<HH", d, 0x220, 0xF643, 0x7200)
    struct.pack_into("<HH", d, 0x224, 0xF2C0, 0x12AB)
    r = scan(bytes(d))
    assert r["strings"]["sa_avce_quality_zma"] == [hex(va(s_off))], r["strings"]
    assert {"add_va": hex(va(0x102)), "target": hex(va(s_off)), "ldr_va": hex(va(0x100))} \
        in r["pic_refs_to_strings"], r["pic_refs_to_strings"]
    assert {"va": hex(va(0x208)), "value": 28_000_000} in r["literal_hits"]
    assert {"ldr_va": hex(va(0x200)), "slot": hex(va(0x208)), "reg": "r0"} in r["literal_readers"]
    assert {"va": hex(va(0x220)), "reg": "r2", "value": 28_000_000} in r["movw_movt_hits"], r["movw_movt_hits"]
    print("self-test OK")


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    ap.add_argument("avcam", nargs="?", help="path to your local av-cam.bin (read only)")
    ap.add_argument("--self-test", action="store_true")
    a = ap.parse_args()
    if a.self_test:
        self_test()
        return
    if not a.avcam:
        ap.error("give the av-cam.bin path, or --self-test")
    with open(a.avcam, "rb") as f:
        d = f.read()
    json.dump(scan(d), sys.stdout, indent=1)
    sys.stdout.write("\n")


if __name__ == "__main__":
    main()
