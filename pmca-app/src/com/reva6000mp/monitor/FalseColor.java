/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 *
 * False colours: maps each luma level to a coloured exposure band (scale in the style of a
 * field monitor). Lets you judge exposure at a glance: red = clipped highlights,
 * purple/blue = crushed blacks, grey/green = mid range, pink = skin tones (~45-55 %).
 * Thresholds are in percent of full scale.
 */
package com.reva6000mp.monitor;

public final class FalseColor {

    /** One band: [lowPct, highPct) and its ARGB colour for the overlay. */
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

    /** Default scale (10 bands), designed for video monitoring. */
    public static final Band[] DEFAULT = new Band[] {
        new Band(0,   2.5,  0xFF000000, "black clip"),    // black
        new Band(2.5, 8,    0xFF4B0082, "shadows -"),     // purple
        new Band(8,   20,   0xFF0000FF, "shadows"),       // blue
        new Band(20,  38,   0xFF00FFFF, "low grey"),      // cyan
        new Band(38,  48,   0xFF808080, "18% grey"),      // neutral grey (~18% ≈ 40-46%)
        new Band(48,  58,   0xFFFF80C0, "skin tones"),    // pink (skin)
        new Band(58,  75,   0xFF00FF00, "high grey"),     // green
        new Band(75,  92,   0xFFFFFF00, "highlights"),    // yellow
        new Band(92,  99,   0xFFFFA500, "highlights +"),  // orange
        new Band(99,  100.1,0xFFFF0000, "white clip"),    // red
    };

    private final Band[] bands;

    public FalseColor() {
        this(DEFAULT);
    }

    public FalseColor(Band[] bands) {
        if (bands == null || bands.length == 0) throw new IllegalArgumentException("empty bands");
        this.bands = bands;
    }

    /** Band index for a luma 0..255. */
    public int bandIndex(int luma) {
        double pct = LumaFrame.percent(luma);
        for (int i = 0; i < bands.length; i++) {
            if (pct >= bands[i].lowPct && pct < bands[i].highPct) return i;
        }
        return bands.length - 1; // safety: last band
    }

    /** ARGB colour for a luma 0..255. */
    public int argbFor(int luma) {
        return bands[bandIndex(luma)].argb;
    }

    /** Full render: one ARGB colour per pixel (length width*height). */
    public int[] render(LumaFrame f) {
        int n = f.width * f.height;
        int[] out = new int[n];
        // luma->argb lookup table (256) to avoid 256 comparisons per pixel
        int[] lut = lut();
        for (int i = 0; i < n; i++) out[i] = lut[f.luma[i] & 0xff];
        return out;
    }

    /** Lookup table luma(0..255) -> ARGB. */
    public int[] lut() {
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) lut[v] = argbFor(v);
        return lut;
    }

    /** Histogram per band (number of pixels in each). */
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
