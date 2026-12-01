# Injection de la table gamma ISP (Phase 2.1) — procédure RAM

Relie la **fabrique de table** (`com.reva6000mp.isp.GammaTable`, testée) à
l'**injection matérielle**. Tout est RAM : **retrait batterie = stock**.

> ℹ️ **Pour les Picture Profiles « clés en main », la solution du projet est recipe-lab**
> (helper `rlisp` : gamma + matrice + gel des setters + persistance au boot, testé A6000 —
> voir [`../docs/picture-profiles-phase2.md`](../docs/picture-profiles-phase2.md)). Ce qui
> suit est une procédure **bas niveau d'expérimentation** (gammamod), utile pour tester une
> courbe seule dans `a6000-qemu`, pas la voie productisée.

> ⚠️ À **valider d'abord dans `a6000-qemu`** (dump NAND requis), puis sur un boîtier
> que tu possèdes, **avec sauvegarde préalable**. L'émulateur n'exécute pas l'ISP :
> le *rendu* ne se vérifie que sur le boîtier.

## 1. Fabriquer la table (PC ou boîtier)
```java
int[] t = GammaTable.build(GammaTable.Look.SLOG2, 76.0, GammaTable.Range.LEGAL);
byte[] bin = GammaTable.toBytes(t);   // 96 u32 little-endian = 384 octets
// -> écrire bin dans un fichier slog2.bin
```
(Équivalent PC de référence : `mods/look/make_hwgamma.py slog2`.)

## 2. Sauvegarder l'original (obligatoire)
```sh
gammamod hwdump 0xF3215300 96 /android/hw_orig.bin   # À CONSERVER (tirer aussi sur PC)
```

## 3. Écrire + geler le writer (sinon le boîtier réécrit la courbe à l'événement)
```sh
# écrit une fois puis réécrit pendant 60 s à chaque restauration stock (~50x/s)
gammamod hwwr 0xF3215300 /android/slog2.bin 60000
```
Pour une tenue permanente : geler le writer gamma (patch RAM `bx lr` à PA `0x83b67414`,
voir `reverse-engineering-notes/isp/isp-register-map.md`). Réversible.

## 4. Restaurer
```sh
gammamod hwwr 0xF3215300 /android/hw_orig.bin        # retour stock
# ou simplement : retrait batterie
```

## LUT Rec.709 de prévisualisation (Gamma Display Assist)
Objectif : afficher une image « normale » sur LCD/EVF pendant qu'on filme en S-Log2.
Deux pistes à investiguer dans `a6000-qemu` : (a) appliquer la LUT uniquement sur
l'**overlay d'affichage** (sans toucher le flux enregistré), (b) stage 3D-LUT
`0x17000..0x17800`. Non encore implémenté — `GammaTable.Look.REC709` fournit déjà
la courbe de base côté fabrication.
