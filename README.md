# RevA6000mp

Mod logiciel complet et **sécurisé** pour la **Sony A6000 (ILCE-6000, firmware v3.21)**.

Approche **hybride** : application Android déployée via Sony-PMCA + injection mémoire
**volatile en RAM** / hooks dynamiques. La priorité absolue est la **sécurité matérielle** :
**zéro écriture risquée** sur la partition NAND critique `nflasha` afin d'éviter tout
*brick* irréversible.

> ⚠️ **Projet de rétro-ingénierie à but de recherche et d'usage personnel.** Toute
> modification touchant au bas niveau est d'abord validée dans l'émulateur `a6000-qemu`
> et reste **100 % réversible** (volatile en RAM, annulée au retrait de la batterie).

## Aperçu

| Interface web (ordinateur) | Interface web (téléphone) |
|---|---|
| ![Galerie](docs/assets/captures/app-web-ordinateur-3-selection.jpg) | ![Télécommande](docs/assets/captures/app-web-telephone-4-telecommande.jpg) |

![Politique firmware par paliers](docs/assets/captures/maquette-fw-paliers.jpg)

Tous les visuels, captures et maquettes : [`docs/assets/captures/`](docs/assets/captures/README.md).

## Arborescence

| Dossier | Rôle |
|---|---|
| `docs/` | Architecture, roadmap, protocole de validation, notes de sécurité. |
| `pmca-app/` | Application Android PMCA (Phase 1 + overlays Phase 2). |
| `ram-hooks/` | Hooks mémoire volatils (Phases 2 & 3), validés dans `a6000-qemu`. |
| `scripts/` | Build, émulation, déploiement PMCA, récupération des références. |
| `reverse-engineering-notes/` | Analyse statique FW v3.21, offsets, registres DSP. |
| `references/` | *(ignoré par git)* dépôts source clonés localement. |

## Roadmap (par priorité / faisabilité)

- **Phase 1 — Faisabilité très élevée** : débridage logiciel natif (limite vidéo 29 min,
  NTSC/PAL, langues, ADB/Telnet), outils photo (recettes pellicule, intervallomètre/astro,
  focus stacking), serveur web embarqué (RAW/JPEG), FTP/SMB/NTP. *Sans modifier le firmware.*
- **Phase 2 — Faisabilité élevée** : Picture Profiles cachés (S-Log2, Cine4), LUT de
  prévisualisation Rec.709, monitoring (histogramme, zebras, false colors, waveform),
  aides MAP, guides cinéma / horizon virtuel / desqueeze anamorphique.
- **Phase 3 — Faisabilité moyenne** : bitrate 80–100 Mbps, GOP court, NR/netteté off,
  obturateur électronique silencieux, seuils thermiques, gain audio manuel, HDMI propre.
- **Phase 4 — Expérimentale** : refonte des menus / lanceur `Fn` remappable.

Détail complet : [`docs/roadmap.md`](docs/roadmap.md).

## Contraintes matérielles strictes
Ne **jamais** tenter : 4K, 10-bit, IBIS mécanique, support tactile (limites physiques
capteur / bus BIONZ X).

**Protocole de validation obligatoire** : toute modif bas niveau ou RAM → d'abord
validée dans `a6000-qemu` (dump NAND local de l'utilisateur), puis volatile en RAM.

## Dépôts de référence
Clonés dans `references/` (ignoré par git) — voir [`docs/references.md`](docs/references.md).
Notamment : `ma1co/Sony-PMCA-RE`, `ma1co/openmemories-ci`, `voxivoid/a6000-qemu`,
`voxivoid/recipe-lab-sony-pmca`, `CliffVale/sony-a6000-firmware-research`,
`RafalB82/sony-a6000-re`, `masterflai/pmca-re-reloaded`.

## Sécurité des données
Aucun binaire Sony propriétaire, dump NAND (`*.bin`, `nflasha*`) ou donnée personnelle
ne doit être versionné — voir [`.gitignore`](.gitignore).
