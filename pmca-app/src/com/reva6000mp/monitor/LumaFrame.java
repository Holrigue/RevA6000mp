/*
 * RevA6000mp — monitoring d'exposition (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Un plan de luminance 8 bits (0..255), largeur x hauteur. C'est exactement le
 * plan Y d'une image live-view YUV/NV21 du boîtier : les cœurs de monitoring
 * travaillent dessus, indépendamment du hook d'affichage (glue à valider ensuite).
 */
package com.reva6000mp.monitor;

public final class LumaFrame {
    public final int width;
    public final int height;
    /** Longueur width*height, chaque octet = luma 0..255 (non signé). */
    public final byte[] luma;

    public LumaFrame(int width, int height, byte[] luma) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("dimensions > 0");
        if (luma == null || luma.length < width * height) throw new IllegalArgumentException("plan luma trop court");
        this.width = width;
        this.height = height;
        this.luma = luma;
    }

    /** Luma non signé (0..255) au pixel (x,y). */
    public int at(int x, int y) {
        return luma[y * width + x] & 0xff;
    }

    public int pixelCount() {
        return width * height;
    }

    /** Luma en pourcentage d'échelle (0..100). Approxime l'IRE pour le monitoring. */
    public static double percent(int luma0to255) {
        return (luma0to255 & 0xff) * 100.0 / 255.0;
    }

    public static int percentToLuma(double pct) {
        int v = (int) Math.round(pct * 255.0 / 100.0);
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
