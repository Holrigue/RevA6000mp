/*
 * RevA6000mp — guides de cadrage cinéma (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Calcule le rectangle de cadrage (letterbox/pillarbox) d'un ratio cible à
 * l'intérieur d'un affichage W x H. Pur calcul ; la glue d'overlay dessine les
 * bandes et le cadre.
 */
package com.reva6000mp.monitor;

public final class FramingGuides {

    /** Ratios usuels (largeur/hauteur). */
    public static final double R_239 = 2.39;     // scope
    public static final double R_185 = 1.85;     // flat ciné
    public static final double R_169 = 16.0 / 9.0;
    public static final double R_916 = 9.0 / 16.0; // vertical (réseaux sociaux)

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
     * Rectangle centré de ratio {@code targetAspect} (largeur/hauteur) dans un
     * affichage {@code dispW} x {@code dispH}. Bandes noires implicites autour.
     */
    public static Rect fit(int dispW, int dispH, double targetAspect) {
        if (dispW <= 0 || dispH <= 0 || targetAspect <= 0) throw new IllegalArgumentException("entrées > 0");
        double dispAspect = (double) dispW / dispH;
        int w, h;
        if (targetAspect >= dispAspect) {
            // plus large que l'écran -> limité par la largeur -> bandes haut/bas
            w = dispW;
            h = (int) Math.round(dispW / targetAspect);
        } else {
            // plus haut -> limité par la hauteur -> bandes gauche/droite
            h = dispH;
            w = (int) Math.round(dispH * targetAspect);
        }
        int x = (dispW - w) / 2;
        int y = (dispH - h) / 2;
        return new Rect(x, y, w, h);
    }
}
