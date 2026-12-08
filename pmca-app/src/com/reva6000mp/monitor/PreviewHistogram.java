/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 */
package com.reva6000mp.monitor;

/**
 * Histogram handed out by the camera itself: CameraEx's preview analysis (PreviewAnalizeListener) gives an
 * AnalizedData whose {@code hist} holds four {@code short[]} arrays B, G, R and Y. The app gets no live view pixels
 * on the A6000, so this is the only live exposure data it may have. The number of bins is not known before the camera
 * answers: any length of 2 or more is taken, and the counts are read as unsigned. Pure Java.
 */
public final class PreviewHistogram {
    /** Share of pixels in the end bin above which the screen warns of clipping (1 %). */
    public static final double CLIP_WARN = 0.01;

    public final int[] r, g, b, y;
    public final int bins;
    public final long total;

    private PreviewHistogram(int[] r, int[] g, int[] b, int[] y) {
        this.r = r;
        this.g = g;
        this.b = b;
        this.y = y;
        this.bins = y.length;
        long t = 0;
        for (int v : y) t += v;
        this.total = t;
    }

    /**
     * @return null when Y is missing, shorter than 2 bins or empty; R, G or B missing or of another length are
     * left out (null) and Y is drawn alone.
     */
    public static PreviewHistogram of(short[] r, short[] g, short[] b, short[] y) {
        if (y == null || y.length < 2) return null;
        PreviewHistogram h = new PreviewHistogram(same(r, y.length), same(g, y.length), same(b, y.length), unsigned(y));
        return h.total == 0 ? null : h;
    }

    private static int[] same(short[] a, int n) {
        return a == null || a.length != n ? null : unsigned(a);
    }

    private static int[] unsigned(short[] a) {
        int[] o = new int[a.length];
        for (int i = 0; i < a.length; i++) o[i] = a[i] & 0xffff;
        return o;
    }

    /** Fraction (0..1) of the pixels in the last bin: highlights clipped. */
    public double highlights() {
        return total == 0 ? 0 : (double) y[bins - 1] / total;
    }

    /** Fraction (0..1) of the pixels in the first bin: shadows crushed. */
    public double shadows() {
        return total == 0 ? 0 : (double) y[0] / total;
    }

    /** True if a color channel has at least CLIP_WARN of its pixels in its last bin (a channel clips before Y). */
    public boolean channelClips() {
        return clips(r) || clips(g) || clips(b);
    }

    private static boolean clips(int[] c) {
        if (c == null) return false;
        long t = 0;
        for (int v : c) t += v;
        return t > 0 && (double) c[c.length - 1] / t >= CLIP_WARN;
    }

    /**
     * Sums the bins into {@code cols} columns (for a small display), each from 0 to 1 against the fullest column.
     * @param c a channel (r, g, b or y); null gives null
     */
    public float[] columns(int[] c, int cols) {
        if (c == null || cols < 1) return null;
        long[] s = new long[cols];
        for (int i = 0; i < c.length; i++) s[(int) ((long) i * cols / c.length)] += c[i];
        long max = 0;
        for (long v : s) if (v > max) max = v;
        float[] o = new float[cols];
        if (max > 0) for (int i = 0; i < cols; i++) o[i] = (float) s[i] / max;
        return o;
    }
}
