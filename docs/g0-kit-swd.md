# G0 : kit SWD de récupération et liste de contrôle avant flash

> Guide préparé le 2026-12-06 pour le premier flash réel (G2, canari 3.30). L'utilisateur n'a **qu'une caméra** :
> ce kit est son seul filet si un paquet s'installe mais que la caméra ne démarre plus. Source : rapports
> d'a6000-fw-decomp `docs/capture/e26-r46` (procédure physique), `r47` (premier contact), `r48` (plan) et `r49`
> (récupération réussie d'une vraie A6000, 2026-11-03). Ce guide résume, il ne remplace pas ces rapports : les
> relire avant toute intervention.

## 1. À quoi sert le kit
- **Le problème.** Si un paquet s'installe mais que la caméra ne démarre plus (LED d'erreur), il n'y a **aucun
  recours par bouton ni par USB**. Le Loader3 de Sony ne démarre l'updater d'usine (`nflasha1`) que s'il trouve un
  fichier `\updater\mode`.
- **La solution prouvée (r49).** Par le port de débogage SWD du processeur (BIONZ X), on arrête le Loader3 au moment
  où il cherche ce fichier, et on force la réponse « présent » (registre `r0 = 0`, deux fois). L'updater d'usine
  démarre alors et attend un firmware par USB. On installe le **paquet de retour Sony**. **Rien n'est écrit à la
  main dans la NAND** : c'est l'updater de Sony qui écrit.
- Ce chemin a ramené une A6000 bloquée (paquet 3.25 défectueux) au firmware 3.26 officiel. La caméra a ensuite
  démarré normalement.

## 2. Liste d'achats (environ 40 à 120 €)
| # | Matériel | Remarque |
|---|---|---|
| 1 | **Sonde SWD** : RP2040 Zero ou Raspberry Pi Pico avec le firmware `debugprobe` (CMSIS-DAP) | Celle de r49 : RP2040 Zero, `debugprobe-zero` v2.3.0. Elle travaille en 3,3 V fixe : valable seulement si les pastilles mesurent 3,0 à 3,3 V (r49 : 3,09 V). Une J-Link EDU Mini, qui s'adapte à la tension, est plus sûre mais plus chère |
| 2 | Multimètre (continuité, 20 V continu) | Indispensable |
| 3 | Fer à souder à température réglable, panne fine (≤ 0,5 mm) ; étain 0,3 à 0,5 mm avec flux | |
| 4 | Fil de cuivre émaillé 0,1 à 0,2 mm (wrapping 30 à 38 AWG) | Fils vers les pastilles |
| 5 | Pinces fines antistatiques | |
| 6 | Loupe de bijoutier 10× ou microscope USB | Très recommandé : les pastilles sont minuscules (0402/0603) |
| 7 | Flux en gel, tresse à dessouder | |
| 8 | Tournevis de précision Phillips 00 et 000, spatule en plastique | Ouvrir la caméra |
| 9 | Batterie NP-FW50 chargée (ou alimentation 3,8 à 4,2 V limitée à 1 A) | |
| 10 | Tapis et bracelet antistatiques | |
| 11 | Ruban Kapton, petits sachets étiquetés | Vis par zone, fixation des fils |
| 12 | Côté PC : OpenOCD 0.12.0 (gratuit) | Vérifier que la sonde est reconnue **avant** de toucher la caméra |

Facultatif : un analyseur logique 8 canaux bon marché, utile seulement si le SWD ne répond pas.

## 3. Ce qu'il faut savoir faire (ou faire faire)
- Ouvrir la caméra en suivant le manuel de service, ranger les vis par zone et débrancher les nappes sans tirer.
- **Micro-soudure** : souder 3 fils émaillés.
  - Côté BIONZ de **R4911** (SWCLK) ;
  - côté BIONZ de **R4912** (SWDIO) ;
  - une masse.
  R4911 et R4912 ne sont pas montées, tout comme le connecteur CN4906 : on soude sur leurs pastilles vides
  (option « 5a » de r46).
- Si ce n'est pas dans tes cordes, un **atelier de réparation électronique** ou un **fablab** peut faire la soudure.
  On fait ensuite la partie logicielle ensemble.
- Recommandé dès maintenant : **s'exercer** à souder du fil émaillé sur une vieille carte électronique.

## 4. Quand s'en servir
**Seulement si** le flash d'un paquet se termine (ou s'interrompt) et que la caméra ne démarre plus : LED d'erreur,
écran noir, aucune réaction au démarrage normal. **On n'ouvre pas la caméra par précaution.**

Avant de sortir le fer à souder, essayer dans l'ordre :
1. Retirer la batterie 10 s, la remettre, rallumer.
2. Si la caméra se présente en mode updater sur USB (`054c:03e2`), installer directement le paquet de retour
   (`pmca-console firmware -f retour-3.31/…`) : pas besoin de SWD.
3. En cas d'erreur `0x1063` (NG de Darwin) pendant une installation : éteindre, rallumer, réessayer une fois (r49 §8 :
   le second essai a réussi).

## 5. Récupération par SWD : les étapes (résumé de r46 à r49)
Chaque étape a son critère d'arrêt : s'il n'est pas rempli, **on s'arrête et on en parle**.

1. **Préparation, caméra fermée.**
   - Paquet de retour prêt et audité : `retour-3.31` (le tar Sony à l'octet, voir `ETAT.md`).
   - Sonde reconnue par OpenOCD.
   - Script `references/a6000-fw-decomp/analysis/e26-recovery/r48_updater_swd.cfg` relu, dans sa version corrigée
     pour le démarrage unique (r49 §7.1).
2. **Vérifier les adresses sur NOTRE caméra (à faire avant tout, sur le dump).** Le script s'arrête à des adresses
   du Loader3 de Sony :
   - entrée `0xc01f0000` ;
   - « chk updater » `0xc01f15c0` ;
   - choix du BootMode `0xc01f1e16` ;
   - entrée de l'updater `0xc01f1378`.
   r47 a montré que ce Loader3 est identique à l'octet au `bootloader.bin` d'un dump d'updater. **À confirmer** pour
   le dump de l'utilisateur : comparer son chargeur à celui de r47 avant de faire confiance à ces adresses.
   *Non vérifié à ce jour.* Les dumps de l'utilisateur (images de `/dev/nflasha`, espace logique MUMIN) ne
   contiennent pas le Loader3 (vérifié le 2026-12-07). Voie possible, en lecture seule : `pmca-console updatershell`,
   puis la commande `bootloader` (BLDR) ; comparer au sha256 de référence
   `eb420385120f2cd7c9b071f67ce5808721b7de44fb78e2884a856e3c438a327f` (`analysis/camera-dumps/updater-20261020-175427`).
   Reportée par l'utilisateur le 2026-12-07 (choix « B pour l'instant »).
3. **Ouvrir et photographier**, batterie retirée depuis 5 min. Repérer R4911, R4912 et une masse (schéma : pages 50
   et 51 du manuel de service).
4. **Mesures, caméra éteinte** : pas de court-circuit entre les pastilles et la masse ; continuité de la masse.
5. **Mesures, caméra allumée, sonde débranchée** : les pastilles doivent mesurer **3,0 à 3,3 V**. Si c'est 1,8 V ou
   autre chose, **ne pas** brancher une sonde 3,3 V.
6. **Souder** les 3 fils (≤ 15 cm), les fixer au Kapton, puis revérifier l'absence de court-circuit.
7. **Premier contact** à 100 kHz : `DPIDR = 0x3ba02477` attendu (r47). Brancher la masse d'abord.
8. **Forcer l'updater** (r49 §7.2) :
   1. Batterie retirée, puis remise avec l'interrupteur sur OFF.
   2. Lancer le script, puis allumer **avec l'interrupteur**.
   3. Le script force `r0 = 0` aux deux appels de « chk updater ».
   4. Attendu : le message « actualizador en marcha » (updater en marche).
9. **Installer le retour** : `pmca-console firmware -f <retour-3.31>/firmware_packed.dat`, jusqu'à « 100 % » et
   « Done ».
10. **Vérifier** : batterie retirée 10 s, démarrage normal sans OpenOCD. Attendu : mode Mass Storage, et une version
    au moins égale à celle du retour.
11. **Refermer** : dessouder les fils, nettoyer au flux, remonter dans l'ordre inverse.

Pièges notés dans r49 §3 et §11 :
- les alias `sp`/`lr` d'OpenOCD trompent : lire `sp_svc`/`lr_svc` ;
- jamais deux OpenOCD à la fois ;
- pas de `kill -9` en pleine transaction ;
- un point d'arrêt se réarme seulement après un `step`.

## 6. Liste de contrôle avant le flash du canari (G2)
- [ ] 2 dumps vérifiés, conservés **hors du PC** (disque externe) ✅ dumps faits (2 lectures identiques par version) ; copie externe : l'utilisateur s'en occupe
- [ ] G1 terminé : simulateur (témoin, canari, retour) et audit statique ✅ 2026-12-06 (`ETAT.md`)
- [ ] Paquet de retour 3.31 prêt, audité, à portée de main **avant** le flash ✅ construit et audité
- [ ] Kit SWD acheté, sonde testée avec OpenOCD (sans la caméra), **ou** atelier de soudure repéré
- [ ] Adresses du Loader3 confirmées sur la caméra de l'utilisateur (§5, étape 2) — reporté par l'utilisateur ; les dumps ne contiennent pas le Loader3
- [ ] Batterie chargée ; caméra sans carte SD ; câble USB fiable branché directement (sans concentrateur)
- [ ] **Feu vert explicite de l'utilisateur, dans la session**, pour CE flash

Après le flash du canari, G2 n'est réussi que si **le canari démarre ET le retour Sony s'installe** sur la caméra.

## 7. Rappels de sécurité
- Interdits à jamais : chargeur de démarrage, microcode Darwin, table des partitions, updater d'usine.
- Un seul changement par paquet ; versions strictement croissantes : le retour (3.31) doit être supérieur au canari
  (3.30).
- Rien de ce qui touche à la caméra ne va dans le dépôt : dumps, copies de RAM lues par SWD, firmwares déchiffrés.
