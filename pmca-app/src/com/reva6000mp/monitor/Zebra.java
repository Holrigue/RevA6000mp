/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 *
 * Zebras: mark the pixels whose luma falls in a percentage range. Two typical uses
 * (brief): a high "100+" threshold for S-Log2 clipping, and a "70 %" band for skin
 * tones. Pure computation; drawing the striped pattern is left to the display glue.
 */
package com.reva6000mp.monitor;

public final class Zebra {
    public final int lowLuma;   // inclusive
    public final int highLuma;  // inclusive

    private Zebra(int lowLuma, int highLuma) {
        this.lowLuma = lowLuma;
        this.highLuma = highLuma;
    }

    /** "Threshold" zebra: every pixel >= pct % (e.g. 100 for clipping). */
    public static Zebra threshold(double pct) {
        return new Zebra(LumaFrame.percentToLuma(pct), 255);
    }

    /** "Band" zebra centred on pct % with a +/- tolerance (e.g. 70 % +/- 5 for skin). */
    public static Zebra band(double centerPct, double tolerancePct) {
        int lo = LumaFrame.percentToLuma(centerPct - tolerancePct);
        int hi = LumaFrame.percentToLuma(centerPct + tolerancePct);
        return new Zebra(lo, hi);
    }

    public boolean matches(int luma) {
        int v = luma & 0xff;
        return v >= lowLuma && v <= highLuma;
    }

    /** Number of pixels covered by the zebra. */
    public long count(LumaFrame f) {
        long c = 0;
        int n = f.width * f.height;
        for (int i = 0; i < n; i++) if (matches(f.luma[i] & 0xff)) c++;
        return c;
    }

    /**
     * Zebra mask with the classic diagonal stripe pattern (period px, animation phase).
     * Returns one boolean per pixel: true = draw the stripe. Used by the overlay glue.
     */
    public boolean[] mask(LumaFrame f, int stripePeriod, int phase) {
        if (stripePeriod < 1) stripePeriod = 6;
        boolean[] m = new boolean[f.width * f.height];
        for (int y = 0; y < f.height; y++) {
            for (int x = 0; x < f.width; x++) {
                int idx = y * f.width + x;
                if (!matches(f.luma[idx] & 0xff)) continue;
                // diagonal stripe: (x+y+phase) in the first half of the period
                m[idx] = ((x + y + phase) % stripePeriod) < (stripePeriod / 2);
            }
        }
        return m;
    }
}
