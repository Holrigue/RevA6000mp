# Crédits & attributions

RevA6000mp est une œuvre dérivée qui s'appuie sur plusieurs projets open-source.
Il est distribué sous **GNU GPL v3** (voir [`LICENSE`](LICENSE)), comme l'exigent
les projets dont il réutilise ou adapte le code.

## Projets réutilisés / adaptés (code)
- **recipe-lab-sony-pmca** — André Domingues (voxivoid), GPLv3.
  Patron d'architecture de l'app PMCA ; le serveur web embarqué de `pmca-app/`
  s'inspire de son package `transfer/` (LinkServer, StorageRoot, HttpRequest,
  FileIndex, ByteRange). https://github.com/voxivoid/recipe-lab-sony-pmca
- **Sony-PMCA-RE** — ma1co et contributeurs. Déploiement, updatershell.
- **OpenMemories-Tweak / OpenMemories-Framework** — ma1co et contributeurs.
  Débridage `Backup.bin`, API Scalar.

## Projets utilisés comme référence (émulation / reverse, non vendorés)
- **a6000-qemu** — voxivoid. Banc de test, outils d'injection RAM (`mods/look`).
- **sony-a6000-firmware-research** — CliffVale.
- **sony-a6000-re** — RafalB82.
- **a6000-fw-decomp** — nicolvus (offsets RAM uniquement).
- **pmca-re-reloaded** — masterflai.

Chaque fichier source adapté d'un de ces projets le mentionne dans son en-tête.
Aucun binaire propriétaire Sony n'est inclus ni redistribué.
