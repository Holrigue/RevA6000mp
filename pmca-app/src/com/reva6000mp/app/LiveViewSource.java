/*
 * RevA6000mp — source live-view (Phase 2.2), glue Android. GPLv3. Voir LICENSE.
 *
 * Abstraction qui fournit le plan de luma (Y) de chaque image du live-view à
 * l'overlay de monitoring. L'implémentation réelle (CameraExLiveView) dépend de la
 * façon dont le boîtier expose ses images de prévisualisation — point INCERTAIN à
 * établir et valider dans a6000-qemu : sur ces boîtiers Sony, le live-view ne passe
 * pas par l'API Camera standard. Pistes : callback de prévisualisation CameraEx,
 * lecture d'un buffer partagé, ou capture de la surface d'affichage.
 */
package com.reva6000mp.app;

import com.reva6000mp.monitor.LumaFrame;

public interface LiveViewSource {
    interface FrameCallback {
        /** Appelé à chaque image ; {@code luma} peut être réutilisé, copier si conservé. */
        void onFrame(LumaFrame luma);
    }

    /** Démarre la livraison des images. */
    void start(FrameCallback cb) throws Exception;

    /** Arrête la livraison (idempotent). */
    void stop();
}
