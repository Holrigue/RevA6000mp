# Architecture (approche hybride)

RevA6000mp combine deux vecteurs, du moins risqué au plus profond :

```
┌──────────────────────────────────────────────────────────────────────┐
│ 1. App Android PMCA  (pmca-app/)          ── Phase 1 + overlays Ph.2   │
│    Déployée via Sony-PMCA-RE (updatershell). API Scalar                │
│    com.sony.scalar.* (OpenMemories-Framework). Java + lib native       │
│    (ndk-build, NDK r16b), sans Gradle. Écrit dans le settings store.   │
├──────────────────────────────────────────────────────────────────────┤
│ 2. Débridage Backup.bin  (via OpenMemories-Tweak)   ── Phase 1        │
│    Limite vidéo, NTSC/PAL, langues, Wi-Fi + Telnet + ADB. Voies        │
│    documentées et réversibles. Pas d'écriture risquée sur nflasha.     │
├──────────────────────────────────────────────────────────────────────┤
│ 3. Hooks mémoire RAM  (ram-hooks/)        ── Phases 2 & 3             │
│    Injection volatile au démarrage (/dev/mem, patch de writers).       │
│    DSP vidéo, ISP gamma (SRAM 0xF3215300), encodeur, obturateur.       │
│    Validé d'abord dans a6000-qemu. Retrait batterie = stock.           │
└──────────────────────────────────────────────────────────────────────┘
          │                                   │
          ▼                                   ▼
   Boîtier A6000 (FW 3.21)   ◀── validation ──  a6000-qemu (dump NAND local)
```

## Chaîne d'outils cible

| Besoin | Outil de référence |
|---|---|
| Build APK PMCA | `ndk-build` (NDK **r16b**), `build-tools` 30.0.3, `android.jar` API 28, JDK. |
| Déploiement | `Sony-PMCA-RE` (`pmca-console.py`, updatershell) ou `pmca-re-reloaded`. |
| Émulation | `a6000-qemu` (QEMU v10.1.0 reconstruit) + dump NAND de l'utilisateur. |
| Débridage système | `OpenMemories-Tweak`. |
| API caméra | `OpenMemories-Framework` (`com.sony.scalar.hardware.CameraEx`…). |
| Injection RAM | `a6000-qemu/mods/look` (`gammamod`, `ispctl.py`, `look.sh`). |

## Principes de conception
- **Non destructif par défaut** : préférer settings store + RAM à toute écriture flash.
- **Réversibilité** : chaque modification a un chemin de retour (retrait batterie, restore `orig.bin`, désinstallation APK).
- **Traçabilité des offsets** : tout registre/adresse dans `reverse-engineering-notes/` cite sa source et son statut de validation.
- **Réutilisation** : s'appuyer sur l'existant (`recipe-lab` pour l'app, `mods/look` pour l'ISP) plutôt que repartir de zéro.

Détails du périmètre : [`roadmap.md`](roadmap.md). Règles de sûreté : [`safety-protocol.md`](safety-protocol.md).
