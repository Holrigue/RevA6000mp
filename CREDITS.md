# Credits & attributions

RevA6000mp is a derivative work built on several open-source projects.
It is distributed under the **GNU GPL v3** (see [`LICENSE`](LICENSE)), as required by
the projects whose code it reuses or adapts.

## Reused / adapted projects (code)
- **recipe-lab-sony-pmca** — André Domingues (voxivoid), GPLv3.
  Architecture template for the PMCA app; the embedded web server in `pmca-app/`
  is inspired by its `transfer/` package (LinkServer, StorageRoot, HttpRequest,
  FileIndex, ByteRange). https://github.com/voxivoid/recipe-lab-sony-pmca
- **Sony-PMCA-RE** — ma1co and contributors. Deployment, updatershell.
- **OpenMemories-Tweak / OpenMemories-Framework** — ma1co and contributors.
  `Backup.bin` unlocking, Scalar API.

## Metadata formats
- **ExifTool** — Phil Harvey (Perl Artistic / GPL). Format of the Sony MakerNote and of the
  encrypted 0x9050 block (`Tag9050a` table) used by `ShutterCount`; ExifTool is also the
  reference in `pmca-app/tests/exiftool-crosscheck.sh`. No ExifTool code is included.

## Projects used as references (emulation / reverse engineering, not vendored)
- **a6000-qemu** — voxivoid. Test bench, RAM injection tools (`mods/look`).
- **sony-a6000-firmware-research** — CliffVale.
- **sony-a6000-re** — RafalB82.
- **a6000-fw-decomp** — nicolvus (RAM offsets only).
- **pmca-re-reloaded** — masterflai.

Every source file adapted from one of these projects says so in its header.
No proprietary Sony binary is included or redistributed.
