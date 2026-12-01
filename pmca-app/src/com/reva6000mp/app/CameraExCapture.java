/*
 * RevA6000mp — outils photo (Phase 1.2), glue Android. GPLv3. Voir LICENSE.
 *
 * Adaptateur du cœur Capture vers l'API Scalar réelle
 * com.sony.scalar.hardware.CameraEx (via OpenMemories-Framework).
 *
 * NOTE : dépend de com.sony.scalar.* — ne se compile PAS dans le conteneur de dev.
 * À VALIDER d'abord dans a6000-qemu puis sur boîtier (protocole de sécurité) :
 * les déclenchements réels (BULB directShutter, burstableTakePicture,
 * shiftFocusPosition) ne sont pas exécutés par les tests. Le cycle de vie du
 * CameraEx (open/reopen) est détenu par l'activité et passé au constructeur ;
 * cet adaptateur ne fait que traduire les actions de séquencement.
 *
 * Correspondance (API vérifiée dans les stubs du framework) :
 *   takePicture()  -> burstableTakePicture()
 *   bulb(ms)       -> startDirectShutter() ; attente ms ; stopDirectShutter(cb)
 *   focusShift(n)  -> shiftFocusPosition(n)
 */
package com.reva6000mp.app;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sony.scalar.hardware.CameraEx;

import com.reva6000mp.photo.Capture;

public final class CameraExCapture implements Capture {
    /** Marge d'attente du callback de fin d'obturateur au-delà de la pose. */
    private static final long STOP_CALLBACK_SLACK_MS = 5000;

    private final CameraEx camera;

    /** Le CameraEx doit déjà être ouvert (open/reopen) et en mode photo par l'activité. */
    public CameraExCapture(CameraEx camera) {
        if (camera == null) throw new IllegalArgumentException("camera null");
        this.camera = camera;
    }

    public void open() {
        // Cycle de vie détenu par l'activité ; rien à faire ici.
    }

    public void takePicture() {
        camera.burstableTakePicture();
    }

    public void bulb(long millis) throws InterruptedException {
        camera.startDirectShutter();
        try {
            if (millis > 0) Thread.sleep(millis);
        } finally {
            final CountDownLatch done = new CountDownLatch(1);
            camera.stopDirectShutter(new CameraEx.DirectShutterStoppedCallback() {
                public void onShutterStopped(CameraEx cam) {
                    done.countDown();
                }
            });
            // On attend la confirmation de fermeture pour ne pas enchaîner trop tôt.
            done.await(millis + STOP_CALLBACK_SLACK_MS, TimeUnit.MILLISECONDS);
        }
    }

    public void focusShift(int steps) {
        camera.shiftFocusPosition(steps);
    }

    public void close() {
        // Cycle de vie détenu par l'activité.
    }
}
