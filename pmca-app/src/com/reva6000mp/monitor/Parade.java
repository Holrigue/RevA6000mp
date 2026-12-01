/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Parade RGB : pour chaque colonne de sortie, la distribution verticale de chaque
 * canal (R, G, B). C'est la donnée tracée par la glue (trois « waveforms » côte à
 * côte ou superposées). Léger : largeur de sortie, niveaux et pas de ligne réglables.
 */
package com.reva6000mp.monitor;

public final class Parade {
    public final int outWidth;
    public final int levels;
    /** counts[channel][x][level], channel 0=R 1=G 2=B. */
    public final int[][][] counts;
    public final int maxCount;

    private Parade(int outWidth, int levels, int[][][] counts, int maxCount) {
        this.outWidth = outWidth;
        this.levels = levels;
        this.counts = counts;
        this.maxCount = maxCount;
    }

    public static Parade of(RgbFrame f, int outWidth, int levels, int rowStride) {
        if (outWidth < 1) outWidth = 1;
        if (levels < 2) levels = 2;
        if (rowStride < 1) rowStride = 1;
        int[][][] counts = new int[3][outWidth][levels];
        int max = 0;
        for (int y = 0; y < f.height; y += rowStride) {
            int base = y * f.width;
            for (int x = 0; x < f.width; x++) {
                int col = (int) ((long) x * outWidth / f.width);
                if (col >= outWidth) col = outWidth - 1;
                int p = f.pixels[base + x];
                int r = (p >> 16) & 0xff, g = (p >> 8) & 0xff, b = p & 0xff;
                int lr = r * (levels - 1) / 255, lg = g * (levels - 1) / 255, lb = b * (levels - 1) / 255;
                int cr = ++counts[0][col][lr]; if (cr > max) max = cr;
                int cg = ++counts[1][col][lg]; if (cg > max) max = cg;
                int cb = ++counts[2][col][lb]; if (cb > max) max = cb;
            }
        }
        return new Parade(outWidth, levels, counts, max);
    }

    public double intensity(int channel, int x, int level) {
        if (maxCount == 0) return 0.0;
        return (double) counts[channel][x][level] / maxCount;
    }
}
