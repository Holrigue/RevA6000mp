# Firmware personnalisé — politique « par paliers » (EN VIGUEUR)

> **Statut : en vigueur depuis le 2026-12-03**, confirmée directement par l'utilisateur. Elle
> remplace l'ancienne règle 4 (« ne jamais flasher »). Voir `CLAUDE.md` règle 4 et
> `docs/safety-protocol.md`. Prochaine étape : G0 (filet de sécurité), puis G1.

## Faits à jour (a6000-fw-decomp : g11 §11-13, g22-cfw-arnes-vs-camara, capture e26-r48/r49, e25-04)
- Le « 6/6 échecs » est daté : la cause était la **reprise de la WBI** (`nflasha5`) avec la table et
  les caches du `/usr` de Sony. Les paquets **sans** le membre `nflasha5` (3.52, 3.53) ont démarré
  sur un vrai A6000, à froid (BootMode 1). Le 3.38 (av-cam modifié dans `nflasha3`, table TPZL
  inchangée) a aussi démarré.
- Le brick « 3.25 » venait d'un alignement TPZL faux, que `hardware_violations()` empêche désormais.
- **Récupération** quand un paquet s'installe mais ne démarre pas : **aucun recours par bouton ni USB**.
  La seule voie prouvée (R49) demande d'**ouvrir le boîtier** :
  - souder SWCLK/SWDIO sur les pastilles côté BIONZ de R4911/R4912, plus GND ;
  - utiliser une sonde RP2040 (debugprobe) avec OpenOCD et arrêter le processeur dans Loader3 ;
  - forcer « chk updater » r0=0 (BootMode 3) ;
  - l'updater d'usine (`nflasha1`) installe alors un paquet au contenu Sony par USB.
- Les versions vont **dans un seul sens** : l'updater n'accepte qu'une version strictement
  supérieure. Revenir au stock demande un paquet « contenu Sony, version supérieure » préparé à l'avance.
- L'émulateur ne valide **pas** l'enregistrement vidéo (g79/E2E-15 : pas d'encodeur émulé). Un
  changement de débit ne se vérifie que sur le vrai boîtier.

## Paliers proposés
| Palier | Contenu | Condition pour passer au suivant |
|---|---|---|
| **G0 filet de sécurité** | 2 dumps vérifiés (✅ fait) ; kit de récupération (sonde SWD + capacité à souder) **ou** de préférence un **boîtier donneur** d'occasion pour les premiers flashs ; pour chaque paquet expérimental, un paquet « retour Sony » (version supérieure, contenu Sony, audité) préparé **avant** | accord explicite de l'utilisateur |
| **G1 statique + émulateur** | recherche statique ; démarrage à froid de chaque paquet dans a6000-qemu (`fw-lab`) ; audit 25/25 (`audit_package` d'a6000-fw-decomp) ; installation simulée par l'updater du dump (`fwbuild.py g1 --temoin`) : le **témoin** Sony officiel passe d'abord, puis expérimental et retour selon les critères de `fw-build.md` | tout vert |
| **G2 canari réel** | premier flash réel = changement **inoffensif** (texte/html de `/usr`), **sans WBI** : prouve flash + démarrage + paquet de retour sur le boîtier de l'utilisateur | démarrage OK **et** retour Sony OK |
| **G3 fonctionnel** | **un seul changement par paquet**, avec le feu vert explicite de l'utilisateur **pour chaque flash** | — |

Kit G0 et liste de contrôle avant flash : [`g0-kit-swd.md`](g0-kit-swd.md).
Outillage G1 : [`fw-build.md`](fw-build.md) (paire expérimental + retour, garde-fou `policy.py`, simulateur).

Toujours interdits, quel que soit le palier : chargeur de démarrage (`loader_sum`/`pformat`),
microcode Darwin, table des partitions.

## Alternative à étudier AVANT tout flash : le débit par patch RAM
La configuration de l'encodeur H.264 vit dans **`av-cam.bin`** (`nflasha3`) :
- `ExCodecEncMp4::SetSeqPrmMp4Core` (paramètres de séquence) ;
- `GetFixQpVal`, `SetParamActEncMp4Core`, `BeginEncPrmMp4Core` (commandes `ExcoCmd` vers le codeur
  matériel MCAVC) ;
- et vraisemblablement leurs équivalents AVCHD.

`av-cam.bin` est **chargé en RAM au démarrage** (PA `0x83541000`). recipe-lab y patche déjà des
fonctions **en RAM**, de façon volatile, validée sur le boîtier de l'utilisateur, avec un garde-fou
de signature sur les octets. Si le débit est un champ calculé ou une constante dans ces fonctions,
un **patch RAM réversible au retrait de la batterie** pourrait suffire. Ce serait conforme à la
règle 4 actuelle et sans risque de brick. À instruire en premier (statique, puis émulateur pour la
partie configuration, puis boîtier).
