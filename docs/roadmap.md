# Roadmap & cahier des charges

Classé par priorité et faisabilité. Les notes « 🔎 Réalité » intègrent ce qui a été
extrait des dépôts de référence (voir [`references.md`](references.md)) et peuvent
reformuler un objectif du brief pour rester honnête sur ce qui est faisable.

Statuts : ⬜ à faire · 🟡 en cours · ✅ fait · ⛔ bloqué/infaisable.

---

## PHASE 1 — Faisabilité très élevée (priorité critique)
*API Scalar / Android PMCA + `Backup.bin`, sans modifier le binaire firmware.*

### 1.1 Débridage système de base ✅ (documenté + outillé)
- Suppression de la limite d'enregistrement vidéo 29 min 59 s.
- Désactivation de l'avertissement NTSC/PAL au démarrage.
- Déblocage de toutes les langues + accès développeur permanent (ADB / Telnet Wi-Fi).
- 🔎 Réalité : couvert par `OpenMemories-Tweak`. On s'appuie dessus (pas de
  réécriture `Backup.bin`). Guide + déploiement : [`debridage-phase1.md`](debridage-phase1.md)
  et `scripts/deploy-app.sh -i`. Ce guide décrit aussi le `dd` de `nflasha` pour
  alimenter `a6000-qemu`.

### 1.2 Photographie — outils créatifs & automatisation (app PMCA) 🟡
- **Simulations de pellicule** : 🔎 déjà complet dans `recipe-lab` (76 recettes, QR) →
  **on recommande recipe-lab**, pas de duplication. Détails : [`outils-photo-phase1.md`](outils-photo-phase1.md).
- ✅ **Intervallomètre & astro** : `IntervalPlan` + `Sequencer` (phases Lights/Darks/Bias,
  poses BULB > 30 s via `startDirectShutter`/`stopDirectShutter`), cœur Java pur **testé**.
- ✅ **Focus stacking** : `FocusStackPlan` + `Sequencer` (pas MAP via `shiftFocusPosition`),
  **testé**. 🟡 Glue `CameraExCapture` (déclenchement réel) : **à valider dans `a6000-qemu`**.
  UI de réglage sur boîtier : à câbler.

### 1.3 Connectivité & flux moderne 🟡
- ✅ **Serveur web embarqué** (HTTP léger) : parcours/téléchargement RAW `.ARW` + JPEG en Wi-Fi.
  Implémenté dans `pmca-app` (`com.reva6000mp.web`), cœur Java pur testé hors boîtier.
- 🟡 **Sync auto** : client **FTP** léger + sync horloge **NTP** faits et testés
  (`com.reva6000mp.sync`, opt-in via `REVA/sync.conf`). **SMB différé** (interface `Uploader`
  prête). Réglage effectif de l'heure boîtier (root/Scalar) : à câbler.

---

## PHASE 2 — Faisabilité élevée (priorité haute)
*Pipeline couleur & monitoring UI.*

### 2.1 Look / courbes gamma log (ex-« Picture Profiles cachés ») 🟡 (étude)
- 🔎 **Réalité importante** : l'A6000 n'a **pas** de firmware Picture-Profile / S-Log caché
  (source `recipe-lab`, `mods/look`). Objectif reformulé : **baker un look / une courbe gamma
  type S-Log2 dans le chemin develop de base**, injecté en RAM, pas des profils sélectionnables.
- Cible vérifiée : ISP gamma SRAM `PA 0xF3215300` (96×u32) + matrice `0xF321550C`. Outils :
  `mods/look/make_hwgamma.py`, `gammamod`, `look.sh`.
- **LUT de prévisualisation (Gamma Display Assist)** : appliquer une LUT Rec.709 sur l'overlay
  LCD/EVF — à investiguer (l'overlay d'affichage, pas le flux enregistré).

### 2.2 Outils d'exposition & cadrage (overlay graphique) ⬜
- Monitoring en REC : histogramme temps réel, zebras personnalisables, False Colors, Waveform léger.
- Aides MAP : loupe utilisable **pendant** l'enregistrement + Focus Peaking avancé.
- Guides cinéma : horizon virtuel (capteurs internes), grilles 2.39:1 / 1.85:1 / 9:16, desqueeze 1.33x / 1.5x.

---

## PHASE 3 — Faisabilité moyenne (priorité secondaire)
*Hooks RAM & paramètres encodeur. Validation `a6000-qemu` d'abord.*

### 3.1 Qualité d'image & codec (H.264 / XAVC S) ⬜
- Bitrate 50 → **80–100 Mbps** en 1080p (patch tables d'allocation encodeur).
- GOP court (quasi All-Intra), désactivation NR / netteté artificielle dans l'ISP.
- 🔎 À localiser dans `RafalB82/sony-a6000-re` (registres DSP) puis valider en RAM sous QEMU.

### 3.2 Obturateur électronique silencieux ⬜
- Lecture électronique du capteur, isolé en RAM pour tester le rolling shutter.
- 🔎 Offsets depuis `nicolvus/a6000-fw-decomp` — **RAM uniquement, jamais flashé**.

### 3.3 Ergonomie & thermique ⬜
- Relèvement sécurisé des seuils d'alerte thermique.
- Gain audio manuel (AGC off) + vumètre précis.
- Enregistrement simultané SD + sortie HDMI propre (OSD off sur HDMI, on sur LCD).

---

## PHASE 4 — Faisabilité faible / expérimentale (priorité basse)
*Refonte UI système.*

### 4.1 Refonte des menus ⬜
- Lanceur alternatif (UI verticale type A6700 / A7 IV) ou menu `Fn` entièrement remappable.
- 🔎 Mapping boutons documenté dans `a6000-qemu` (table `input.ko` du `Backup.bin`).

---

## Dépendances transverses
- **Dump NAND de l'utilisateur** requis pour `a6000-qemu` (Phases 2-4) — jamais committé.
- **Chaîne Android** (NDK r16b, etc.) requise pour `pmca-app` (Phases 1-2).
- Voir [`architecture.md`](architecture.md) et [`safety-protocol.md`](safety-protocol.md).
