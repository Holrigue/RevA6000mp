/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.monitor;

/** Histogrammes 256 bins par canal R, G, B. */
public final class RgbHistogram {
    public final int[] red = new int[256];
    public final int[] green = new int[256];
    public final int[] blue = new int[256];
    public final long total;

    private RgbHistogram(long total) {
        this.total = total;
    }

    public static RgbHistogram of(RgbFrame f) {
        RgbHistogram h = new RgbHistogram((long) f.width * f.height);
        int n = f.width * f.height;
        for (int i = 0; i < n; i++) {
            int p = f.pixels[i];
            h.red[(p >> 16) & 0xff]++;
            h.green[(p >> 8) & 0xff]++;
            h.blue[p & 0xff]++;
        }
        return h;
    }

    public int peakBinValue() {
        int max = 0;
        for (int i = 0; i < 256; i++) {
            if (red[i] > max) max = red[i];
            if (green[i] > max) max = green[i];
            if (blue[i] > max) max = blue[i];
        }
        return max;
    }

    /** Fraction de pixels écrêtés (canal >= 255) sur au moins un canal. */
    public double clippedFraction() {
        return total == 0 ? 0.0 : (double) (red[255] + green[255] + blue[255]) / (3.0 * total);
    }
}
