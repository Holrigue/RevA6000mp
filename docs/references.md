# Dépôts de référence

Récupérés localement dans `references/` (ignoré par git) via
[`scripts/fetch-references.sh`](../scripts/fetch-references.sh). **Code tiers —
jamais re-versionné.** Ils servent à inspecter API, structures de build, offsets
mémoire et outils. Statut vérifié le 2026-11-30 (tous clonés avec succès).

| Dépôt | Branche déf. | Rôle dans RevA6000mp |
|---|---|---|
| `ma1co/Sony-PMCA-RE` | `master` | USB Mass Storage, mode *updatershell*, déchiffrement `.dat`, déploiement APK. |
| `masterflai/pmca-re-reloaded` | `main` | Réécriture Rust de PMCA-RE (CLI/desktop, extraction mémoire). |
| `ma1co/OpenMemories-Tweak` | — | Débridage `Backup.bin` : limite vidéo, NTSC/PAL, langues, Wi-Fi + Telnet + ADB. |
| `ma1co/OpenMemories-Framework` | — | Framework + wrappers Java des API Scalar `com.sony.scalar.*`. |
| `ma1co/openmemories-ci` | — | Scripts d'émulation QEMU automatisés des firmwares Sony. |
| `voxivoid/a6000-qemu` | `main` | **Banc de test principal.** Émulateur système A6000 FW 3.21 (LCD web, shell, USB, injection RAM). |
| `voxivoid/recipe-lab-sony-pmca` | `main` | **Patron d'architecture de l'app PMCA.** Recettes pellicule, QR, root helper. |
| `CliffVale/sony-a6000-firmware-research` | `main` | Déchiffrement FW 3.21, dump `nflasha`. |
| `RafalB82/sony-a6000-re` | `master` | Partitionnement, CRC32, registres DSP, contrôle objectif. |
| `nicolvus/a6000-fw-decomp` | `main` | Décompilation FW (obturateur silencieux). **Offsets pour RAM uniquement — ne jamais flasher.** |

## Faits techniques clés déjà extraits de ces références

### Banc de test : `a6000-qemu`
- QEMU **v10.1.0** + machine `sony-a6000` (reconstruite via `setup-qemu.sh`, non publiée).
- **Nécessite un dump NAND du propre boîtier de l'utilisateur** (`dumps/.../nflasha.bin`) +
  l'updater officiel Sony 3.21 déballé. Aucun NAND générique n'existe (`Backup.bin`,
  calibration usine, données perso). Tout chemin de dump est ignoré par git.
- Interfaces : UI corps caméra web (`tools/camui.py`, `http://localhost:8642`), shell invité
  (`A6K_SHELL=<port>` + `tools/a6kshell.py`), USB virtuel pour PMCA (`-M usb-socket=...`),
  Wi-Fi/NFC/HDMI/SD émulés.
- Outils d'injection RAM : `mods/look/` (`gammamod`, `ispctl.py`, `look.sh`, `make_hwgamma.py`).

### Architecture de l'app PMCA : `recipe-lab-sony-pmca`
- **Java + lib native (`ndk-build`, NDK r16b), sans Gradle.** Build via `build.sh` / `build.cmd`.
- Métadonnées de package : `pmca-source.yaml` (`package: com.voxivoid.recipelab`).
- Cible Android 2.3.7 (lib `armeabi`, headers android-14), `PLATFORM_JAR` android-28.
- Écrit dans le *settings store* de la caméra ; root helper statique `rlisp` (sans libc) pour
  les écritures Picture-Profile hors du root Android.
- QR : `com.google.zxing` + `io.nayuki.qrcodegen` (réutilisable pour l'export/import de recettes).

### Offsets matériels vérifiés (source : `a6000-qemu/mods/look`)
- **ISP gamma = SRAM mappée en mémoire à `PA 0xF3215300`** (96 × u32, plage verrouillée
  `0xF3215300..0xF321547F`). Écriture RAM uniquement ; **retrait batterie = retour stock**.
- Matrice couleur (vérifiée live) poussée via `gammamod -F hwwr 0xF321550C` (patch writer `0x83b675e0`).
- Les anciennes tables DDR (`0..1024` u16, courbe Creative-Style 97 mots) sont **inertes** — les
  écrire ne fait rien (voir `docs/A6000_LOOK_MOD_ISP.md` dans le dépôt).

### ⚠️ Réalité (Picture Profiles) + décision projet
L'A6000 n'a **pas** de firmware Picture-Profile / S-Log caché à « activer » : il faut
**écrire** gamma + matrice dans l'ISP (RAM). **`recipe-lab` a déjà productisé ça
entièrement** (S-Log2/3, Cine1-4 avec vraies tables Sony, gamuts, réglages PP, gel des
setters, persistance au boot, testé A6000). **Décision : RevA6000mp utilise recipe-lab et
ne duplique pas** — voir [`picture-profiles-phase2.md`](picture-profiles-phase2.md).
