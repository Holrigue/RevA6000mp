# ISP (CamCore « CC ») — carte des registres utiles aux looks (A6000 FW 3.21)

Notes **distillées** des références (voir *Sources & crédits* en bas). Statut :
**[V]** vérifié sur boîtier réel · **[S]** RE statique d'av-cam 3.21 · **[?]** hypothèse.

> Tout est **RAM/registre uniquement** : retrait batterie = stock, rien en flash.
> À manipuler via `a6000-qemu/mods/look/gammamod` (`-F hwrd|hwdump|hwwr`) sur
> `/dev/mem`, et à **valider dans `a6000-qemu` puis boîtier** (protocole de sécurité).

## Accès
- Bloc CamCore CC = PA **`0xF3200000`** (BIONZ X, CXD90014). **[V]**
- Depuis Linux : `/dev/mem` + `mmap`, accès 32 bits, une page 4 KiB par appel.
  Sans `-F`, seule la table gamma est accessible (verrou `0xF3215300..0xF321547F`). **[V]**
- Les écritures prennent effet **immédiatement** sur le pipeline live. Le boîtier
  **reprogramme** ses registres à certains **événements** (démarrage vidéo, changement
  de mode/style, déclenchement) : pour qu'une écriture « tienne », geler le *writer*
  (patch RAM `bx lr`, voir plus bas). **[V]**

## Offsets clés (depuis `0xF3200000`)
| Offset | PA | Taille | Contenu | Statut |
|---|---|---|---|---|
| `0x15300` | `0xF3215300` | 96×u32 | **Gamma (courbe de tons)** : sortie 0..1023 à 96 knots d'entrée fixes (linéaire 11 bits). Live view + photo + vidéo, globale. | **[V]** |
| `0x15480..0x154b8` | `0xF3215480` | | mots de contrôle gamma + métadonnées | [?] |
| `0x1550c..0x1552c` | `0xF321550C` | 3×3 | **Matrice couleur** s16 **Q10**, lignes somme 1024 (saturation, teinte, mixage, primaires). Linéaire 3×3 seulement (pas de contrôle par teinte). | **[V]** |
| `0x156a4..0x156c0` | `0xF32156A4` | | **Gains de saturation** (setter `43b69312`). | **[V]** |
| `0x15c14`, `0x15c18` | `0xF3215C14` | u16 (4 bits) | **Netteté (edge enhancement)** : Standard=12, +3=14 ; écrire 0 = visiblement plus doux. | **[V]** |
| `0x15700` | `0xF3215700` | 0xa0 | courbe décroissante | [?] (réduction de bruit / shading ?) |
| `0x15d40` | `0xF3215D40` | | bracket write-enable du **stage 3D-LUT** | [S] |
| `0x17000..0x17800` | | 8 banques | **3D-LUT** (grille 5×9×9 deltas YCbCr, identité = 256/entrée) | [S] |
| `0x16200..0x16dff` | | 12×0x100 | triplets 27 bits — candidat **LUT 2D/teinte** (strings `Copy2DLUT`) | [?] |

## Writers à geler (patch RAM réversible, FW 3.21)
VA = PA − 0x40000000. Vérifier les octets d'origine avant, patcher le 1er halfword en `70 47` (`bx lr`).
| Quoi | PA | octets d'origine | patch |
|---|---|---|---|
| writer gamma | `0x83b67414` | `00 f5 a8 30` | `70 47 a8 30` | **[V]**
| setter matrice | `0x83b675e0` | `70 b5 0c 46` | `70 47 0c 46` | **[V]**

## Lien avec RevA6000mp (Phase 2.1)
- La **fabrique de table** côté app est implémentée et testée :
  `com.reva6000mp.isp.GammaTable` (portage octet-identique de `make_hwgamma.py`,
  courbes `SLOG2/SLOG3/LOGC3/REC709/CINE1..4/…`). Elle produit les 96×u32 à écrire
  en `0xF3215300`.
- **Injection = étape hardware** (gammamod + gel du writer) : à valider dans
  `a6000-qemu` avec le dump NAND, puis sur boîtier, avec sauvegarde préalable
  (`gammamod hwdump 0xF3215300 96 orig.bin`). Voir [`../../ram-hooks/isp-gamma-inject.md`](../../ram-hooks/isp-gamma-inject.md).

## ⚠️ Réalité (Picture Profiles)
L'A6000 n'a **pas** de firmware S-Log/Picture-Profile caché à « activer ». On
**bake** une courbe/look dans le chemin develop de base (gamma + matrice + LUT),
injecté en RAM. Les courbes PP Sony réelles ne sont pas publiées : nos `CINE*`/`SLOG*`
sont des cibles standard/approchées, à affiner à la scope.

## Sources & crédits
- **`voxivoid/a6000-qemu`** (GPLv3) — `docs/A6000_ISP_REGISTER_MAP.md`, `A6000_LOOK_MOD_ISP.md`,
  `mods/look/` : offsets **[V]** vérifiés sur A6000 3.21, outil `gammamod`, `make_hwgamma.py`.
- **`ivica00/bionz-x-research`** (MIT, © 2026 ivica00) — layout CC d'origine (gamma `+0x15300`,
  matrice `+0x1550c`, 3D-LUT) documenté pour l'A6400, puis vérifié sur A6000 par a6000-qemu.
- Données brutes : `a6000-qemu/docs/data/isp_regs_static_live.tsv`.
