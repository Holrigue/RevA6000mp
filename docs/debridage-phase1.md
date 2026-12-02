# Phase 1.1 — Débridage système (via OpenMemories-Tweak)

**Principe : on ne réimplémente pas l'écriture de `Backup.bin`.** Ces débridages
existent déjà, éprouvés, dans **OpenMemories-Tweak** (ma1co, GPLv3). RevA6000mp
s'appuie dessus et concentre son propre code sur ce que Tweak ne couvre pas
(serveur web, sync, Phases 2-3). Ce document décrit comment appliquer ces réglages
en sécurité et comment obtenir le dump NAND nécessaire à `a6000-qemu`.

> ⚠️ Non officiel, trouvé par rétro-ingénierie. Pour un boîtier que **tu possèdes**.
> Les réglages sont écrits dans `Backup.bin` par le mécanisme documenté de Tweak
> (réversible), **jamais** par écriture brute de `nflasha`.

## Ce que couvre OpenMemories-Tweak (A6000)
| Onglet | Réglage | Objectif Phase 1.1 |
|---|---|---|
| **Video** | « Disable video recording limit » | Supprime la limite 29 min 59 s. |
| **Region** | « Unlock all languages » | Débloque 30+ langues. |
| **Region** | Sélecteur PAL/NTSC on/off | Active PAL/NTSC **ou** supprime le nag NTSC au démarrage. |
| **Protection** | Désactiver/réactiver la protection | À utiliser seulement si un réglage échoue (fichier verrouillé). Réactiver après. |
| **Developer** | Wifi permanent + **Telnet** (port 23) + **ADB** (port 5555) | Accès développeur / root shell / `adb connect`. |

Les tweaks sont des interrupteurs sur des entrées déjà présentes dans le settings
store (clés `NativeTweak.Key.*`, ex. `REC_LIMIT`). Tweak écrit aussi un journal
`TWEAKLOG.TXT` sur la carte.

## Déploiement
1. Récupérer les références et installer les dépendances PMCA-RE :
   ```bash
   scripts/fetch-references.sh
   pip install -r references/Sony-PMCA-RE/requirements.txt
   ```
2. Brancher le boîtier en USB, écran **« USB Mode : Mass Storage »**.
3. Installer OpenMemories-Tweak (choix interactif dans la liste PMCA) :
   ```bash
   scripts/deploy-app.sh -i
   ```
4. Sur le boîtier : **Application List → OpenMemories Tweak**, puis appliquer les
   onglets voulus. Bouton **MENU** pour quitter.

## Réversibilité & robustesse (rappels Tweak)
- Désinstaller l'app **n'annule pas** les réglages (ils restent dans `Backup.bin`).
- Un **reset usine** peut effacer certains réglages, en garder d'autres ; au pire,
  réinstaller l'app et réappliquer.
- Après tweak, **réactiver la protection** (onglet Protection) est recommandé.

## Obtenir le dump NAND pour `a6000-qemu` (débloque la Phase 2)
Procédure de référence : `references/a6000-qemu/data/README.md` (étape 3). **Lecture seule.**

Une fois **Telnet** activé (onglet Developer) et le boîtier connecté en Wi-Fi :
```bash
telnet <ip-du-boîtier>
# Sur le boîtier (shell busybox). L'A6000 tourne sous Android 2.3 : la carte SD n'est
# visible que via le montage FUSE /android/mnt/sdcard, en noms DOS 8.3.
dd if=/dev/nflasha of=/android/mnt/sdcard/NAND.BIN bs=131072
busybox md5sum /dev/nflasha /android/mnt/sdcard/NAND.BIN    # les deux sommes doivent être identiques
```
### Alternative USB (sans Tweak ni Wi-Fi) — méthode utilisée et validée
Le shell *updater* de Sony-PMCA-RE : le boîtier redémarre en mode mise à jour (le firmware
n'est **pas** modifié) et on **lit** la NAND par USB.
```
pmca-console updatershell -m ILCE-6000
pull /dev/nflasha <dossier>\nflasha.bin
```
- **Windows** : préciser `-m ILCE-6000`. Sans lui, si le boîtier est déjà en mode updater
  (cas où il faut valider « OK » à l'écran après le délai de 30 s), on obtient
  « Cannot determine camera model ».
- Pas de `md5sum` côté boîtier dans ce mode : **faire deux lectures** (`pull` deux fois vers
  deux fichiers) et vérifier qu'elles sont identiques (`Get-FileHash` / `md5sum`).
- Validé avec pmca-console v0.18 sur un A6000 en 3.21 : deux lectures identiques,
  506 462 208 octets.

- Taille ≈ **483 Mio** (506 462 208 octets). Le boîtier a peu de RAM libre (≈ 20 Mo) : fermer les autres apps,
  ne pas lancer le dump pendant une installation d'app.
- **Ne jamais** lancer de commande avec `of=/dev/nflasha*` : écrire la NAND peut briquer le boîtier.
- Recopier `NAND.BIN` sur l'ordinateur et **revérifier son MD5** : il doit être identique.

Préparer l'émulateur une fois : `scripts/build-emulator.sh` (QEMU + l'assistant invité
`provision/a6kcopy`, requis par le provisioning). Au premier lancement, `run-emulator.sh`
provisionne `state/a6000.nand` puis en fait aussitôt une copie intacte en lecture seule
(`state/a6000.nand.pristine`), avant tout boot.

Le dump brut est donné **tel quel** à l'émulateur (pas de `fwtool` : `fwtool.py` sert à
déballer l'**updater Sony 3.21**, l'autre entrée requise — `data/README.md` étapes 1-2) :
```bash
A6K_NAND_DUMP=/chemin/vers/NAND.BIN scripts/run-emulator.sh
```
> Le dump contient des données personnelles (n° de série, nom de l'appareil, Wi-Fi, visages
> enregistrés). Il est couvert par `.gitignore` (motifs insensibles à la casse : `*.BIN`/`*.bin`,
> `DUMP.DAT`, `nflasha*`/`NFLASHA*`) : **ne jamais le committer ni le partager**.

## Place de RevA6000mp
RevA6000mp **ne duplique pas** ces tweaks. Son `pmca-app` apporte le serveur web,
la sync, et les outils des Phases 2-3. Pour le débridage de base, on recommande et
on déploie l'app officielle OpenMemories-Tweak.
