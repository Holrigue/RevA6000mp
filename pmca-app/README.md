# pmca-app/

Application Android déployée via **Sony-PMCA-RE** sur le boîtier (Android 2.3 / API 10),
patron d'architecture : `recipe-lab-sony-pmca`. **Licence GPLv3** (voir `../LICENSE`).

## État (Phase 1)
- ✅ **Serveur web embarqué (Phase 1.3)** — parcours/téléchargement RAW `.ARW` + JPEG
  en Wi-Fi depuis un navigateur. Cœur en Java pur, **testé hors boîtier**.
- ⬜ Débridage (Phase 1.1), outils photo (Phase 1.2), sync FTP/SMB+NTP (Phase 1.3).

## Structure
```
pmca-app/
  AndroidManifest.xml        package com.reva6000mp, minSdk/targetSdk 10
  pmca-source.yaml           métadonnées de déploiement PMCA
  build.sh                   build APK Java-only (aapt→javac→d8→zipalign→apksigner)
  res/values/strings.xml
  src/com/reva6000mp/
    web/                     CŒUR — Java pur, aucune dépendance android.* :
      WebServer.java           boucle d'acceptation, routage, Range, streaming
      HttpRequest.java         parse de la tête HTTP + query + %XX
      StorageRoot.java         barrière anti-traversée de répertoire
      MediaIndex.java          scan ARW/JPEG newest-first + JSON
      HtmlUi.java              page galerie navigateur (apport propre)
      ByteRange.java  Mime.java  NetUtil.java  Utf8.java  HttpException.java
    app/
      MainActivity.java      glue Android (démarre le serveur, affiche l'URL)
```

## Routes du serveur
| Méthode | Chemin | Effet |
|---|---|---|
| GET/HEAD | `/` | Page galerie HTML (JPEG en aperçu, RAW en lien de téléchargement). |
| GET/HEAD | `/api/files` | Toutes les photos en JSON, plus récentes d'abord. |
| GET/HEAD | `/files/REL` | Le fichier (RAW/JPEG). En-tête `Range` géré (reprise/stream). |

Sécurité : chemins validés par `StorageRoot` (rejet de `..`, chemins absolus,
antislash, échappement hors carte → 400). Dossiers `PRIVATE`/`AVF_INFO`/dot-dirs ignorés.

## Tester le cœur hors boîtier (sans SDK)
```bash
javac -d /tmp/webbuild pmca-app/src/com/reva6000mp/web/*.java
java -cp /tmp/webbuild com.reva6000mp.web.WebServer /chemin/vers/une/carte 8080
# puis ouvrir http://localhost:8080/
```

## Builder l'APK (nécessite JDK + SDK Android)
```bash
ANDROID_SDK=~/Android/Sdk BUILD_TOOLS=30.0.3 ./build.sh
# -> out/apk/RevA6000mp.apk
```
NDK non requis pour cette version (pas de code natif). Déploiement : `pmca-console.py`
de Sony-PMCA-RE en mode *updatershell*.

> Aucune écriture risquée sur `nflasha`. Le serveur ne fait que **lire** la carte ;
> aucune route n'écrit ni ne supprime de fichier dans cette version.
