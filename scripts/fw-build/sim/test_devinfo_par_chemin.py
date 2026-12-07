#!/usr/bin/env python3
"""Tests du correctif 02 (devinfo_par_chemin.py) sur une source synthétique réduite aux ancres. Pur stdlib ;
la compilation du code inséré n'est essayée que si gcc est présent."""
from __future__ import annotations

import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import devinfo_par_chemin as D  # noqa: E402

SRC = (
    "static void a6k_boot_reset(void *opaque);\n"
    "static void a6k_boot_reset(void *opaque)\n{\n"
    "    bool hot = false;\n"
    "    uint32_t entry = 0;\n"
    "    if (whdr == A6K_WBI_MAGIC) {\n        hot = true;\n    }\n"
    + D.ANCHOR_CALL +
    "        goto out;\n    }\n"
    "    address_space_write(as, A6K_STUB_ENTRY_LIT,\n"
    "                        MEMTXATTRS_UNSPECIFIED, &entry, 4);\n"
    "out:\n    return;\n}\n\n"
    "static void init(void)\n{\n"
    "        static const uint32_t nand_devinfo[13] = {\n"
    "            " + D.ANCHOR_BLOB_VALUES + "\n        };\n"
    "        " + D.ANCHOR_BLOB + "\n}\n"
)


def test_patch_places_call_after_hot_decision():
    out, changed = D.patch(SRC)
    assert changed
    assert out.index(D.HELPER) < out.index("static void a6k_boot_reset(void *opaque)\n{")
    assert out.index("hot = true;") < out.index(D.CALL) < out.index("    if (hot) {\n        goto out;")
    assert out.count(D.MARK) == 2


def test_idempotent():
    out, _ = D.patch(SRC)
    again, changed = D.patch(out)
    assert again == out and not changed


def test_refuses_unexpected_source():
    for bad in (SRC.replace(D.ANCHOR_BLOB, ""),
                SRC.replace("0x00001000,\n", "0x00000800,\n"),
                SRC + D.ANCHOR_CALL):
        try:
            D.patch(bad)
        except D.PatchError:
            continue
        raise AssertionError("source inattendue acceptée")


def test_partial_refused():
    out, _ = D.patch(SRC)
    try:
        D.patch(out.replace(D.CALL, ""))
    except D.PatchError as e:
        assert "partiellement" in str(e)
    else:
        raise AssertionError("correctif partiel accepté")


def test_values():
    assert len(D.WBI) == len(D.FROID) == D.NWORDS
    assert D.WBI[4] == 0x1000 and D.FROID[4] == 0x800      # blocs par die : WBI 4.11 vs NAND émulée
    assert D.FROID[5:8] == (0x2e, 5, 0xc350)                # = init_param IRAM, mots 51 à 53
    assert D.NWORDS * 4 <= 0x40                             # ne déborde pas sur firm_status (SRAM+0x3F40)


def test_helper_compiles():
    gcc = shutil.which("gcc")
    if not gcc:
        print("     (gcc absent : compilation non testée)")
        return
    stub = ("#include <stdint.h>\n#include <stdbool.h>\n#include <string.h>\n#include <stdio.h>\n"
            "static uint8_t sram[0x4000];\n"
            "static void *rom_ptr(unsigned long a, size_t n) { (void)n; return sram + a; }\n"
            "#define cpu_to_le32(x) (x)\n#define warn_report(...) puts(\"w\")\n#define info_report(...) ((void)0)\n"
            + D.HELPER +
            "int main(void) { a6k_reva_devinfo(false); uint32_t f; memcpy(&f, sram + 0x3F10, 4);\n"
            "  a6k_reva_devinfo(true); uint32_t w; memcpy(&w, sram + 0x3F10, 4);\n"
            "  return !(f == 0x800 && w == 0x1000); }\n")
    with tempfile.TemporaryDirectory() as t:
        c, exe = Path(t) / "h.c", Path(t) / "h"
        c.write_text(stub)
        r = subprocess.run([gcc, "-std=gnu11", "-Wall", "-Werror", "-o", str(exe), str(c)],
                           capture_output=True, text=True)
        assert r.returncode == 0, r.stderr
        assert subprocess.run([str(exe)]).returncode == 0, "valeurs écrites incorrectes"


def test_cli_check_and_apply():
    with tempfile.TemporaryDirectory() as t:
        f = Path(t) / "sony_a6000.c"
        f.write_text(SRC)
        assert D.main([str(f), "--check"]) == 0 and f.read_text() == SRC
        assert D.main([str(f)]) == 0 and D.MARK in f.read_text()
        f.write_text("rien\n")
        assert D.main([str(f)]) == 1 and f.read_text() == "rien\n"


def main() -> int:
    bad = 0
    for name, fn in [(k, v) for k, v in globals().items() if k.startswith("test_")]:
        try:
            fn()
            print(f"  OK   {name}")
        except Exception as e:  # noqa: BLE001
            bad += 1
            print(f"  FAIL {name} : {e!r}")
    print("Tous les tests OK." if not bad else f"{bad} test(s) en échec.")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
