/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * False colors : associe chaque niveau de luma à une bande d'exposition colorée
 * (échelle façon moniteur de monitoring). Permet de juger l'expo d'un coup d'œil :
 * rouge = écrêtage haut, violet/bleu = noirs bouchés, gris/vert = zone médiane,
 * rose = tons chair (~45-55 %). Les seuils sont en pourcentage d'échelle.
 */
package com.reva6000mp.monitor;

public final class FalseColor {

    /** Une bande : [lowPct, highPct) et sa couleur ARGB pour l'overlay. */
    public static final class Band {
        public final double lowPct;
        public final double highPct;
        public final int argb;
        public final String label;

        public Band(double lowPct, double highPct, int argb, String label) {
            this.lowPct = lowPct;
            this.highPct = highPct;
            this.argb = argb;
            this.label = label;
        }
    }

    /** Échelle par défaut (10 bandes), pensée pour le monitoring vidéo. */
    public static final Band[] DEFAULT = new Band[] {
        new Band(0,   2.5,  0xFF000000, "clip noir"),     // noir
        new Band(2.5, 8,    0xFF4B0082, "ombres -"),      // violet
        new Band(8,   20,   0xFF0000FF, "ombres"),        // bleu
        new Band(20,  38,   0xFF00FFFF, "gris bas"),      // cyan
        new Band(38,  48,   0xFF808080, "gris 18%"),      // gris neutre (~18% ≈ 40-46%)
        new Band(48,  58,   0xFFFF80C0, "tons chair"),    // rose (peau)
        new Band(58,  75,   0xFF00FF00, "gris haut"),     // vert
        new Band(75,  92,   0xFFFFFF00, "hautes"),        // jaune
        new Band(92,  99,   0xFFFFA500, "hautes +"),      // orange
        new Band(99,  100.1,0xFFFF0000, "clip blanc"),    // rouge
    };

    private final Band[] bands;

    public FalseColor() {
        this(DEFAULT);
    }

    public FalseColor(Band[] bands) {
        if (bands == null || bands.length == 0) throw new IllegalArgumentException("bandes vides");
        this.bands = bands;
    }

    /** Index de bande pour un luma 0..255. */
    public int bandIndex(int luma) {
        double pct = LumaFrame.percent(luma);
        for (int i = 0; i < bands.length; i++) {
            if (pct >= bands[i].lowPct && pct < bands[i].highPct) return i;
        }
        return bands.length - 1; // sécurité : dernière bande
    }

    /** Couleur ARGB pour un luma 0..255. */
    public int argbFor(int luma) {
        return bands[bandIndex(luma)].argb;
    }

    /** Rendu complet : une couleur ARGB par pixel (longueur width*height). */
    public int[] render(LumaFrame f) {
        int n = f.width * f.height;
        int[] out = new int[n];
        // table de correspondance luma->argb (256) pour éviter 256 comparaisons/pixel
        int[] lut = lut();
        for (int i = 0; i < n; i++) out[i] = lut[f.luma[i] & 0xff];
        return out;
    }

    /** Table de correspondance luma(0..255) -> ARGB. */
    public int[] lut() {
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) lut[v] = argbFor(v);
        return lut;
    }

    /** Histogramme par bande (nombre de pixels dans chacune). */
    public long[] bandCounts(LumaFrame f) {
        long[] c = new long[bands.length];
        int n = f.width * f.height;
        for (int i = 0; i < n; i++) c[bandIndex(f.luma[i] & 0xff)]++;
        return c;
    }

    public Band[] bands() {
        return bands;
    }
}
