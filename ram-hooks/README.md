# ram-hooks/

Hooks mémoire **volatils (RAM uniquement)** injectés au démarrage pour modifier le
comportement du DSP vidéo et de la gestion matérielle. Cœur des **Phases 2 et 3**.

## Règle absolue de sécurité
Toute modification ici doit être :
1. **D'abord validée dans `a6000-qemu`** (avec le dump NAND local de l'utilisateur) ;
2. **100 % volatile en RAM** — réversible par simple retrait de la batterie ;
3. **Zéro écriture** sur `nflasha` ou toute partition critique.

## Périmètre
- Picture Profiles cachés (S-Log2, Cine4), espaces S-Gamut / Cinema.
- Tables d'allocation encodeur (bitrate 80–100 Mbps 1080p), structure GOP.
- Désactivation NR / netteté artificielle dans le pipeline ISP.
- Obturateur électronique silencieux (test rolling shutter en RAM).
- Seuils thermiques, gain audio manuel (AGC off), HDMI propre.

> Les images firmware tierces ne doivent **jamais** être flashées : elles servent
> uniquement de source d'adresses/offsets pour l'injection en RAM dans l'émulateur.
