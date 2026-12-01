# Obturateur électronique silencieux (Phase 3.2) — notes RE & faisabilité

Statut : **[S]** RE statique / tests tiers (sony-a6000-re ↔ nicolvus/a6000-fw-decomp).
Confirmé sur matériel par les auteurs tiers, **pas par nous**.

## Le fait central : ce n'est PAS un patch RAM BIONZ
D'après `sony-a6000-re` (`docs/en/13-darwin-shutter-patch.md`), l'obturateur silencieux
qui marche sur un A6000 réel tient à **2 octets dans le firmware du MCU « Darwin »**
(IC5700, Fujitsu FM3 Cortex-M3) qui gère alimentation/miroir/obturateur — **pas** dans
le BIONZ. Et le doc est explicite :

> **« there is no volatile shortcut »** — la cellule de config `0x20000050` n'a **aucun
> writer runtime** ; on doit patcher le code Darwin (flash MCU) ou envoyer un bloc
> `InitCom` complet.

## Il existe bien une route qui marche, mais lourde
`docs/en/14-efcs-selector.md` : un sélecteur EFCS/Électronique a été fait (nicolvus),
**l'obturateur électronique fonctionne à partir du firmware 3.30** (2026-11-04), via
redirection du constructeur *send* `0x438d0064` + réutilisation du réglage EFCS
(`+0x210` du bloc `0x43edf684` : 0=EFCS, 1=électronique). Mais ça combine **code BIONZ +
patch firmware Darwin**, avec des défauts réels :
- EFCS **sort noir dès 1/1000** même en stock (corrigé par une table de calibration en NVRAM).
- Spec réelle (`docs/en/15`) : **pas de rideau arrière, lecture ~7 ms fixe** (rolling
  shutter), OK sujet statique / vitesses modérées.

## ⚠️ Conclusion de faisabilité pour RevA6000mp
- Nos contraintes : **RAM-only, zéro flash `nflasha`, firmware 3.21**.
- La route qui marche : **patch firmware (Darwin + BIONZ), cible 3.30**, non volatile.
- Donc **l'obturateur silencieux est INFAISABLE dans notre périmètre sûr** (il faut
  écrire de la flash / patcher un MCU, et c'est démontré sur 3.30 pas 3.21).
- **Reclassement : faisabilité « faible/expérimentale »**, pas « moyenne ». À ne pas
  tenter en l'état. Au mieux : étudier dans `a6000-qemu` le *chemin de capture* (R54,
  sélecteur `0x4099`) pour documenter, sans rien flasher.

## Source & crédit
`RafalB82/sony-a6000-re` (`docs/en/13`, `14`, `15`) synthétisant
`nicolvus/a6000-fw-decomp` (rapports E25*, R52–R57, R66–R68, R84–R87). **Ne jamais
flasher leurs images** (règle projet) — offsets pour étude uniquement.
