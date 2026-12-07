# Architecture (hybrid approach)

RevA6000mp combines two vectors, from the least risky to the deepest:

```
┌──────────────────────────────────────────────────────────────────────┐
│ 1. Android PMCA app  (pmca-app/)          ── Phase 1 + Ph.2 overlays   │
│    Deployed through Sony-PMCA-RE (updatershell). Scalar API            │
│    com.sony.scalar.* (OpenMemories-Framework). Java + native lib       │
│    (ndk-build, NDK r16b), no Gradle. Writes to the settings store.     │
├──────────────────────────────────────────────────────────────────────┤
│ 2. Backup.bin unlocking  (via OpenMemories-Tweak)   ── Phase 1        │
│    Video limit, NTSC/PAL, languages, Wi-Fi + Telnet + ADB. Documented  │
│    and reversible paths. No risky write to nflasha.                    │
├──────────────────────────────────────────────────────────────────────┤
│ 3. RAM memory hooks  (ram-hooks/)         ── Phases 2 & 3             │
│    Volatile injection at boot (/dev/mem, writer patches).              │
│    Video DSP, ISP gamma (SRAM 0xF3215300), encoder, shutter.           │
│    Validated first in a6000-qemu. Battery out = stock.                 │
└──────────────────────────────────────────────────────────────────────┘
          │                                   │
          ▼                                   ▼
   A6000 camera (FW 3.21)    ◀── validation ──  a6000-qemu (local NAND dump)
```

## Target toolchain

| Need | Reference tool |
|---|---|
| PMCA APK build | `ndk-build` (NDK **r16b**), `build-tools` 30.0.3, `android.jar` API 28, JDK. |
| Deployment | `Sony-PMCA-RE` (`pmca-console.py`, updatershell) or `pmca-re-reloaded`. |
| Emulation | `a6000-qemu` (rebuilt QEMU v10.1.0) + the user's NAND dump. |
| System unlocking | `OpenMemories-Tweak`. |
| Camera API | `OpenMemories-Framework` (`com.sony.scalar.hardware.CameraEx`…). |
| RAM injection | `a6000-qemu/mods/look` (`gammamod`, `ispctl.py`, `look.sh`). |

## Design principles
- **Non-destructive by default**: prefer the settings store + RAM over any flash write.
- **Reversibility**: every change has a way back (battery removal, restoring `orig.bin`, APK uninstall).
- **Offset traceability**: every register/address in `reverse-engineering-notes/` cites its source and validation status.
- **Reuse**: build on what exists (`recipe-lab` for the app, `mods/look` for the ISP) rather than starting from scratch.

Scope details: [`roadmap.md`](roadmap.md). Safety rules: [`safety-protocol.md`](safety-protocol.md).
