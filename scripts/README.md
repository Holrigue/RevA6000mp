# scripts/

Outils et scripts d'automatisation : récupération/mise à jour des dépôts de
référence dans `/references`, build de l'app PMCA, lancement de l'émulateur
`a6000-qemu`, déploiement via PMCA, et utilitaires de validation.

## Contenu
- `fetch-references.sh` — clone/MAJ des dépôts source dans `/references` (ignoré par git).
- `run-emulator.sh` — lancement d'`a6000-qemu` avec le dump NAND local (`$A6K_NAND_DUMP`).
- `deploy-app.sh` — installe un APK PMCA via Sony-PMCA-RE (`-f <apk>`, ou `-i` pour
  choisir dans la liste, ex. OpenMemories-Tweak). Build de l'APK : `pmca-app/build.sh`.

> Les scripts ne doivent jamais embarquer de binaire propriétaire ni de données
> personnelles. Les chemins vers les dumps NAND sont passés en argument/variable
> d'environnement, pas codés en dur.

## `captures/`
Captures JPEG de l'interface web de l'app (carte factice, boîtier simulé) et rendu des maquettes : `scripts/captures/run.sh` et `node scripts/captures/capture-maquettes.js docs/assets/captures`. Résultat dans `docs/assets/captures/`.
