/*
 * RevA6000mp — outils photo (Phase 1.2). GPLv3. Voir LICENSE.
 *
 * Abstraction du déclenchement. Le cœur (Sequencer) ne connaît que cette interface,
 * ce qui le rend testable avec un faux Capture. L'implémentation réelle sur boîtier
 * (CameraExCapture, glue Android) traduit chaque appel vers l'API Scalar
 * com.sony.scalar.hardware.CameraEx.
 */
package com.reva6000mp.photo;

public interface Capture {
    /** Prépare la session de capture (ouverture CameraEx, mode photo). */
    void open() throws Exception;

    /** Déclenche une image standard (vitesse réglée sur le boîtier). */
    void takePicture() throws Exception;

    /**
     * Pose longue BULB de {@code millis} : ouvre l'obturateur, attend, referme.
     * Utilisé pour les poses > 30 s sans télécommande (astro).
     */
    void bulb(long millis) throws Exception;

    /** Décale la mise au point d'un pas relatif signé (focus stacking). */
    void focusShift(int steps) throws Exception;

    /** Ferme la session. */
    void close();
}
