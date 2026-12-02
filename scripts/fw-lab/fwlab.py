#!/usr/bin/env python3
"""RevA6000mp — banc d'essai firmware, ÉMULATEUR UNIQUEMENT (jamais de flash sur le boîtier).

Modifie /usr (nflasha15) dans une COPIE du dump NAND, pour démarrer cette copie dans a6000-qemu.
Le dump d'origine est ouvert en lecture seule ; rien n'est écrit dans le dépôt.

Pourquoi le dump et pas l'updater : provision.sh d'a6000-qemu écrit le DUMP entier dans la NAND
émulée (l'updater ne fournit que le noyau du provisioning). /usr vient donc du dump.

Chaîne (sources : sony-a6000-re docs 02/03/12 ; a6000-fw-decomp scripts/e25_27/tpzl.py, MIT) :
  dump[0x08B40000, 100 Mio]  --TPZL-->  cramfs  --patch d'un fichier, même taille-->  cramfs'
  cramfs'  --tpzl.patch_decompressed (encodeur corrigé + hardware_violations)-->  TPZL'
  copie du dump avec TPZL' à la place  -->  ./provision.sh <copie> state/a6000-mod.nand

Commandes :
  check    --dump D [--fw DIR]        région nflasha15 : TPZL valide, CRC, identique à l'updater ?
                                       + reconstruction sans modification = identique à l'octet ?
  ls       --dump D [--grep TXT] [--max-size N]   fichiers de /usr (cramfs)
  cat      --dump D PATH              contenu d'un fichier de /usr
  patch    --dump D --out COPIE --file PATH --find TXT --replace TXT
                                       remplacement de même longueur, copie du dump vérifiée
  selftest                             chaîne complète sur des données synthétiques (aucun fichier Sony)
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(REPO, "references", "a6000-fw-decomp", "scripts"))

import cramfs  # noqa: E402

try:
    from e25_27 import tpzl  # noqa: E402  (a6000-fw-decomp, MIT)
except ImportError:
    sys.exit("tpzl.py introuvable : lancer scripts/fetch-references.sh (a6000-fw-decomp)")

# Table des partitions de l'A6000 (partinf.conf, sony-a6000-re doc 02).
NFLASHA15_OFFSET = 0x08B40000
NFLASHA15_SIZE = 100 * 1024 * 1024
NFLASHA15_UPDATER_CRC = 0xDF198ECD      # part_image.sum de la mise à jour 3.21
NFLASHA15_UPDATER_LEN = 84042977
WORK = os.path.join(REPO, "references", "a6000-qemu", "state", "fw-lab")   # hors git
PROTECTED = ("a6000.nand", "a6000.nand.pristine")


def log(msg: str) -> None:
    print(msg, flush=True)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def read_region(dump: str, offset: int, size: int) -> bytes:
    with open(dump, "rb") as f:                       # lecture seule
        f.seek(0, os.SEEK_END)
        if f.tell() < offset + size:
            raise SystemExit(f"dump trop court ({f.tell()} o) pour la région 0x{offset:x}+0x{size:x}")
        f.seek(offset)
        return f.read(size)


def tpzl_end(img: "tpzl.TpzlImage") -> int:
    return max(o + s for o, s in img.entries)


def load(dump: str, offset: int, size: int, cache: bool = True):
    """(région brute, image TPZL, cramfs décompressé). Le cramfs est mis en cache hors du dépôt."""
    region = read_region(dump, offset, size)
    img = tpzl.TpzlImage.parse(region)
    key = sha256(region[:tpzl_end(img)])[:16]
    path = os.path.join(WORK, f"nflasha15-{key}.cramfs")
    if cache and os.path.isfile(path):
        data = open(path, "rb").read()
    else:
        log(f"décompression TPZL ({len(img.entries)} blocs)…")
        data = img.decompressed()
        if cache:
            os.makedirs(WORK, exist_ok=True)
            with open(path, "wb") as f:
                f.write(data)
            os.chmod(path, 0o600)
    return region, img, data


def cmd_check(a) -> int:
    region, img, data = load(a.dump, a.offset, a.size, not a.no_cache)
    end = tpzl_end(img)
    part = region[:end]
    log(f"TPZL : {len(img.entries)} blocs de {img.block_size} o, {end} o, sha256 {sha256(part)[:16]}…")
    viol = tpzl.hardware_violations(img)
    log(f"contraintes matérielles (Loader3/ARM7/LDEC) : {'OK' if not viol else viol[:3]}")
    crc = zlib.crc32(region[:NFLASHA15_UPDATER_LEN]) & 0xFFFFFFFF
    log(f"CRC32 des {NFLASHA15_UPDATER_LEN} premiers octets : {crc:08x} "
        f"({'= updater 3.21' if crc == NFLASHA15_UPDATER_CRC else 'différent de updater 3.21 df198ecd'})")
    if a.fw:
        p = os.path.join(a.fw, "unpacked", "firmware.tar_unpacked", "0700_part_image", "dev", "nflasha15")
        if os.path.isfile(p):
            ref = open(p, "rb").read()
            same = region[:len(ref)] == ref
            log(f"identique à l'image nflasha15 de l'updater ({len(ref)} o) : {'OUI' if same else 'NON'}")
        else:
            log(f"(image updater introuvable : {p})")
    # Reconstruction SANS modification : le bloc 0 « remplacé » par lui-même.
    block0 = data[:img.block_size]
    rebuilt, _info = tpzl.rebuild(img, {0: block0}, workers=1)
    log(f"reconstruction sans modification identique à l'octet : {'OUI' if rebuilt == part else 'NON'}")
    try:
        fs = cramfs.Cramfs(data)
    except cramfs.CramfsError as e:
        log(f"cramfs non reconnu : {e}")
        magic = bytes.fromhex("453dcd28")
        hits, pos = [], data.find(magic)
        while pos >= 0 and len(hits) < 10:
            hits.append(pos)
            pos = data.find(magic, pos + 1)
        log(f"magic cramfs trouvé aux décalages : {[hex(h) for h in hits] or 'aucun'}")
        for h in hits[:3]:
            log(f"  0x{h:x} : signature {data[h + 16:h + 32]!r}")
        nz = next((i for i in range(min(len(data), 1 << 20)) if data[i]), None)
        log(f"premier octet non nul : {hex(nz) if nz is not None else 'aucun dans le 1er Mio'}")
        return 1
    log(f"cramfs (superbloc à {fs.base}) : {fs.size} o, CRC {'OK' if fs.crc_ok() else fs.crc_ok()}, {len(fs.entries())} entrées")
    return 0 if (not viol and rebuilt == part and fs.crc_ok() is not False) else 1


def cmd_ls(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    for e in cramfs.Cramfs(data).entries():
        if not e.is_file or (a.max_size and e.size > a.max_size):
            continue
        if a.grep and a.grep.lower() not in e.path.lower():
            continue
        print(f"{e.size:>10}  /usr{e.path}")
    return 0


def cmd_cat(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    sys.stdout.buffer.write(cramfs.Cramfs(data).read(a.path))
    return 0


def guard_out(out: str, dump: str) -> None:
    out_abs = os.path.abspath(out)
    if os.path.exists(out_abs):
        raise SystemExit(f"refus : {out} existe déjà (jamais d'écrasement)")
    if os.path.abspath(dump) == out_abs or os.path.basename(out_abs) in PROTECTED:
        raise SystemExit("refus : la sortie doit être une NOUVELLE copie, pas le dump ni la NAND d'origine")
    if out_abs.startswith(REPO + os.sep) and not out_abs.startswith(os.path.join(REPO, "references") + os.sep):
        raise SystemExit("refus : pas de copie du dump dans le dépôt (données perso)")


def patch_partition(region: bytes, img, data: bytes, path: str, find: bytes, replace: bytes):
    """Nouvelle région (même taille) + rapport. Toutes les vérifications avant d'écrire quoi que ce soit."""
    if len(find) != len(replace):
        raise SystemExit("--find et --replace doivent avoir la même longueur (en octets)")
    fs = cramfs.Cramfs(data)
    old = fs.read(path)
    if old.count(find) != 1:
        raise SystemExit(f"« {find.decode(errors='replace')} » doit apparaître exactement 1 fois "
                         f"dans {path} (trouvé {old.count(find)} fois)")
    new = old.replace(find, replace)
    new_cramfs, method = fs.patch_file(path, new)
    new_cramfs = new_cramfs + b"\0" * (len(data) - len(new_cramfs))   # même longueur décompressée
    new_tpzl, info = tpzl.patch_decompressed(img, new_cramfs)   # lève si une contrainte matérielle casse
    if len(new_tpzl) > len(region):
        raise SystemExit(f"partition reconstruite trop grande : {len(new_tpzl)} > {len(region)}")
    old_end = tpzl_end(img)
    out = bytearray(region)
    out[:len(new_tpzl)] = new_tpzl
    if len(new_tpzl) < old_end:
        out[len(new_tpzl):old_end] = b"\0" * (old_end - len(new_tpzl))   # Sony remplit de 0x00
    # Vérification indépendante : relire la région produite comme le ferait la NAND.
    img2 = tpzl.TpzlImage.parse(bytes(out))
    if tpzl.hardware_violations(img2):
        raise SystemExit("contrainte matérielle violée après reconstruction")
    data2 = img2.decompressed()
    fs2 = cramfs.Cramfs(data2)
    if fs2.crc_ok() is False:
        raise SystemExit("CRC cramfs faux après patch")
    if fs2.read(path) != new:
        raise SystemExit("le fichier relu ne correspond pas au contenu voulu")
    changed = []
    for e in fs.entries():
        if e.is_file and e.path != "/" + path.strip("/") and fs.read(e.path) != fs2.read(e.path):
            changed.append(e.path)
    if changed:
        raise SystemExit(f"d'autres fichiers ont changé : {changed[:5]}")
    blocks = [i["block"] for i in info if i["recompressed"]]
    return bytes(out), {
        "fichier": "/usr/" + path.strip("/"),
        "methode": method,
        "blocs_tpzl_modifies": blocks,
        "taille_tpzl": [old_end, len(new_tpzl)],
        "autres_fichiers_identiques": True,
        "contraintes_materielles": "OK",
    }


def cmd_patch(a) -> int:
    guard_out(a.out, a.dump)
    region, img, data = load(a.dump, a.offset, a.size, not a.no_cache)
    new_region, report = patch_partition(region, img, data, a.file,
                                         a.find.encode("utf-8"), a.replace.encode("utf-8"))
    log("copie du dump…")
    tmp = a.out + ".tmp"
    shutil.copyfile(a.dump, tmp)
    os.chmod(tmp, 0o600)
    with open(tmp, "r+b") as f:
        f.seek(a.offset)
        f.write(new_region)
    with open(tmp, "rb") as f:          # contrôle : seule la région nflasha15 diffère
        f.seek(a.offset)
        if f.read(len(new_region)) != new_region:
            raise SystemExit("relecture de la copie incorrecte")
    os.replace(tmp, a.out)
    report["copie"] = os.path.abspath(a.out)
    report["sha256_copie"] = sha256(open(a.out, "rb").read())
    print(json.dumps(report, ensure_ascii=False, indent=2))
    log("OK. Étape suivante : scripts/fw-lab/run-mod.sh (NAND émulée SÉPARÉE).")
    return 0


# ---------------------------------------------------------------------- auto-test synthétique

def build_tpzl(raw: bytes) -> bytes:
    """TPZL au format Sony (16 registres de 4096 o par bloc, alignement 512, bourrage 0x00)."""
    bs = 1 << tpzl.DEFAULT_BLOCK_LOG2
    raw = raw + b"\0" * (-len(raw) % bs)
    blocks = []
    for b in range(0, len(raw), bs):
        blocks.append(b"".join(min(tpzl.encode_lz(raw[p:p + 4096]), tpzl.encode_raw(raw[p:p + 4096]), key=len)
                               for p in range(b, b + bs, 4096)))
    n = len(blocks)
    data_off = tpzl._align(tpzl.TOC_OFFSET + 8 * n)
    toc, body, cur = bytearray(), bytearray(), data_off
    for c in blocks:
        ps = tpzl._align(len(c))
        toc += tpzl.struct.pack("<II", cur, ps)
        body += c + b"\0" * (ps - len(c))
        cur += ps
    head = bytearray(tpzl.struct.pack("<4sIII", tpzl.MAGIC, tpzl.DEFAULT_BLOCK_LOG2, tpzl.TOC_OFFSET, len(toc)))
    head += b"\0" * (tpzl.TOC_OFFSET - len(head)) + toc
    head += b"\0" * (data_off - len(head))
    return bytes(head + body)


TESTDATA = os.path.join(HERE, "testdata")


def synthetic_root(root: str) -> None:
    """Arborescence de test déterministe (aucune donnée Sony) : un texte et un binaire de 5 pages."""
    import random
    rnd = random.Random(6000)
    os.makedirs(os.path.join(root, "share", "doc"))
    os.makedirs(os.path.join(root, "bin"))
    lines = ["%04d option_%d = %d ; build %x" % (i, i * 7, i * i, i * 1234567) for i in range(400)]
    open(os.path.join(root, "share", "doc", "version.txt"), "w").write("userland 3.21 original\n" + "\n".join(lines))
    open(os.path.join(root, "bin", "tool"), "wb").write(bytes(rnd.getrandbits(8) for _ in range(18000)))


def synthetic_images(t: str, regenerate: bool = False) -> dict:
    """{nom: image cramfs} : construites par mkfs.cramfs si présent, sinon les images versionnées de testdata/."""
    out = {}
    if shutil.which("mkfs.cramfs"):
        root = os.path.join(t, "usr")
        synthetic_root(root)
        for name, opts in (("plain", []), ("pad512", ["-p"])):
            f = os.path.join(t, name)
            subprocess.run(["mkfs.cramfs", *opts, root, f], check=True, stdout=subprocess.DEVNULL)
            out[name] = open(f, "rb").read()
            if regenerate:
                os.makedirs(TESTDATA, exist_ok=True)
                open(os.path.join(TESTDATA, f"fs-{name}.cramfs"), "wb").write(out[name])
    else:
        for name in ("plain", "pad512"):
            out[name] = open(os.path.join(TESTDATA, f"fs-{name}.cramfs"), "rb").read()
    return out


def _selftest_one(t: str, name: str, fsimg: bytes) -> None:
    fs0 = cramfs.Cramfs(fsimg)
    assert fs0.crc_ok() is not False, f"{name} : CRC de l'image de test"
    tool0 = fs0.read("bin/tool")
    part = build_tpzl(fsimg)
    off, size = 8192, tpzl._align(len(part) + 300000)
    dump = os.path.join(t, f"dump-{name}")
    with open(dump, "wb") as f:
        f.write(os.urandom(off) + part + b"\0" * (size - len(part)) + os.urandom(4096))
    region = read_region(dump, off, size)
    img = tpzl.TpzlImage.parse(region)
    assert not tpzl.hardware_violations(img), "TPZL synthétique invalide"
    data = img.decompressed()
    rebuilt, _ = tpzl.rebuild(img, {0: data[:img.block_size]}, workers=1)
    assert rebuilt == part, "reconstruction sans modification non identique"
    for find, repl in ((b"3.21 original", b"3.21 REVA-LAB"), (b"3.21 original", b"3.21 aaaaaaaa")):
        new_region, report = patch_partition(region, img, data, "share/doc/version.txt", find, repl)
        dec = tpzl.TpzlImage.parse(new_region).decompressed()
        fs2 = cramfs.Cramfs(dec)
        assert fs2.read("share/doc/version.txt").startswith(b"userland " + repl), "contenu relu"
        assert fs2.read("bin/tool") == tool0, "autre fichier modifié"
        how = "notre lecteur"
        if shutil.which("fsck.cramfs"):
            out = os.path.join(t, f"mod-{name}")
            open(out, "wb").write(dec[:fs2.size])
            x = os.path.join(t, f"x-{name}-{report['methode'].replace(' ', '')}")
            r = subprocess.run(["fsck.cramfs", "--extract=" + x, out], capture_output=True, text=True)
            assert r.returncode == 0, "fsck.cramfs : " + r.stderr
            assert open(os.path.join(x, "share", "doc", "version.txt"), "rb").read().startswith(b"userland " + repl)
            assert open(os.path.join(x, "bin", "tool"), "rb").read() == tool0
            how = "fsck.cramfs"
        log(f"selftest OK [{name}, superbloc à {fs0.base}] : identique sans modif ; patch {report['methode']} "
            f"vérifié par {how}, blocs TPZL modifiés {report['blocs_tpzl_modifies']}")


def cmd_selftest(a) -> int:
    if not shutil.which("mkfs.cramfs"):
        log("mkfs.cramfs absent : images de test versionnées (scripts/fw-lab/testdata/)")
    with tempfile.TemporaryDirectory() as t:
        for name, fsimg in synthetic_images(t, a.regenerate).items():
            _selftest_one(t, name, fsimg)
    return 0


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = p.add_subparsers(dest="cmd", required=True)

    def common(sp):
        sp.add_argument("--dump", required=True, help="dump NAND de TON boîtier (lu, jamais modifié)")
        sp.add_argument("--offset", type=lambda x: int(x, 0), default=NFLASHA15_OFFSET)
        sp.add_argument("--size", type=lambda x: int(x, 0), default=NFLASHA15_SIZE)
        sp.add_argument("--no-cache", action="store_true")

    sp = sub.add_parser("check"); common(sp); sp.add_argument("--fw")
    sp = sub.add_parser("ls"); common(sp); sp.add_argument("--grep"); sp.add_argument("--max-size", type=int, default=0)
    sp = sub.add_parser("cat"); common(sp); sp.add_argument("path")
    sp = sub.add_parser("patch"); common(sp)
    sp.add_argument("--out", required=True); sp.add_argument("--file", required=True)
    sp.add_argument("--find", required=True); sp.add_argument("--replace", required=True)
    sp = sub.add_parser("selftest")
    sp.add_argument("--regenerate", action="store_true", help="réécrit testdata/ (nécessite mkfs.cramfs)")
    a = p.parse_args()
    return {"check": cmd_check, "ls": cmd_ls, "cat": cmd_cat, "patch": cmd_patch, "selftest": cmd_selftest}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
