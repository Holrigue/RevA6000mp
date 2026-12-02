/*
 * RevA6000mp — outils photo + télécommande, glue Android. GPLv3. Voir LICENSE.
 *
 * Adaptateur du cœur (Capture, ExposureControl) vers l'API Scalar réelle
 * com.sony.scalar.hardware.CameraEx, sur le modèle de RemoteShutter d'a6000-fw-decomp,
 * EXÉCUTÉ SUR UN VRAI A6000 (journal de tests T002–T025) :
 *   - ouverture CameraEx.open(0, null) puis getNormalCamera(), réessayée (la réouverture juste
 *     après une libération échoue parfois : « Fail to connect to cameraex service ») ;
 *   - déclenchement Camera.takePicture(null, null, callback), SANS preview (le boîtier n'en a pas
 *     besoin ; l'activité garde une SurfaceView de 1 px comme RemoteShutter) ;
 *   - vitesse : adjustShutterSpeed(±1) + ParametersModifier.getShutterSpeed() (T025).
 * Tous les appels caméra passent par le thread UI (les callbacks y arrivent) ; le thread de la
 * série attend leur résultat. La caméra est libérée à la fin de chaque série (close()).
 *
 * NON VALIDÉ ici : focusShift (shiftFocusPosition) et bulb (startDirectShutter) — à valider dans
 * a6000-qemu puis sur boîtier. À vérifier aussi : la photo de takePicture est-elle enregistrée sur
 * la carte par le boîtier (DCIM) ? RemoteShutter recopiait le JPEG du callback lui-même.
 * NOTE : dépend de com.sony.scalar.* — ne se compile qu'avec build.sh (stubs).
 */
package com.reva6000mp.app;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Pair;

import com.sony.scalar.hardware.CameraEx;

import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.RemoteJobs;

public final class CameraExCapture implements Capture, ExposureControl, RemoteJobs.Camera {
    private static final String TAG = "RevA6000mp";
    /** Délai max entre takePicture et son callback (pose ≤ 30 s + traitement). */
    private static final long PICTURE_TIMEOUT_MS = 60000;
    private static final long UI_TIMEOUT_MS = 10000;
    private static final long STOP_CALLBACK_SLACK_MS = 5000;
    private static final int OPEN_TRIES = 6;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private CameraEx cameraEx;      // accédés uniquement sur le thread UI
    private Camera camera;
    /** Vrai entre open() et close() (une série) : sinon les lectures de vitesse sont ponctuelles. */
    private volatile boolean session;

    // ---------------------------------------------------------------- RemoteJobs.Camera

    public Capture capture() { return this; }

    public ExposureControl exposure() { return this; }

    // ---------------------------------------------------------------- Capture

    public void open() throws Exception {
        onUi(new Callable<Void>() { public Void call() throws Exception { ensureOpen(); return null; } });
        session = true;
    }

    public void takePicture() throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Integer> size = new AtomicReference<Integer>();
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                ensureOpen();
                camera.takePicture(null, null, new Camera.PictureCallback() {
                    public void onPictureTaken(byte[] data, Camera c) {
                        size.set(data == null ? 0 : data.length);
                        done.countDown();
                    }
                });
                return null;
            }
        });
        if (!done.await(PICTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("pas de retour du boîtier après le déclenchement");
        }
        Log.i(TAG, "photo prise, jpeg " + size.get() + " o");
    }

    public void bulb(final long millis) throws Exception {
        onUi(new Callable<Void>() { public Void call() throws Exception { ensureOpen(); cameraEx.startDirectShutter(); return null; } });
        try {
            if (millis > 0) Thread.sleep(millis);
        } finally {
            final CountDownLatch done = new CountDownLatch(1);
            onUi(new Callable<Void>() {
                public Void call() {
                    cameraEx.stopDirectShutter(new CameraEx.DirectShutterStoppedCallback() {
                        public void onShutterStopped(CameraEx cam) { done.countDown(); }
                    });
                    return null;
                }
            });
            done.await(millis + STOP_CALLBACK_SLACK_MS, TimeUnit.MILLISECONDS);
        }
    }

    public void focusShift(final int steps) throws Exception {
        onUi(new Callable<Void>() { public Void call() throws Exception { ensureOpen(); cameraEx.shiftFocusPosition(steps); return null; } });
    }

    public void close() {
        session = false;
        try {
            onUi(new Callable<Void>() { public Void call() { releaseCamera(); return null; } });
        } catch (Exception e) {
            Log.e(TAG, "release", e);
        }
    }

    // ---------------------------------------------------------------- ExposureControl

    public int[] getShutterSpeed() throws Exception {
        return onUi(new Callable<int[]>() {
            public int[] call() throws Exception {
                boolean transient_ = cameraEx == null;
                ensureOpen();
                try {
                    Pair<Integer, Integer> p = cameraEx.createParametersModifier(camera.getParameters()).getShutterSpeed();
                    if (p == null || p.first == null || p.second == null) return null;
                    return new int[] {p.first.intValue(), p.second.intValue()};
                } finally {
                    if (transient_ && !session) releaseCamera();   // lecture ponctuelle (validation)
                }
            }
        });
    }

    public void adjustShutterSpeed(final int direction) throws Exception {
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                boolean transient_ = cameraEx == null;
                ensureOpen();
                try {
                    cameraEx.adjustShutterSpeed(direction);
                } finally {
                    if (transient_ && !session) releaseCamera();
                }
                return null;
            }
        });
    }

    /** Libère la caméra (sortie de l'app). */
    public void shutdown() {
        close();
    }

    // ---------------------------------------------------------------- interne (thread UI)

    private void ensureOpen() throws Exception {
        if (cameraEx != null) return;
        Exception last = null;
        for (int i = 0; i < OPEN_TRIES; i++) {
            try {
                cameraEx = CameraEx.open(0, null);
                camera = cameraEx.getNormalCamera();
                return;
            } catch (Exception e) {
                last = e;
                releaseCamera();
                Thread.sleep(400);     // comme RemoteShutter : brève attente avant de réessayer
            }
        }
        throw new IllegalStateException("impossible d'ouvrir l'appareil photo", last);
    }

    private void releaseCamera() {
        try {
            if (cameraEx != null) cameraEx.release();
        } catch (Throwable t) {
            Log.e(TAG, "release", t);
        }
        cameraEx = null;
        camera = null;
    }

    /** Exécute sur le thread UI et attend le résultat (direct si on y est déjà). */
    private <T> T onUi(final Callable<T> c) throws Exception {
        if (Looper.myLooper() == Looper.getMainLooper()) return c.call();
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<T> result = new AtomicReference<T>();
        final AtomicReference<Exception> error = new AtomicReference<Exception>();
        ui.post(new Runnable() {
            public void run() {
                try {
                    result.set(c.call());
                } catch (Exception e) {
                    error.set(e);
                } finally {
                    done.countDown();
                }
            }
        });
        if (!done.await(UI_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            throw new IllegalStateException("le boîtier ne répond pas (thread UI occupé)");
        }
        if (error.get() != null) throw error.get();
        return result.get();
    }
}
