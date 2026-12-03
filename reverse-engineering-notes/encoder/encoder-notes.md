# Encodeur vidéo (Phase 3.1) — notes RE & tension de sécurité

Statut : **[S]** RE statique (sony-a6000-re) · **[?]** hypothèse. Non vérifié par nous.

## Où vit l'encodeur
D'après `sony-a6000-re` (`docs/en/06-av-dsp-scenario.md`), les codecs AV de l'A6000
sont des **fichiers dans `/usr` = partition `nflasha15`** :
- `sabin/` : 44 programmes DSP « SA DSP » + 24 tables de données (PSF, coefficients…).
- `scenario/` : 35 plug-ins `.so` qui pilotent les opérations AV.
- La **famille AVC = 3 encodeurs + 2 décodeurs** (classe `0x010083`, noms `SA_ZM_AVCEP/AVCEQ…`).
- Question ouverte (`docs/en/10-open-questions.md`) : **quelle variante AVC** l'A6000
  utilise (`performance` / `quality`), les autres étant peut-être mortes. **[?]**

## ⚠️ Tension avec les règles de sécurité du projet
Ces encodeurs/tables sont **en flash** (`nflasha15`), remplaçables uniquement par
**reflash de partition**. Or `CLAUDE.md` impose **zéro écriture risquée sur `nflasha`**
et **tout hook bas niveau volatile en RAM**. Donc :

> **Augmenter le bitrate en remplaçant les programmes/tables DSP = écriture flash
> `nflasha15`, hors du périmètre sûr du projet (risque de brick).**

## Ce qu'il faut investiguer (quand le dump sera là, dans `a6000-qemu`)
1. Existe-t-il une **table d'allocation de débit / paramètres rate-control en RAM**
   (DDR) que l'encodeur lit à chaud, modifiable sans toucher la flash ? Si oui →
   candidat RAM-only conforme. Si non → la Phase 3.1 (80-100 Mbps) **sort du périmètre
   RAM-only** et doit être soit abandonnée, soit explicitement re-cadrée avec l'accord
   de l'utilisateur (et jamais sur `nflasha` sans sauvegarde + CRC).
2. **Rappel factuel** (à confirmer) : le maximum natif A6000 est **AVCHD ~28 Mbps**,
   pas XAVC S 50 Mbps (qui arrive avec l'A6300). La cible « 50→80-100 » du brief
   correspond à un A6300.
3. Structure GOP / All-Intra : probablement des paramètres du scénario `.so` AVC —
   même tension flash.

## Source & crédit
`RafalB82/sony-a6000-re` (`docs/en/06`, `09`, `10`). Non vérifié sur boîtier par nous.

## Mise à jour 2026-12-03 — piste « débit par patch RAM » (lecture seule, session locale)
Statut : **[S]** constat statique sur l'`av-cam.bin` 3.21 local de l'utilisateur (jamais versionné) ·
**[?]** interprétation. Rien de vérifié sur le boîtier ni dans l'émulateur.

- Les **constantes de débit présentes dans `/usr` sont seulement de l'affichage (UI)**. Les modifier ne
  change pas l'encodeur.
- Le paramétrage H.264 est dans **`av-cam.bin`** (`nflasha3`, chargé en RAM à PA `0x83541000`) :
  `ExCodecEncMp4::SetSeqPrmMp4Core`, `BeginEncPrmMp4Core`, `SetParamActEncMp4Core`, `GetFixQpVal`.
  Les fonctions de l'encodeur sont vers **VA `0x43612000–0x43614700`**, d'après les chaînes.
- Un littéral **`28000000` est à `0x43614654`**, près de `SetSeqPrmMp4Core` / `BeginEncPrmMp4Core`.
  **[?]** Il pourrait s'agir du plafond AVCHD de 28 Mb/s (le maximum natif de l'A6000, voir plus haut),
  donc d'un candidat de patch RAM. Ni ses lecteurs ni son usage n'ont été analysés.
- Prochaines étapes, quand la piste reprendra :
  1. Trouver les références au littéral (`ldr rX, =0x01AB3F00`), voir s'il sert de borne ou de
     valeur, et chercher la table des débits par mode (MP4 12M/6M, AVCHD 17/24/28M).
  2. Confirmer la correspondance VA → PA de la copie RAM d'`av-cam`.
  3. Patch RAM volatile avec garde-fou de signature, sur le modèle de recipe-lab. Le résultat ne se
     vérifie **que sur le boîtier** : l'émulateur n'a pas d'encodeur.
  4. Attention : le débit réel est aussi limité par le matériel (MCAVC) et la carte SD. Un plafond
     relevé ne garantit pas un flux valide.
- Cette piste est **en pause**. La session locale a arrêté le désassemblage et ne le reprendra pas de
  son côté.
