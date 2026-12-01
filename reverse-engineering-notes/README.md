# reverse-engineering-notes/

Notes de rétro-ingénierie : analyse statique du firmware v3.21, partitionnement,
vérification CRC32, registres du DSP vidéo, offsets mémoire, API propriétaires
Sony, et cartographie des adresses utiles pour l'injection RAM.

## Règles
- **Documentation et offsets uniquement** — aucun binaire Sony propriétaire ni
  dump NAND versionné (voir `.gitignore`).
- Chaque offset / adresse doit indiquer sa **source** (dépôt de référence, version
  de firmware) et son **statut de validation** (théorique / vérifié dans `a6000-qemu`).
- Classement par sous-système : `isp/`, `encoder/`, `shutter/`, `thermal/`, `partitions/`.

## Contenu actuel
- `isp/isp-register-map.md` — carte des registres ISP (gamma `0xF3215300`, matrice
  `0xF321550C`, netteté, 3D-LUT, writers à geler), distillée et créditée depuis
  `a6000-qemu` et `ivica00/bionz-x-research`. Base de la Phase 2.1.
- `encoder/encoder-notes.md` — Phase 3.1. **Finding** : encodeurs AVC en flash (`nflasha15`),
  tension avec « RAM-only / zéro `nflasha` ». Max natif A6000 = AVCHD ~28 Mbps (pas XAVC S).
- `shutter/silent-shutter-notes.md` — Phase 3.2. **Finding** : obturateur silencieux = patch
  firmware MCU Darwin (pas RAM), démontré sur FW 3.30 → **infaisable en périmètre sûr 3.21**.
- *(à venir, nécessite dump + `a6000-qemu`)* : `thermal/` (seuils — Phase 3.3), validation ISP/encodeur.

## Sources principales
- `CliffVale/sony-a6000-firmware-research` — déchiffrement FW 3.21, dump `nflasha`.
- `RafalB82/sony-a6000-re` — partitionnement, CRC32, registres DSP, contrôle objectif.
