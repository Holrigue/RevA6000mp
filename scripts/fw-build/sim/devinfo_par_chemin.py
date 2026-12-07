#!/usr/bin/env python3
"""RevA6000mp — correctif 02 du simulateur : dev-info NAND (SRAM+0x3F00) choisie selon le chemin de démarrage.

Constat (diagnostic du 2026-12-04, essais D1 à D5 sur des copies de la machine complète d'a6000-fw-decomp) :
- la carte `sony-a6000` pose à SRAM+0x3F00 les 13 mots relevés dans une WBI 4.11 d'un vrai A6000 (puce de
  4096 blocs, 0x1000) ; la NAND émulée et l'init_param de l'IRAM décrivent 2048 blocs (0x800) ;
- la reprise d'une image (WBI, HOT) a besoin de ces valeurs 4.11 (chemin vérifié par a6000-fw-decomp) ;
- le stage 1, l'updater et le chargeur « bis » re-disposent l'état MUMIN avec cette géométrie : avec les valeurs
  4.11 la table des partitions devient illisible (« unknown partition table ») ; avec les valeurs d'origine de
  l'émulateur (fw-lab), démarrage à froid jusqu'à la prise de vue et updater qui voit p1…p23.

Correctif : deux tableaux, et à chaque reset, une fois le chemin connu dans a6k_boot_reset, la carte réécrit le
blob ROM « a6k.nand-devinfo » (rom_reset le recopie en SRAM APRÈS a6k_boot_reset, comme a6k_handoff_keep_live) :
  image reprise (HOT, A6KW)              → valeurs 4.11 (comportement d'origine inchangé) ;
  stage 1, stage 2 (NAND, A6KB/updater) → valeurs fw-lab.

Modifie par ancres exactes (chacune doit apparaître une seule fois) un fichier sony_a6000.c d'une COPIE dédiée de la
machine (montar-reva.sh) ; jamais la machine d'origine ni les dépôts de référence. Idempotent.
Usage : devinfo_par_chemin.py CHEMIN/sony_a6000.c [--check]
"""
from __future__ import annotations

import argparse
import sys
from pathlib import Path

MARK = "RevA6000mp:02-devinfo-par-chemin"
DEVINFO_PA, NWORDS = 0x3F00, 13
# valeurs de la carte (WBI 4.11 d'un vrai A6000), lignes 4371-4374 de sony_a6000.c (a6k-emulator@28455f9 + 01)
WBI = (0x00000000, 0xc0000c00, 0x00000006, 0x00000001, 0x00001000, 0x00000056, 0x00000005, 0x000186a0,
       0x00000001, 0, 0, 0, 0x00000001)
# valeurs d'origine de l'émulateur (a6000-qemu fw-lab), cohérentes avec l'init_param IRAM (mots 50-54)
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
        raise PatchError(f"ancre « {what} » trouvée {n} fois (1 attendue) : source inattendue, rien n'est modifié")
    return text.index(anchor)


def patch(text: str) -> tuple[str, bool]:
    """(texte, modifié?). Lève PatchError si la source ne correspond pas à a6k-emulator@28455f9 + 01."""
    if MARK in text:
        if text.count(MARK) != 2 or CALL not in text:
            raise PatchError("correctif 02 partiellement présent : repartir d'une copie propre")
        return text, False
    _once(text, ANCHOR_BLOB, "blob a6k.nand-devinfo")
    _once(text, ANCHOR_BLOB_VALUES, "valeurs 4.11 de la dev-info")
    i = _once(text, ANCHOR_FUNC, "définition de a6k_boot_reset")
    text = text[:i] + HELPER + text[i:]
    j = _once(text, ANCHOR_CALL, "point de décision hot dans a6k_boot_reset")
    k = j + ANCHOR_CALL.index("    if (hot) {\n")
    return text[:k] + CALL + text[k:], True


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("source", type=Path)
    ap.add_argument("--check", action="store_true", help="vérifier sans écrire")
    a = ap.parse_args(argv)
    src = a.source.read_text(encoding="utf-8")
    try:
        new, changed = patch(src)
    except PatchError as e:
        print(f"devinfo_par_chemin : {e}", file=sys.stderr)
        return 1
    if changed and not a.check:
        a.source.write_text(new, encoding="utf-8")
    print("devinfo_par_chemin : " + ("déjà appliqué" if not changed else
                                     "applicable" if a.check else "appliqué"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
