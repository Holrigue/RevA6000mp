#!/usr/bin/env python3
"""RevA6000mp — simulator fix 02: NAND dev-info (SRAM+0x3F00) chosen according to the boot path.

Finding (diagnosis of 2026-12-04, trials D1 to D5 on copies of a6000-fw-decomp's complete machine):
- the `sony-a6000` board puts at SRAM+0x3F00 the 13 words read from a 4.11 WBI of a real A6000 (4096-block chip,
  0x1000); the emulated NAND and the IRAM init_param describe 2048 blocks (0x800);
- resuming an image (WBI, HOT) needs these 4.11 values (path verified by a6000-fw-decomp);
- stage 1, the updater and the "bis" loader lay out the MUMIN state again with this geometry: with the 4.11 values
  the partition table becomes unreadable ("unknown partition table"); with the emulator's original values
  (fw-lab), cold boot up to shooting mode and an updater that sees p1…p23.

Fix: two arrays, and on each reset, once the path is known in a6k_boot_reset, the board rewrites the ROM blob
"a6k.nand-devinfo" (rom_reset copies it to SRAM AFTER a6k_boot_reset, like a6k_handoff_keep_live):
  resumed image (HOT, A6KW)              → 4.11 values (original behaviour unchanged);
  stage 1, stage 2 (NAND, A6KB/updater) → fw-lab values.

Patches, through exact anchors (each must appear exactly once), a sony_a6000.c file of a DEDICATED COPY of the
machine (montar-reva.sh); never the original machine nor the reference repos. Idempotent.
The inserted C code and the marker are kept byte-identical to the first version (French comments included), so an
already-patched copy is recognised and never patched twice.
Usage: devinfo_by_path.py PATH/sony_a6000.c [--check]
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MARK = "RevA6000mp:02-devinfo-par-chemin"
DEVINFO_PA, NWORDS = 0x3F00, 13
# board values (4.11 WBI of a real A6000), lines 4371-4374 of sony_a6000.c (a6k-emulator@28455f9 + 01)
WBI = (0x00000000, 0xc0000c00, 0x00000006, 0x00000001, 0x00001000, 0x00000056, 0x00000005, 0x000186a0,
       0x00000001, 0, 0, 0, 0x00000001)
# emulator's original values (a6000-qemu fw-lab), consistent with the IRAM init_param (words 50-54)
FROID = (0x00000000, 0xc0000c00, 0x00000006, 0x00000001, 0x00000800, 0x0000002e, 0x00000005, 0x0000c350,
         0, 0, 0, 0, 0x00000004)

ANCHOR_BLOB = 'rom_add_blob_fixed("a6k.nand-devinfo", le, sizeof(le), 0x3F00);'
ANCHOR_BLOB_VALUES = ("0x00000000, 0xc0000c00, 0x00000006, 0x00000001, 0x00001000,\n"
                      "            0x00000056, 0x00000005, 0x000186a0, 0x00000001, 0, 0, 0, 0x00000001,")
ANCHOR_FUNC = "static void a6k_boot_reset(void *opaque)\n{\n"
ANCHOR_CALL = ("    address_space_write(as, A6K_STUB_ENTRY_LIT, MEMTXATTRS_UNSPECIFIED,\n"
               "                        &entry, 4);\n"
               "    if (hot) {\n")


def _c_array(name: str, vals) -> str:
    words = [f"0x{v:08x}" for v in vals]
    rows = [", ".join(words[i:i + 5]) for i in range(0, len(words), 5)]
    return f"static const uint32_t {name}[{NWORDS}] = {{\n    " + ",\n    ".join(rows) + ",\n};\n"


HELPER = (
    f"/* {MARK} (RevA6000mp, scripts/fw-build/sim) : dev-info NAND de SRAM+0x3F00 selon le chemin.\n"
    " * Image reprise (HOT, A6KW) : valeurs de la WBI 4.11 (inchangé). Stage 1 et stage 2 (NAND, A6KB, updater) :\n"
    " * valeurs d'origine de l'émulateur, cohérentes avec la NAND émulée (2048 blocs) et l'init_param de l'IRAM.\n"
    " * La dev-info est un blob ROM que rom_reset recopie après ce handler : on réécrit le blob. */\n"
    + _c_array("a6k_reva_devinfo_image", WBI)
    + _c_array("a6k_reva_devinfo_froid", FROID)
    + "\nstatic void a6k_reva_devinfo(bool image)\n"
    "{\n"
    f"    uint8_t *blob = rom_ptr(0x{DEVINFO_PA:X}, {NWORDS} * 4);\n"
    "    const uint32_t *v = image ? a6k_reva_devinfo_image : a6k_reva_devinfo_froid;\n"
    "\n"
    "    if (!blob) {\n"
    "        warn_report(\"sony-a6000: RevA6000mp: blob a6k.nand-devinfo introuvable\");\n"
    "        return;\n"
    "    }\n"
    f"    for (int i = 0; i < {NWORDS}; i++) {{\n"
    "        uint32_t le = cpu_to_le32(v[i]);\n"
    "        memcpy(blob + 4 * i, &le, 4);\n"
    "    }\n"
    "    info_report(\"sony-a6000: RevA6000mp dev-info NAND %s\",\n"
    "                image ? \"image (4.11)\" : \"froid (fw-lab)\");\n"
    "}\n\n"
)
CALL = f"    a6k_reva_devinfo(hot);              /* {MARK} : hot = HOT ou image A6KW reprise */\n"


class PatchError(Exception):
    pass


def _once(text: str, anchor: str, what: str) -> int:
    n = text.count(anchor)
    if n != 1:
        raise PatchError(f"anchor \"{what}\" found {n} times (1 expected): unexpected source, nothing changed")
    return text.index(anchor)


def patch(text: str) -> tuple[str, bool]:
    """(text, changed?). Raises PatchError if the source does not match a6k-emulator@28455f9 + 01."""
    if MARK in text:
        if text.count(MARK) != 2 or CALL not in text:
            raise PatchError("fix 02 partially present: start again from a clean copy")
        return text, False
    _once(text, ANCHOR_BLOB, "a6k.nand-devinfo blob")
    _once(text, ANCHOR_BLOB_VALUES, "4.11 dev-info values")
    i = _once(text, ANCHOR_FUNC, "a6k_boot_reset definition")
    text = text[:i] + HELPER + text[i:]
    j = _once(text, ANCHOR_CALL, "hot decision point in a6k_boot_reset")
    k = j + ANCHOR_CALL.index("    if (hot) {\n")
    return text[:k] + CALL + text[k:], True


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", type=Path)
    ap.add_argument("--check", action="store_true", help="check without writing")
    a = ap.parse_args(argv)
    src = a.source.read_text(encoding="utf-8")
    try:
        new, changed = patch(src)
    except PatchError as e:
        print(f"devinfo_by_path: {e}", file=sys.stderr)
        return 1
    if changed and not a.check:
        a.source.write_text(new, encoding="utf-8")
    print("devinfo_by_path: " + ("already applied" if not changed else
                                  "applicable" if a.check else "applied"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
