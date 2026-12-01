/*
 * RevA6000mp — outils photo (Phase 1.2). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.photo;

/**
 * Nature d'une image dans une série, notamment pour l'astrophotographie :
 * LIGHT (sujet), DARK (obturateur fermé, même pose/température, retire le bruit
 * thermique), BIAS (pose la plus courte possible, bruit de lecture), FLAT
 * (champ uniforme, corrige vignettage/poussières).
 */
public enum FrameType {
    LIGHT, DARK, BIAS, FLAT
}
