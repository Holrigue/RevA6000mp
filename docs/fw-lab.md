# Banc d'essai firmware — émulateur uniquement

Expérience décidée par l'utilisateur (2026-12-02) : prouver, **dans a6000-qemu seulement**, la
chaîne complète « modifier /usr → reconstruire la partition → démarrer ». **Rien n'est flashé
sur le vrai boîtier** : la règle 4 de `CLAUDE.md` reste inchangée pour le matériel.

## ⚠️ Ce que l'émulateur ne peut pas garantir (à lire d'abord)
a6000-fw-decomp a installé plusieurs `/usr` reconstruits sur un vrai A6000 (docs/gui `g11`, `g22-cfw-arnes-vs-camara`).
- **Aucun n'a démarré : 6 sur 6.** C'était le cas même avec un contrôle au contenu **identique** à celui de Sony.
- **La cause :** le démarrage normal **reprend l'image de démarrage à chaud** (WBI, `nflasha5`). Celle-ci garde la table TPZL et les caches du `/usr` de Sony, et lit donc de mauvaises données. Un paquet **sans** WBI (3.52) a démarré à froid.
- **Dans a6000-qemu**, le démarrage se fait **toujours à froid** (`provision/loader.sh`) : un `/usr` reconstruit y passera donc, même s'il échouerait sur le boîtier. Un succès ici prouve le format et le contenu, **pas** qu'un flash réel démarrerait.

Pour limiter l'écart, l'outil garde **la table TPZL identique à celle de Sony** quand c'est possible : chaque bloc recompressé est replacé à son décalage d'origine. Il l'indique dans son rapport (`table_tpzl_identique_a_sony`). Même ainsi, les caches de la WBI pourraient masquer la modification sur un vrai boîtier, ce qui n'est pas vérifié.

## Ce qu'on modifie, et pourquoi par le dump
`provision.sh` d'a6000-qemu écrit le **dump entier** dans la NAND émulée ; l'updater officiel ne
sert qu'au noyau du provisioning. `/usr` vient donc du dump, et c'est une **copie** du dump qu'on
modifie (l'original est lu, jamais écrit).

| Élément | Valeur | Source |
|---|---|---|
| Partition | `nflasha15` = `/usr`, décalage `0x08B40000`, 100 Mio | sony-a6000-re doc 02 (`partinf.conf`) |
| Conteneur | TPZL : 2373 blocs de 64 Kio = 16 registres de 4096 o, alignés sur 512 o | sony-a6000-re doc 12 ; vérifié sur le dump |
| Système de fichiers | **ext2** de 155 516 928 o, blocs de 1 Kio, monté en lecture seule via `dnflasha15` | a6000-fw-decomp g09/g04. sony-a6000-re dit « cramfs » : c'est faux |
| Image dans la mise à jour 3.21 | 84 042 977 o, CRC `df198ecd` | vérifié sur le dump : identique |

**Outillage** (`scripts/fw-lab/`) :
- `fwlab.py` importe l'encodeur TPZL **corrigé** d'a6000-fw-decomp (`scripts/e25_27/tpzl.py`, MIT) :
  - seules les pages de 4096 o modifiées sont recompressées, et les registres Sony d'origine sont gardés ailleurs ;
  - `hardware_violations()` refuse toute image que Loader3/ARM7/LDEC ne liraient pas. C'est le défaut du firmware « 3.25 » qui a briqué un A6000 (sony-a6000-re doc 12).
- `ext2.py` (propre à RevA6000mp) remplace les octets d'un fichier **sur place, à taille égale**. Seuls ses blocs de données changent ; inodes, bitmaps, répertoires et disposition restent ceux de Sony. C'est plus minimal que la méthode `debugfs rm + write` d'a6000-fw-decomp, qui déplace inodes et blocs.
- Vérifications avant d'écrire la copie :
  - le TPZL produit est relu et décompressé, et doit donner exactement le `/usr` voulu ;
  - seuls les blocs ext2 du fichier diffèrent ;
  - `e2fsck -fn` passe avant et après (e2fsprogs, installé de base sur Ubuntu).

## Procédure (session locale, WSL)
Les fichiers produits contiennent des données Sony et ton dump : ils restent **hors dépôt**. Le
cache de `/usr` décompressé va dans `references/a6000-qemu/state/fw-lab/` (ignoré par git).

0. **Auto-test**, sans aucun fichier Sony. Il construit un ext2 de test avec `mke2fs -d` et vérifie avec `e2fsck` et `debugfs` :
   ```bash
   python3 scripts/fw-lab/fwlab.py selftest
   ```
1. **Contrôles sur ton dump**, en lecture seule :
   ```bash
   python3 scripts/fw-lab/fwlab.py check --dump ~/dumps/NAND-3.21.BIN --fw references/a6000-qemu/firmware
   ```
   Attendu :
   - contraintes matérielles OK ;
   - CRC = updater 3.21 ;
   - identique à l'updater : OUI ;
   - reconstruction sans modification identique : OUI ;
   - « ext2 : 151872 blocs de 1024 o ».
2. **Choisir un fichier inoffensif**, de préférence un texte qui n'est lu par aucun programme au démarrage. **Éviter** `bin/`, `sbin/`, `lib/`, `kmod/`, `sabin/`, `scenario/`, `dfe/`, `wlan/`, et tout script ou `.so`.
   ```bash
   python3 scripts/fw-lab/fwlab.py ls --dump ~/dumps/NAND-3.21.BIN --grep share --max-size 20000
   python3 scripts/fw-lab/fwlab.py cat --dump ~/dumps/NAND-3.21.BIN share/…/fichier.txt | head
   ```
3. **Produire la copie modifiée.** Le remplacement doit avoir **la même longueur** et apparaître une seule fois. Mettre `--out` sur le **disque Linux de WSL** (`~/…`) et non sur `/mnt/c` : DrvFs ne gère pas les droits Unix et c'est beaucoup plus lent.
   ```bash
   python3 scripts/fw-lab/fwlab.py patch --dump ~/dumps/NAND-3.21.BIN --out ~/dumps/NAND-3.21-fwlab.BIN \
     --file share/…/fichier.txt --find "TexteExistant" --replace "REVA-LAB-OK!"
   ```
4. **Démarrer la copie** sur une NAND émulée **séparée** (`state/a6000-mod.nand`) :
   ```bash
   A6K_MOD_DUMP=~/dumps/NAND-3.21-fwlab.BIN A6K_WIFI=1 A6K_WIFI_OPEN=1 scripts/fw-lab/run-mod.sh
   ```
5. **Vérifier** :
   - démarrage jusqu'à l'écran de prise de vue ;
   - dans le shell invité, `cat /usr/<fichier>` montre le marqueur ;
   - `md5sum` d'un ou deux binaires de `/usr` identique à la NAND normale ;
   - RevA6000mp s'installe et se lance.
6. **Ménage** : supprimer la copie modifiée, `state/a6000-mod.nand*` et, si l'espace manque, le cache `state/fw-lab/`.

## Résultat sur le dump 3.21 de l'utilisateur (2026-12-02) ✅
- `check` :
  - TPZL de 2373 blocs, identique à l'image de la mise à jour 3.21 (CRC `df198ecd`) ;
  - reconstruction sans modification **identique à l'octet** ;
  - ext2 de 151 816 blocs, 685 fichiers.
- `patch` de `/usr/share/network/remotecontrol/index.html`, page servie seulement par une fonction réseau Sony :
  - `<title>RemoteControl</title>` → `<title>REVA-LAB-TEST</title>` ;
  - **1 bloc ext2 et 1 bloc TPZL** modifiés, **table TPZL identique à celle de Sony** ;
  - `e2fsck` OK avant et après ;
  - dump original inchangé (MD5).
- `run-mod.sh` : provisionnement d'une NAND séparée, démarrage jusqu'à l'écran de prise de vue. `/dev/dnflasha15` monté en `/usr` (ext2, lecture seule), le nouveau titre est visible, et les MD5 de `bootin.elf` et `rcvcmd.elf` sont identiques à l'original.
- **Conclusion** : la chaîne « déballer → modifier l'ext2 → remballer le TPZL → provisionner → démarrer » est prouvée **dans l'émulateur, à froid**. Rien n'a été flashé sur le boîtier, et la règle 4 reste en vigueur (voir la WBI plus haut).

## Ce que ce banc prouve, et ce qu'il ne prouve pas
- ✅ Format et contenu : le vrai noyau et le vrai pilote NAND de Sony lisent la partition reconstruite, à froid, et la modification est visible.
- ✅ Intégrité : rien d'autre dans `/usr` ne change, et e2fsck est propre.
- ❌ Il ne prouve pas le démarrage **à chaud** du vrai boîtier (WBI, voir plus haut), ni le flashage par USB, ni le décompresseur matériel LDEC, ni le microcode Darwin ou le chargeur de démarrage.
- **Conclusion pratique :** même un succès complet ici ne suffit pas pour flasher un boîtier réel. La règle 4 reste en vigueur, et la roadmap (« Piste future : firmware personnalisé ») est mise à jour en ce sens.
