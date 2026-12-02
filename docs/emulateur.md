# Tester RevA6000mp dans l'émulateur `a6000-qemu`

Procédure **validée** sur Windows 11 + WSL2 Ubuntu 26.04 avec le dump 3.21 d'un A6000
(voir le tableau de validation dans [`roadmap.md`](roadmap.md)). Le dump et tout ce qui en
dérive (`state/`, `firmware/`, `data/`) restent **sur le PC local**, jamais dans git.

## 1. Préparer (une fois)
```bash
scripts/fetch-references.sh
sudo apt install ninja-build pkg-config libglib2.0-dev libpixman-1-dev libsdl2-dev libgtk-3-dev \
  libslirp-dev flex bison python3-venv python3-tomli gcc-arm-none-eabi
scripts/build-emulator.sh          # QEMU (+ correctifs werror/dtc) et provision/a6kcopy
```
Updater Sony 3.21 (`Update_ILCE6000V321.exe`) à déballer selon
`references/a6000-qemu/data/README.md` étapes 1-2 (fwtool + `tools/mkdata.py`). Un VPN actif
peut faire refuser le téléchargement par le site Sony (« Access Denied »).

Dump : voir [`debridage-phase1.md`](debridage-phase1.md) (méthode USB validée).

## 2. Lancer
```bash
A6K_NAND_DUMP=/chemin/vers/NAND.BIN A6K_WIFI=1 scripts/run-emulator.sh
```
- Premier lancement : provisioning puis copie intacte `state/a6000.nand.pristine` (lecture
  seule) **avant** le boot. Ensuite le dump n'est plus demandé.
- `A6K_WIFI=1` : point d'accès virtuel **TestAP / testpass123**, et le port 8080 de l'app
  redirigé vers `http://127.0.0.1:18080/` (`A6K_WEB_PORT` pour changer).
- UI corps caméra : `python3 tools/camui.py --qmp state/qmp.sock` → http://localhost:8642
  (**pas** `--launch`, qui démarrerait un second émulateur).
- Écran de prise de vue atteint en ~3-4 min.

## 3. Installer l'app
```bash
(cd pmca-app && ./build.sh)        # apt : aapt zipalign apksigner dalvik-exchange
                                    #       android-sdk-platform-23 default-jdk-headless
# Sony-PMCA-RE + backend socket d'a6000-qemu (references/a6000-qemu/tools/pmca-socket),
# dépendances : pip install -r requirements.txt dans un venv
A6K_USB=127.0.0.1:7643 python pmca-console.py install -d socket -f RevA6000mp.apk
```
- Attendu : « Task completed successfully ».
- Lancer `pmca-console.py` **sans** `python -I`, sinon « No module named pmca ».
- Sur le boîtier : **MENU → Application → Liste d'applications → RevA6000mp**. L'écran affiche
  l'état du serveur, le **PIN d'accès** et le dossier servi (`/mnt/sdcard`).

## 4. Accéder au serveur web depuis l'hôte
1. Enregistrer TestAP : **MENU → Sans fil → Réglage point d'accès**, mot de passe
   `testpass123`. Comme le vrai boîtier, il se connecte, obtient une IP (DHCP), puis se
   **déconnecte** et affiche « Enregistré » : c'est normal (RE_WIFI.md §11).
2. Lancer l'app RevA6000mp : elle **allume le Wi-Fi** elle-même (`setWifiEnabled(true)`, comme
   recipe-lab), le boîtier se reconnecte à TestAP et l'écran affiche l'IP dès qu'elle arrive.
   Le Wi-Fi est éteint à la sortie de l'app si c'est elle qui l'a allumé.
3. Ouvrir `http://127.0.0.1:18080/`, saisir le PIN affiché.

Diagnostic : avec `A6K_WIFI=1`, le terminal de l'émulateur affiche la trace `ar6003_air`.
- `air connected to vif 0 0` : l'association a eu lieu (puis la poignée de main WPA2).
- `air connect: no such network` : le SSID demandé ne correspond à aucun AP virtuel.
- **Aucune ligne** après avoir validé le mot de passe : la commande CONNECT n'est jamais
  arrivée au modèle (ou a été ignorée, trop courte) → le refus vient de l'interface du boîtier.
- `A6K_WIFI_OPEN=1` lance TestAP **sans** mot de passe, pour séparer un problème WPA2 d'un
  problème d'association.

État validé : avec **`A6K_WIFI_OPEN=1`** (TestAP sans cadenas, IP auto) tout fonctionne de bout
en bout, depuis WSL et depuis Windows. Avec le mot de passe, le boîtier répond « Cannot find
the access point » (cause pas encore isolée : saisie clavier via QMP ou poignée de main) →
**utiliser l'AP ouvert** pour les tests en attendant.

## 5. Carte SD émulée (fichiers de test)
Avec des fichiers **synthétiques** seulement (pas de photos perso dans les journaux partagés) :
```bash
python3 tools/mksd.py state/sd.img 1                      # image FAT de 1 Go
mmd   -i state/sd.img@@4194304 ::DCIM ::DCIM/100MSDCF
mcopy -i state/sd.img@@4194304 a6000.jpg ::DCIM/100MSDCF/DSC00001.JPG
A6K_SD=state/sd.img A6K_WIFI=1 A6K_WIFI_OPEN=1 scripts/run-emulator.sh
```
Au premier boot : « Image Database File not found. Create? » → OK. Validé : `/api/shutter`
renvoie le compteur identique à ExifTool (fixtures `SonyFixtures`, `tests/exiftool-crosscheck.sh`).

## 6. Journaux
Shell invité : `python3 tools/a6kshell.py --port 46310`. Android tourne dans un chroot
`/android` :
```sh
LD_LIBRARY_PATH=/system/lib busybox chroot /android /system/bin/logcat -d | grep -i reva
```
Attendu : `wifi on: true state 2`, `serving /mnt/sdcard on port 8080`, aucun `FATAL`.

**Ne pas utiliser `am start`** depuis le shell invité : il se bloque (la propriété
`ANDROID_PROPERTY_WORKSPACE` désigne un descripteur que seul `init` fournit), mais lance quand
même une instance de l'app. Un lancement ultérieur par le menu échoue alors avec « port 8080
déjà utilisé ». Lancer **uniquement par le menu** (MENU → Application) ; en cas de doublon,
redémarrer le boîtier émulé.

## Pièges connus
- **Touches via QMP** (`input-send-event`) : MENU ne réagit qu'avec un appui **long (~900 ms)** ;
  150-250 ms sont ignorés. Le premier appui ne fait que réveiller l'affichage. Flèches et OK :
  600 ms. Envoyer une touche à la fois et attendre quelques secondes.
- **Économie d'énergie** : sans touche pendant ~5 min, le boîtier s'éteint puis redémarre
  (shell invité et app coupés). Toucher régulièrement, ou rallonger « Heure début écon.
  énergie » dans le menu du boîtier émulé.
- La busybox du boîtier n'a ni `wget` ni `nc` : pour tester en interne, pousser un petit
  client ARM (et le supprimer ensuite).
- Toujours repartir de `state/a6000.nand.pristine` en cas de NAND émulée abîmée.
- **Ne jamais tuer QEMU pendant une installation d'APK, ni juste après.** `packages.xml` reste
  alors périmé, avec ensuite « Not granting CAMERA… previously installed without » et une
  installation refusée (`-104`). Dans ce cas, restaurer `state/a6000.nand.pristine`.
- **Caméra des apps PMCA non émulée** : le README d'a6000-qemu marque « Android/PMCA app runtime »
  et « live view » ⬜. Dans l'émulateur, `CameraEx` ne se charge pas (« Could not load classes
  associated with CameraEx », « recursive native library load attempt (libcameraex_jni.so) »).
  Le déclenchement à distance ne peut donc pas y être validé. L'app le détecte au démarrage et
  la télécommande répond « appareil photo indisponible » au lieu de rester bloquée.
  **Contrôle (2026-12-02)** : RemoteShutter d'a6000-fw-decomp, qui déclenche un vrai A6000, donne
  exactement la même erreur dans l'émulateur. C'est une limite de l'émulateur, pas de notre code.
- **Après une photo à distance dans l'émulateur** : la photo ne revient jamais. L'app le signale
  au bout de 45 s (« indisponible », 409), garde la caméra ouverte (la libérer figerait le boîtier)
  et quitte normalement par MENU. Mais l'invité se fige **ensuite**, puisque la caméra native reste
  « en photo », comme avec RemoteShutter. Relancer l'émulateur, depuis `.pristine` en cas de doute.
- **Réinstallation refusée** (APK signée par une autre clé) : désinstaller une fois par
  MENU → Application → Gestion des applications → Gérer et supprimer → touche Suppr → OK.
  Depuis 32d934f la clé jetable (`pmca-app/debug.keystore`) reste la même d'un build à l'autre.
- **Android 2.3 / Dalvik** : un `x.toString()` sur un type interface (ex. `List`) compilé par
  un JDK récent plante (`NoSuchMethodError: java.util.List.toString`). Écrire `String.valueOf(x)`.
  `pmca-app/build.sh` refuse désormais de construire un APK contenant ce motif.
