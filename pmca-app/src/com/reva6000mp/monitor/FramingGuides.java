/*
 * RevA6000mp — cinema framing guides (Phase 2.2). GPLv3. See LICENSE.
 *
 * Computes the framing rectangle (letterbox/pillarbox) of a target ratio inside a
 * W x H display. Pure computation; the overlay glue draws the bars and the frame.
 */
package com.reva6000mp.monitor;

public final class FramingGuides {

    /** Common ratios (width/height). */
    public static final double R_239 = 2.39;     // scope
    public static final double R_185 = 1.85;     // cinema flat
    public static final double R_169 = 16.0 / 9.0;
    public static final double R_916 = 9.0 / 16.0; // vertical (social media)

    public static final class Rect {
        public final int x, y, w, h;
        public Rect(int x, int y, int w, int h) { this.x = x; this.y = y; this.w = w; this.h = h; }
        public boolean equalsRect(int x, int y, int w, int h) {
            return this.x == x && this.y == y && this.w == w && this.h == h;
        }
        public String toString() { return "[" + x + "," + y + " " + w + "x" + h + "]"; }
    }

    private FramingGuides() {}

    /**
     * Centred rectangle of ratio {@code targetAspect} (width/height) in a
     * {@code dispW} x {@code dispH} display. Implicit black bars around it.
     */
    public static Rect fit(int dispW, int dispH, double targetAspect) {
        if (dispW <= 0 || dispH <= 0 || targetAspect <= 0) throw new IllegalArgumentException("inputs > 0");
        double dispAspect = (double) dispW / dispH;
        int w, h;
        if (targetAspect >= dispAspect) {
            // wider than the screen -> limited by the width -> top/bottom bars
            w = dispW;
            h = (int) Math.round(dispW / targetAspect);
        } else {
            // taller -> limited by the height -> left/right bars
            h = dispH;
            w = (int) Math.round(dispH * targetAspect);
        }
        int x = (dispW - w) / 2;
        int y = (dispH - h) / 2;
        return new Rect(x, y, w, h);
    }
}
