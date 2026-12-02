/*
 * RevA6000mp — bracketing étendu (backlog #6). GPLv3. Voir LICENSE.
 *
 * Contrôle de la vitesse d'obturation. Le Scalar API de l'A6000 n'a pas de setter direct :
 * seulement CameraEx.adjustShutterSpeed(±1) (un cran = 1/3 EV) et la lecture
 * ParametersModifier.getShutterSpeed() (fraction). Comportement vérifié sur un vrai A6000
 * en mode M par a6000-fw-decomp (journal de tests T025, outil RemoteShutter) ; le SENS d'un
 * cran n'y est pas documenté et se découvre à l'usage ({@link ShutterStepper}).
 */
package com.reva6000mp.photo;

public interface ExposureControl {
    /** Vitesse actuelle {numérateur, dénominateur} en secondes. */
    int[] getShutterSpeed() throws Exception;

    /** Décale la vitesse d'un cran (signe +1/−1, sens à découvrir). */
    void adjustShutterSpeed(int direction) throws Exception;
}
