# scripts/

Outils et scripts d'automatisation : récupération/mise à jour des dépôts de
référence dans `/references`, build de l'app PMCA, lancement de l'émulateur
`a6000-qemu`, déploiement via PMCA, et utilitaires de validation.

## Contenu prévu
- `fetch-references.sh` — clone/MAJ des dépôts source dans `/references` (ignoré par git).
- `run-emulator.sh` — lancement d'`a6000-qemu` avec le dump NAND local.
- `build-pmca-app.sh` — compilation de l'APK.
- `deploy-pmca.sh` — déploiement en mode *updatershell* via PMCA.

> Les scripts ne doivent jamais embarquer de binaire propriétaire ni de données
> personnelles. Les chemins vers les dumps NAND sont passés en argument/variable
> d'environnement, pas codés en dur.
