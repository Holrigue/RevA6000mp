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
1. Associer le boîtier à TestAP : **MENU → Sans fil → Réglage point d'accès**, mot de passe
   `testpass123`.
2. Relancer l'app RevA6000mp pour qu'elle affiche l'IP.
3. Ouvrir `http://127.0.0.1:18080/`, saisir le PIN affiché.

## 5. Journaux
Shell invité : `python3 tools/a6kshell.py --port 46310`. Android tourne dans un chroot
`/android` :
```sh
LD_LIBRARY_PATH=/system/lib busybox chroot /android /system/bin/logcat -d | grep -i reva
```
(`am` est un script qui a besoin de tout l'environnement Android : préférer le lancement par
l'UI via QMP.)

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
