/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 *
 * An 8-bit luminance plane (0..255), width x height. It is exactly the Y plane of a
 * YUV/NV21 live-view frame from the camera: the monitoring cores work on it,
 * independently of the display hook (glue to be validated later).
 */
package com.reva6000mp.monitor;

public final class LumaFrame {
    public final int width;
    public final int height;
    /** Length width*height, each byte = luma 0..255 (unsigned). */
    public final byte[] luma;

    public LumaFrame(int width, int height, byte[] luma) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions > 0");
        if (luma == null || luma.length < width * height) throw new IllegalArgumentException("luma plane too short");
        this.width = width;
        this.height = height;
        this.luma = luma;
    }

    /** Unsigned luma (0..255) at pixel (x,y). */
    public int at(int x, int y) {
        return luma[y * width + x] & 0xff;
    }

    public int pixelCount() {
        return width * height;
    }

    /** Luma as a percentage of full scale (0..100). Approximates IRE for monitoring. */
    public static double percent(int luma0to255) {
        return (luma0to255 & 0xff) * 100.0 / 255.0;
    }

    public static int percentToLuma(double pct) {
        int v = (int) Math.round(pct * 255.0 / 100.0);
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
