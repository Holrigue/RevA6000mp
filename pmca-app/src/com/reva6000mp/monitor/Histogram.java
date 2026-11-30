/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.monitor;

/** Histogramme de luminance 256 bins + statistiques d'écrêtage. */
public final class Histogram {
    public final int[] bins = new int[256];
    public final long total;

    private Histogram(int[] bins, long total) {
        System.arraycopy(bins, 0, this.bins, 0, 256);
        this.total = total;
    }

    public static Histogram ofLuma(LumaFrame f) {
        int[] b = new int[256];
        int n = f.width * f.height;
        for (int i = 0; i < n; i++) b[f.luma[i] & 0xff]++;
        return new Histogram(b, n);
    }

    /** Pixels dont le luma <= {@code level} (écrêtage des noirs si level bas). */
    public long countAtOrBelow(int level) {
        long c = 0;
        for (int i = 0; i <= clamp(level); i++) c += bins[i];
        return c;
    }

    /** Pixels dont le luma >= {@code level} (écrêtage des hautes lumières). */
    public long countAtOrAbove(int level) {
        long c = 0;
        for (int i = clamp(level); i < 256; i++) c += bins[i];
        return c;
    }

    /** Fraction (0..1) de pixels en écrêtage haut (>= level). */
    public double clippedHighlightsFraction(int level) {
        return total == 0 ? 0.0 : (double) countAtOrAbove(level) / total;
    }

    public double clippedShadowsFraction(int level) {
        return total == 0 ? 0.0 : (double) countAtOrBelow(level) / total;
    }

    /** Bin le plus peuplé (utile pour normaliser l'affichage). */
    public int peakBinValue() {
        int max = 0;
        for (int i = 0; i < 256; i++) if (bins[i] > max) max = bins[i];
        return max;
    }

    /** Luma moyen 0..255. */
    public double mean() {
        if (total == 0) return 0;
        long sum = 0;
        for (int i = 0; i < 256; i++) sum += (long) i * bins[i];
        return (double) sum / total;
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
