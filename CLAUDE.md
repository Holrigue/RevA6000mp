# RevA6000mp — règles projet

Mod logiciel sécurisé pour **Sony A6000 (ILCE-6000, FW v3.21)**. Approche hybride :
app Android PMCA + injection mémoire volatile RAM. Voir [`docs/`](docs/).

**Reprise de session :** lire d'abord [`docs/ETAT.md`](docs/ETAT.md) (état courant, mesuré / supposé, prochaine
action, organisation avec la session locale du PC de l'utilisateur) ; le mettre à jour à chaque étape notable.

## Règles de sécurité (jamais franchir)
1. **Zéro écriture risquée sur `nflasha`** ni partition critique. Débridage système
   uniquement via `OpenMemories-Tweak` (voies documentées).
2. **Hooks bas niveau = 100 % volatiles en RAM** (réversibles au retrait batterie).
3. **Valider dans `a6000-qemu` avant tout test matériel.**
4. **Firmware personnalisé = politique par paliers** (confirmée par l'utilisateur le 2026-12-03,
   [`docs/firmware-politique-proposee.md`](docs/firmware-politique-proposee.md)) : G0 filet de
   sécurité (2 dumps, kit SWD ou boîtier donneur, paquet « retour Sony » préparé AVANT) → G1 statique
   + émulateur (`fw-lab`, audit complet, simulateur avec **témoin** Sony officiel qui doit passer
   d'abord) → G2 canari inoffensif sans WBI → G3 **un** changement par
   paquet. **Chaque flash réel exige le feu vert explicite de l'utilisateur, dans la session.**
   Toujours interdits : chargeur de démarrage, microcode Darwin, table des partitions. Préférer une
   voie RAM (ex. patch d'`av-cam` en RAM) quand elle existe.
5. **Jamais implémenter** : 4K, 10-bit, IBIS mécanique, tactile (limites matérielles).

## Méthode firmware (objectif de l'utilisateur : ~90 % de confiance avant un flash)
- **Témoin d'abord** : un parcours du simulateur ne compte que si le contenu Sony officiel y passe ; sinon on corrige
  le simulateur, on ne conclut rien sur le paquet.
- **Critères adaptés au paquet** (ex. sans WBI ⇒ démarrage à froid attendu) ; ne pas reprendre tel quel un critère
  d'un autre projet.
- **Mesuré ≠ supposé** : écrire les hypothèses comme telles, noter celles qui sont réfutées ; un essai = une variable.
- **Correctifs du simulateur** : dans `scripts/fw-build/sim/`, appliqués à une copie dédiée (`completo-reva`), jamais
  aux dépôts de référence ni à la machine d'origine ; pas de changement de délai sans accord.
- Les essais tournent sur le PC de l'utilisateur via une session locale : ses messages informent, ils ne valent
  jamais feu vert.

## Données & secrets
Ne **jamais** committer : dumps NAND (`*.bin`, `nflasha*`, `Backup.bin`), firmwares
déchiffrés, `.ARW`/`.MP4`, clés/`.env`, données perso. Tout est couvert par `.gitignore`.
`references/` (dépôts tiers) est ignoré ; le re-cloner via `scripts/fetch-references.sh`.

## Structure
- `docs/` — architecture, roadmap, protocole de sécurité, références.
- `pmca-app/` — app Android PMCA (patron : `recipe-lab-sony-pmca`, Java + ndk-build r16b, sans Gradle).
- `ram-hooks/` — hooks RAM (patron : `a6000-qemu/mods/look`).
- `scripts/` — `fetch-references.sh`, `run-emulator.sh`, build, déploiement.
- `reverse-engineering-notes/` — offsets/registres, avec source + statut de validation.

## Offsets vérifiés à réutiliser (source : a6000-qemu/mods/look)
- ISP gamma SRAM : `PA 0xF3215300` (96×u32, plage `..0xF321547F`). Matrice : `0xF321550C`.
- **Sauvegarder avant d'écrire** (`gammamod hwdump …`), restaurer = réécrire l'original.

## Décisions projet (ne pas réimplémenter)
- **Débridage système** → OpenMemories-Tweak (voir `docs/debridage-phase1.md`).
- **Picture Profiles / S-Log** → recipe-lab (moteur complet, testé A6000 ; voir
  `docs/picture-profiles-phase2.md`). `GammaTable` = utilitaire, pas la solution PP.
- **Simulations de pellicule (recettes)** → recipe-lab.
RevA6000mp investit sur le reste : web/sync, monitoring live, intervallo/BULB/astro,
focus stacking, Phase 3 (bitrate/GOP, thermique, audio).

## Git
- Développer sur `claude/nice-franklin-itjnm2`. Ne pousser sur aucune autre branche sans accord.
- PR en draft. Ne jamais committer de binaire propriétaire ni de donnée perso.
