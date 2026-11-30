# pmca-app/

Application Android déployée via **Sony-PMCA-RE** sur le boîtier (Android 2.3 / 4.x,
API Scalar `com.sony.scalar.*`). C'est le vecteur principal de la **Phase 1** et une
partie de la **Phase 2** (overlays, monitoring).

Elle s'appuie sur l'`OpenMemories-Framework` et s'inspire de l'architecture de
`recipe-lab-sony-pmca` (structure de build, `.claude/skills`, modules de recettes).

## Périmètre (sans modification du binaire firmware)
- Débridage logiciel natif (via `Backup.bin` / tweaks).
- Simulations de pellicule, intervallomètre / astro, focus stacking.
- Serveur web embarqué (parcours/téléchargement RAW + JPEG), FTP/SMB/NTP.
- Overlays d'exposition et de cadrage (histogramme, zebras, false colors, grilles).

> Aucune écriture risquée sur `nflasha`. Débridage uniquement par voies
> documentées et réversibles.
