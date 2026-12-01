/*
 * RevA6000mp — desqueeze anamorphique (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Un objectif anamorphique comprime l'image horizontalement d'un facteur (1.33x
 * ou 1.5x courants). Le desqueeze restitue les proportions en étirant
 * horizontalement à l'affichage (le flux enregistré reste comprimé). Pur calcul.
 */
package com.reva6000mp.monitor;

public final class Desqueeze {
    public static final double X133 = 1.33;
    public static final double X150 = 1.5;
    public static final double X200 = 2.0;

    public final double factor;

    public Desqueeze(double factor) {
        if (factor <= 0) throw new IllegalArgumentException("facteur > 0");
        this.factor = factor;
    }

    /** Largeur d'affichage desqueezée pour une largeur enregistrée {@code recordedWidth}. */
    public int displayedWidth(int recordedWidth) {
        return (int) Math.round(recordedWidth * factor);
    }

    /** Ratio effectif (largeur/hauteur) après desqueeze d'une image {@code w} x {@code h}. */
    public double effectiveAspect(int w, int h) {
        return (w * factor) / h;
    }

    /**
     * Rectangle d'affichage desqueezé centré dans un écran {@code dispW} x {@code dispH},
     * en conservant le ratio effectif (ajuste pour tenir dans l'écran).
     */
    public FramingGuides.Rect fitInto(int dispW, int dispH, int recW, int recH) {
        return FramingGuides.fit(dispW, dispH, effectiveAspect(recW, recH));
    }
}
