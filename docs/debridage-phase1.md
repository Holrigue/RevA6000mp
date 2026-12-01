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
Une fois **Telnet** activé (onglet Developer) et le boîtier connecté en Wi-Fi :
```bash
telnet <ip-du-boîtier>
# Android 4 (A6000) :
dd if=/dev/nflasha of=/android/storage/sdcard0/DUMP.DAT bs=1M
```
Copie ~500 Mo (lecture seule de `nflasha`). Récupérer `DUMP.DAT` depuis la carte,
le déballer avec [`fwtool.py`](https://github.com/ma1co/fwtool.py), puis fournir le
dump à l'émulateur :
```bash
A6K_NAND_DUMP=/chemin/vers/nflasha.bin scripts/run-emulator.sh
```
> Le dump contient des données personnelles (n° de série, Wi-Fi, visages). Il est
> couvert par `.gitignore` (motifs insensibles à la casse : `DUMP.DAT`, `*.bin`/`*.BIN`, `nflasha*`/`NFLASHA*`) : **ne jamais le committer**.

## Place de RevA6000mp
RevA6000mp **ne duplique pas** ces tweaks. Son `pmca-app` apporte le serveur web,
la sync, et les outils des Phases 2-3. Pour le débridage de base, on recommande et
on déploie l'app officielle OpenMemories-Tweak.
