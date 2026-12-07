/*
 * RevA6000mp — outils photo + télécommande, glue Android. GPLv3. Voir LICENSE.
 *
 * Adaptateur du cœur (Capture, ExposureControl) vers com.sony.scalar.hardware.CameraEx, PAR
 * RÉFLEXION, exactement comme les deux apps qui fonctionnent sur un vrai A6000 :
 *   - recipe-lab (MainActivity.openCamera) : Class.forName + getMethod("open", int, OpenOptions) ;
 *   - RemoteShutter d'a6000-fw-decomp (journal T002–T025) : open/getNormalCamera/takePicture/release.
 * Ne JAMAIS référencer la classe CameraEx directement : la charger via la résolution de nos propres
 * classes a provoqué dans a6000-qemu « Could not load classes associated with CameraEx » et des
 * « recursive native library load attempt (libcameraex_jni.so) ».
 *
 * Fil d'exécution : chaque appel caméra est posté sur le thread UI (les callbacks y arrivent) ; le
 * thread de la série attend. Les réessais d'ouverture attendent sur le thread de la série, jamais
 * sur le thread UI. La caméra est libérée à la fin de chaque série (close()).
 *
 * À VALIDER (a6000-qemu puis boîtier) : enregistrement de la photo dans DCIM, shiftFocusPosition,
 * startDirectShutter, et le Wi-Fi station pendant que la caméra est ouverte.
 */
package com.reva6000mp.app;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Pair;

import com.reva6000mp.diag.SupportProbe;
import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.RemoteJobs;
import com.reva6000mp.web.DiagLog;

public final class CameraExCapture implements Capture, ExposureControl, RemoteJobs.Camera {
    private static final String TAG = "RevA6000mp";
    private static final String CAMERA_EX = "com.sony.scalar.hardware.CameraEx";
    /** Délai max entre takePicture et son callback (pose ≤ 30 s + traitement). */
    /** Délai max entre takePicture et son callback (pose ≤ 30 s, traitement compris). Au-delà, la
     *  caméra est déclarée indisponible (vu dans a6000-qemu : le callback ne revient jamais). */
    private static final long PICTURE_TIMEOUT_MS = 45000;
    private static final long UI_TIMEOUT_MS = 30000;
    private static final long STOP_CALLBACK_SLACK_MS = 5000;
    private static final int OPEN_TRIES = 6;
    private static final long OPEN_RETRY_MS = 400;

    /** Appelé autour d'une série (extinction auto coupée, etc.). */
    public interface SessionListener {
        void onSessionStart();
        void onSessionEnd();
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SessionListener sessionListener;
    private Object cameraEx;        // accédés uniquement sur le thread UI
    private Camera camera;
    /** Vrai entre open() et close() (une série) : sinon les lectures de vitesse sont ponctuelles. */
    private volatile boolean session;
    /** null = utilisable ; sinon la raison (sondage au démarrage, ou thread UI bloqué). */
    private volatile String unavailable = "vérification de l'appareil photo en cours, réessaie dans quelques secondes";
    private volatile String step = "aucune";
    /**
     * Vrai entre takePicture et son callback. Tant qu'une photo est en attente, on ne libère JAMAIS la
     * caméra : dans a6000-qemu, release() pendant une prise jamais revenue fige le thread UI, puis tout
     * le système invité. Mieux vaut garder la caméra ouverte et laisser l'app quitter normalement.
     */
    private volatile boolean picturePending;

    /** Journal sur la carte (null = aucun) : le vrai boîtier n'a pas de logcat accessible. */
    private final DiagLog diag;

    public CameraExCapture(SessionListener listener, DiagLog diag) {
        this.sessionListener = listener;
        this.diag = diag;
    }

    /**
     * Libération différée après une lecture ponctuelle (validation d'un bracketing) : enchaîner
     * ouverture / libération / ouverture fait claquer l'obturateur à chaque fois sur le vrai boîtier
     * (rafale de déclics observée le 2026-12-03). On garde donc la caméra ouverte quelques secondes,
     * le temps que la série démarre ; sinon on la rend.
     */
    private static final long IDLE_RELEASE_MS = 15000;
    private final Runnable idleRelease = new Runnable() {
        public void run() {
            if (!session && !picturePending && cameraEx != null) {
                step("libération (inactivité)");
                releaseCamera();
            }
        }
    };

    // ---------------------------------------------------------------- RemoteJobs.Camera

    public Capture capture() { return this; }

    public ExposureControl exposure() { return this; }

    public String unavailableReason() { return unavailable; }

    public String currentStep() { return step; }

    private void step(String s) {
        step = s;
        Log.i(TAG, "caméra : " + s);
        if (diag != null) diag.info("caméra : " + s);
    }

    /**
     * Charge la classe CameraEx HORS du thread UI, une fois, avec un délai. Dans a6000-qemu, son
     * chargement échoue (« Could not load classes associated with CameraEx », la caméra des apps PMCA
     * n'y est pas encore émulée) : la télécommande le dit au lieu de se bloquer.
     */
    public void probe() {
        final Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    step("sondage : chargement de CameraEx");
                    Class<?> cx = Class.forName(CAMERA_EX);
                    cx.getMethod("open", int.class, Class.forName(CAMERA_EX + "$OpenOptions"));
                    cx.getMethod("getNormalCamera");
                    unavailable = null;
                    // Ne prouve pas que la caméra marche : dans a6000-qemu la classe se charge malgré
                    // « Could not load classes associated with CameraEx ». Le délai sur le retour de la
                    // photo (et sur le thread UI) couvre ce cas au premier déclenchement.
                    step("classe CameraEx chargée");
                } catch (Throwable e) {
                    unavailable = "CameraEx ne se charge pas (" + cause(e) + ")";
                    step("sondage en échec : " + cause(e));
                }
            }
        }, "reva-camera-probe");
        t.setDaemon(true);
        t.start();
        new Thread(new Runnable() {
            public void run() {
                try {
                    t.join(20000);
                } catch (InterruptedException ignored) {
                    return;
                }
                if (t.isAlive()) {
                    unavailable = "CameraEx ne se charge pas (délai de 20 s dépassé)";
                    step("sondage bloqué");
                }
            }
        }, "reva-camera-probe-wd").start();
    }

    // ---------------------------------------------------------------- Capture

    public void open() throws Exception {
        if (sessionListener != null) sessionListener.onSessionStart();
        session = true;
        ui.removeCallbacks(idleRelease);
        step("ouverture");
        ensureOpen();
        step("ouverte");
        checkDriveMode();
        checkQuality();
    }

    /**
     * Déclenchement calqué À LA LETTRE sur RemoteShutter (a6000-fw-decomp, Main.shoot, qui enregistre
     * JPEG + ARW sur un vrai A6000) : dans un seul passage sur le thread UI, on LIBÈRE la caméra, on la
     * ROUVRE (réessais 400 ms) et on appelle takePicture sur cette instance neuve, sans aucun appel de
     * paramètres entre les deux ; la caméra est libérée dans le callback.
     * Vrai A6000, 2026-12-03 : takePicture appelé juste après createParametersModifier(getParameters())
     * sur la même instance → le boîtier a redémarré (aucune exception Java, horloge repartie à zéro).
     * Les réglages faits avant (vitesse du bracketing) sont conservés par le boîtier (T025).
     */
    public void takePicture() throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Integer> size = new AtomicReference<Integer>();
        step("déclenchement : libération + réouverture + takePicture (comme RemoteShutter)");
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                releaseCamera();
                Exception last = null;
                for (int i = 0; i < OPEN_TRIES && cameraEx == null; i++) {
                    try {
                        Class<?> cx = Class.forName(CAMERA_EX);
                        Method open = cx.getMethod("open", int.class, Class.forName(CAMERA_EX + "$OpenOptions"));
                        cameraEx = open.invoke(null, 0, null);
                        camera = (Camera) cx.getMethod("getNormalCamera").invoke(cameraEx);
                    } catch (Exception e) {
                        last = e;
                        releaseCamera();
                        Thread.sleep(OPEN_RETRY_MS);   // RemoteShutter attend aussi sur le thread UI
                    }
                }
                if (cameraEx == null) throw new IllegalStateException("impossible de rouvrir l'appareil photo : " + cause(last), last);
                picturePending = true;
                camera.takePicture(null, null, new Camera.PictureCallback() {
                    public void onPictureTaken(byte[] data, Camera c) {
                        size.set(data == null ? 0 : data.length);
                        picturePending = false;
                        releaseCamera();                 // comme RemoteShutter : libérée dans le callback
                        done.countDown();
                    }
                });
                return null;
            }
        });
        step("attente du retour de la photo");
        if (!done.await(PICTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            unavailable = "la caméra n'a pas renvoyé la photo (" + (PICTURE_TIMEOUT_MS / 1000)
                    + " s) — quitter et relancer l'app";
            if (!uiResponds()) unavailable += " (thread UI bloqué)";
            step("photo jamais revenue");
            throw new IllegalStateException(unavailable);
        }
        step("photo prise, jpeg " + size.get() + " o (caméra libérée)");
    }

    public void bulb(final long millis) throws Exception {
        ensureOpen();
        onUi(new Callable<Void>() { public Void call() throws Exception { call0("startDirectShutter"); return null; } });
        try {
            if (millis > 0) Thread.sleep(millis);
        } finally {
            // stopDirectShutter(callback) : le callback est une interface Sony, créée par proxy.
            final CountDownLatch done = new CountDownLatch(1);
            onUi(new Callable<Void>() {
                public Void call() throws Exception {
                    Class<?> cbType = Class.forName(CAMERA_EX + "$DirectShutterStoppedCallback");
                    Object cb = java.lang.reflect.Proxy.newProxyInstance(cbType.getClassLoader(), new Class<?>[] {cbType},
                            new java.lang.reflect.InvocationHandler() {
                                public Object invoke(Object p, Method m, Object[] a) {
                                    if (m.getName().equals("onShutterStopped")) done.countDown();
                                    return null;
                                }
                            });
                    cameraEx.getClass().getMethod("stopDirectShutter", cbType).invoke(cameraEx, cb);
                    return null;
                }
            });
            done.await(millis + STOP_CALLBACK_SLACK_MS, TimeUnit.MILLISECONDS);
        }
    }

    public void focusShift(final int steps) throws Exception {
        ensureOpen();
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                cameraEx.getClass().getMethod("shiftFocusPosition", int.class).invoke(cameraEx, steps);
                return null;
            }
        });
    }

    public void close() {
        session = false;
        if (picturePending) {
            step("libération évitée : une photo est encore en attente (la libérer bloquerait le boîtier)");
            if (sessionListener != null) sessionListener.onSessionEnd();
            return;
        }
        if (unavailable != null && unavailable.contains("thread UI")) {
            // Le thread UI ne répond plus : la libération ne pourrait pas s'y exécuter.
            step("libération impossible (thread UI bloqué)");
            if (sessionListener != null) sessionListener.onSessionEnd();
            return;
        }
        step("libération");
        try {
            onUi(new Callable<Void>() { public Void call() { releaseCamera(); return null; } });
        } catch (Exception e) {
            Log.e(TAG, "release", e);
        } finally {
            if (sessionListener != null) sessionListener.onSessionEnd();
        }
    }

    // ---------------------------------------------------------------- ExposureControl

    public int[] getShutterSpeed() throws Exception {
        boolean transientOpen = !session && !isOpen();
        ensureOpen();
        try {
            int[] f = onUi(new Callable<int[]>() {
                public int[] call() throws Exception {
                    Method create = cameraEx.getClass().getMethod("createParametersModifier", Camera.Parameters.class);
                    Object pm = create.invoke(cameraEx, camera.getParameters());
                    Pair<?, ?> p = (Pair<?, ?>) pm.getClass().getMethod("getShutterSpeed").invoke(pm);
                    if (p == null || !(p.first instanceof Integer) || !(p.second instanceof Integer)) return null;
                    return new int[] {((Integer) p.first).intValue(), ((Integer) p.second).intValue()};
                }
            });
            // Trace du bracketing : vitesse de départ, relecture après chaque cran, restauration.
            if (diag != null) diag.info("vitesse lue : " + (f == null ? "?" : f[0] + "/" + f[1]));
            return f;
        } finally {
            // Lecture ponctuelle (validation d'un plan) : libération différée, pas immédiate.
            if (transientOpen) {
                ui.removeCallbacks(idleRelease);
                ui.postDelayed(idleRelease, IDLE_RELEASE_MS);
            }
        }
    }

    /**
     * Inventaire en LECTURE SEULE de ce que le boîtier accepte (menu de l'app, docs/menu-app-reglages.md) :
     * lectures {@code getSupported…}/{@code is…Supported}/{@code getMax…}/{@code getMin…}/{@code get…} sur
     * {@code Camera.Parameters} et {@code CameraEx.ParametersModifier}, plus {@code flatten()}. Aucun {@code set…},
     * aucun {@code setParameters} : la caméra n'est que lue. Ouverture ponctuelle comme {@link #getShutterSpeed()}.
     */
    public String supportedJson() throws Exception {
        boolean transientOpen = !session && !isOpen();
        if (diag != null) diag.info("inventaire des réglages : début (lecture seule)");
        ensureOpen();
        try {
            String j = onUi(new Callable<String>() {
                public String call() throws Exception {
                    Camera.Parameters p = camera.getParameters();
                    Object pm = null;
                    String pmError = null;
                    try {
                        Method create = cameraEx.getClass().getMethod("createParametersModifier", Camera.Parameters.class);
                        pm = create.invoke(cameraEx, p);
                    } catch (Throwable t) {
                        pmError = cause(t);
                    }
                    List<Object[]> sections = new ArrayList<Object[]>();
                    sections.add(new Object[] {"Camera.Parameters", p});
                    sections.add(new Object[] {"CameraEx.ParametersModifier", pm});
                    List<String[]> notes = new ArrayList<String[]>();
                    notes.add(new String[] {"mode", "lecture seule : aucun set…, aucun setParameters"});
                    notes.add(new String[] {"non couvert", "MediaRecorder.Parameters et AudioManager.Parameters "
                            + "(exigent un enregistreur ouvert) : à part"});
                    if (pmError != null) notes.add(new String[] {"ParametersModifier", pmError});
                    List<String[]> raw = new ArrayList<String[]>();
                    String flat;
                    try { flat = p.flatten(); } catch (Throwable t) { flat = "!" + cause(t); }
                    raw.add(new String[] {"Camera.Parameters.flatten", flat});
                    return SupportProbe.report(scalarProperty("model.name"), firmwareVersion(),
                            System.currentTimeMillis(), notes, sections, raw);
                }
            });
            if (diag != null) diag.info("inventaire des réglages : fin, " + j.length() + " caractères");
            return j;
        } finally {
            if (transientOpen) {
                ui.removeCallbacks(idleRelease);
                ui.postDelayed(idleRelease, IDLE_RELEASE_MS);
            }
        }
    }

    /** Propriété ScalarProperties (ex. « model.name »), null si indisponible (même voie que recipe-lab KeyProbe). */
    private static String scalarProperty(String key) {
        try {
            Class<?> c = Class.forName("com.sony.scalar.sysutil.ScalarProperties");
            Object v = c.getMethod("getString", String.class).invoke(null, key);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String firmwareVersion() {
        try {
            Class<?> c = Class.forName("com.sony.scalar.sysutil.ScalarProperties");
            Object v = c.getMethod("getFirmwareVersion").invoke(null);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable t) {
            return null;
        }
    }

    public void adjustShutterSpeed(final int direction) throws Exception {
        ensureOpen();
        if (diag != null) diag.info("vitesse : cran " + (direction > 0 ? "+1" : "-1"));
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                cameraEx.getClass().getMethod("adjustShutterSpeed", int.class).invoke(cameraEx, direction);
                return null;
            }
        });
    }

    /** Libère la caméra (sortie de l'app), sauf si une photo est encore en attente (voir picturePending). */
    public void shutdown() {
        session = false;
        if (picturePending) {
            Log.w(TAG, "sortie : libération de la caméra évitée (photo en attente)");
            return;
        }
        release();
    }

    public boolean picturePending() {
        return picturePending;
    }

    // ---------------------------------------------------------------- interne

    private boolean isOpen() throws Exception {
        return onUi(new Callable<Boolean>() { public Boolean call() { return cameraEx != null; } });
    }

    private void release() {
        try {
            onUi(new Callable<Void>() { public Void call() { releaseCamera(); return null; } });
        } catch (Exception e) {
            Log.e(TAG, "release", e);
        }
    }

    /** Ouvre la caméra si besoin. Les réessais attendent ICI (thread de la série), pas sur le thread UI. */
    private void ensureOpen() throws Exception {
        Exception last = null;
        for (int i = 0; i < OPEN_TRIES; i++) {
            try {
                onUi(new Callable<Void>() {
                    public Void call() throws Exception {
                        if (cameraEx != null) return null;
                        Class<?> cx = Class.forName(CAMERA_EX);
                        Method open = cx.getMethod("open", int.class, Class.forName(CAMERA_EX + "$OpenOptions"));
                        cameraEx = open.invoke(null, 0, null);
                        camera = (Camera) cx.getMethod("getNormalCamera").invoke(cameraEx);
                        return null;
                    }
                });
                return;
            } catch (Exception e) {
                last = e;
                Log.w(TAG, "ouverture caméra, essai " + (i + 1) + " : " + cause(e));
                if (diag != null) diag.warn("ouverture caméra, essai " + (i + 1) + " : " + cause(e));
                if (e instanceof UiBlocked) {
                    // Le thread UI ne répond plus (ex. CameraEx.open bloqué) : inutile d'insister.
                    unavailable = "CameraEx.open ne répond pas (thread UI bloqué) — relancer l'app";
                    throw e;
                }
                release();
                // « Fail to connect to cameraex service » juste après une libération : on réessaie.
                Thread.sleep(OPEN_RETRY_MS);
            }
        }
        throw new IllegalStateException("impossible d'ouvrir l'appareil photo : " + cause(last), last);
    }

    private void releaseCamera() {
        try {
            if (cameraEx != null) cameraEx.getClass().getMethod("release").invoke(cameraEx);
        } catch (Throwable t) {
            Log.e(TAG, "release", t);
        }
        cameraEx = null;
        camera = null;
    }

    private void call0(String name) throws Exception {
        cameraEx.getClass().getMethod(name).invoke(cameraEx);
    }

    private static String cause(Throwable t) {
        if (t == null) return "?";
        while ((t instanceof InvocationTargetException || t.getMessage() == null) && t.getCause() != null) {
            t = t.getCause();
        }
        return String.valueOf(t);
    }

    /**
     * Une série à distance suppose le mode d'entraînement « vue par vue » : en Continu, un seul
     * takePicture déclenche une rafale (vu sur le vrai A6000 le 2026-12-03). On refuse avec un
     * message clair plutôt que de changer le réglage de l'utilisateur. Si la lecture échoue
     * (API absente), on continue en le journalisant.
     */
    private void checkDriveMode() throws Exception {
        String mode = null;
        try {
            mode = onUi(new Callable<String>() {
                public String call() throws Exception {
                    Method create = cameraEx.getClass().getMethod("createParametersModifier", Camera.Parameters.class);
                    Object pm = create.invoke(cameraEx, camera.getParameters());
                    Object m = pm.getClass().getMethod("getDriveMode").invoke(pm);
                    return m == null ? null : String.valueOf(m);
                }
            });
        } catch (Exception e) {
            step("mode d'entraînement illisible (" + cause(e) + "), on continue");
            return;
        }
        step("mode d'entraînement : " + mode);
        if (mode != null && !"single".equals(mode)) {
            throw new IllegalStateException("le boîtier est en mode d'entraînement « " + mode
                    + " » : passer en « Vue par vue » (Single) pour la télécommande");
        }
    }

    /**
     * Qualité « RAW seul » interdite : un takePicture d'app avec storage-fmt=raw FAIT REDÉMARRER
     * l'A6000 (recipe-lab, issue #100 ; reproduit le 2026-12-03 sur le boîtier de l'utilisateur :
     * en RAW+JPEG la même prise fonctionne). On refuse avec un message clair, sans changer le
     * réglage. Lecture par les paramètres Android ordinaires, comme recipe-lab (Params.java).
     */
    private void checkQuality() throws Exception {
        String fmt;
        try {
            fmt = onUi(new Callable<String>() {
                public String call() {
                    return camera.getParameters().get("storage-fmt");
                }
            });
        } catch (Exception e) {
            step("qualité illisible (" + cause(e) + ") : série refusée par prudence");
            throw new IllegalStateException("qualité d'image illisible : impossible de vérifier qu'elle n'est pas en RAW seul");
        }
        step("qualité : " + fmt);
        if ("raw".equals(fmt)) {
            throw new IllegalStateException("qualité « RAW » seul : passer en « RAW+JPEG » ou « JPEG » "
                    + "(MENU → Qualité). En RAW seul, un déclenchement par une app fait redémarrer l'A6000.");
        }
    }

    /** Le thread UI exécute-t-il encore un appel posté (2 s max) ? */
    private boolean uiResponds() {
        final CountDownLatch ok = new CountDownLatch(1);
        ui.post(new Runnable() { public void run() { ok.countDown(); } });
        try {
            return ok.await(2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return false;
        }
    }

    /** Le thread UI n'a pas exécuté l'appel dans le délai. */
    static final class UiBlocked extends IllegalStateException {
        UiBlocked() { super("le boîtier ne répond pas (thread UI occupé)"); }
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
            unavailable = "le boîtier ne répond plus (thread UI bloqué) — quitter et relancer l'app";
            throw new UiBlocked();
        }
        Exception e = error.get();
        if (e instanceof InvocationTargetException && e.getCause() instanceof Exception) throw (Exception) e.getCause();
        if (e != null) throw e;
        return result.get();
    }
}
