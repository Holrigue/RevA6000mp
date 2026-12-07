# Install the RevA6000mp app

The app runs on the **stock Sony firmware 3.21** of the A6000 (ILCE-6000). You do **not** need any custom firmware,
and installing it writes nothing to the camera's system partition (`nflasha`). It is installed like any
PlayMemories Camera App and can be removed the same way.

## Compatible cameras

The app is developed and tested on the **A6000**. Other bodies built on the same platform (Sony CXD90014,
"BIONZ X", with PlayMemories Camera Apps) use the same install channel and the same app APIs, so the app
**should** run on them, but nobody has checked yet.

| Camera | Status | Notes |
|---|---|---|
| **A6000** (ILCE-6000), firmware 3.21 | ✅ Tested | Reference camera. |
| A5000 (ILCE-5000), A5100 (ILCE-5100) | 🔬 Should work, not tested | Shutter count supported (same metadata format as the A6000). |
| A6300 (ILCE-6300), A6500 (ILCE-6500) | 🔬 Should work, not tested | Shutter count shows "not supported" (Sony changed the metadata format). |
| A6100, A6400, A6600, A6700 | ❌ Not compatible | These bodies do not support PlayMemories Camera Apps, so no app can be installed. |

Own one of the "not tested" cameras? A short report helps everyone: open a
[compatibility report](https://github.com/Holrigue/RevA6000mp/issues/new?template=compatibility-report.yml)
saying what works and what does not.

Only the app is concerned. The RAM tools and the firmware packages are specific to the A6000 and its firmware
3.21: never use them on another model.

## What you need
- A Sony A6000 on firmware **3.21** (Menu → Setup → Version), battery charged, or a camera from the table above.
- A USB cable and a computer (Windows, macOS or Linux).
- **Sony-PMCA-RE**, the open-source tool that installs apps on Sony cameras over USB:
  - Windows / macOS: download `pmca-console` from its
    [latest release](https://github.com/ma1co/Sony-PMCA-RE/releases/latest);
  - Linux, or from source: `git clone https://github.com/ma1co/Sony-PMCA-RE`, then
    `pip install -r requirements.txt` and use `./pmca-console.py`.
  - On macOS, mass-storage mode needs Sony's camera driver (see Sony-PMCA-RE's README).
- The app: `RevA6000mp-<version>.apk` from this repository's
  [Releases](https://github.com/Holrigue/RevA6000mp/releases) page.

## Check the download (optional, recommended)
Each release lists the APK's SHA-256 and the signing certificate's SHA-256.

```bash
sha256sum RevA6000mp-<version>.apk
```

The signing certificate is the same for every release. If it ever differs, do not install the file.

## Install
1. On the camera: Menu → Setup → **USB Connection** → **Mass Storage**.
2. Connect the camera to the computer and switch it on.
3. Run:

   ```bash
   pmca-console install -f RevA6000mp-<version>.apk
   ```

   (`./pmca-console.py install -f …` when running from source.)
4. Wait for the end of the transfer, then disconnect. The app appears in the camera's **Application** menu.

## Update
Install the new release the same way. All releases are signed with the same key, so a new version installs over
the previous one.

If you installed a build that did **not** come from the Releases page (for example an APK from a CI run, signed
with a throwaway key), uninstall it first.

## Uninstall
On the camera, open the **Application List**, choose **Application Management**, select RevA6000mp and delete it.

Settings the app wrote to the memory card (folder `REVA/`) stay on the card; delete them from a computer if you
wish.

## Problems
- Camera not detected: check the USB mode (Mass Storage), try another cable or port, and close any program that
  accesses the card (photo importers, cloud sync).
- Anything else: open an issue with the output of `pmca-console install -f …` and your camera's firmware version.

## Custom firmware is a separate, optional path
The project also studies small, gated firmware changes ([`firmware-policy.md`](firmware-policy.md)). They are
**not** needed for the app and are not distributed as part of it.
