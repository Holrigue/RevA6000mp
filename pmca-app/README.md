# pmca-app/

Application Android déployée via **Sony-PMCA-RE** sur le boîtier (Android 2.3 / API 10),
patron d'architecture : `recipe-lab-sony-pmca`. **Licence GPLv3** (voir `../LICENSE`).

## État (Phase 1)
- ✅ **Serveur web embarqué (Phase 1.3)** — parcours/téléchargement RAW `.ARW` + JPEG
  en Wi-Fi depuis un navigateur. Cœur en Java pur, **testé hors boîtier**.
- ✅ **Sync FTP + NTP (Phase 1.3)** — transfert des photos vers un NAS en FTP +
  calcul du décalage d'horloge NTP. Cœur Java pur, **testé** (serveurs factices en-process).
  **SMB** : différé (une pile SMB complète dépasse un premier module sûr ; `Uploader` est
  l'interface d'extension prévue).
- ✅ **Débridage (Phase 1.1)** — guide + `scripts/deploy-app.sh` autour d'OpenMemories-Tweak
  (voir `../docs/debridage-phase1.md`).
- ✅ **Outils photo (Phase 1.2)** — intervallomètre/BULB/astro + focus stacking :
  cœurs Java purs **testés** (`com.reva6000mp.photo`). Déclenchement réel via glue
  `CameraExCapture` (API Scalar) **à valider dans `a6000-qemu`**. Recettes pellicule :
  on recommande `recipe-lab`. Voir `../docs/outils-photo-phase1.md`.

## Structure
```
pmca-app/
  AndroidManifest.xml        package com.reva6000mp, minSdk/targetSdk 10
  pmca-source.yaml           métadonnées de déploiement PMCA
  build.sh                   build APK Java-only (aapt→javac→d8→zipalign→apksigner)
  res/values/strings.xml
  src/com/reva6000mp/
    web/                     CŒUR — Java pur, aucune dépendance android.* :
      WebServer.java           boucle d'acceptation, routage, Range, streaming, /thumb
      HttpRequest.java         parse de la tête HTTP + query + %XX
      StorageRoot.java         barrière anti-traversée de répertoire
      MediaIndex.java          scan ARW/JPEG newest-first + JSON
      HtmlUi.java              page galerie navigateur (vignettes RAW via /thumb)
      ArwPreview.java          extrait le JPEG embarqué d'un .ARW (walker TIFF)
      ShutterCount.java        compteur de déclenchements Sony (MakerNote 0x9050 chiffré)
      ZipExport.java           téléchargement groupé en ZIP (originaux ou aperçus JPEG)
      AccessControl.java       PIN affiché sur le boîtier, sessions, anti force brute
      ByteRange.java  Mime.java  NetUtil.java  Utf8.java  HttpException.java
    sync/                    CŒUR — Java pur (Phase 1.3 sync) :
      FtpClient.java           client FTP passif (login, MKD, STOR temp+rename)
      Uploader.java            interface de destination (FTP ; SMB à venir)
      UploadState.java         mémoire des fichiers déjà transférés (reprise)
      NasSync.java             orchestration : scan carte -> transfert du nouveau
      Sntp.java                client NTP (offset d'horloge ; ne règle pas l'heure)
      SyncConfig.java          lecture de REVA/SYNC.CFG (clé = valeur)
    photo/                   CŒUR — Java pur (Phase 1.2) :
      IntervalPlan.java        plan intervallomètre/astro (phases, cadence, BULB)
      FocusStackPlan.java      plan focus stacking (pas de MAP, sens)
      Sequencer.java           exécute un plan contre Capture (cadence, dérive min)
      Capture.java  FrameType.java   abstraction de déclenchement + types d'image
      BracketPlan.java         bracketing étendu HDR : 3-15 images, écart 1/3-3 EV, ordre
      ShutterScale.java        échelle des vitesses A6000 au 1/3 EV (1/4000 … 30 s)
      ShutterStepper.java      amène la vitesse sur une cible (adjustShutterSpeed, sens appris)
      ExposureControl.java     lecture/réglage de la vitesse (implémenté par CameraExCapture)
      RemoteJobs.java          télécommande : une série à la fois, état, arrêt, validation préalable
    isp/                     UTILITAIRE — Java pur :
      GammaTable.java          génère une table gamma ISP 96xu32 (portage octet-identique
                               de make_hwgamma.py). NB : les Picture Profiles / S-Log « clés
                               en main » = recipe-lab (voir ../docs/picture-profiles-phase2.md)
    monitor/                 CŒUR — Java pur (Phase 2.2) :
      LumaFrame.java           plan de luma (Y du live-view)
      Histogram.java  Zebra.java  FalseColor.java  Waveform.java
      Level.java               horizon virtuel (roll/pitch depuis accéléromètre)
      FramingGuides.java  Desqueeze.java   guides cinéma 2.39/1.85/9:16 + anamorphique
      FocusPeaking.java        détection de contours nets (gradient luma)
      LogDisplayAssist.java    aide à la visée : vue Rec.709 d'une image S-Log2/S-Log3 (recipe-lab)
      RgbFrame.java  RgbHistogram.java  Parade.java   monitoring couleur (RGB + parade)
    audio/                   CŒUR — Java pur (Phase 3.3, moitié calculable) :
      VuMeter.java             niveaux crête/RMS en dBFS depuis du PCM 16 bits
    app/                     GLUE Android (android.* — NON compilée/testée ici, à valider) :
      MainActivity.java        serveur web + sync opt-in au démarrage
      CameraExCapture.java     Scalar CameraEx : déclenchement photo/BULB/focus
      MonitorOverlayView.java  dessine les overlays (histo/zebra/waveform/horizon/guides/peaking)
      LiveViewSource.java      abstraction du plan Y du live-view (hook incertain)
      AudioVuSource.java       capture micro (AudioRecord) -> VuMeter
      IspInjector.java         injecte la table gamma via gammamod (root requis)
  tests/                     suite de tests du cœur (hors boîtier) : run-tests.sh
  SYNC.CFG.example           modèle à copier en REVA/SYNC.CFG sur la carte
```

## Synchronisation NAS + NTP (Phase 1.3)
Opt-in par fichier `REVA/SYNC.CFG` sur la carte (voir `SYNC.CFG.example` ; noms 8.3 obligatoires sur la carte de l'A6000). Si absent,
seul le serveur web tourne. Avec `auto = true`, l'app, au démarrage :
1. interroge le serveur NTP et affiche le décalage d'horloge (le **réglage** effectif de
   l'heure du boîtier nécessite root/Scalar — câblage à venir, non destructif) ;
2. transfère en FTP vers le NAS les photos nouvelles (état dans `REVA/SYNC.STA`,
   reprise propre ; écriture distante en fichier temporaire puis renommage).

## Tests du cœur (sans SDK)
```bash
bash pmca-app/tests/run-tests.sh
```
Serveurs FTP et NTP factices en-process ; couvre FTP+orchestration, reprise/skip,
NTP, parsing config. (Le serveur web se teste aussi à la main : voir plus bas.)

## Routes du serveur
| Méthode | Chemin | Effet |
|---|---|---|
| GET/POST | `/login` | Formulaire PIN (public) ; POST vérifie le PIN et pose le cookie de session. |
| GET | `/logout` | Ferme la session. |
| GET | `/api/shutter` | Compteur de déclenchements lu dans la photo la plus récente (JSON). |
| POST | `/zip` | Sélection cochée en ZIP (flux, sans recompression) : `mode=originals` ou `mode=previews` (RAW -> JPEG embarqué 1616 px ; le JPEG du boîtier est gardé pour une prise RAW+JPEG). Limite 4 Go (pas de ZIP64 sur Android 2.3). |
| GET | `/thumb?path=…&dl=1` | Télécharge l'aperçu JPEG d'un RAW (`<nom>-apercu.JPG`). |
| GET/HEAD | `/` | Galerie HTML (vignettes JPEG et RAW) ; sans session : formulaire PIN. |
| GET/HEAD | `/api/files` | Toutes les photos en JSON, plus récentes d'abord. |
| GET | `/remote` | **Télécommande** (page) : photo, intervallomètre, focus stacking, bracketing étendu. |
| GET | `/api/remote/status` | État de la série (JSON : état, type, image en cours / total, erreurs). |
| POST | `/api/remote/{shoot,interval,focus,bracket,stop}` | Lance / arrête une série. 400 = paramètres refusés (rien n'est déclenché), 409 = série déjà en cours ou boîtier pas en mode M, 503 = indisponible. Une requête d'une autre origine (en-tête `Origin` différent) → 403. |
| GET/HEAD | `/files/REL` | Le fichier (RAW/JPEG). En-tête `Range` géré (reprise/stream). |

Sécurité : chemins validés par `StorageRoot` (rejet de `..`, chemins absolus,
antislash, échappement hors carte → 400). **Seules les photos ARW/JPEG sont servies** :
tout autre fichier, et tout ce qui est sous `PRIVATE/`, `AVF_INFO/`, `REVA/` (où vit
`SYNC.CFG` avec le mot de passe FTP) ou un dot-dir → **403**. **Accès par PIN** : un PIN à 6 chiffres est tiré à chaque démarrage et affiché sur
l'écran du boîtier ; sans session valide, toutes les routes (sauf `/login`) répondent 401.
Cookie de session aléatoire 128 bits, HttpOnly, SameSite=Strict. Après 5 PIN faux,
verrouillage 30 s doublé à chaque nouvel échec (plafond 15 min). Limite connue : quelqu'un
sur le réseau peut provoquer ce verrouillage (gêne, pas accès) ; pas de HTTPS (réseau local).

## Tester le cœur hors boîtier (sans SDK)
```bash
javac -d /tmp/webbuild pmca-app/src/com/reva6000mp/web/*.java pmca-app/src/com/reva6000mp/photo/*.java
java -cp /tmp/webbuild com.reva6000mp.web.WebServer /chemin/vers/une/carte 8080
# puis ouvrir http://localhost:8080/
```

## Builder l'APK
Deux options, auto-détectées par `build.sh` :
```bash
# a) Ubuntu/Debian, sans SDK officiel (utilisé par la CI) :
sudo apt install aapt zipalign apksigner dalvik-exchange android-sdk-platform-23 default-jdk-headless
./build.sh
# b) SDK Android officiel :
ANDROID_SDK=~/Android/Sdk BUILD_TOOLS=30.0.3 ./build.sh
# -> out/apk/RevA6000mp.apk  (signé v1+v2 ; clé jetable si ANDROID_KEYSTORE absent)
```
NDK non requis (pas de code natif). Les classes Sony (`com.sony.scalar.*`) sont fournies
par le boîtier : on compile contre des stubs (`stubs/`) qui ne sont **jamais** embarqués
(`build.sh` échoue s'ils se retrouvaient dans l'APK). La CI publie l'APK en artefact
(`RevA6000mp-apk`). Validé hors boîtier : signature, manifeste, et conversion SPK
aller-retour par Sony-PMCA-RE (`apk2spk`/`spk2apk`). **Non validé** : exécution sur boîtier. Déploiement : `pmca-console.py`
de Sony-PMCA-RE en mode *updatershell*.

> Aucune écriture risquée sur `nflasha`. Le serveur ne fait que **lire** la carte ;
> aucune route n'écrit ni ne supprime de fichier dans cette version.

## Compteur de déclenchements
La galerie affiche le nombre de déclenchements de l'obturateur, lu dans la photo la plus
récente (JPEG ou ARW) : MakerNote Sony, bloc `0x9050` chiffré (substitution `b³ mod 249`),
compteur à `0x32` (et `0x4C` quand le flash n'a pas servi). Format repris d'**ExifTool**
(table `Tag9050a`, qui couvre l'A6000) ; `tests/exiftool-crosscheck.sh` compare
automatiquement notre lecture à celle d'ExifTool (exécuté en CI). Les boîtiers des tables
Sony plus récentes (A6300, A6400…) ne sont volontairement pas lus : pas de faux chiffre.
**Reste à confirmer sur une vraie photo de ton A6000** (éventuel rebouclage du compteur).
