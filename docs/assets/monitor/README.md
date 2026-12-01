# Démo visuelle du monitoring

Ces images sont générées par [`pmca-app/tools/render-demo.sh`](../../../pmca-app/tools/render-demo.sh)
(outil de bureau) en appliquant les **vrais cœurs** `com.reva6000mp.monitor` sur une
image test synthétique. But : *voir* que les algorithmes fonctionnent, sans boîtier.

Sur le boîtier, le même calcul alimente `MonitorOverlayView` (dessin Canvas Android),
à valider dans `a6000-qemu` / sur matériel.

![Montage](00-montage.png)

| Fichier | Contenu |
|---|---|
| `01-scene.png` | Image test (dégradé + barres couleur + zone peau ~70% + patchs clip + arêtes). |
| `02-falsecolor.png` | `FalseColor` : luma → bande d'exposition colorée. |
| `03-zebra.png` | `Zebra` : rouge = écrêtage (≥95%), vert = tons chair (70%±4). |
| `04-peaking.png` | `FocusPeaking` : arêtes nettes en rouge (image désaturée). |
| `05-scopes.png` | `Histogram` (R/G/B+luma), `Waveform`, `Parade` RGB. |
| `06-slog2.png` | La scène encodée en S-Log2 (formule recipe-lab) : image plate vue au boîtier. |
| `07-log-assist.png` | `LogDisplayAssist` : vue Rec.709 reconstruite (roll-off des hautes lumières). |

Régénérer : `bash pmca-app/tools/render-demo.sh`.
