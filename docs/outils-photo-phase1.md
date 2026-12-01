# Phase 1.2 — Outils photo

## Simulations de pellicule → recipe-lab (pas de duplication)
Les recettes colorimétriques (courbes, WB, contraste, saturation, sauvegarde,
export/import **QR**) sont déjà traitées de façon complète par
**`recipe-lab-sony-pmca`** (voxivoid, GPLv3 — 76 recettes, Studio, QR). Comme pour
le débridage, RevA6000mp **recommande recipe-lab** plutôt que de réimplémenter, et
concentre son `pmca-app` sur ce que recipe-lab ne fait pas : **intervallomètre /
astro / BULB** et **focus stacking**.

Installation de recipe-lab : `scripts/deploy-app.sh -i` (liste PMCA) ou son APK.

## Intervallomètre · poses BULB >30 s · séries astro
Cœur : `com.reva6000mp.photo` (Java pur, **testé**). L'exécution réelle passe par
l'API Scalar `CameraEx` via l'adaptateur `CameraExCapture` (glue Android, **à valider
dans `a6000-qemu` puis sur boîtier**).

- `IntervalPlan` : suite de **phases**, chacune = N images d'un `FrameType`
  (LIGHT/DARK/BIAS/FLAT), avec pose (BULB si > 0) et cadence. Calcule le planning
  horodaté, la durée totale, et **avertit** si la cadence est plus courte que
  pose + stabilisation (elle est alors relevée).
- `Sequencer` : exécute le plan contre un `Capture`, en tenant la cadence par
  rapport au début (dérive minimale) ; une image ratée n'arrête pas la série.
- BULB : `CameraExCapture.bulb(ms)` = `startDirectShutter()` → attente → `stopDirectShutter(cb)`
  (attend la fin), permettant les poses > 30 s **sans télécommande**.

Exemple (astro : 3 LIGHT de 120 s toutes les 125 s, puis 5 DARK de 120 s) :
```java
List<IntervalPlan.Phase> phases = new ArrayList<IntervalPlan.Phase>();
phases.add(new IntervalPlan.Phase(FrameType.LIGHT, 3, 120.0, 125000));
phases.add(new IntervalPlan.Phase(FrameType.DARK,  5, 120.0, 125000));
IntervalPlan plan = new IntervalPlan(phases, /*startDelay*/ 2000, /*settle*/ 1000);
new Sequencer().run(plan, new CameraExCapture(camera), Sequencer.SYSTEM_SLEEPER, listener);
```

## Focus stacking
- `FocusStackPlan` : N images, pas de MAP relatif (`stepSize`), sens (+1/−1).
  Produit les décalages à appliquer **entre** les prises et la course totale.
- `Sequencer.run(FocusStackPlan, …)` : prend l'image, puis décale la MAP via
  `CameraEx.shiftFocusPosition(steps)` (API vérifiée), avec stabilisation.

```java
FocusStackPlan plan = new FocusStackPlan(/*frames*/ 20, /*step*/ 8, /*dir*/ +1, /*settle*/ 300);
new Sequencer().run(plan, new CameraExCapture(camera), Sequencer.SYSTEM_SLEEPER, listener);
```

## Statut & validation
- ✅ Cœurs `IntervalPlan`, `FocusStackPlan`, `Sequencer` : implémentés et **testés**
  (`pmca-app/tests`, séquenceur piloté par un faux `Capture`).
- 🟡 `CameraExCapture` (déclenchement réel) : **à valider** dans `a6000-qemu` (dump
  NAND requis) puis par un test contrôlé sur boîtier. Correspondance d'API tracée
  depuis les stubs d'`OpenMemories-Framework` (`burstableTakePicture`,
  `startDirectShutter`/`stopDirectShutter`, `shiftFocusPosition`).
- ⬜ UI de réglage sur le boîtier (saisie des paramètres, boutons) : à câbler
  (le mapping boutons est documenté dans `a6000-qemu`).
