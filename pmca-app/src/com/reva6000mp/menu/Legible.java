/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * Legibility on the camera screen (first test on the A6000, 2026-12-07: "la lecture des textes était un peu
 * difficile"). The screen is small and the app surface is 640 px wide for a 16:9 picture, so text below
 * ~16 logical px is hard to read. Every renderer draws through this wrapper: small text sizes are raised
 * (text and its measured width alike, so the layouts stay consistent), and the dim taupe used for
 * secondary text is lifted to a lighter tint of the same colour. Pure Java.
 */
package com.reva6000mp.menu;

final class Legible implements Gfx {
    /** Lighter taupe for secondary text: TAUPE (#806D61) is too dark on graphite to read on the camera. */
    static final int MUTED = 0xFFB3A497;

    private final Gfx g;

    private Legible(Gfx g) { this.g = g; }

    static Gfx of(Gfx g) { return g instanceof Legible ? g : new Legible(g); }

    /** 11 → 13 … 16 → 18; 17 and above unchanged. */
    static float size(float s) { return s <= 16 ? s + 2 : s; }

    static int colour(int c) { return c == MenuRenderer.TAUPE ? MUTED : c; }

    public void fillRect(float x, float y, float w, float h, int c) { g.fillRect(x, y, w, h, c); }
    public void fillRound(float x, float y, float w, float h, float r, int c) { g.fillRound(x, y, w, h, r, c); }
    public void strokeRound(float x, float y, float w, float h, float r, float sw, int c) { g.strokeRound(x, y, w, h, r, sw, c); }
    public void text(String s, float x, float y, float size, boolean bold, int c) { g.text(s, x, y, size(size), bold, colour(c)); }
    public float textWidth(String s, float size, boolean bold) { return g.textWidth(s, size(size), bold); }
}
