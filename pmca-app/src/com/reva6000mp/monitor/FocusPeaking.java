/*
 * RevA6000mp — focus peaking (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Détecte les contours nets (fort gradient local de luma) pour surligner les zones
 * mises au point. Pur calcul sur le plan de luma ; la glue d'overlay colore le masque
 * (couleur et intensité de peaking paramétrables côté affichage).
 */
package com.reva6000mp.monitor;

public final class FocusPeaking {
    /** Seuil de gradient (somme |dx|+|dy|) au-delà duquel un pixel est « net ». */
    public final int threshold;

    public FocusPeaking(int threshold) {
        this.threshold = threshold < 0 ? 0 : threshold;
    }

    /** Magnitude de gradient (|dx| + |dy|) au pixel intérieur (x,y). */
    public int gradient(LumaFrame f, int x, int y) {
        int dx = Math.abs(f.at(x + 1, y) - f.at(x - 1, y));
        int dy = Math.abs(f.at(x, y + 1) - f.at(x, y - 1));
        return dx + dy;
    }

    /**
     * Masque de peaking : true là où le gradient dépasse le seuil. Les pixels de bord
     * (première/dernière ligne et colonne) sont laissés à false.
     */
    public boolean[] mask(LumaFrame f) {
        boolean[] m = new boolean[f.width * f.height];
        for (int y = 1; y < f.height - 1; y++) {
            for (int x = 1; x < f.width - 1; x++) {
                if (gradient(f, x, y) >= threshold) m[y * f.width + x] = true;
            }
        }
        return m;
    }

    /** Nombre de pixels « nets » (utile pour une jauge de MAP globale). */
    public int count(LumaFrame f) {
        int c = 0;
        for (int y = 1; y < f.height - 1; y++) {
            for (int x = 1; x < f.width - 1; x++) {
                if (gradient(f, x, y) >= threshold) c++;
            }
        }
        return c;
    }
}
