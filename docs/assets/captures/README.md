# Visuels du projet

Deux sortes d'images, toujours étiquetées :
- **Captures** de l'interface web de l'app : le vrai code Java de l'app (`WebServer`, `HtmlUi`, `RemoteJobs`) sert
  une carte SD **factice** (paysages synthétiques, aucune vraie photo) ; le boîtier est simulé. Régénérer avec
  `scripts/captures/run.sh`.
- **Maquettes** de ce qui est prévu (firmware, menu de l'app) : ce ne sont **pas** des captures du boîtier.
  Sources HTML dans `scripts/captures/maquettes/`, rendu avec `node scripts/captures/capture-maquettes.js docs/assets/captures`.

Pas encore de capture de l'écran de la caméra elle-même : elles viendront de l'émulateur `a6000-qemu`.

## App : interface web (téléphone et ordinateur)

| Écran | Téléphone | Ordinateur |
|---|---|---|
| Connexion par PIN (affiché sur le boîtier) | ![](app-web-telephone-1-connexion.jpg) | ![](app-web-ordinateur-1-connexion.jpg) |
| Galerie RAW + JPEG | ![](app-web-telephone-2-galerie.jpg) | ![](app-web-ordinateur-2-galerie.jpg) |
| Sélection et téléchargement groupé (ZIP) | ![](app-web-telephone-3-selection.jpg) | ![](app-web-ordinateur-3-selection.jpg) |
| Télécommande : photo, intervallomètre, focus stacking, bracketing | ![](app-web-telephone-4-telecommande.jpg) | ![](app-web-ordinateur-4-telecommande.jpg) |
| Série en cours, avec arrêt | ![](app-web-telephone-5-serie-en-cours.jpg) | ![](app-web-ordinateur-5-serie-en-cours.jpg) |

## Monitoring (sur la visée)
Rendus par les vrais cœurs de monitoring : voir [`../monitor/`](../monitor/).

![](../monitor/00-montage.png)

## Firmware : ce qui est prévu (maquettes)

### Politique par paliers G0 → G3
![](maquette-fw-paliers.jpg)

### Paquet G3 « A » proposé : couleurs du menu natif
![](maquette-fw-couleurs.jpg)

## Menu de l'app (voie 1) : maquette
![](maquette-app-menu.jpg)
