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
 *   getShutterSpeed()       -> createParametersModifier(getNormalCamera().getParameters()).getShutterSpeed()
 *   adjustShutterSpeed(dir) -> adjustShutterSpeed(dir)   (bracketing étendu, mode M)
 * Les deux derniers suivent RemoteShutter d'a6000-fw-decomp, validé sur A6000 (journal T025).
 */
package com.reva6000mp.app;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.sony.scalar.hardware.CameraEx;

import android.util.Pair;

import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;

public final class CameraExCapture implements Capture, ExposureControl {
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

    public int[] getShutterSpeed() {
        CameraEx.ParametersModifier pm =
                camera.createParametersModifier(camera.getNormalCamera().getParameters());
        Pair<Integer, Integer> p = pm.getShutterSpeed();
        if (p == null || p.first == null || p.second == null) return null;
        return new int[] {p.first.intValue(), p.second.intValue()};
    }

    public void adjustShutterSpeed(int direction) {
        camera.adjustShutterSpeed(direction);
    }

    public void close() {
        // Cycle de vie détenu par l'activité.
    }
}
