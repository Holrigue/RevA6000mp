# Roadmap & cahier des charges

Classé par priorité et faisabilité. Les notes « 🔎 Réalité » intègrent ce qui a été
extrait des dépôts de référence (voir [`references.md`](references.md)) et peuvent
reformuler un objectif du brief pour rester honnête sur ce qui est faisable.

Statuts : ⬜ à faire · 🟡 en cours · ✅ fait · ⛔ bloqué/infaisable.

---

## PHASE 1 — Faisabilité très élevée (priorité critique)
*API Scalar / Android PMCA + `Backup.bin`, sans modifier le binaire firmware.*

### 1.1 Débridage système de base ✅ (documenté + outillé)
- Suppression de la limite d'enregistrement vidéo 29 min 59 s.
- Désactivation de l'avertissement NTSC/PAL au démarrage.
- Déblocage de toutes les langues + accès développeur permanent (ADB / Telnet Wi-Fi).
- 🔎 Réalité : couvert par `OpenMemories-Tweak`. On s'appuie dessus (pas de
  réécriture `Backup.bin`). Guide + déploiement : [`debridage-phase1.md`](debridage-phase1.md)
  et `scripts/deploy-app.sh -i`. Ce guide décrit aussi le `dd` de `nflasha` pour
  alimenter `a6000-qemu`.

### 1.2 Photographie — outils créatifs & automatisation (app PMCA) 🟡
- **Simulations de pellicule** : 🔎 déjà complet dans `recipe-lab` (76 recettes, QR) →
  **on recommande recipe-lab**, pas de duplication. Détails : [`outils-photo-phase1.md`](outils-photo-phase1.md).
- ✅ **Intervallomètre & astro** : `IntervalPlan` + `Sequencer` (phases Lights/Darks/Bias,
  poses BULB > 30 s via `startDirectShutter`/`stopDirectShutter`), cœur Java pur **testé**.
- ✅ **Focus stacking** : `FocusStackPlan` + `Sequencer` (pas MAP via `shiftFocusPosition`),
  **testé**. 🟡 Glue `CameraExCapture` (déclenchement réel) : **à valider dans `a6000-qemu`**.
  UI de réglage sur boîtier : à câbler.

### 1.3 Connectivité & flux moderne 🟡
- ✅ **Serveur web embarqué** (HTTP léger) : parcours/téléchargement RAW `.ARW` + JPEG en Wi-Fi,
  **vignettes RAW** (JPEG embarqué extrait par `ArwPreview`, route `/thumb`). `com.reva6000mp.web`,
  cœur Java pur testé hors boîtier.
- 🟡 **Sync auto** : client **FTP** léger + sync horloge **NTP** faits et testés
  (`com.reva6000mp.sync`, opt-in via `REVA/sync.conf`). **SMB différé** (interface `Uploader`
  prête). Réglage effectif de l'heure boîtier (root/Scalar) : à câbler.

---

## PHASE 2 — Faisabilité élevée (priorité haute)
*Pipeline couleur & monitoring UI.*

### 2.1 Picture Profiles / S-Log → **on utilise recipe-lab** ✅ (décision projet)
- 🔎 Réalité : pas de firmware S-Log caché → il faut écrire gamma + matrice dans l'ISP (RAM).
- ✅ **Déjà fait, complet et validé matériellement par `recipe-lab`** (S-Log2/3, Cine1-4 avec
  vraies tables Sony, gamuts, réglages PP, gel des setters, persistant au boot). **On ne
  duplique pas.** Détails : [`picture-profiles-phase2.md`](picture-profiles-phase2.md).
- ℹ️ `com.reva6000mp.isp.GammaTable` conservé comme **utilitaire** de génération de courbe
  (portage octet-identique de `make_hwgamma.py`), pas comme la solution PP.
- ✅ **Notes RE** : [`reverse-engineering-notes/isp/isp-register-map.md`](../reverse-engineering-notes/isp/isp-register-map.md).
- ✅/🟡 **Aide à la visée log (Gamma Display Assist)** — apport propre de RevA6000mp :
  `LogDisplayAssist` inverse exactement les courbes S-Log2/S-Log3 écrites par recipe-lab et
  affiche une vue Rec.709 (roll-off des hautes lumières) sur l'overlay uniquement ;
  l'enregistrement reste en log. Cœur **testé** ; branché dans `MonitorOverlayView` (à valider
  dans `a6000-qemu` : plage du plan Y live-view, disponibilité d'une image couleur).

### 2.2 Outils d'exposition & cadrage (overlay graphique) 🟡
- ✅ **Monitoring** : `com.reva6000mp.monitor` — `Histogram`, `Zebra` (seuil 100+ / bande peau),
  `FalseColor` (échelle 10 bandes), `Waveform`. Cœurs Java purs **testés** sur buffers synthétiques.
- ✅ **Horizon virtuel** (`Level`), **guides cinéma** (`FramingGuides` 2.39/1.85/9:16),
  **desqueeze** anamorphique (`Desqueeze` 1.33x/1.5x), **Focus Peaking** (`FocusPeaking`) :
  cœurs Java purs **testés**. Le hook live-view + dessin overlay = glue à valider dans `a6000-qemu`.
- ⬜ Loupe de MAP **pendant** l'enregistrement : à investiguer (live-view).

---

## PHASE 3 — Faisabilité moyenne (priorité secondaire)
*Hooks RAM & paramètres encodeur. Validation `a6000-qemu` d'abord.*

### 3.1 Qualité d'image & codec ⚠️ (tension de sécurité — à re-cadrer)
- 🔎 **Finding RE** : les encodeurs/tables AVC vivent dans `/usr` = **`nflasha15` (flash)**,
  remplaçables seulement par **reflash** → **conflit avec « zéro écriture `nflasha` / RAM-only »**.
  Rappel : max natif A6000 = **AVCHD ~28 Mbps**, pas XAVC S 50. Détails :
  [`reverse-engineering-notes/encoder/encoder-notes.md`](../reverse-engineering-notes/encoder/encoder-notes.md).
- ⬜ À investiguer dans `a6000-qemu` : existe-t-il une **table rate-control en RAM** ? Si non,
  3.1 sort du périmètre sûr (décision utilisateur requise). NR/netteté ISP : via registres ISP (RAM, OK).

### 3.2 Obturateur électronique silencieux ⛔ (infaisable en périmètre sûr)
- 🔎 **Finding RE** : ce n'est **pas** un patch RAM BIONZ — c'est **2 octets du firmware du MCU
  Darwin** (+ redirection BIONZ), démontré sur **FW 3.30**, « **no volatile shortcut** ». Rolling
  shutter ~7 ms, EFCS noir >1/1000. Détails :
  [`reverse-engineering-notes/shutter/silent-shutter-notes.md`](../reverse-engineering-notes/shutter/silent-shutter-notes.md).
- ⛔ **RAM-only + zéro flash + FW 3.21 → infaisable en l'état.** Reclassé « faible/expérimental ».
  Au mieux : documenter le chemin de capture sous `a6000-qemu`, sans rien flasher.

### 3.3 Ergonomie & thermique ⬜
- Relèvement sécurisé des seuils d'alerte thermique.
- Gain audio manuel (AGC off) + vumètre précis. 🟡 **VU-mètre** fait et testé
  (`com.reva6000mp.audio.VuMeter`, crête/RMS dBFS) ; capture audio + AGC off = glue/registre à valider.
- Enregistrement simultané SD + sortie HDMI propre (OSD off sur HDMI, on sur LCD).

---

## PHASE 4 — Faisabilité faible / expérimentale (priorité basse)
*Refonte UI système.*

### 4.1 Refonte des menus ⬜
- Lanceur alternatif (UI verticale type A6700 / A7 IV) ou menu `Fn` entièrement remappable.
- 🔎 Mapping boutons documenté dans `a6000-qemu` (table `input.ko` du `Backup.bin`).

---

## Dépendances transverses
- **Dump NAND de l'utilisateur** requis pour `a6000-qemu` (Phases 2-4) — jamais committé.
- **Chaîne Android** (NDK r16b, etc.) requise pour `pmca-app` (Phases 1-2).
- Voir [`architecture.md`](architecture.md) et [`safety-protocol.md`](safety-protocol.md).

---

## Backlog — idées de fonctionnalités validées (à garder pour la suite)
Proposées et retenues avec l'utilisateur. **Ordre convenu :** 4 → 7 (faits), puis **6**, puis **1**.

| # | Fonctionnalité | Statut | Dépendances |
|---|---|---|---|
| 4 | Compteur de déclenchements (MakerNote Sony 0x9050) | ✅ fait, vérifié vs ExifTool, validé dans l'émulateur (carte SD émulée) | à confirmer sur une vraie photo d'A6000 |
| 7 | Téléchargement groupé ZIP + aperçus JPEG des RAW | ✅ fait | — |
| 6 | **Bracketing étendu (HDR)** : 3–15 images, écart 1/3–3 EV | ✅ **validé sur le vrai A6000** (2026-12-03, RAW+JPEG, mode M) : 5 images en ≈ 29 s, expositions visiblement différentes, 5 paires ARW+JPG. vitesse d'origine **rétablie** (confirmé à l'écran) ; le journal trace désormais la vitesse lue, les crans et la relecture | vitesse via `adjustShutterSpeed` (validé A6000 par a6000-fw-decomp T025) |
| 1 | **Télécommande via le navigateur** (déclencher, intervallomètre, focus stack, bracketing) | ✅ **validée sur le vrai A6000** (2026-12-03, abdf976) : Photo, intervallomètre (3 × 5 s, écart mesuré 5,0 s), bracketing ; refus propre en RAW seul. Retour de la photo ≈ 2–3 s (RAW+JPEG et JPEG) ; un seul cas isolé à ~40 s (1re prise d'une session). Règles apprises : qualité **RAW seul → le boîtier redémarre** (recipe-lab #100) → refusé par l'app ; mode **Continu → rafale** → refusé ; déclencher sur une instance CameraEx neuve, comme RemoteShutter. Reste : focus stacking sur boîtier ; l'extinction auto (1 min par défaut) arrête l'app et le serveur | serveur + `Sequencer` existants |
| 2 | Déclenchement intelligent : détection de mouvement / d'éclairs | 💡 plus tard | calcul testable ; déclenchement (dump) |
| 3 | Timelapse jour → nuit (« holy grail ») : rampe vitesse/ISO | 💡 plus tard | API d'exposition (dump) |
| 5 | Calculateurs astro (règle 500/NPF, pixels 3,9 µm) + ND → BULB | 💡 plus tard | aucun (calcul pur) |
| 8 | Géolocalisation via le téléphone (trace GPX sur la carte) | 💡 plus tard | aucun (navigateur + serveur) |
| — | Envoi NAS en SMB (en plus du FTP) | 💡 plus tard | bibliothèque SMB |

## Firmware personnalisé — politique par paliers EN VIGUEUR (confirmée le 2026-12-03)
Voir [`firmware-politique-proposee.md`](firmware-politique-proposee.md) : G0 filet de sécurité → G1 statique + émulateur
→ G2 canari sans WBI → G3 un changement par paquet, feu vert de l'utilisateur à chaque flash. Priorité
d'abord : la **piste RAM du débit** (patch d'`av-cam` en RAM, comme recipe-lab pour la gamma), qui ne flashe rien.

**Outillage G1 (2026-12-03, demande de l'utilisateur)** : [`fw-build.md`](fw-build.md). `fwbuild.py pair` construit
l'expérimental et son retour Sony ensemble. `policy.py` refuse tout paquet hors politique (Darwin, table des partitions,
chargeur, updater d'usine, plus d'un changement, WBI incohérente, versions) ; il tourne en CI. `fwbuild.py g1` passe la
paire dans le simulateur (machine complète d'a6000-fw-decomp : updater Sony par l'USB virtuel, échelle BIS, WBI) sur
une copie du dump. Limite : l'encodeur vidéo n'est pas émulé.

**État au 2026-12-07** : G1 terminé (simulateur OK avec témoin, audit statique OK ; récupération après une coupure à
50 % mesurée dans le simulateur). G2 (canari 3.30 puis retour 3.31 sur la vraie caméra) attend le feu vert de
l'utilisateur. Ensuite G3 : une fonction par paquet, dans l'ordre fixé par l'inventaire des fonctions. Plan détaillé :
[`ETAT.md`](ETAT.md), section « Plan pour la suite ».

## Historique : piste future firmware (décision utilisateur du 2026-12-02)
**On continue avec l'approche app PMCA + RAM** (elle fonctionne). L'utilisateur est **ouvert** à un
firmware personnalisé plus tard, s'il débloque de gros gains que l'app ne peut pas offrir.
La règle 4 de `CLAUDE.md` (« ne jamais flasher ») **reste en vigueur** jusqu'à une décision
explicite de flasher réellement.

- **Faisabilité** (sony-a6000-re, doc 03) : firmware CXD90014 **non signé**, seulement des CRC32 ;
  la mise à jour 3.21 se remballe à l'octet près (fwtool). L'updater ne contrôle que les CRC, le
  type de puce d'alimentation et la taille de NAND.
- **Risque** : faible pour `/usr` (nflasha15) et Android (nflasha16), moyen pour `/system`
  (nflasha3), **critique** pour le chargeur de démarrage et le microcode Darwin. Un brick réel
  (nov. 2026) n'a été réparé que par micro-soudure sur le port SWD (sony-a6000-re, doc 11).
- **Gains candidats** : débit/GOP vidéo (tables dans nflasha15, Phase 3.1). Hors de portée quoi
  qu'il arrive : 4K, 10 bits, IBIS, tactile (matériel).
- **Banc d'essai émulateur, avant tout flash réel** :
  1. démarrage d'une image `/usr` ou `/system` modifiée (provisioning depuis l'updater déballé modifié) ;
  2. répétition du flashage en mode updater par l'USB virtuel, puis retour au firmware officiel
     (mode updater A6000 encore « à revérifier » dans a6000-qemu) ;
  3. non couvrable : chargeur de démarrage et Darwin → **restent interdits**.
- ⚠️ **Constat a6000-fw-decomp (g11/g22)** : sur boîtier réel, **6/6** `/usr` reconstruits n'ont pas
  démarré, même à contenu identique. Le démarrage normal reprend l'image de démarrage à chaud (WBI,
  `nflasha5`), qui garde la table et les caches du `/usr` de Sony. Seul un paquet **sans** WBI a
  démarré, à froid. a6000-qemu démarre toujours à froid : il ne détecte pas ce piège. Un flash réel
  de `/usr` demanderait donc aussi de traiter la WBI, une zone qu'on ne sait pas valider. Raison de
  plus pour maintenir la règle 4.
- `/usr` est un **ext2** de 155 516 928 o, et non un cramfs comme l'écrit sony-a6000-re (vérifié sur le dump).

## À faire — vérifications en attente (état au 2026-12-02)
Faites depuis la session locale (PC de l'utilisateur). Dumps, photos perso et clé de signature
restent **hors dépôt**.

| # | Vérification | État / note |
|---|---|---|
| 1 | **Installation sur le vrai boîtier** (`pmca-console` v0.18 Windows, `install -f`) | ⏸️ tentée : « Switching to app install mode » puis délai dépassé, le boîtier a disparu de l'USB (aucun `VID_054C` pendant plus de 90 s). Regarder l'**écran du boîtier** (demande de confirmation ? extinction ?), puis relancer. Ensuite : lancer l'app, PIN, serveur web sur le vrai Wi-Fi, `/api/shutter` |
| 2 | Compteur de déclenchements sur une **vraie photo** (JPEG + ARW) | ⬜ comparer à ExifTool ; photos hors dépôt |
| 3 | Sauvegarde des dumps NAND (NAS / disque externe), puis suppression des copies en double | ⬜ hors dépôt |
| 4 | **Reproductibilité depuis zéro** : `build-emulator.sh` sur un arbre vierge, puis `run-emulator.sh` avec `A6K_WIFI_OPEN=1`, `A6K_SD`, QMP/camui, **sans étape manuelle** | ⬜ |
| 5 | WPA2 dans l'émulateur (facultatif) : `A6K_WIFI=1`, relever les lignes `air …` en validant le mot de passe | ⬜ |
| 6 | Bracketing étendu (#6) | ✅ sur le vrai A6000 (2026-12-03), vitesse d'origine rétablie (confirmé à l'écran) |
| 10 | **Banc d'essai firmware, émulateur uniquement** (accord utilisateur) : `docs/fw-lab.md` — `fwlab.py check` (reconstruction identique à l'octet), patch d'un texte inoffensif de `/usr`, démarrage d'une NAND émulée séparée | ✅ dans l'émulateur (démarrage à froid) : patch d'un texte de `/usr`, 1 bloc ext2 / 1 bloc TPZL, table TPZL identique à Sony, e2fsck OK, démarrage jusqu'à l'écran de prise de vue, modification visible, binaires intacts. **Pas de flash réel** (règle 4, piège de la WBI) |
| 9 | **Télécommande (#1) dans l'émulateur** — page, PIN, état et Wi-Fi ✅ ; déclenchement **impossible dans a6000-qemu** : **contrôle RemoteShutter (outil validé sur un vrai A6000) : même erreur CameraEx** → limite de l'émulateur confirmée, la photo à distance se valide **uniquement sur boîtier**. Échec propre validé dans l'émulateur (a84f236) : délai de 45 s → FAILED + 409 avec la raison, écran réactif, MENU quitte ; l'invité se fige ensuite, car la caméra native n'est pas émulée : photo simple, intervallomètre court, focus, bracketing ; vérifier que la photo **apparaît dans DCIM** (le boîtier l'enregistre-t-il lui-même ?), et les journaux | ⬜ |
| 7 | Réinstallation sur le vrai boîtier avec la **même clé** (`debug.keystore` sauvegardé hors dépôt) | rappel : sinon désinstaller d'abord par Gestion des applications |
| 8 | Débridage OpenMemories-Tweak (écrit dans `Backup.bin`) | décision séparée de l'utilisateur, plus tard |

## Validation dans `a6000-qemu` (dump NAND du boîtier de l'utilisateur, FW 3.21)
| Étape | Statut |
|---|---|
| a) Boot jusqu'à l'écran de prise de vue | ✅ validé (WSL2 Ubuntu 26.04, dump 3.21 lu 2× identique) |
| b) Installation de l'APK RevA6000mp via l'USB virtuel (pmca-socket) | ✅ « Task completed successfully », com.reva6000mp 0.1.0 |
| c) App lancée : écran + PIN affichés, serveur en écoute sur 8080, `GET /` -> page de connexion | ✅ (depuis l'intérieur de l'émulateur) |
| c') Accès depuis l'hôte via Wi-Fi émulé, connexion par PIN, galerie | ✅ AP ouvert : IP 192.168.77.x, `/login` (mauvais PIN 401, bon PIN 303 + cookie), galerie 200, `/api/shutter` 200 ; depuis WSL **et** Windows (`127.0.0.1:18080`). AP WPA2 : « Cannot find the access point », cause à isoler (trace `ar6003_air`) |
| d) Journaux (logcat / klog) | ✅ `wifi on: true`, `serving /mnt/sdcard on port 8080`, aucun FATAL |
| e) Compteur de déclenchements sur carte SD émulée (fichiers **synthétiques** `SonyFixtures`) | ✅ `/api/shutter` = 23456 / 23450, identique à ExifTool 13.50 ; galerie liste JPG + ARW |
