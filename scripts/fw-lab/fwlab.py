#!/usr/bin/env python3
"""RevA6000mp — banc d'essai firmware, ÉMULATEUR UNIQUEMENT (jamais de flash sur le boîtier).

Modifie /usr (nflasha15) dans une COPIE du dump NAND, pour démarrer cette copie dans a6000-qemu.
Le dump d'origine est ouvert en lecture seule ; rien n'est écrit dans le dépôt.

Pourquoi le dump et pas l'updater : provision.sh d'a6000-qemu écrit le DUMP entier dans la NAND
émulée (l'updater ne fournit que le noyau du provisioning). /usr vient donc du dump.

Chaîne (sources : sony-a6000-re docs 02/03/12 ; a6000-fw-decomp docs/gui g09/g11/g22 et
scripts/e25_27/tpzl.py, MIT) :
  dump[0x08B40000, 100 Mio] --TPZL--> ext2 (155 516 928 o, blocs 1 Kio)
  ext2 --octets du fichier remplacés SUR PLACE, même taille--> ext2'   (métadonnées identiques)
  ext2' --tpzl.patch_decompressed (encodeur corrigé + hardware_violations)--> TPZL'
        (+ si possible : même table TPZL, blocs modifiés replacés à leur décalage d'origine)
  copie du dump avec TPZL'  -->  scripts/fw-lab/run-mod.sh (NAND émulée séparée)

ATTENTION (a6000-fw-decomp g22/g11) : sur le VRAI boîtier, 6/6 /usr reconstruits n'ont pas démarré,
parce que le démarrage normal reprend l'image de démarrage à chaud (WBI, nflasha5) qui garde la table
et les caches du /usr de Sony. a6000-qemu démarre à froid : un succès ici ne prouve PAS qu'un flash
réel démarrerait. Ce banc reste un banc d'émulateur.

Commandes :
  check    --dump D [--fw DIR]        TPZL valide, CRC = updater 3.21, identique à l'updater,
                                       reconstruction sans modification identique, ext2 lisible
  ls       --dump D [--grep TXT] [--max-size N]   fichiers de /usr
  cat      --dump D PATH              contenu d'un fichier de /usr
  patch    --dump D --out COPIE --file PATH --find TXT --replace TXT [--member-out IMG]
           --member-out : écrit aussi le nouveau membre nflasha15 (TPZL, forme du paquet
           Sony) pour scripts/fw-build/fwbuild.py pair --change nflasha15 --image IMG
  selftest                             chaîne complète sur un ext2 synthétique (aucun fichier Sony)
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import shutil
import struct
import subprocess
import sys
import tempfile
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(os.path.dirname(HERE))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(REPO, "references", "a6000-fw-decomp", "scripts"))

import ext2  # noqa: E402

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
    """(région brute, image TPZL, /usr décompressé). Le décompressé est mis en cache hors du dépôt."""
    region = read_region(dump, offset, size)
    img = tpzl.TpzlImage.parse(region)
    key = sha256(region[:tpzl_end(img)])[:16]
    path = os.path.join(WORK, f"nflasha15-{key}.img")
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
            log(f"identique à l'image nflasha15 de l'updater ({len(ref)} o) : {'OUI' if region[:len(ref)] == ref else 'NON'}")
        else:
            log(f"(image updater introuvable : {p})")
    rebuilt, _info = tpzl.rebuild(img, {0: data[:img.block_size]}, workers=1)
    same = rebuilt == part
    log(f"reconstruction sans modification identique à l'octet : {'OUI' if same else 'NON'}")
    try:
        fs = ext2.Ext2(data)
    except ext2.Ext2Error as e:
        log(f"ext2 non reconnu : {e}")
        return 1
    files = [e for e in fs.entries() if e.is_file]
    log(f"ext2 : {fs.blocks_count} blocs de {fs.bs} o ({fs.size} o), {len(files)} fichiers")
    return 0 if (not viol and same) else 1


def cmd_ls(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    for e in ext2.Ext2(data).entries():
        if not e.is_file or (a.max_size and e.size > a.max_size):
            continue
        if a.grep and a.grep.lower() not in e.path.lower():
            continue
        print(f"{e.size:>10}  /usr{e.path}")
    return 0


def cmd_cat(a) -> int:
    _r, _i, data = load(a.dump, a.offset, a.size, not a.no_cache)
    sys.stdout.buffer.write(ext2.Ext2(data).read(a.path))
    return 0


def guard_out(out: str, dump: str) -> None:
    out_abs = os.path.abspath(out)
    if os.path.exists(out_abs):
        raise SystemExit(f"refus : {out} existe déjà (jamais d'écrasement)")
    if os.path.abspath(dump) == out_abs or os.path.basename(out_abs) in PROTECTED:
        raise SystemExit("refus : la sortie doit être une NOUVELLE copie, pas le dump ni la NAND d'origine")
    if out_abs.startswith(REPO + os.sep) and not out_abs.startswith(os.path.join(REPO, "references") + os.sep):
        raise SystemExit("refus : pas de copie du dump dans le dépôt (données perso)")


def keep_layout(img, rebuilt: bytes, changed: list[int]) -> bytes | None:
    """Même table TPZL que Sony si chaque bloc recompressé tient dans son emplacement d'origine."""
    new = tpzl.TpzlImage.parse(rebuilt)
    out = bytearray(img.data[:tpzl_end(img)])
    for i in changed:
        off, size = img.entries[i]
        blk = new.block(i).rstrip(b"\0")
        if len(blk) > size:
            return None
        out[off:off + size] = blk + b"\0" * (size - len(blk))
    return bytes(out)


def patch_partition(region: bytes, img, data: bytes, path: str, find: bytes, replace: bytes):
    """Nouvelle région (même taille) + rapport. Toutes les vérifications avant d'écrire quoi que ce soit."""
    if len(find) != len(replace):
        raise SystemExit("--find et --replace doivent avoir la même longueur (en octets)")
    fs = ext2.Ext2(data)
    old = fs.read(path)
    if old.count(find) != 1:
        raise SystemExit(f"« {find.decode(errors='replace')} » doit apparaître exactement 1 fois "
                         f"dans {path} (trouvé {old.count(find)} fois)")
    new = old.replace(find, replace)
    new_fs, touched = fs.patch_file(path, new)
    rebuilt, info = tpzl.patch_decompressed(img, new_fs)        # lève si une contrainte matérielle casse
    changed = [i["block"] for i in info if i["recompressed"]]
    same_toc = keep_layout(img, rebuilt, changed)
    new_tpzl = same_toc if same_toc is not None else rebuilt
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
    if data2 != new_fs:
        raise SystemExit("le /usr relu ne correspond pas au /usr voulu")
    diff = [i for i in range(0, len(data), fs.bs) if data[i:i + fs.bs] != data2[i:i + fs.bs]]
    if sorted(b * fs.bs for b in touched) != diff:
        raise SystemExit("des blocs ext2 autres que ceux du fichier ont changé")
    if ext2.Ext2(data2).read(path) != new:
        raise SystemExit("le fichier relu ne correspond pas au contenu voulu")
    return bytes(out), new_fs, new_tpzl, {
        "fichier": "/usr/" + path.strip("/"),
        "blocs_ext2_modifies": touched,
        "blocs_tpzl_modifies": changed,
        "table_tpzl_identique_a_sony": same_toc is not None,
        "taille_tpzl": [old_end, len(new_tpzl)],
        "contraintes_materielles": "OK",
    }


def e2fsck_ok(image: bytes, t: str) -> str:
    """'OK', 'absent' ou le message d'e2fsck -fn sur une copie temporaire."""
    if not shutil.which("e2fsck"):
        return "absent"
    p = os.path.join(t, "fsck.img")
    open(p, "wb").write(image)
    r = subprocess.run(["e2fsck", "-fn", p], capture_output=True, text=True)
    return "OK" if r.returncode == 0 else (r.stdout + r.stderr)[-400:]


def cmd_patch(a) -> int:
    guard_out(a.out, a.dump)
    if a.member_out:
        guard_out(a.member_out, a.dump)
    region, img, data = load(a.dump, a.offset, a.size, not a.no_cache)
    new_region, new_fs, member, report = patch_partition(region, img, data, a.file,
                                                 a.find.encode("utf-8"), a.replace.encode("utf-8"))
    with tempfile.TemporaryDirectory(dir=WORK if os.path.isdir(WORK) else None) as t:
        report["e2fsck_avant"] = e2fsck_ok(data, t)
        report["e2fsck_apres"] = e2fsck_ok(new_fs, t)
    if report["e2fsck_apres"] not in ("OK", "absent") and report["e2fsck_avant"] == "OK":
        raise SystemExit(f"e2fsck refuse le /usr modifié : {report['e2fsck_apres']}")
    log("copie du dump…")
    tmp = a.out + ".tmp"
    if os.path.exists(tmp):
        raise SystemExit(f"refus : {tmp} existe déjà (reste d'un essai précédent ? le supprimer)")
    done = False
    try:
        shutil.copyfile(a.dump, tmp)
        try:
            os.chmod(tmp, 0o600)
        except OSError as e:            # ex. /mnt/c sous WSL (DrvFs) : droits Unix non gérés
            log(f"avertissement : droits 600 non appliqués ({e}) — préférer le disque Linux de WSL")
        with open(tmp, "r+b") as f:
            f.seek(a.offset)
            f.write(new_region)
        with open(tmp, "rb") as f:      # contrôle : relecture de la région écrite
            f.seek(a.offset)
            if f.read(len(new_region)) != new_region:
                raise SystemExit("relecture de la copie incorrecte")
        os.replace(tmp, a.out)
        done = True
    finally:
        if not done and os.path.exists(tmp):
            os.remove(tmp)               # jamais de copie partielle de 480 Mo laissée derrière
    if a.member_out:
        # Le membre du paquet = l'image TPZL seule (Sony : 84 042 977 o en 3.21), sans le bourrage
        # de la partition. Contrôle : relu, il redonne le /usr voulu.
        if tpzl.TpzlImage.parse(member).decompressed() != new_fs:
            raise SystemExit("membre nflasha15 incohérent avec le /usr voulu")
        with open(a.member_out, "xb") as f:
            f.write(member)
        report["membre_nflasha15"] = {"fichier": os.path.abspath(a.member_out), "taille": len(member),
                                      "sha256": sha256(member)}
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
        toc += struct.pack("<II", cur, ps)
        body += c + b"\0" * (ps - len(c))
        cur += ps
    head = bytearray(struct.pack("<4sIII", tpzl.MAGIC, tpzl.DEFAULT_BLOCK_LOG2, tpzl.TOC_OFFSET, len(toc)))
    head += b"\0" * (tpzl.TOC_OFFSET - len(head)) + toc
    head += b"\0" * (data_off - len(head))
    return bytes(head + body)


def cmd_selftest(_a) -> int:
    if not shutil.which("mke2fs"):
        raise SystemExit("mke2fs requis (paquet e2fsprogs, installé de base sur Ubuntu)")
    import random
    rnd = random.Random(6000)
    with tempfile.TemporaryDirectory() as t:
        root = os.path.join(t, "usr")
        os.makedirs(os.path.join(root, "share", "doc"))
        os.makedirs(os.path.join(root, "bin"))
        lines = ["%04d option_%d = %d ; build %x" % (i, i * 7, i * i, i * 1234567) for i in range(400)]
        open(os.path.join(root, "share", "doc", "version.txt"), "w").write("userland 3.21 original\n" + "\n".join(lines))
        tool = bytes(rnd.getrandbits(8) for _ in range(300000))   # > 12 blocs : bloc indirect exercé
        open(os.path.join(root, "bin", "tool"), "wb").write(tool)
        fsfile = os.path.join(t, "usr.ext2")
        subprocess.run(["mke2fs", "-q", "-t", "ext2", "-b", "1024", "-d", root, fsfile, "1024"], check=True)
        fsimg = open(fsfile, "rb").read()
        fs0 = ext2.Ext2(fsimg)
        assert fs0.read("bin/tool") == tool, "lecture avec bloc indirect"
        part = build_tpzl(fsimg)
        off, size = 8192, tpzl._align(len(part) + 300000)
        dump = os.path.join(t, "dump")
        with open(dump, "wb") as f:
            f.write(os.urandom(off) + part + b"\0" * (size - len(part)) + os.urandom(4096))
        region = read_region(dump, off, size)
        img = tpzl.TpzlImage.parse(region)
        assert not tpzl.hardware_violations(img), "TPZL synthétique invalide"
        data = img.decompressed()
        rebuilt, _ = tpzl.rebuild(img, {0: data[:img.block_size]}, workers=1)
        assert rebuilt == part, "reconstruction sans modification non identique"
        new_region, new_fs, member, rep = patch_partition(region, img, data, "share/doc/version.txt",
                                                  b"3.21 original", b"3.21 REVA-LAB")
        assert e2fsck_ok(new_fs, t) in ("OK", "absent"), "e2fsck"
        assert tpzl.TpzlImage.parse(member).decompressed() == new_fs, "membre nflasha15"
        if shutil.which("debugfs"):
            p = os.path.join(t, "mod.ext2")
            open(p, "wb").write(new_fs)
            r = subprocess.run(["debugfs", "-R", "cat /share/doc/version.txt", p], capture_output=True)
            assert r.stdout.startswith(b"userland 3.21 REVA-LAB"), "debugfs"
            r = subprocess.run(["debugfs", "-R", "cat /bin/tool", p], capture_output=True)
            assert r.stdout == tool, "autre fichier modifié (debugfs)"
        log(f"selftest OK : TPZL {len(img.entries)} blocs, identique sans modif ; patch vérifié "
            f"(e2fsck -fn, debugfs) ; blocs ext2 {rep['blocs_ext2_modifies']}, blocs TPZL "
            f"{rep['blocs_tpzl_modifies']}, table TPZL identique : {rep['table_tpzl_identique_a_sony']}")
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
    sp.add_argument("--member-out", help="écrit aussi le membre nflasha15 du paquet (pour fwbuild.py)")
    sub.add_parser("selftest")
    a = p.parse_args()
    return {"check": cmd_check, "ls": cmd_ls, "cat": cmd_cat, "patch": cmd_patch, "selftest": cmd_selftest}[a.cmd](a)


if __name__ == "__main__":
    sys.exit(main())
