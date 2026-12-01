/*
 * RevA6000mp — horizon virtuel (Phase 2.2). GPLv3. Voir LICENSE.
 *
 * Calcule le roulis (roll) et le tangage (pitch) à partir du vecteur de gravité
 * mesuré par l'accéléromètre interne. Pur calcul : la lecture du capteur est de la
 * glue (SensorManager / API Scalar), à brancher et valider ensuite.
 *
 * Convention (boîtier tenu à l'horizontale, dos vers l'arrière) :
 *   x = axe horizontal (droite +), y = axe vertical (haut +), z = axe optique.
 *   roll  = rotation autour de l'axe optique (inclinaison g/d de l'horizon).
 *   pitch = bascule avant/arrière (plongée/contre-plongée).
 */
package com.reva6000mp.monitor;

public final class Level {
    /** Roulis en degrés : 0 = horizon droit ; négatif/positif selon le sens d'inclinaison. */
    public final double rollDeg;
    /** Tangage en degrés : 0 = visée horizontale. */
    public final double pitchDeg;

    private Level(double rollDeg, double pitchDeg) {
        this.rollDeg = rollDeg;
        this.pitchDeg = pitchDeg;
    }

    /**
     * À partir d'un vecteur de gravité (gx, gy, gz) (unité quelconque, seul le sens compte).
     * Au repos à plat, la gravité pointe vers le bas : g ≈ (0, -G, 0) -> roll=0, pitch=0.
     */
    public static Level fromGravity(double gx, double gy, double gz) {
        double roll = Math.toDegrees(Math.atan2(gx, -gy));
        double pitch = Math.toDegrees(Math.atan2(gz, Math.sqrt(gx * gx + gy * gy)));
        return new Level(roll, pitch);
    }

    /** Vrai si l'horizon est droit à {@code toleranceDeg} près (roulis). */
    public boolean isLevel(double toleranceDeg) {
        return Math.abs(rollDeg) <= toleranceDeg;
    }

    /** Vrai si la visée est horizontale à {@code toleranceDeg} près (tangage). */
    public boolean isHorizontal(double toleranceDeg) {
        return Math.abs(pitchDeg) <= toleranceDeg;
    }
}
