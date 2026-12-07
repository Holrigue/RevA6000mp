# docs/

Documentation du projet **RevA6000mp** : architecture, roadmap détaillée,
protocole de validation (émulateur `a6000-qemu`), notes de sécurité matérielle
et guides d'utilisation de l'application PMCA.

**Point de reprise : [`ETAT.md`](ETAT.md)** (état courant, prochaine action).

## Contenu
- `architecture.md` — vue d'ensemble de l'approche hybride (App PMCA + hooks RAM).
- `safety-protocol.md` — règles de validation obligatoire avant tout test matériel.
- `roadmap.md` — cahier des charges détaillé par phase (1 → 4).
- `references.md` — inventaire des dépôts source et de leur usage.
- `assets/` — captures et schémas pour la documentation.
- `firmware-politique-proposee.md` — politique firmware par paliers (en vigueur).
- `g0-kit-swd.md` — G0 : kit SWD de récupération (achats, procédure résumée) et liste de contrôle avant flash.
- `fw-build.md` — construction des paquets, simulateur G1, témoin, correctifs du simulateur.
- `fw-lab.md`, `emulateur.md` — laboratoire firmware et émulateur.
- [`menu-app-reglages.md`](menu-app-reglages.md) — menu de l'app (voie 1) : réglages pilotables par l'API Sony et par `Backup`.
