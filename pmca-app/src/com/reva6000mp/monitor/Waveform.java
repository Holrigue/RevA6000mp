/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Waveform de luminance : pour chaque colonne de sortie, la distribution verticale
 * des niveaux de luma présents dans la colonne source correspondante. C'est la
 * donnée que la glue d'affichage trace (axe X = position horizontale, axe Y = luma).
 * Léger : largeur de sortie et nombre de niveaux configurables, échantillonnage des
 * lignes pour borner le coût.
 */
package com.reva6000mp.monitor;

public final class Waveform {
    public final int outWidth;
    public final int levels;
    /** counts[x][level] : nombre de pixels de luma ~level dans la colonne de sortie x. */
    public final int[][] counts;
    public final int maxCount;

    private Waveform(int outWidth, int levels, int[][] counts, int maxCount) {
        this.outWidth = outWidth;
        this.levels = levels;
        this.counts = counts;
        this.maxCount = maxCount;
    }

    /**
     * @param outWidth   nombre de colonnes de sortie (ex. largeur du widget)
     * @param levels     résolution verticale (ex. 128 ou 256)
     * @param rowStride  n'échantillonne qu'une ligne sur {@code rowStride} (>=1), pour la légèreté
     */
    public static Waveform ofLuma(LumaFrame f, int outWidth, int levels, int rowStride) {
        if (outWidth < 1) outWidth = 1;
        if (levels < 2) levels = 2;
        if (rowStride < 1) rowStride = 1;
        int[][] counts = new int[outWidth][levels];
        int max = 0;
        for (int y = 0; y < f.height; y += rowStride) {
            int base = y * f.width;
            for (int x = 0; x < f.width; x++) {
                int col = (int) ((long) x * outWidth / f.width);
                if (col >= outWidth) col = outWidth - 1;
                int luma = f.luma[base + x] & 0xff;
                int lvl = luma * (levels - 1) / 255;
                int c = ++counts[col][lvl];
                if (c > max) max = c;
            }
        }
        return new Waveform(outWidth, levels, counts, max);
    }

    /** Intensité normalisée 0..1 d'une cellule (pour l'opacité du tracé). */
    public double intensity(int x, int level) {
        if (maxCount == 0) return 0.0;
        return (double) counts[x][level] / maxCount;
    }
}
