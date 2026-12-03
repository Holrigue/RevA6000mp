#!/usr/bin/env python3
"""Chaîne complète de fwbuild.py (tar → .dat → relecture → politique) sur un firmware SYNTHÉTIQUE.

Aucun octet Sony : faux firmware.tar, faux updater.img, config au format de l'updater 3.21.
Nécessite a6000-fw-decomp (scripts/fetch-references.sh) et pycryptodomex + pyyaml (fwtool) ;
sinon le test est sauté (code 0, message SKIP), comme dans la CI JDK-only.
"""
from __future__ import annotations

import io
import json
import sys
import tarfile
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import fwbuild as F  # noqa: E402
import test_policy as T  # noqa: E402

CONFIG = """dat:
  crypterName: CXD90014
  isLens: false
  normalUsbDescriptors: []
  updaterUsbDescriptors:
  - [0x54C, 0x3E2]
fdat:
  isAccessory: false
  model: 0x41030035
  region: 0
  version: '3.21'
"""


def write_tar(m: dict[str, bytes]) -> bytes:
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode="w:", format=tarfile.USTAR_FORMAT) as tf:
        for n, d in m.items():
            ti = tarfile.TarInfo(n)
            ti.size = len(d)
            tf.addfile(ti, io.BytesIO(d))
    return buf.getvalue()


def synthetic_usr(tmp: Path, text: str) -> bytes:
    """Petit /usr ext2 compressé TPZL au format Sony (fwlab.build_tpzl), sans aucun fichier Sony."""
    import shutil
    import subprocess
    sys.path.insert(0, str(F.REPO / "scripts" / "fw-lab"))
    import fwlab  # noqa: E402
    root = tmp / ("usr-" + str(abs(hash(text))))
    (root / "share").mkdir(parents=True)
    (root / "share" / "index.html").write_text(text)
    fs = tmp / (root.name + ".ext2")
    if not shutil.which("mke2fs"):
        raise ImportError("mke2fs absent")
    subprocess.run(["mke2fs", "-q", "-t", "ext2", "-b", "1024", "-E", "hash_seed=00000000-0000-0000-0000-000000000000",
                    "-U", "00000000-0000-0000-0000-000000000001", "-d", str(root), str(fs), "256"], check=True)
    return fwlab.build_tpzl(fs.read_bytes())


def main() -> int:
    try:
        F.ref_modules()
        import Cryptodome  # noqa: F401
        import yaml  # noqa: F401
    except (SystemExit, ImportError) as e:
        print(f"SKIP test_build_e2e : {e}")
        return 0
    with tempfile.TemporaryDirectory() as tmp:
        tmp = Path(tmp)
        fw = tmp / "fw321"
        fw.mkdir()
        base = T.base_members()
        base[T.DEV + "nflasha15"] = synthetic_usr(tmp, "<title>Sony</title>")
        base[F.P.PART_SUM] = T.make_sum({k: v for k, v in base.items() if k.startswith(T.DEV)})
        (fw / "firmware.tar").write_bytes(write_tar(base))
        (fw / "updater.img").write_bytes(b"\0" * 4096)
        (fw / "config.yaml").write_text(CONFIG)
        img = tmp / "usr.img"
        img.write_bytes(synthetic_usr(tmp, "<title>REVA</title>"))
        junk = tmp / "junk.img"
        junk.write_bytes(b"pas un TPZL")
        try:
            F.main(["--fw", str(fw), "pair", "--change", "nflasha15", "--image", str(junk),
                    "--exp-version", "3.30", "--ret-version", "3.31", "--out", str(tmp / "junk-out")])
            raise AssertionError("image /usr invalide acceptée")
        except SystemExit as e:
            assert "refusé" in str(e), e
        out = tmp / "out"
        rc = F.main(["--fw", str(fw), "pair", "--change", "nflasha15", "--image", str(img),
                     "--exp-version", "3.30", "--ret-version", "3.31", "--out", str(out)])
        assert rc == 0, rc
        man = json.loads((out / "paire-3.30-3.31" / "manifest.json").read_text())
        for role in ("experimental", "retour"):
            assert Path(man[role]["dat"]).is_file(), role
            assert all(c["ok"] for c in man[role]["checks"]), role
        ids = lambda r: {c["id"] for c in man[r]["checks"]}  # noqa: E731
        assert "relu.R4.sans_nflasha5" in ids("experimental")
        assert "relu.R4.wbi_sony" in ids("retour")
        ret_tar = Path(man["retour"]["dat"]).parents[1] / "firmware.tar"
        assert ret_tar.read_bytes() == (fw / "firmware.tar").read_bytes(), "retour = tar officiel intact"
        assert man["experimental"]["version"] == "3.30" and man["retour"]["version"] == "3.31"
        # Refus : Darwin modifié → rien n'est empaqueté.
        bad = T.variant(extra={"0640_darwin/darwin_core.bin": b"patch", T.DEV + "nflasha15": base[T.DEV + "nflasha15"]})
        (tmp / "bad.tar").write_bytes(write_tar(bad))
        assert F.main(["--fw", str(fw), "lint", "--tar", str(tmp / "bad.tar")]) == 1
        # Refus : version déjà dépassée.
        assert F.main(["--fw", str(fw), "retour", "--version", "3.21", "--out", str(out)]) == 1
    print("test_build_e2e OK")
    return 0


if __name__ == "__main__":
    sys.exit(main())
