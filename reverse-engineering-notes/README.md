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

## Sources principales
- `CliffVale/sony-a6000-firmware-research` — déchiffrement FW 3.21, dump `nflasha`.
- `RafalB82/sony-a6000-re` — partitionnement, CRC32, registres DSP, contrôle objectif.
