# Phase 2.1 — Picture Profiles / S-Log : on utilise recipe-lab

**Décision (projet) : RevA6000mp ne réimplémente PAS les Picture Profiles.** Ils sont
déjà traités, complètement et de façon **validée matériellement**, par
**`recipe-lab-sony-pmca`** (voxivoid, GPLv3). On s'appuie dessus, comme pour le
débridage avec OpenMemories-Tweak.

## Rappel de réalité
L'A6000 n'a **pas** de firmware Picture-Profile / S-Log caché à « activer ». La
solution consiste à **écrire** une courbe gamma + une matrice couleur dans l'ISP,
en RAM. recipe-lab a productisé exactement ça.

## Ce que recipe-lab fait déjà (son `IspProfiles` + helper root `rlisp`)
- **Courbes** : S-Log2, S-Log3, ITU709, HLG, **Movie, Still, Cine1-4**, ITU709(800%).
  Pour Movie/Still/Cine, ce sont les **vraies tables du firmware Sony** (extraites de
  l'A6500) — pas des approximations.
- **Gamuts (matrices couleur)** : S-Gamut3, S-Gamut3.Cine, BT.2020.
- **Réglages PP Sony** : black level, black gamma, knee, slope, saturation, phase, contraste.
- **Écriture ISP** aux adresses `0xF3215300` (gamma 96×u32) + `0xF321550C` (matrice 3×3 Q10),
  avec **gel des setters** du boîtier via `/dev/mem` et **réapplication au démarrage**
  (RAM only : retrait batterie = stock, donc réappliqué à chaque boot).
- **Testé sur un A6000 réel** + tests unitaires sans caméra.

C'est un **sur-ensemble** de ce que `com.reva6000mp.isp.GammaTable` faisait (courbe gamma
seule, approximée). D'où la décision de ne pas dupliquer.

## Comment l'utiliser
```bash
scripts/deploy-app.sh -i        # choisir « Recipe Lab » dans la liste PMCA
```
Sur le boîtier : app Recipe Lab → chip **GAMMA** (S-Log2, Cine4…) + GAMUT + réglages PP.
Appliqué en live view, photo et **vidéo** (la gamma ISP est globale). Persistant au boot.

## Place de GammaTable dans RevA6000mp
`com.reva6000mp.isp.GammaTable` **reste** comme **utilitaire autonome** (génération d'une
table gamma 96×u32 sans root, portage octet-identique de `make_hwgamma.py`, utile pour
l'expérimentation et comme base de calcul). Ce **n'est pas** la solution Picture Profile du
projet : pour ça, c'est recipe-lab. `IspInjector`/`isp-gamma-inject.md` restent des outils
bas niveau d'expérimentation (gammamod), le helper **`rlisp`** de recipe-lab étant la
référence productisée (gel des setters + boot).

## Là où RevA6000mp apporte sa valeur (ce que recipe-lab ne fait pas)
Serveur web + sync (Phase 1.3), monitoring live (histogramme/zebra/false-color/waveform/
horizon/guides/peaking, Phase 2.2), intervallomètre/BULB/astro + focus stacking (Phase 1.2),
et la Phase 3 (bitrate/GOP, thermique, audio). C'est là qu'on investit.
