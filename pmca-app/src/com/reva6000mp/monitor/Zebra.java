/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Zébras : marque les pixels dont le luma tombe dans une plage de pourcentage.
 * Deux usages typiques (brief) : seuil haut « 100+ » pour l'écrêtage S-Log2, et
 * une bande « 70 % » pour les tons chair. Pur calcul ; le dessin du motif rayé
 * est laissé à la glue d'affichage.
 */
package com.reva6000mp.monitor;

public final class Zebra {
    public final int lowLuma;   // inclus
    public final int highLuma;  // inclus

    private Zebra(int lowLuma, int highLuma) {
        this.lowLuma = lowLuma;
        this.highLuma = highLuma;
    }

    /** Zébra « seuil » : tout pixel >= pct % (ex. 100 pour l'écrêtage). */
    public static Zebra threshold(double pct) {
        return new Zebra(LumaFrame.percentToLuma(pct), 255);
    }

    /** Zébra « bande » centrée sur pct % avec une tolérance +/- (ex. 70 % +/- 5 pour la peau). */
    public static Zebra band(double centerPct, double tolerancePct) {
        int lo = LumaFrame.percentToLuma(centerPct - tolerancePct);
        int hi = LumaFrame.percentToLuma(centerPct + tolerancePct);
        return new Zebra(lo, hi);
    }

    public boolean matches(int luma) {
        int v = luma & 0xff;
        return v >= lowLuma && v <= highLuma;
    }

    /** Nombre de pixels couverts par le zébra. */
    public long count(LumaFrame f) {
        long c = 0;
        int n = f.width * f.height;
        for (int i = 0; i < n; i++) if (matches(f.luma[i] & 0xff)) c++;
        return c;
    }

    /**
     * Masque du zébra avec le motif rayé diagonal classique (period px, animation phase).
     * Renvoie un booléen par pixel : true = dessiner la rayure. Utilisé par la glue d'overlay.
     */
    public boolean[] mask(LumaFrame f, int stripePeriod, int phase) {
        if (stripePeriod < 1) stripePeriod = 6;
        boolean[] m = new boolean[f.width * f.height];
        for (int y = 0; y < f.height; y++) {
            for (int x = 0; x < f.width; x++) {
                int idx = y * f.width + x;
                if (!matches(f.luma[idx] & 0xff)) continue;
                // rayure diagonale : (x+y+phase) dans la première moitié de la période
                m[idx] = ((x + y + phase) % stripePeriod) < (stripePeriod / 2);
            }
        }
        return m;
    }
}
