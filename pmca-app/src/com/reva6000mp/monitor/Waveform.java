/*
 * RevA6000mp — exposure monitoring (Phase 2.2). GPLv3. See LICENSE.
 *
 * Luminance waveform: for each output column, the vertical distribution of the luma
 * levels found in the matching source column. This is the data the display glue
 * draws (X axis = horizontal position, Y axis = luma). Lightweight: output width and
 * number of levels are configurable, rows are sampled to bound the cost.
 */
package com.reva6000mp.monitor;

public final class Waveform {
    public final int outWidth;
    public final int levels;
    /** counts[x][level]: number of pixels of luma ~level in output column x. */
    public final int[][] counts;
    public final int maxCount;

    private Waveform(int outWidth, int levels, int[][] counts, int maxCount) {
        this.outWidth = outWidth;
        this.levels = levels;
        this.counts = counts;
        this.maxCount = maxCount;
    }

    /**
     * @param outWidth   number of output columns (e.g. widget width)
     * @param levels     vertical resolution (e.g. 128 or 256)
     * @param rowStride  samples only one row in {@code rowStride} (>=1), to stay light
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

    /** Normalised intensity 0..1 of a cell (for the trace opacity). */
    public double intensity(int x, int level) {
        if (maxCount == 0) return 0.0;
        return (double) counts[x][level] / maxCount;
    }
}
