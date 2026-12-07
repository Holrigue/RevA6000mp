/*
 * RevA6000mp — focus peaking (Phase 2.2). GPLv3. See LICENSE.
 *
 * Detects sharp edges (strong local luma gradient) to highlight the in-focus areas.
 * Pure computation on the luma plane; the overlay glue colours the mask (peaking
 * colour and intensity are display settings).
 */
package com.reva6000mp.monitor;

public final class FocusPeaking {
    /** Gradient threshold (sum |dx|+|dy|) above which a pixel is "sharp". */
    public final int threshold;

    public FocusPeaking(int threshold) {
        this.threshold = threshold < 0 ? 0 : threshold;
    }

    /** Gradient magnitude (|dx| + |dy|) at the inner pixel (x,y). */
    public int gradient(LumaFrame f, int x, int y) {
        int dx = Math.abs(f.at(x + 1, y) - f.at(x - 1, y));
        int dy = Math.abs(f.at(x, y + 1) - f.at(x, y - 1));
        return dx + dy;
    }

    /**
     * Peaking mask: true where the gradient exceeds the threshold. Edge pixels
     * (first/last row and column) are left false.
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

    /** Number of "sharp" pixels (useful for an overall focus gauge). */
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
