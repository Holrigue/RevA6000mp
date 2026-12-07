/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 *
 * Colour image: 0xRRGGBB pixels (any alpha byte is ignored). Used by the RGB
 * histogram and the parade. The camera's live view is usually YUV; the conversion
 * to RGB is glue, not handled here.
 */
package com.reva6000mp.monitor;

public final class RgbFrame {
    public final int width;
    public final int height;
    /** Length width*height, each entry 0x__RRGGBB. */
    public final int[] pixels;

    public RgbFrame(int width, int height, int[] pixels) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions > 0");
        if (pixels == null || pixels.length < width * height) throw new IllegalArgumentException("buffer too short");
        this.width = width;
        this.height = height;
        this.pixels = pixels;
    }

    public static int r(int p) { return (p >> 16) & 0xff; }
    public static int g(int p) { return (p >> 8) & 0xff; }
    public static int b(int p) { return p & 0xff; }

    /** Rec.601 luma (0..255), the usual weighting for video. */
    public static int luma601(int p) {
        int rr = r(p), gg = g(p), bb = b(p);
        return (299 * rr + 587 * gg + 114 * bb) / 1000;
    }

    /** Extracts the luma plane (Rec.601) as a LumaFrame (to reuse histogram/zebra/…). */
    public LumaFrame toLuma() {
        int n = width * height;
        byte[] y = new byte[n];
        for (int i = 0; i < n; i++) y[i] = (byte) luma601(pixels[i]);
        return new LumaFrame(width, height, y);
    }
}
