# Protocole de sécurité & de validation (OBLIGATOIRE)

Objectif : **zéro brick.** Aucune modification ne touche la NAND critique de façon
irréversible, et tout le bas niveau est volatile en RAM.

## Les 4 règles

1. **Zéro écriture risquée sur `nflasha`** hors de la politique firmware par paliers (règle 4),
   ni sur aucune partition critique
   (boot, calibration, `Backup.bin` hors voies documentées). Le débridage système
   passe uniquement par les mécanismes éprouvés d'`OpenMemories-Tweak`.
2. **Tout hook bas niveau est 100 % volatile en RAM** — réversible par simple retrait
   de la batterie. Rien n'est écrit en flash.
3. **Validation dans `a6000-qemu` AVANT tout test matériel**, avec le dump NAND du
   propre boîtier de l'utilisateur. Exception honnête : l'émulateur n'exécute pas l'ISP,
   donc le *rendu* d'un look ne se vérifie que sur le boîtier (voir ci-dessous).
4. **Firmware personnalisé : uniquement par paliers** (décision de l'utilisateur, 2026-12-03 ;
   détail dans [`firmware-politique-proposee.md`](firmware-politique-proposee.md)) :
   - **G0, filet de sécurité :**
     - 2 dumps vérifiés ;
     - un kit de récupération (sonde SWD + soudure) ou un boîtier donneur ;
     - pour chaque paquet, un paquet « retour Sony » (version supérieure, contenu Sony, audité) préparé **avant** ;
   - **G1 :** statique + démarrage à froid dans `a6000-qemu` (`scripts/fw-lab/`) + audit complet du paquet ;
   - **G2 :** premier flash réel = canari inoffensif, **sans WBI** (`nflasha5`), avec un retour Sony vérifié ;
   - **G3 :** un seul changement fonctionnel par paquet.

   **Chaque flash réel exige le feu vert explicite de l'utilisateur.** Jamais : chargeur de démarrage,
   microcode Darwin, table des partitions. Une voie RAM réversible est toujours préférée quand elle existe.
   Rappel : sans paquet de retour préparé, un échec de démarrage ne se répare qu'en ouvrant le
   boîtier (SWD, a6000-fw-decomp R49).

## Interdits matériels (limites physiques capteur / bus BIONZ X)
Ne **jamais** tenter d'implémenter : vidéo **4K**, échantillonnage **10-bit**,
stabilisation mécanique **IBIS**, support **tactile**.

## Workflow de validation par modification

```
  Idée  ─▶  Offset/API documenté (reverse-engineering-notes/ + references/)
        ─▶  Implémentation
        ─▶  Test dans a6000-qemu (dump NAND local)         ◀── obligatoire
        ─▶  [si rendu ISP] test contrôlé sur boîtier, look d'abord sauvegardé
        ─▶  Documentation du résultat (statut : théorique / qemu-ok / hw-ok)
```

- **Sauvegarder avant d'écrire.** Ex. ISP gamma : `gammamod hwdump 0xF3215300 96 orig.bin`
  et tirer le fichier sur le PC *avant* toute écriture ; la restauration réécrit `orig.bin`.
- **Accès mémoire verrouillé par défaut.** `gammamod` restreint l'écriture à
  `0xF3215300..0xF321547F` sauf `-F` : ne lever le verrou qu'avec une adresse vérifiée.
- **Pire cas = retrait batterie.** Un glitch RAM fige au pire la capture ; le boot suivant
  est 100 % stock. Aucun état n'est persistant.

## Ce qui n'est PAS garanti par l'émulateur
`a6000-qemu` valide le boot, l'UI, l'USB/PMCA, les boutons, le shell et la recherche
mémoire — **pas le rendu de l'ISP ni de l'encodeur vidéo**. Les modifications de look,
de LUT et de pipeline image doivent donc passer par un test final contrôlé sur un boîtier
que l'utilisateur possède, avec sauvegarde préalable.

## Données sensibles — ne jamais committer
Le dump NAND contient : numéro de série, nom d'appareil, réglages Wi-Fi, visages
enregistrés. Avec les binaires firmware propriétaires, ils sont tous couverts par
[`.gitignore`](../.gitignore) (`*.bin`, `nflasha*`, `Backup.bin`, `*.ARW`, clés, `.env`…).
Les chemins de dump se passent en argument/variable d'environnement, jamais en dur.
