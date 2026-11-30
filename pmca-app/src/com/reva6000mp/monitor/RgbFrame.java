/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Image couleur : pixels 0xRRGGBB (l'octet alpha éventuel est ignoré). Sert à
 * l'histogramme RGB et au parade. Le live-view du boîtier est généralement en YUV ;
 * la conversion vers RGB est de la glue, non traitée ici.
 */
package com.reva6000mp.monitor;

public final class RgbFrame {
    public final int width;
    public final int height;
    /** Longueur width*height, chaque entrée 0x__RRGGBB. */
    public final int[] pixels;

    public RgbFrame(int width, int height, int[] pixels) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions > 0");
        if (pixels == null || pixels.length < width * height) throw new IllegalArgumentException("buffer trop court");
        this.width = width;
        this.height = height;
        this.pixels = pixels;
    }

    public static int r(int p) { return (p >> 16) & 0xff; }
    public static int g(int p) { return (p >> 8) & 0xff; }
    public static int b(int p) { return p & 0xff; }

    /** Luma Rec.601 (0..255), la pondération usuelle pour la vidéo. */
    public static int luma601(int p) {
        int rr = r(p), gg = g(p), bb = b(p);
        return (int) ((299 * rr + 587 * gg + 114 * bb) / 1000);
    }

    /** Extrait le plan de luma (Rec.601) sous forme de LumaFrame (pour réutiliser histogramme/zebra/…). */
    public LumaFrame toLuma() {
        int n = width * height;
        byte[] y = new byte[n];
        for (int i = 0; i < n; i++) y[i] = (byte) luma601(pixels[i]);
        return new LumaFrame(width, height, y);
    }
}
