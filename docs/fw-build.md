# Construction de paquets firmware (G1) — `scripts/fw-build/`

> Politique par paliers en vigueur ([`firmware-politique-proposee.md`](firmware-politique-proposee.md)).
> Ces outils **construisent et simulent, ils ne flashent jamais**. Chaque flash réel demande le feu vert
> explicite de l'utilisateur dans la session (règle 4), et G0 doit être complet avant : kit SWD ou boîtier
> donneur, plus le paquet « retour Sony » construit et passé au simulateur.

## Le « simulateur » : ce qui existe et ce qu'il prouve
Il n'existe **pas de fiches techniques publiques** du BIONZ X (CXD90014), de son encodeur vidéo (MCAVC) ni du
microcontrôleur Darwin. On ne peut donc pas écrire un simulateur fidèle « à partir des fiches ». En revanche, il
existe déjà un simulateur bien plus fidèle, construit par rétro-ingénierie et **calé sur des flashs réels** :
la **machine complète** d'a6000-fw-decomp (`scripts/emu/completa.py`, sur a6000-qemu). Elle fait tourner, sur le
**dump NAND de l'utilisateur** :
- le vrai noyau et le vrai userland Sony ;
- un substitut de Loader3, l'échelle de démarrage BIS et la **WBI** (image de démarrage à chaud) ;
- **l'updater de Sony lui-même**, qui reçoit le `.dat` par l'USB virtuel (`escalera --usb`), comme sur le boîtier.

La reprise de la WBI est le mécanisme qui a fait échouer 6 flashs sur 6 dans le passé. Le simulateur exécute
cette reprise et le scellage d'une WBI, ce que l'ancien banc `fw-lab` (démarrage à froid seulement) ne faisait pas.
Il reste un simulateur. Qu'il reproduise **chacun** des échecs réels passés n'est pas démontré ici. Un succès G1 est
une condition nécessaire, pas une preuve.

| Question | Le simulateur répond ? |
|---|---|
| Le paquet est-il accepté par l'updater Sony (format, CRC, version) ? | ✅ oui (updater Sony réel) |
| Le boîtier redémarre-t-il jusqu'à la WBI scellée et l'écran de prise de vue ? | ✅ oui (échelle BIS + WBI) |
| Le paquet « retour Sony » s'installe-t-il **par-dessus** l'expérimental ? | ✅ oui (g1 enchaîne les deux) |
| Une modification de `/usr` (menu, texte, réglage) apparaît-elle ? | ✅ oui (captures d'écran) |
| Le **débit vidéo** change-t-il vraiment ? | ❌ non : l'encodeur n'est pas émulé (g79/E2E-15) |
| Le microcode Darwin, l'obturateur, le capteur réel ? | ❌ non (Darwin est de toute façon interdit) |

Pour ce que le simulateur ne couvre pas, on prend la voie G2/G3 : un seul changement, un paquet de retour prêt,
et le feu vert explicite.

## Chaîne
```
fwlab.py patch --member-out IMG   modifier /usr (même taille, table TPZL de Sony gardée si possible)
        │
fwbuild.py pair                   paire : expérimental (1 changement) + retour Sony (tar 3.21 officiel intact)
        │   ├─ garde-fou policy.py sur le tar (R1–R6), puis empaquetage .dat (fwtool)
        │   └─ relecture du .dat : le tar extrait = le tar construit, et policy.py repasse
        │
fwbuild.py g1 --dump DUMP         simulateur : updater Sony par USB virtuel, expérimental PUIS retour,
        │                         sur une copie du dump ; WBI scellée + capture à chaque étape
        │
audita_cfw.py (a6000-fw-decomp)   audit indépendant du .dat (conteneur, /usr vs Sony, démarrage)
        │
G2 : feu vert explicite de l'utilisateur → flash réel du canari, puis du retour
```

## Garde-fou (`policy.py`, testé en CI sur des tar synthétiques)
| Règle | Contenu |
|---|---|
| R1 | **un seul** changement par paquet, seulement dans `nflasha15` (`/usr`) ou `nflasha3` (noyau, av-cam ; le 3.38 modifié a démarré) |
| R2 | identiques à Sony, toujours : Darwin, table des partitions, chargeur de démarrage, **updater d'usine `nflasha1`** (seule voie de récupération prouvée, R49) |
| R3 | tous les autres membres identiques à Sony à l'octet ; aucun ajout ni retrait |
| R4 | WBI (`nflasha5`). Si `/usr` change : paquet **sans** `nflasha5` ni sa ligne, sinon l'instantanée de Sony est incohérente avec le nouveau `/usr` (0/6 démarrages). Si `nflasha3` (av-cam) change : **WBI de Sony gardée** (av-cam n'a aucune page dans la WBI). Le retour : tar officiel **intact**, WBI comprise |
| R5 | `part_image.sum` cohérent (CRC-32 et taille de chaque image) |
| R6 | version strictement supérieure à l'installée, jamais déjà consommée, au plus 3.99 (`versions.json`) |

En plus, pour `/usr` : le TPZL doit respecter les contraintes matérielles (`hardware_violations`, c'est la cause
du brick « 3.25 ») et contenir un ext2 valide.

## ⚠️ Effet connu d'un paquet `/usr` (a6000-fw-decomp, rapport FILM-PB-1 du 2026-11-28)
Un paquet sans WBI démarre **à froid**. Mais la caméra **ne refabrique plus de WBI** : une compuerta d'`im.elf`
compare un compteur persistant (Backup `0x940004`) à une limite. Conséquences :
- le boîtier reste en démarrage à froid, donc plus lent ;
- la **lecture des vidéos ne marche plus** tant qu'on reste sur ce paquet (constaté par a6000-fw-decomp sur un vrai
  A6000).

Pour la photo, ce n'est pas grave. **Pour la vidéo, c'est rédhibitoire** au-delà du canari. Ils ont un correctif
(4 octets dans `im.elf`, en `/usr`) qui laisse la caméra recréer sa WBI à l'extinction. Il est vérifié statiquement,
mais pas encore sur un vrai boîtier. Le canari G2 sert justement à vérifier, sur l'A6000 de l'utilisateur, que le
retour Sony (tar officiel avec WBI) rend un boîtier normal, lecture vidéo comprise.

**Versions** : l'updater n'accepte qu'une version strictement supérieure. Chaque flash réel **consomme** donc une
version, au plus 3.99. `scripts/fw-build/versions.json` tient le registre. On ne le met à jour qu'après un flash
réel. Exemple de paire : canari 3.30, retour 3.31. Ensuite, toute nouvelle paire doit partir de 3.32.

## Utilisation (PC de l'utilisateur ; rien de Sony dans le dépôt)
Entrées : le firmware 3.21 officiel extrait (`references/a6000-fw-decomp/firmware/extracted/fw321/` :
`firmware.tar`, `updater.img`, `config.yaml`) et le dump NAND. Les sorties vont dans `~/.cache/reva6000mp/fw-build/`.
Un `--out` placé dans le dépôt est refusé.
```bash
python3 scripts/fw-build/fwbuild.py selftest
```
```bash
python3 scripts/fw-lab/fwlab.py patch --dump ~/a6000/dev_nflasha.bin --out ~/a6000/canari.nand --file <fichier> --find "<texte>" --replace "<texte même longueur>" --member-out ~/a6000/nflasha15-canari.img
```
```bash
python3 scripts/fw-build/fwbuild.py pair --change nflasha15 --image ~/a6000/nflasha15-canari.img --exp-version 3.30 --ret-version 3.31
```
```bash
python3 scripts/fw-build/fwbuild.py g1 --out ~/.cache/reva6000mp/fw-build/paire-3.30-3.31 --dump ~/a6000/dev_nflasha.bin
```
Le manifeste (`manifest.json`) contient les hachages, tous les contrôles et le résultat de G1. Il ne contient
aucun octet Sony.

### Préparation de l'environnement (constatée sur le PC de l'utilisateur, 2026-12-03)
- **`pmca/firmware/` manque dans la copie de Sony-PMCA-RE d'a6000-fw-decomp.** Son `.gitignore` exclut tout
  chemin `firmware/`, y compris ce module Python (lecture du `.dat`, utilisée par `pmca-console firmware`). Il faut
  le reprendre de Sony-PMCA-RE (`references/Sony-PMCA-RE/pmca/firmware/`) dans
  `references/a6000-fw-decomp/references/pmca/pmca/firmware/`, avant `completa.py montar`.
- **clang et lld** sont nécessaires à `completa.py montar` (compilation de la machine) :
  `sudo apt-get install -y clang lld`.
- Pour fwtool : `pip install pycryptodomex pyyaml`.

### Ce que fait `g1` (`g1sim.py`)
Pour chaque paquet, le parcours est celui mesuré par a6000-fw-decomp :
1. reprise de la WBI du dump ;
2. `pmca-console firmware` par l'USB virtuel ;
3. SWITCH_MODE, puis confirmation OK ;
4. cycle d'alimentation du sous-micro (« factor 13 ») ;
5. noyau de l'updater, puis Darwin ;
6. 100 % ;
7. échelle BIS, puis WBI scellée.

Deux garde-fous s'ajoutent, sans modifier pmca-console ni a6000-fw-decomp :
- **Attente bornée de l'updater.** Après SWITCH_MODE, pmca-console n'attend l'appareil que 30 s, puis
  s'arrête (« Operation timed out »). g1 continue d'appuyer sur OK et relance `firmware` toutes les 20 s, au
  plus `--updater-wait` minutes (10 par défaut). Ensuite, échec net : « l'updater n'est pas réapparu sur l'USB
  10 min après SWITCH_MODE », avec les `usb-*.log` et une capture `g1-blocage.png`. Pas d'attente infinie.
  Autres échecs nets : QEMU arrêté, NG Darwin `0x1063` trois fois, appareil revenu en mode normal trois fois,
  écriture commencée puis interrompue.
- **Redémarrage par le watchdog = essai invalide.** Le parcours mesuré redémarre vers l'updater par le cycle
  d'alimentation « factor 13 ». Un `watchdog expired … resetting` signifie que le système s'est bloqué en route.
  L'essai est marqué `parcours_conforme: false`, et G1 échoue même si la suite réussit.

### Méthode de confiance (objectif : 90 % avant un flash, décision de l'utilisateur du 2026-12-04)
Un G1 n'est concluant que si le simulateur est d'abord fidèle **sur le même parcours** :
1. **Témoin** (`g1 --temoin`) : le retour, contenu Sony officiel intact, installé seul sur le dump d'origine. Il doit
   satisfaire tous les critères ci-dessous. S'il échoue, c'est le simulateur qu'on corrige, pas le paquet.
2. **Expérimental**, puis **retour** installé sur l'état laissé par l'expérimental : mêmes critères.
3. Critères pour chaque étape (`g1sim.py`) :
   - installation à 100 % par l'updater du dump ;
   - premier démarrage après l'installation : **à froid** pour un paquet sans WBI (`/usr` modifié, R4), comme les
     3.52/3.53 qui ont démarré sur un vrai A6000 ; une reprise d'image à cet endroit est un échec (instantanée de
     l'ancien `/usr`, cas des 0/6). Pour un paquet avec WBI (retour Sony), le chemin est relevé ;
   - interface atteinte (dialogues de première mise en route annulés), puis cycle d'alimentation (interrupteur OFF puis
     ON) et interface de nouveau atteinte ;
   - aucun watchdog à partir du premier noyau de l'updater (écriture du paquet, puis tout ce qui suit). Ceux d'avant
     (reprise du dump d'origine, bascule SWITCH_MODE) concernent le système 3.21 actuel du boîtier, identique pour le
     témoin et l'expérimental, que le vrai boîtier reprend sans incident : relevés à part
     (`watchdog_avant_installation`) comme défaut de fidélité du simulateur, non bloquants ;
   - chemins (`demarrage_1`, `demarrage_2`, `LD3`) identiques à ceux du témoin, hormis la différence attendue
     froid/image due à la WBI.
4. **Extinction tiède bloquée = NON CONCLUANT, relancé** (décision du 2026-12-06). Le simulateur bloque parfois
   l'arrêt : pas de « sub-micro power off », 3 essais sur 15, contenu Sony officiel compris (témoin 4). Voir
   [`ETAT.md`](ETAT.md). Si c'est la **seule** anomalie (installation, 1er démarrage, interface et watchdogs
   conformes), `g1sim` marque l'essai `non_concluant` et `fwbuild.py g1` relance l'étape sur une nouvelle copie,
   `RELANCES_MAX` = 2 fois au plus (dossiers `g1-<étape>-relance<k>`). Le manifeste consigne `relances` et chaque
   `tentatives[]`. Un paquet qui bloquerait l'arrêt à chaque fois reste en échec. Chaque `g1.json` relève la loadavg
   de l'hôte (`charge_hote` : début, installation, cycle, fin).

   « WBI scellée » n'est plus un critère : l'échelle BIS qui la scelle en 20 min est celle des CFW BIS
   d'a6000-fw-decomp (marqueurs posés par leur installation), pas celle d'un paquet Sony ou d'un canari sans WBI.
   Après l'installation du 3.30, le simulateur a fait exactement ce qu'on attend du vrai boîtier : démarrage à froid,
   p1…p23, dialogue de première mise en route.
4. Puis l'audit statique (fw-lab, `audita_cfw.py`), puis **G0** (filet matériel), puis le feu vert de l'utilisateur.

Chaque correctif du simulateur est documenté avec sa preuve, et le témoin est relancé après chacun.

### Limite connue du simulateur : géométrie NAND selon le chemin (diagnostic du 2026-12-04)
**Symptôme.** L'updater qui reçoit le `.dat` (celui du boîtier, dans `nflasha1` du dump) démarre, puis
`MMD_MUMINBLK(mumin_setup_partition) : Error : error unknown partition table` : aucune partition, jamais de gadget USB.
g1 le détecte et échoue tout de suite avec « limite du simulateur : état MUMIN incompatible… », au lieu d'attendre
10 min. C'est un défaut du **simulateur**, pas du paquet.

**Cause (essais D1 à D5 sur des copies de la machine, rien de flashé).** La carte `sony-a6000` de la machine
complète pose à SRAM `+0x3F00` les 13 mots de dev-info NAND relevés dans une WBI 4.11 d'un vrai A6000 : une puce de
**4096 blocs** (`0x1000`). La NAND émulée et l'init_param de l'IRAM décrivent **2048 blocs** (`0x800`).
- La reprise d'une image (WBI, HOT) a besoin des valeurs 4.11 : c'est le chemin vérifié par a6000-fw-decomp
  (D2 : avec les valeurs d'origine de l'émulateur, la reprise WBI1 boucle sur le watchdog).
- Le stage 1, l'updater et le chargeur bis re-disposent l'état MUMIN avec cette géométrie. Avec les valeurs 4.11, la
  table des partitions devient illisible. Avec les valeurs d'origine de l'émulateur (fw-lab) : démarrage à froid
  jusqu'à l'écran de prise de vue (D1), updater qui voit p1…p23 (D4).
- Écartés : la version du `nand.ko` (l'état déposé par le module de 2015 est identique), l'IRAM (D3 : le scan
  échoue), le reprovisionnement en 4096 blocs (D5 : il faudrait refaire le modèle de NAND de l'émulateur).

**Correctif 02 du simulateur : `sim/devinfo_par_chemin.py` et `sim/montar-reva.sh`.** À chaque reset, une fois le
chemin connu dans `a6k_boot_reset`, la carte réécrit le blob ROM `a6k.nand-devinfo` (que `rom_reset` recopie en SRAM
après ce handler, comme `a6k_handoff_keep_live`) :
- image reprise (HOT, descripteur `A6KW`) → valeurs 4.11, comportement d'origine inchangé ;
- stage 1 et stage 2 (NAND, `A6KB`, updater) → valeurs d'origine de l'émulateur.

Le correctif s'applique par ancres exactes (refus si la source ne correspond pas à a6k-emulator `28455f9` + 01) et
seulement sur une **copie dédiée** de la machine, `~/.cache/a6000-emu/completo-reva`. `completo` d'origine et les
dépôts de référence restent intacts. g1 la choisit par `--machine` ; `g1.json` note `correctif_devinfo`.
```bash
bash scripts/fw-build/sim/montar-reva.sh
```
```bash
python3 scripts/fw-build/fwbuild.py g1 --out ~/.cache/reva6000mp/fw-build/paire-3.30-3.31 --dump ~/a6000/dev_nflasha.bin --machine ~/.cache/a6000-emu/completo-reva
```
Sur un gcc récent, la compilation du sous-projet `dtc` de QEMU échoue en `-Werror` (`fdt_overlay.c`) ;
`montar-reva.sh` relance alors avec `meson configure -Ddtc:werror=false`, dans la copie seulement.

Statut (2026-12-04, copies sur le PC de l'utilisateur) :
- reprise WBI1 : un seul `LD3 … WBI1`, dev-info « image (4.11) », aucun watchdog, même écran que la machine d'origine ;
- updater, **sans** chargeur bis : p1…p23, `sony_usb_init`, UDC enregistré ;
- démarrage à froid : p1…p23, puis extinction « sub-micro off data: factor 8 » vers 45 s. La machine sans le correctif
  (completo-D) fait de même depuis la même nuit, alors qu'elle atteignait la prise de vue la veille : cause hors du
  correctif, à éclaircir (horloge de l'hôte suspectée) ;
- g1 complet (canari 3.30, sans chargeur bis) : l'updater installe le `.dat` à 100 %, et le 3.30 démarre et monte
  p1…p23. **G1 reste en échec** pour deux raisons, à éclaircir :
  - la reprise WBI1 de l'étape 1 a subi deux watchdogs (mêmes PC que l'échec D2 de la machine sans correctif) avant
    de tenir à la 3e entrée, donc parcours non conforme ;
  - après l'installation, aucun `OFF_BY_BIS`, et pas de WBI scellée en 20 min.

**Chargeur bis (`simloader.py`, `--updater-kmods`), première piste.** En mode updater, le chargeur démarre d'abord le
noyau de l'updater avec un petit initramfs « bis » qui charge les modules NAND de l'updater (`nand.ko boot_mode=1`),
dépose l'état MUMIN avec ce module, prépare le vrai updater, puis `reboot -f`. Il ne corrige pas à lui seul la cause
ci-dessus ; il reste disponible tant que les essais sur completo-reva n'ont pas montré s'il est encore utile.
Il passe par `A6K_LOADER`, que `run.sh` accepte. Garde-fous dans g1 :
- échec de l'étape bis (marqueur `RVBX` à PA `0x80027F00`, avec le numéro d'étape) → échec net ;
- descripteur `A6KB` resté en place (le `reboot -f` du noyau de l'updater n'a pas abouti) → reset SoC par le moniteur,
  comme le chargeur, au plus deux fois, puis échec net.

Les modules viennent du `nflasha1` **du dump de l'utilisateur** et ne vont jamais dans le dépôt :
1. extraire `nflasha1` d'une copie du dump (FAT, décalage donné par `partinf.conf`) ;
2. en tirer `/boot/initrd.img` (`mcopy -i nflasha1.img ::/boot/initrd.img .`) ;
3. le décompresser (`fsck.cramfs -x initrd initrd.img`) ;
4. passer `initrd/kmod` à g1 (`devno`, `dmac`, `ldec`, `lld`, `nand`) avec `--updater-kmods`.

### Correctif 03 du simulateur : compteurs du timer sans dérive (2026-12-06)
Mesuré pendant un blocage de l'extinction (essai c2, QEMU confiné sur 2 cœurs) : les 4 CPU sont au repos
(`cpu_v7_do_idle`, appelé par `default_idle`), aucun n'est coincé dans `hwtimer_on`. En revanche, les compteurs par
CPU du hwtimer Sony (ch5..8, PA `0xF2403500 + 0x100·n`, +0xC) sont décalés de façon stable : ch5 a environ 200 ms de
retard sur ch6, et ch8 3 ms sur ch7. Sur le silicium, `hwtimer_sync_timers()` les démarre ensemble et ils restent
alignés.

Cause, dans le modèle `hw/timer/cxd4115_timer.c` : `chan_set_ctrl` recale la base du compteur à chaque écriture de
CTRL, ce qui perd la fraction de tick (`muldiv64`) et le temps entre deux lectures de l'horloge. Le pilote réécrit
CTRL à chaque armement, ce qui fait environ 0,4 s de dérive pour 400 s à 2 000 écritures/s (reproduit par le test).

`sim/timer_sans_derive.py` ne recale plus la base d'un canal qui tourne avant et après, à la même fréquence. Il est
appliqué par `montar-reva.sh`, et `g1.json` le consigne dans `correctif_timer`. Le lien entre cette dérive et le
blocage de l'extinction **reste à mesurer** : c2 sans puis avec le correctif.

Écart relevé, non corrigé (une variable à la fois) : d'après `regs-timer.h` de Sony, l'autorisation d'interruption est
TMINT = bit 8, et le mode est dans les bits 5:4. Le modèle prend le bit 1 (qui fait partie du diviseur) pour
l'autorisation, et le bit 8 pour « reload ». Pour le hwtimer, INT_OFF (0x1032) n'y masque donc pas l'interruption.

## Tests
- `scripts/fw-build/sim/test_timer_sans_derive.py` : correctif 03. Il compile l'original et le corrigé avec des
  bouchons, puis vérifie la dérive (reproduite, puis nulle), l'arrêt/redémarrage du compteur, l'idempotence et les refus.
  Il tourne en CI.
- `scripts/fw-build/sim/test_devinfo_par_chemin.py` : correctif 02 sur une source réduite aux ancres (placement
  après la décision `hot`, idempotence, refus d'une source inattendue ou d'un correctif partiel, valeurs, compilation
  du code inséré si gcc est présent). Il tourne en CI.
- `scripts/fw-build/test_simloader.py` : chargeur bis sur un chargeur synthétique (cpio, insertion de l'étape bis,
  modules de l'updater, refus d'un `loader.sh` inattendu, syntaxe shell). Il tourne en CI.
- `scripts/fw-build/test_policy.py` : 19 cas. Il couvre :
  - Darwin, la table des partitions, le chargeur, l'updater d'usine ;
  - deux changements, un changement non déclaré ;
  - un `/usr` modifié avec WBI, un retour sans WBI ;
  - un `part_image.sum` périmé, ses lignes de répertoire (type 5, comme `dev` chez Sony), un ajout ou un retrait de membre ;
  - les versions.

  Il tourne en CI.
- `scripts/fw-build/test_build_e2e.py` : chaîne complète sur un firmware synthétique (ext2 → TPZL → tar → `.dat`
  chiffré → relecture → politique). Il vérifie aussi que le retour reprend le tar officiel à l'octet, et teste les refus d'une image `/usr` invalide, de Darwin modifié et d'une version
  dépassée. Il demande a6000-fw-decomp, pycryptodomex et pyyaml ; sinon il est sauté.
- `scripts/fw-build/test_g1sim.py` : 14 cas de la logique d'installation, sur une fausse machine :
  - l'updater revient, ou ne revient jamais (échec borné) ;
  - l'updater refuse l'état MUMIN (échec immédiat), sans confusion avec les partitions du stage 1 ;
  - étape bis : descripteur bloqué (un reset, puis échec borné), marqueur d'échec ;
  - QEMU arrêté, `0x1063` trois fois, retour en mode normal, écriture interrompue, pas de SWITCH_MODE ;
  - motifs watchdog et factor 13.

  Il tourne en CI.
