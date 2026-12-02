# Banc d'essai firmware — émulateur uniquement

Expérience décidée par l'utilisateur (2026-12-02) : prouver, **dans a6000-qemu seulement**, la
chaîne complète « modifier /usr → reconstruire la partition → démarrer ». **Rien n'est flashé
sur le vrai boîtier** : la règle 4 de `CLAUDE.md` reste inchangée pour le matériel.

## Ce qu'on modifie, et pourquoi par le dump
`provision.sh` d'a6000-qemu écrit le **dump entier** dans la NAND émulée ; l'updater officiel ne
sert qu'au noyau du provisioning. `/usr` vient donc du dump, et c'est une **copie** du dump qu'on
modifie (l'original est lu, jamais écrit).

| Élément | Valeur | Source |
|---|---|---|
| Partition | `nflasha15` = `/usr`, décalage `0x08B40000`, 100 Mio | sony-a6000-re doc 02 (`partinf.conf`) |
| Conteneur | TPZL (compression Sony), blocs 64 Kio = 16 registres de 4096 o, alignés sur 512 o | doc 12 |
| Système de fichiers | cramfs ; superbloc à 0, ou à 512 après bourrage, comme le noyau le cherche | doc 02 |
| Taille / CRC dans la mise à jour 3.21 | 84 042 977 o, `df198ecd` | doc 02 |

**Outillage** : `scripts/fw-lab/fwlab.py`, qui importe l'encodeur TPZL **corrigé** d'a6000-fw-decomp
(`references/a6000-fw-decomp/scripts/e25_27/tpzl.py`, MIT) :
- seules les pages de 4096 o modifiées sont recompressées, et les registres Sony d'origine sont gardés partout ailleurs ;
- tout reste aligné sur 512 o ;
- `hardware_violations()` refuse toute image que Loader3/ARM7/LDEC ne liraient pas. C'est le défaut qui a briqué un A6000 avec le firmware « 3.25 », doc 12 §4.

La partie cramfs (`scripts/fw-lab/cramfs.py`) est propre à RevA6000mp. Elle remplace un fichier par un contenu **de même taille** :
- **en place**, si la page recompressée tient dans son emplacement ;
- sinon en **déplaçant** le fichier à la fin de l'image cramfs, dans la place libre du dernier bloc. Seul son inode change.

Elle recalcule ensuite le CRC cramfs. Tout le reste de `/usr` est vérifié identique.

## Procédure (session locale, WSL)
Les fichiers produits contiennent des données Sony et ton dump : ils restent **hors dépôt**. Le
cache de `/usr` décompressé va dans `references/a6000-qemu/state/fw-lab/` (ignoré par git).

0. **Auto-test**, sans aucun fichier Sony :
   ```bash
   python3 scripts/fw-lab/fwlab.py selftest
   ```
   Avec `mkfs.cramfs` et `fsck.cramfs` (util-linux ; **absents d'Ubuntu 26.04**), l'auto-test fabrique ses images et fait vérifier le résultat par `fsck.cramfs`. Sans eux, il utilise les petites images synthétiques de `scripts/fw-lab/testdata/` et vérifie avec son propre lecteur (contrôle plus faible). Il couvre les deux dispositions de cramfs : superbloc à 0, et superbloc à 512 après un bourrage (`mkcramfs -p`).
1. **Contrôles sur ton dump**, en lecture seule. La décompression TPZL prend de quelques secondes à une minute, puis le résultat est en cache. Seules les pages modifiées sont recompressées, environ 1 s chacune.
   ```bash
   python3 scripts/fw-lab/fwlab.py check --dump ~/dumps/NAND-3.21.BIN --fw references/a6000-qemu/firmware
   ```
   Attendu :
   - contraintes matérielles OK ;
   - CRC32 = updater 3.21 ;
   - « identique à l'image nflasha15 de l'updater : OUI » ;
   - **« reconstruction sans modification identique à l'octet : OUI »** ;
   - cramfs CRC OK.
2. **Choisir un fichier inoffensif**, de préférence un texte qui n'est lu par aucun programme au démarrage, par exemple une notice ou une licence dans `share/`. **Éviter** `bin/`, `sbin/`, `lib/`, `kmod/`, `sabin/`, `scenario/`, `dfe/`, `wlan/`, et tout script.
   ```bash
   python3 scripts/fw-lab/fwlab.py ls --dump ~/dumps/NAND-3.21.BIN --grep share --max-size 20000
   python3 scripts/fw-lab/fwlab.py cat --dump ~/dumps/NAND-3.21.BIN share/…/fichier.txt | head
   ```
3. **Produire la copie modifiée.** Le remplacement doit avoir **la même longueur** et apparaître une seule fois :
   ```bash
   python3 scripts/fw-lab/fwlab.py patch --dump ~/dumps/NAND-3.21.BIN --out ~/dumps/NAND-3.21-fwlab.BIN \
     --file share/…/fichier.txt --find "TexteExistant" --replace "REVA-LAB-OK!"
   ```
   L'outil refuse d'écraser un fichier existant, d'écrire dans le dépôt ou sur la NAND de référence. Il affiche :
   - les blocs TPZL modifiés ;
   - la méthode (en place ou déplacé) ;
   - le sha256 de la copie.
4. **Démarrer la copie** sur une NAND émulée **séparée** (`state/a6000-mod.nand`) :
   ```bash
   A6K_MOD_DUMP=~/dumps/NAND-3.21-fwlab.BIN A6K_WIFI=1 A6K_WIFI_OPEN=1 scripts/fw-lab/run-mod.sh
   ```
5. **Vérifier** :
   - démarrage jusqu'à l'écran de prise de vue ;
   - dans le shell invité, `cat /usr/<fichier>` montre le marqueur ;
   - `md5sum` d'un ou deux binaires de `/usr` identique à la référence (même commande sur la NAND normale) ;
   - installation et lancement de RevA6000mp OK.
6. **Ménage** quand c'est fini : supprimer la copie modifiée, `state/a6000-mod.nand*` et le cache `state/fw-lab/` si l'espace manque.

## Ce que ce banc prouve, et ce qu'il ne prouve pas
- ✅ Format : la partition reconstruite est lue par le vrai noyau et le vrai pilote NAND de Sony (dans l'émulateur), et la modification est visible.
- ✅ Intégrité : rien d'autre dans `/usr` ne change.
- ❌ Il ne prouve pas le flashage par USB (mode updater), le comportement physique du décompresseur LDEC, ni le microcode Darwin ou le chargeur de démarrage. Ces zones restent **interdites** (voir la roadmap, « Piste future : firmware personnalisé »).
