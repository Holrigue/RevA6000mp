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

## Bracketing étendu (HDR) — backlog #6

Le bracketing natif de l'A6000 se limite à 3 images (3 EV au plus). RevA6000mp prend
**3 à 15 images** (nombre impair), centrées sur la vitesse réglée, avec un écart libre de
**1/3 à 3 EV**, dans l'ordre choisi : centre d'abord (0, −, +…), sombre → clair ou clair → sombre.

- **Mode M** : seule la vitesse varie ; diaphragme et ISO restent fixes (profondeur de champ et
  bruit identiques, idéal pour la fusion HDR).
- **Pilotage** : le Scalar API n'a pas de setter de vitesse. `ShutterStepper` envoie
  `CameraEx.adjustShutterSpeed(±1)` (un cran = 1/3 EV) et relit `getShutterSpeed()` après chaque
  cran, comme RemoteShutter d'a6000-fw-decomp, **validé sur A6000** (journal de tests T025). Le
  sens d'un cran est appris au premier mouvement. Si la vitesse ne bouge pas (pas en mode M),
  arrêt avec un message clair.
- **Sécurité** : plan vérifié **avant** la première image (bornes 1/4000 … 30 s, message expliquant
  quoi changer) ; une erreur en cours de série l'**arrête** (une image mal exposée fausserait la
  fusion) ; la vitesse d'origine est **toujours** rétablie. Rien n'est écrit hors de la carte :
  uniquement les réglages normaux du boîtier, comme avec la molette.
- **Au-delà de 30 s** (BULB) : volontairement refusé pour l'instant (non validé pour cet usage).
- **État** : cœur testé hors boîtier (faux boîtier aux deux sens de cran, blocage, restauration) ;
  **validé sur le vrai A6000** (2026-12-03, RAW+JPEG, mode M) : 5 images en ≈ 29 s (≈ 6 s d'une
  image à l'autre), expositions différentes, 5 paires ARW+JPG, vitesse d'origine rétablie (vérifié à l'écran). Lancé depuis la télécommande web.
  Le journal (`/api/log`) trace la vitesse lue au départ, chaque cran et la relecture finale.

## Télécommande dans le navigateur — backlog #1

Depuis la galerie, lien **Télécommande** (`/remote`, même PIN). Sur le téléphone :
- **Photo** : un déclenchement avec les réglages du boîtier (≈ 2–3 s jusqu'au retour, mesuré sur
  le vrai A6000 en RAW+JPEG comme en JPEG ; rarement plus long à la première prise d'une session).
- **Intervallomètre** : nombre d'images, intervalle (≥ 1 s), délai de départ. À la vitesse réglée
  sur le boîtier ; le BULB (> 30 s) n'est pas proposé à distance tant qu'il n'est pas validé.
- **Focus stacking** : nombre d'images, pas de MAP, sens (MF, MAP faite sur le plan de départ).
- **Bracketing étendu** : 3 à 15 images, écart 1/3 à 3 EV, ordre (voir plus haut).
- **Arrêter la série** à tout moment (effet entre deux images ; la vitesse d'origine est rétablie).

**Prérequis sur le boîtier (vérifiés par l'app, qui refuse sinon, sans changer le réglage) :**
qualité **RAW+JPEG ou JPEG** — en **RAW seul**, un déclenchement par une app fait **redémarrer**
l'A6000 (recipe-lab, issue #100 ; reproduit sur le boîtier de l'utilisateur) — et mode d'entraînement
**vue par vue** (en Continu, un déclenchement donne une rafale).

Une seule série à la fois ; les paramètres sont vérifiés **avant** le premier déclenchement (message
clair sinon). Les commandes exigent la session PIN et refusent une requête venant d'une autre page
(origine différente).

Glue boîtier (`CameraExCapture`) calquée sur **RemoteShutter** d'a6000-fw-decomp, exécuté sur un
vrai A6000 : `CameraEx.open` (réessayé), `Camera.takePicture` sans preview, libération après chaque
série. **Validé sur le vrai A6000** (2026-12-03) : Photo, intervallomètre (3 × 5 s, écart mesuré
5,0 s), bracketing, refus en RAW seul ; les photos sont bien enregistrées dans DCIM par le boîtier.
Intervalle minimal pratique en RAW+JPEG : ≈ 5–6 s. **Reste à valider** : `shiftFocusPosition`
(focus stacking) et les longues séries. L'**extinction automatique** du boîtier (1 min par défaut)
ferme l'app et arrête le serveur environ une minute sans activité. Deux parades (accord utilisateur,
2026-12-03) : l'app **coupe l'extinction auto pendant une série** et la rétablit à la fin (annonce
`APO/NO` puis `APO/NORMAL`, comme recipe-lab ; tracé dans `/api/log`, **à valider sur le boîtier**) ;
entre deux séries, régler un délai plus long dans les menus Sony pour une longue séance.
