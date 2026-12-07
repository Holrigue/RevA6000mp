/*
 * RevA6000mp — anamorphic desqueeze (Phase 2.2). GPLv3. See LICENSE.
 *
 * An anamorphic lens squeezes the image horizontally by a factor (1.33x or 1.5x
 * are common). Desqueeze restores the proportions by stretching horizontally on
 * display (the recorded stream stays squeezed). Pure computation.
 */
package com.reva6000mp.monitor;

public final class Desqueeze {
    public static final double X133 = 1.33;
    public static final double X150 = 1.5;
    public static final double X200 = 2.0;

    public final double factor;

    public Desqueeze(double factor) {
        if (factor <= 0) throw new IllegalArgumentException("factor > 0");
        this.factor = factor;
    }

    /** Desqueezed display width for a recorded width {@code recordedWidth}. */
    public int displayedWidth(int recordedWidth) {
        return (int) Math.round(recordedWidth * factor);
    }

    /** Effective aspect ratio (width/height) after desqueezing a {@code w} x {@code h} image. */
    public double effectiveAspect(int w, int h) {
        return (w * factor) / h;
    }

    /**
     * Desqueezed display rectangle centred in a {@code dispW} x {@code dispH} screen,
     * keeping the effective ratio (scaled to fit the screen).
     */
    public FramingGuides.Rect fitInto(int dispW, int dispH, int recW, int recH) {
        return FramingGuides.fit(dispW, dispH, effectiveAspect(recW, recH));
    }
}
