# Firmware test bench — emulator only

Experiment decided by the user (2026-12-02): prove, **in a6000-qemu only**, the full
"modify /usr → rebuild the partition → boot" chain. **Nothing is flashed to the real
camera**: rule 4 of `CLAUDE.md` is unchanged for hardware.

## ⚠️ What the emulator cannot guarantee (read this first)
a6000-fw-decomp installed several rebuilt `/usr` images on a real A6000 (docs/gui `g11`, `g22-cfw-arnes-vs-camara`).
- **None booted: 6 out of 6.** That was the case even with a control whose contents were **identical** to Sony's.
- **The cause:** normal boot **resumes the warm-boot image** (WBI, `nflasha5`). It keeps the TPZL table and caches of Sony's `/usr`, and so reads the wrong data. A package **without** WBI (3.52) cold-booted.
- **In a6000-qemu**, boot is **always cold** (`provision/loader.sh`): a rebuilt `/usr` will pass there even if it would fail on the camera. A success here proves the format and contents, **not** that a real flash would boot.

To narrow the gap, the tool keeps **the TPZL table identical to Sony's** when possible: each recompressed block is put back at its original offset. It says so in its report (`table_tpzl_identique_a_sony`). Even so, the WBI caches could hide the change on a real camera, which is not verified.

## What is modified, and why through the dump
a6000-qemu's `provision.sh` writes the **whole dump** into the emulated NAND; the official updater
is only used for the provisioning kernel. So `/usr` comes from the dump, and it is a **copy** of the
dump that is modified (the original is read, never written).

| Item | Value | Source |
|---|---|---|
| Partition | `nflasha15` = `/usr`, offset `0x08B40000`, 100 MiB | sony-a6000-re doc 02 (`partinf.conf`) |
| Container | TPZL: 2373 blocks of 64 KiB = 16 chunks of 4096 B, aligned to 512 B | sony-a6000-re doc 12; verified on the dump |
| File system | **ext2** of 155,516,928 B, 1 KiB blocks, mounted read-only through `dnflasha15` | a6000-fw-decomp g09/g04. sony-a6000-re says "cramfs": that is wrong |
| Image in the 3.21 update | 84,042,977 B, CRC `df198ecd` | verified on the dump: identical |

**Tooling** (`scripts/fw-lab/`):
- `fwlab.py` imports a6000-fw-decomp's **fixed** TPZL encoder (`scripts/e25_27/tpzl.py`, MIT):
  - only the modified 4096 B pages are recompressed, and Sony's original chunks are kept elsewhere;
  - `hardware_violations()` refuses any image that Loader3/ARM7/LDEC would not read. That is the defect of the "3.25" firmware that bricked an A6000 (sony-a6000-re doc 12).
- `ext2.py` (RevA6000mp's own) replaces a file's bytes **in place, at equal size**. Only its data blocks change; inodes, bitmaps, directories and layout stay Sony's. This is more minimal than a6000-fw-decomp's `debugfs rm + write` method, which moves inodes and blocks.
- Checks before writing the copy:
  - the produced TPZL is read back and decompressed, and must give exactly the intended `/usr`;
  - only the file's ext2 blocks differ;
  - `e2fsck -fn` passes before and after (e2fsprogs, installed by default on Ubuntu).

## Procedure (local session, WSL)
The files produced contain Sony data and your dump: they stay **outside the repository**. The
decompressed `/usr` cache goes to `references/a6000-qemu/state/fw-lab/` (ignored by git).

0. **Self-test**, without any Sony file. It builds a test ext2 with `mke2fs -d` and checks with `e2fsck` and `debugfs`:
   ```bash
   python3 scripts/fw-lab/fwlab.py selftest
   ```
1. **Checks on your dump**, read-only:
   ```bash
   python3 scripts/fw-lab/fwlab.py check --dump ~/dumps/NAND-3.21.BIN --fw references/a6000-qemu/firmware
   ```
   Expected:
   - hardware constraints OK;
   - CRC = updater 3.21;
   - identical to the updater: YES;
   - unmodified rebuild byte-identical: YES;
   - "ext2: 151872 blocks of 1024 B".
2. **Pick a harmless file**, preferably a text file that no program reads at boot. **Avoid** `bin/`, `sbin/`, `lib/`, `kmod/`, `sabin/`, `scenario/`, `dfe/`, `wlan/`, and any script or `.so`.
   ```bash
   python3 scripts/fw-lab/fwlab.py ls --dump ~/dumps/NAND-3.21.BIN --grep share --max-size 20000
   python3 scripts/fw-lab/fwlab.py cat --dump ~/dumps/NAND-3.21.BIN share/…/file.txt | head
   ```
3. **Produce the modified copy.** The replacement must have **the same length** and appear exactly once. Put `--out` on the **WSL Linux disk** (`~/…`), not on `/mnt/c`: DrvFs has no Unix permissions and is much slower.
   ```bash
   python3 scripts/fw-lab/fwlab.py patch --dump ~/dumps/NAND-3.21.BIN --out ~/dumps/NAND-3.21-fwlab.BIN \
     --file share/…/file.txt --find "ExistingText" --replace "REVA-LAB-OK!"
   ```
4. **Boot the copy** on a **separate** emulated NAND (`state/a6000-mod.nand`):
   ```bash
   A6K_MOD_DUMP=~/dumps/NAND-3.21-fwlab.BIN A6K_WIFI=1 A6K_WIFI_OPEN=1 scripts/fw-lab/run-mod.sh
   ```
5. **Check**:
   - boot up to the shooting screen;
   - in the guest shell, `cat /usr/<file>` shows the marker;
   - `md5sum` of one or two `/usr` binaries identical to the normal NAND;
   - RevA6000mp installs and runs.
6. **Clean up**: delete the modified copy, `state/a6000-mod.nand*` and, if space runs short, the `state/fw-lab/` cache.

## Result on the user's 3.21 dump (2026-12-02) ✅
- `check`:
  - 2373-block TPZL, identical to the 3.21 update image (CRC `df198ecd`);
  - unmodified rebuild **byte-identical**;
  - ext2 of 151,816 blocks, 685 files.
- `patch` of `/usr/share/network/remotecontrol/index.html`, a page served only by a Sony network feature:
  - `<title>RemoteControl</title>` → `<title>REVA-LAB-TEST</title>`;
  - **1 ext2 block and 1 TPZL block** modified, **TPZL table identical to Sony's**;
  - `e2fsck` OK before and after;
  - original dump unchanged (MD5).
- `run-mod.sh`: separate NAND provisioned, boot up to the shooting screen. `/dev/dnflasha15` mounted as `/usr` (ext2, read-only), the new title is visible, and the MD5 of `bootin.elf` and `rcvcmd.elf` match the original.
- **Conclusion**: the "unpack → modify the ext2 → repack the TPZL → provision → boot" chain is proven **in the emulator, cold**. Nothing was flashed to the camera, and rule 4 stays in force (see the WBI above).

## What this bench proves, and what it does not
- ✅ Format and contents: Sony's real kernel and NAND driver read the rebuilt partition, cold, and the change is visible.
- ✅ Integrity: nothing else in `/usr` changes, and e2fsck is clean.
- ❌ It does not prove a **warm** boot of the real camera (WBI, see above), nor USB flashing, nor the LDEC hardware decompressor, nor the Darwin microcode or the bootloader.
- **Practical conclusion:** even a complete success here is not enough to flash a real camera. Rule 4 stays in force, and the roadmap ("Future lead: custom firmware") is updated accordingly.
