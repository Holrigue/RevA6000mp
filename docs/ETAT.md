# État courant et point de reprise

> À lire en premier par toute nouvelle session (après `CLAUDE.md`). Mettre à jour à la fin de chaque étape notable :
> **ce qui est mesuré** (avec la source), **ce qui est supposé**, la prochaine action. Ne pas y recopier les détails
> techniques qui vivent dans les docs de référence : y pointer.

Dernière mise à jour : 2026-12-07.

## Objectif en cours
Premier firmware personnalisé, par la politique par paliers ([`firmware-politique-proposee.md`](firmware-politique-proposee.md)).
L'utilisateur vise **~90 % de confiance avant tout flash**, quitte à ce que ce soit long (décision du 2026-12-04).
L'appareil est discontinué et n'est plus suivi par Sony : la rétro-ingénierie pour lui donner une deuxième vie est
l'objet même du projet ; la prudence vise à ne pas perdre la caméra, pas à éviter l'étude.

| Palier | État |
|---|---|
| G0 filet de sécurité | 2 dumps ✅ (2 lectures identiques à l'octet par version) ; copie hors du PC : l'utilisateur s'en occupe. **Une seule caméra.** Kit SWD : acheté **seulement si besoin** (décision de l'utilisateur, 2026-12-06). Adresses du Loader3 non vérifiées sur sa caméra (reporté, choix « B »). Pire cas (coupure à 50 %) récupéré dans le simulateur. Guide : [`g0-kit-swd.md`](g0-kit-swd.md). |
| G1 statique + simulateur | Paire canari 3.30 (texte de `/usr`, sans WBI) + retour 3.31 construite et contrôlée (`fwbuild.py pair`). **Simulateur : G1 OK le 2026-12-06** (témoin, canari, retour ; 2 passages). **Audit statique OK** (un seul fichier changé). **G1 terminé.** |
| G2 canari réel | Pas commencé. Prêt côté outillage ; attend le **feu vert explicite de l'utilisateur**, dans la session. Réussi seulement si le canari démarre ET le retour 3.31 s'installe sur la vraie caméra. |
| G3 une fonction par paquet | Après G2. Inventaire des fonctions prévu le 2026-12-08 (voir « Plan pour la suite »). |

## Simulateur G1 : où on en est
Détails et commandes : [`fw-build.md`](fw-build.md).

**Mesuré (copies sur le PC de l'utilisateur, aucun flash) :**
- Machine `completo-reva` = machine complète d'a6000-fw-decomp + correctif 02 (dev-info NAND selon le chemin),
  montée par `scripts/fw-build/sim/montar-reva.sh`. Reprise WBI stable hors g1 (3/3), updater du dump : p1…p23 sans
  chargeur bis.
- Le canari 3.30 s'installe à **100 %** par l'updater du dump ; il démarre **à froid**, monte p1…p23 et affiche le
  dialogue de première mise en route : le comportement attendu d'un paquet sans WBI (comme les 3.52/3.53 réels).
- Watchdogs pendant la reprise du dump d'origine dans le contexte g1 (avant que le paquet soit écrit) : défaut de
  fidélité du simulateur, à surveiller via le témoin.

- **1er témoin** (retour 3.31 = contenu Sony, `5fb9d14`) : installé à 100 %, **aucun watchdog** (ni avant ni après
  l'installation), reprise `LD3 WBI1` après l'installation, écran de prise de vue affiché (« NO CARD », icône de
  stabilisation ; sans la barre du bas). Échec seulement sur la détection d'interface : sans image capteur l'écran est
  presque noir et la luminance moyenne (`negra()`) le prenait pour un écran éteint. Corrigé : comptage des pixels
  allumés (`g1sim.lit_pixels`).

- **3e témoin** (`da09cdc`) : après l'installation, **tout passe** : interface au 1er démarrage (reprise `LD3 WBI1`),
  cycle d'alimentation (arrêt tiède, reprise HOT), interface au 2e démarrage (écran de prise de vue complet, barre du
  bas comprise), **aucun watchdog** à partir du noyau de l'updater. Marqué en échec seulement à cause de watchdogs
  survenus AVANT (reprise du dump d'origine ×2 ; bascule SWITCH_MODE par watchdog au lieu du cycle « factor 13 »),
  que l'ancien découpage comptait. Découpage corrigé : à partir du premier noyau de l'updater.

- **4e témoin** (`281bf14`) : installation, interface, 0 watchdog ; échec au cycle d'alimentation. Mesure dédiée
  (4 passes, même NAND) : l'extinction tiède aboutit en **12 s** ou **jamais** (10 min) — 2 blocages sur 3 avec
  usb-socket, 0 sur 1 sans. Bloquée : le sous-micro reçoit ~48 demandes d'arrêt/s sans décision, le noyau ne
  logge que des « hwtimer_on … has caught up expire » (plusieurs par ms), le klog s'arrête avant tout « suspend ».
  Un délai plus long n'y changerait rien : **défaut du simulateur**, pas du paquet.

- Série suivante (q1, q2, i1…i3, 2026-12-05) : avec usb-socket, l'extinction aboutit pour p2, q1, q2 et le témoin 3, mais
  bloque pour p1, p3 et le témoin 4 (**4 sur 7**) ; sans usb-socket, 1 sur 1. Passe qui aboutit : « UDIF: suspend start
  … PM: late suspend … CPU1..3: shutdown », puis code IRAM et p0.10. Passe bloquée : jamais de « suspend start » ⇒
  blocage **avant le gel des pilotes**. Le sous-micro est passif (il décide sur le front de p0.10).
- `-icount shift=auto,sleep=on` (3 passes) : **non concluant**, la reprise WBI ne repart pas (rien en 605 s après
  « LD3 WBI1 »). Abandonné : il change le minutage, et a6000-qemu `RE_HWTIMER.md` (r4) montre que les avertissements
  restent sous icount.

**Supposé / ouvert :**
- Blocage de l'extinction, hypothèse en cours de vérification : **boucle sans fin dans `hwtimer_on`** (source Sony
  `mach-cxd90014/hwtimer.c` l. 94-111, IRQ coupées). Elle réarme à COUNT + 10 µs tant que la relecture de COUNT a
  rattrapé l'échéance. Sur le silicium la fenêtre fait moins d'1 µs ; dans QEMU sans icount, COUNT suit l'horloge de
  l'hôte et chaque accès MMIO prend le BQL (contention avec usb-socket ?), donc la boucle peut ne jamais sortir.
  a6000-qemu `RE_HWTIMER.md` juge ces avertissements bénins, mais il ne les a observés qu'au repos. Essai demandé :
  PC des vCPU et registres ch5..8 pendant un blocage, et chaînage des lignes « caught up ». Si l'hypothèse est
  confirmée : correctif 03 du simulateur, présenté à l'utilisateur avant usage.
  **Affaiblie (2026-12-06)** par le chaînage des lignes de p1/p3 : les rafales font 2 à 15 tours au pas de ≈ 30 µs
  (printk ≈ 20 µs + 10), puis la boucle sort ; il y a 8 à 540 ms entre les rafales. Le noyau vit, la tempête serait
  un symptôme. Piste suivante : espace utilisateur ou gel des tâches, en lien avec usb-socket (arrêt avec câble USB
  branché ?). Mesure B : 4 essais sans blocage (bilan avec usb-socket : 8 OK, 3 bloqués). **p1 et p3 avaient bloqué
  sans aucun pair USB** ⇒ piste « session USB ouverte » écartée. Les 3 blocages sont groupés dans le temps (4 déc.,
  11:45 à 12:22) ⇒ charge de l'hôte suspectée. Essai suivant (accord de l'utilisateur le 2026-12-06, version choisie
  pour ménager son PC) : **QEMU confiné sur 3 cœurs** (`taskset`), 4 essais, une seule variable, sonde HMP au premier
  blocage. Ensuite, l'utilisateur décide : 2 cœurs, ou charge de tout le PC (plan initial) si besoin.
  **Résultat c3** : 4/4 aboutissent (8 threads de QEMU vérifiés sur 0-2, interface à 119-120 s). Un essai lent :
  décision à ~60 s, 215 acks au lieu d'~75 ⇒ la durée de l'arrêt varie, avec une longue queue ; les blocages en
  seraient l'extrême ? Bilan avec usb-socket : **12 OK, 3 bloqués**, les 3 le 4 déc. entre 11:45 et 12:20. La
  privation à 3 cœurs ne suffit pas à reproduire le blocage. Essai c2 (2 cœurs, 4 essais) en cours : dernier essai
  de reproduction (l'utilisateur m'a laissé choisir la suite). Le ménage des copies de `diag/` est reporté à la fin
  de l'enquête.
- **Essai c2 (2 cœurs) : BLOQUÉ au 1er essai** (2026-12-06), mais autrement que p1/p3 : aucun ack, la requête
  d'arrêt n'est jamais envoyée. Sondes HMP (symboles résolus par le kallsyms du noyau 3.0.27 du dump de la caméra
  « senser-shell ») : les **4 CPU sont au repos** (`cpu_v7_do_idle+8`, LR `default_idle+0x28`), rien n'est exécutable,
  et aucun CPU n'est dans `hwtimer_on` ⇒ **hypothèse de la boucle réfutée**. Les compteurs ch5..8 sont **décalés de
  ~200 ms** (ch5 en retard), alors qu'ils sont synchronisés sur le silicium ⇒ défaut du modèle du timer (recalage à
  chaque écriture de CTRL) ⇒ **correctif 03** ([`fw-build.md`](fw-build.md)). Le lien avec le blocage reste à mesurer :
  c2 sans, puis avec le correctif 03.
- **Référence avant correctif (c2b, 3 essais à 2 cœurs)** : aucun blocage complet, mais 2 arrêts très lents (décision
  à ≤ 180 s et ≤ 240 s, 634 et 914 acks) et une interface lente (dialogue Date/Heure qui revient : 8 et 12 dialogues,
  355 et 520 s). À 2 cœurs, au total : 1 blocage sur 4, 2 lents sur 3. Dérive mesurée juste avant « o » (~90 s de
  compteur) : ch5 en retard de ~23 ms sur ch6 (jusqu'à 31 ms), ch7 en avance de ~5-6 ms ; ~200 ms à ~700 s (c2 e1)
  ⇒ la dérive grandit avec le temps. Le correctif 03 est applicable à `completo-reva` (`--check`), mais n'est pas encore
  compilé : on attend l'accord de l'utilisateur. Attention : `completa.dmesg()` rend parfois le log figé dans la WBI au
  lieu du noyau vivant ; lire `__log_buf` à son adresse pour un vrai dmesg.
- **Correctif 03 compilé dans `completo-reva`** (accord de l'utilisateur relayé par la session locale ; sauvegarde
  `qemu-system-arm.reva-avant-03`). **c2-03** (4 essais à 2 cœurs) : **dérive supprimée**. Les écarts ch5..8 restants
  (0,3 à 7,6 ms, sans tendance, de signe dicté par l'ordre de lecture) sont la latence entre deux commandes HMP ; avant
  le correctif : 23 à 31 ms vers 110 s, et croissants. **0 blocage sur 4** (avant : 1 sur 4). Arrêt en 20 à 130 s
  (avant : 20 à 240 s) ; interface en 111 à 198 s (avant : 113 à 520 s). Mémoire de l'hôte hors de cause (≥ 10,8 Go
  disponibles, aucun swap). Il reste des arrêts lents à 2 cœurs, et 4 essais restent peu : le lien de cause avec le
  blocage est **probable, pas prouvé**. Filet : la règle de relance.
- **1re chaîne G1 complète sur `completo-reva` (02 + 03)**, 2026-12-06, 13:36 à 15:06, sans confinement, mémoire ≥ 11 Go :
  - **Témoin (retour Sony) : OK.** Installé ; 1er démarrage par reprise d'image ; interface ; cycle d'alimentation
    OK ; interface ; 0 watchdog depuis l'updater ; 0 relance.
  - **Canari 3.30 : OK.** Installé ; 1er démarrage **à froid** (kernel 3 478 912 o + initrd depuis la NAND) ;
    interface ; cycle OK ; interface ; 0 watchdog ; 0 relance.
  - **Les 4 captures (témoin et canari) sont identiques à l'octet** : écran de prise de vue complet (NO CARD,
    SteadyShot, barre du bas 30" F-- ±0.0 ISO AUTO), 4307 pixels.
  - **Retour 3.31 : non exécuté.** C'est un défaut de NOTRE chaînage : fwbuild passait la NAND émulée de l'expérimental
    (537 935 872 o) comme « dump » à reprovisionner (506 462 208 o attendus), d'où « a6kcopy: write failed at
    0x1e300000 ». Corrigé : `g1sim --nand` copie la NAND émulée telle quelle (`prepare_nand`), fwbuild l'utilise pour
    le retour. Rien n'est conclu sur le paquet retour.
- **2e chaîne G1 complète, 2026-12-06 15:19 à 16:57 (69e85a3, `completo-reva` 02 + 03, sans confinement) : G1 OK.**
  - Les 3 étapes ont ok=true, avec **0 relance**, 0 watchdog depuis l'updater et parcours conforme.
  - Témoin : démarrage « image ». Canari 3.30 : démarrage **« froid »**. Retour 3.31, installé sur la NAND laissée par
    le canari (« Updating from version 3.30 to version 3.31 », 100 %) : démarrage **« image »**.
  - Pour chaque étape : interface, cycle d'alimentation OK, interface.
  - **Les 6 captures sont identiques à l'octet**, et identiques à celles du 1er passage.
  - Répétabilité : le témoin et le canari passent 2 fois sur 2.
  - Mémoire de l'hôte ≥ 11 Go, aucun swap.
  - Écart entre les passages : les watchdogs AVANT installation (système 3.21 d'origine, non bloquants) varient de
    0 à 2.
- **Audit statique (2026-12-06, `scripts/gui/harness/audita_cfw.py --completo --sin-arranque`, sans déclaration)** :
  - **3.30 : verdict AVISO**, attendu puisque rien n'était déclaré.
    - Conteneur conforme : CRC, 166 532 blocs, updater officiel 3.21, tar de 104 membres, 65 sommes OK.
    - `nflasha15` : TPZL de 2373 blocs, bloc 0 identique à Sony.
    - **Pas de `dev/nflasha5`** ⇒ démarrage à froid.
    - `/usr` comparé à Sony 3.21 : **un seul fichier changé**, `share/network/remotecontrol/index.html` (12 octets,
      sha256 27365b58…). Aucun ajout, aucun retrait.
  - **3.31 (contrôle) : verdict OK.** `/usr` sans aucune différence ; `nflasha5` = instantanée Sony à l'octet ;
    `nflasha15` = Sony.
  - Non vérifié (NO_VERIFICADO), identique pour les deux : formats UXC non pris en charge par l'outil, recursos/NVRAM
    non déclarés, démarrage du harnais omis (couvert par G1).
- `nflasha5` après le retour : la comparaison par blocs physiques n'est **pas concluante**, car MUMIN est une couche
  de traduction (2 passages identiques diffèrent déjà sur 345 Mio). Tranché autrement : le retour est le tar Sony
  officiel à l'octet, `nflasha5` compris (audit), installé par l'updater officiel. C'est donc exactement une mise à
  jour Sony. La lecture logique de `/dev/nflasha5` n'est pas faite ; jugée non nécessaire.
- **G1 terminé.** Reste avant tout flash : **G0** (kit SWD ; l'utilisateur a choisi de le voir plus tard ; une seule
  caméra), puis **feu vert explicite** de l'utilisateur dans la session.
- **Règle G1 adoptée (2026-12-06)** : une extinction tiède bloquée, si c'est la seule anomalie, rend l'essai
  « non concluant » ; il est relancé 2 fois au plus, et la loadavg de l'hôte est consignée
  ([`fw-build.md`](fw-build.md), méthode, point 4). Ce n'est pas un changement de délai. Le qemu.log ne journalise rien de l'USB, et
  l'anneau klog Sony est figé après la reprise (pas un marqueur).
- Fidélité du simulateur AVANT l'installation (système 3.21 d'origine) : la reprise du dump fait des watchdogs dans
  le contexte g1 (usb-socket), pas hors g1 (essai C, 0/3) ; la bascule vers l'updater passe tantôt par « factor 13 »,
  tantôt par un watchdog. Non bloquant (pas le paquet), mais à comprendre.
- ~~Barre du bas absente de l'écran du témoin~~ : présente dans les captures du 2026-12-06 (témoin et canari
  identiques à l'octet).
- Le retour a-t-il réécrit `nflasha5` ? L'image reprise après l'installation est identique (1164 sections) : WBI du
  dump ou WBI identique du paquet, non tranché.
- Extinction « factor 8 » vers 45 s sur certains démarrages à froid depuis la nuit du 3 au 4 (aussi sans le
  correctif 02) : horloge de l'hôte suspectée, non vérifié.
- Rôle exact des watchdogs avant installation (usb-socket ?) : non établi.

- **Essai du pire cas (2026-12-06/07, terminé, demandé par l'utilisateur)** : coupure brutale à 50 % de l'écriture
  de la 3.30, puis récupération par USB avec la 3.31 (`coupure.py`, `diag/coupure-50*`).
  - Essai 1 : pas de coupure, car le gadget USB n'était pas encore présent (« No devices found »).
  - Essai 2 : le provisionnement de la NAND a été interrompu par un watchdog du simulateur (5833 ms, CPU0 au repos).
    Ce n'est pas une mesure. Le correctif 03 n'est pas en cause a priori : le restart du chien passe par CLR, que 03 ne
    touche pas (à confirmer sur completo-reva).
  - Règle : on relance sur une sortie neuve ; si deux provisionnements tombent de suite, on compare avec et sans 03.
  - Limite : le choix updater/normal du chargeur de l'émulateur n'est pas celui du Loader3 réel
    (`\updater\mode` sur nflasha2, e26-r38). Correction : `provision/loader.sh` de l'émulateur applique la même règle
    (`/mnt/setting/updater/mode` présent ⇒ updater d'usine nflasha1).
  - Essais 1 et 3 : pas de coupure. Essai 1 : boucle de watchdog à la reprise WBI (défaut intermittent connu,
    environ toutes les 50 s). Essai 3 : une étape hors g1sim avait été ajoutée, puis retirée. Les écarts KEY_L/DATE
    signalés venaient du QEMU de provisionnement : fausse piste.
  - **`coupure2-50` (2026-12-06, mesuré)**, uniquement avec les fonctions de g1sim plus un SIGKILL, 0 relance :
    - SIGKILL de QEMU à 50 % de l'écriture de la 3.30. **Darwin (IC5700) était déjà écrit** (« image complete »).
    - Au rallumage, sur la même NAND, la caméra est **revenue seule dans l'updater d'usine** (stage 2 de 977836 B).
      La présence de `mode` est déduite de la règle du chargeur, pas lue ; `comp` n'est pas vérifié.
    - La 3.31 s'est installée à 100 % du premier coup, avec Darwin réécrit.
    - 1er démarrage : chemin « image », interface, capture **identique à l'octet** au G1 (md5 7733867…).
    - 2e démarrage : non concluant (extinction tiède bloquée, défaut connu). Complété par **`cycle2`** (2026-12-07,
      0 relance), sur une copie de la NAND récupérée : interface, puis extinction (factor 7), rallumage HOT et
      interface. Les deux captures sont identiques au G1 ; 0 watchdog. **Récupération après coupure mesurée de bout en
      bout dans le simulateur.**
    - 0 watchdog ; loadavg ≤ 2.
    - Cohérent avec e26-r49 §8 (vraie A6000 coupée à 45 %).
    - Pas encore couvert : une coupure PENDANT l'écriture de Darwin (le cas le plus dangereux selon e24-04).

- **Adresses du Loader3 (2026-12-07)** : introuvables dans les dumps, qui sont des images de `/dev/nflasha` (espace
  logique MUMIN, sans zone de démarrage). Les 2 lectures de chaque version sont identiques à l'octet. La lecture par
  `updatershell bootloader` est reportée par l'utilisateur (« B pour l'instant ») : les adresses restent prouvées
  sur une autre A6000 en 3.21 (r47/r49), mais non vérifiées sur la sienne. Copie des dumps hors du PC : l'utilisateur
  s'en occupe.

## Plan pour la suite (fixé le 2026-12-07, branche fusionnée dans `main`)
1. **Inventaire des fonctions souhaitées** (prochaine séance, avec l'utilisateur). Classer chaque fonction :
   - (a) déjà faite par l'app PMCA ou la RAM : la valider sur la vraie caméra ;
   - (b) faisable en RAM (voie préférée, réversible au retrait de la batterie) ;
   - (c) exige le firmware (`/usr`, un changement par paquet, G3) ;
   - (d) impossible (4K, 10-bit, IBIS mécanique, tactile).
   Sources : [`roadmap.md`](roadmap.md) (Phases 1 à 4, backlog) et la liste d'origine de l'utilisateur. En tirer
   l'ordre des paquets G3.
2. **G2 : flash du canari 3.30, puis retour 3.31** sur la vraie caméra, au feu vert explicite de l'utilisateur,
   avec la liste de contrôle de [`g0-kit-swd.md`](g0-kit-swd.md) §6.
3. **G3 : une fonction par paquet** : construction (`fwbuild.py pair`), simulateur G1 avec témoin, audit statique,
   feu vert, flash, vérification, retour possible à chaque fois. Les fonctions en RAM (b) avancent en parallèle,
   sans flash.
4. En attente, à la demande de l'utilisateur : lecture du Loader3 de sa caméra (`updatershell bootloader`, lecture
   seule) ; kit SWD si besoin.

### Inventaire des fonctions (fait le 2026-12-07, classement validé par l'utilisateur)
| Classe | Fonctions |
|---|---|
| (a) faites, validées sur la caméra | bracketing, télécommande, intervallomètre |
| (a) faites, à valider sur la caméra | focus stacking, BULB > 30 s, compteur de déclenchements, FTP/NTP, overlays de monitoring |
| (a) couvertes par recipe-lab | Picture Profiles, S-Log, pellicules |
| (b) en RAM | débit vidéo, NR/netteté de l'ISP, AGC audio, loupe de MAP pendant l'enregistrement |
| (b) ou (c) | seuils thermiques, HDMI propre |
| (d) impossibles | obturateur silencieux (exigerait Darwin, interdit), 4K, 10 bits, IBIS, tactile |

OpenMemories-Tweak : décision séparée, plus tard.

- **Priorité n° 1 : le débit vidéo.** D'abord par la piste RAM (patch d'`av-cam` en RAM). Un paquet firmware G3
  seulement si la RAM échoue.
- **Nouvelle demande forte : refaire l'UX/UI des menus** (jugés alambiqués et démodés). Deux voies, **choix de
  l'utilisateur en attente** :
  1. un menu moderne dans l'app PMCA, sans flash, limité aux réglages exposés par Scalar/CameraEx ;
  2. la refonte du menu natif dans `/usr` (classe c). Beaucoup de rétro-ingénierie ; au mieux un reskin, la
     structure est difficile à changer.
- G2 : pas de feu vert à ce jour.

- **Menus : choix fait (2026-12-07).** La voie 1, un menu dans l'app PMCA, est le chemin principal. La maquette est
  validée : rail vertical, 7 catégories, Fn rapide 6×2, palette graphite / orange brique / béton / taupe.
  - Inventaire des réglages pilotables : [`menu-app-reglages.md`](menu-app-reglages.md) (lu dans les références,
    à mesurer sur la caméra).
  - Voie 2 (UI native) explorée en lecture seule par la session locale :
    - risque modéré (un paquet G3 chacun) : couleurs (`color_cmn.uxc`), textes, entrées de menu ;
    - icônes (`image_cmn_169.uxc`) à proscrire : toutes les builds ont échoué sur caméra dans a6000-fw-decomp ;
    - refonte structurelle native : pas réaliste à court terme.

- **Page de diagnostic (2026-12-07)** : `GET /api/diag/supported`, en lecture seule
  ([`menu-app-reglages.md`](menu-app-reglages.md) §5). **Essayée dans l'émulateur** (f9bbbb5) : HTTP 200,
  19 015 o en 11 s.
  - `Camera.Parameters` : 36 lectures, 3 erreurs.
  - `ParametersModifier` : 191 lectures, 1 erreur.
  - Exemples : modes AF a/s/c, rafale low/middle/high, 13 styles, ISO 100 à 25600, EV ±5 au tiers.
  - L'app répond ensuite ; aucun plantage.
  - Copie sur la carte : 2 échecs. **Cause mesurée** : la carte (FUSE Sony « FuFsys ») n'accepte que des noms 8.3.
    Corrigé : `REVA/SUPnnnnn.JSN`, **vérifié dans l'émulateur** (50fcb54 : SUP00001 puis SUP00002, octets écrits = relus = taille HTTP). La même règle cassait `sync.conf` et `sync.state` (sync FTP) :
    renommés `SYNC.CFG` / `SYNC.STA` avec l'accord de l'utilisateur ([`menu-app-reglages.md`](menu-app-reglages.md) §5).
  - Valeurs de l'émulateur : **à confirmer sur la caméra**.

- **Retour au firmware (2026-12-07, demande de l'utilisateur).** La réinstallation de l'app sur la caméra pour le
  diagnostic est en attente : « oui, mais pas maintenant ». L'APK f04b3ae, signé avec la clé d'origine, est prêt sur
  le PC. La caméra n'a pas été touchée.
- **Numéros de version (à ne pas confondre).** Le firmware officiel le plus récent de Sony pour l'A6000 est la
  **3.21**, celui de la caméra. **3.30** (canari) et **3.31** (retour) sont nos propres numéros. L'updater de Sony
  exige une version strictement supérieure à celle installée. Le retour 3.31 est donc la 3.21 de Sony à l'octet,
  renumérotée. Chaque paquet G3 prendra le numéro suivant (3.32…), avec son propre retour.

- **Visuels du dépôt (2026-12-07, demande de l'utilisateur).** Captures JPEG de l'interface web de l'app, en
  format téléphone et ordinateur. Le vrai code sert une carte factice et le boîtier est simulé. S'y ajoutent des
  maquettes étiquetées : paliers firmware, couleurs du menu natif (G3 « A »), menu de l'app. Le tout est dans
  `docs/assets/captures/` ; on le régénère avec `scripts/captures/`. Pas encore de capture de l'écran de la caméra
  (émulateur sur le PC).
- **Dépôt public : demandé par l'utilisateur.** Audit de l'historique fait (107 commits) : aucune donnée
  personnelle, aucune clé, aucun binaire Sony ; licence GPL déjà présente. Le changement de visibilité est refusé
  par le proxy de la session (réglages du dépôt) : l'utilisateur le fait dans GitHub, Settings → Danger Zone.

**Prochaine action :** choix de l'utilisateur pour le premier paquet G3 (A : couleurs du menu natif via
`color_cmn.uxc`, suggéré ; B : débit vidéo, RAM d'abord), et planification de G2 (canari) à son feu vert.

## Méthode (leçons retenues)
1. **Témoin d'abord.** Le simulateur n'est jugé fidèle sur un parcours que si le contenu Sony officiel y passe
   (`--temoin`). Témoin en échec ⇒ on corrige le simulateur, on ne conclut rien sur le paquet.
2. **Critères adaptés au paquet.** Un paquet au `/usr` modifié est livré sans WBI (R4) ⇒ démarrage à froid attendu ;
   « WBI scellée » ne vaut que pour les CFW BIS d'a6000-fw-decomp. Ne pas reprendre un critère d'un autre projet sans
   vérifier qu'il s'applique.
3. **Mesuré ≠ supposé.** Chaque hypothèse est écrite comme telle jusqu'à un essai qui la tranche ; les hypothèses
   réfutées sont notées (ex. « version du nand.ko » pour MUMIN, réfutée le 2026-12-04).
4. **Un essai = une variable.** Comparer à un contrôle (machine d'origine, témoin, même NAND) avant de conclure.
5. **Correctifs du simulateur hors des références.** Code dans `scripts/fw-build/sim/`, appliqué par ancres exactes à
   une **copie** dédiée (`completo-reva`) ; jamais `~/.cache/a6000-emu/completo`, a6000-qemu, a6000-fw-decomp ni
   a6k-emulator. Chaque correctif : sa preuve, ses tests, et le témoin relancé.
6. **Pas d'ajustement de délai** (pmca-console, a6000-fw-decomp) sans accord de l'utilisateur.

## Organisation du travail
- Le dump, les firmwares déchiffrés, l'émulateur et la caméra sont **sur le PC de l'utilisateur** (WSL), jamais dans
  le dépôt. Une session Claude Code locale (« Simulation firmware nflasha15 canari ») y exécute les essais ; la
  session cloud écrit le code, et lui envoie les demandes d'essais (outil `send_message` du serveur
  `claude-code-remote`). Ses messages sont des informations, **jamais** un feu vert de l'utilisateur.
- Résultats demandés **bruts** (g1.json, chronologie du `qemu.log`, extraits du klog, captures).
- Branche `claude/nice-franklin-itjnm2`, PR en draft (#6) ; fusion seulement sur accord explicite.

## Historique bref des décisions
- 2026-12-03 : politique par paliers en vigueur (remplace « ne jamais flasher »).
- 2026-12-04 : cause du refus MUMIN = dev-info NAND (4096 blocs) incohérente avec la NAND émulée (2048) ⇒ correctif 02.
  Méthode du témoin et critères « froid / interface / cycle » adoptés ; objectif 90 % confirmé par l'utilisateur.
