/*
 * RevA6000mp — photo tools + remote, Android glue. GPLv3. See LICENSE.
 *
 * Adapter from the core (Capture, ExposureControl) to com.sony.scalar.hardware.CameraEx, BY
 * REFLECTION, exactly like the two apps that work on a real A6000:
 *   - recipe-lab (MainActivity.openCamera): Class.forName + getMethod("open", int, OpenOptions);
 *   - RemoteShutter from a6000-fw-decomp (log T002–T025): open/getNormalCamera/takePicture/release.
 * NEVER reference the CameraEx class directly: loading it through the resolution of our own
 * classes caused "Could not load classes associated with CameraEx" and "recursive native library
 * load attempt (libcameraex_jni.so)" in a6000-qemu.
 *
 * Threading: each camera call is posted to the UI thread (callbacks arrive there); the series
 * thread waits. Open retries wait on the series thread, never on the UI thread. The camera is
 * released at the end of each series (close()).
 *
 * TO VALIDATE (a6000-qemu then camera): photo saved to DCIM, shiftFocusPosition,
 * startDirectShutter, and Wi-Fi station mode while the camera is open.
 */
package com.reva6000mp.app;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.Pair;
import android.view.SurfaceHolder;

import com.reva6000mp.diag.SupportProbe;
import com.reva6000mp.menu.Setting;
import com.reva6000mp.monitor.PreviewHistogram;
import com.reva6000mp.menu.SettingIO;
import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.RemoteJobs;
import com.reva6000mp.web.DiagLog;

public final class CameraExCapture implements Capture, ExposureControl, RemoteJobs.Camera {
    private static final String TAG = "RevA6000mp";
    private static final String CAMERA_EX = "com.sony.scalar.hardware.CameraEx";
    /** Max delay between takePicture and its callback (exposure ≤ 30 s, processing included). Beyond
     *  it, the camera is declared unavailable (seen in a6000-qemu: the callback never comes back). */
    private static final long PICTURE_TIMEOUT_MS = 45000;
    private static final long UI_TIMEOUT_MS = 30000;
    private static final long STOP_CALLBACK_SLACK_MS = 5000;
    private static final int OPEN_TRIES = 6;
    private static final long OPEN_RETRY_MS = 400;

    /** Called around a series (auto power-off disabled, etc.). */
    public interface SessionListener {
        void onSessionStart();
        void onSessionEnd();
    }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final SessionListener sessionListener;
    private Object cameraEx;        // accessed only on the UI thread
    private Camera camera;
    /** True between open() and close() (a series): otherwise shutter speed reads are one-off. */
    private volatile boolean session;
    /** null = usable; otherwise the reason (probe at startup, or UI thread stuck). */
    private volatile String unavailable = "checking the camera, try again in a few seconds";
    private volatile String step = "aucune";
    /**
     * True between takePicture and its callback. While a photo is pending, the camera is NEVER
     * released: in a6000-qemu, release() during a shot that never came back freezes the UI thread,
     * then the whole guest system. Better keep the camera open and let the app quit normally.
     */
    private volatile boolean picturePending;

    /** Log on the card (null = none): the real camera has no accessible logcat. */
    private final DiagLog diag;

    public CameraExCapture(SessionListener listener, DiagLog diag) {
        this.sessionListener = listener;
        this.diag = diag;
    }

    /**
     * Deferred release after a one-off read (bracketing validation): chaining open / release /
     * open snaps the shutter each time on the real camera (burst of clicks observed on 2026-12-03).
     * So the camera is kept open for a few seconds, while the series starts; otherwise it is
     * handed back.
     */
    private static final long IDLE_RELEASE_MS = 15000;
    private final Runnable idleRelease = new Runnable() {
        public void run() {
            if (!session && !picturePending && cameraEx != null && !live) {
                step("release (idle)");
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
        Log.i(TAG, "camera: " + s);
        if (diag != null) diag.info("camera: " + s);
    }

    /**
     * Loads the CameraEx class OFF the UI thread, once, with a timeout. In a6000-qemu, loading it
     * fails ("Could not load classes associated with CameraEx", the PMCA app camera is not emulated
     * there yet): the remote says so instead of hanging.
     */
    public void probe() {
        final Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    step("probe: loading CameraEx");
                    Class<?> cx = Class.forName(CAMERA_EX);
                    cx.getMethod("open", int.class, Class.forName(CAMERA_EX + "$OpenOptions"));
                    cx.getMethod("getNormalCamera");
                    unavailable = null;
                    ui.post(startLive);
                    // Does not prove the camera works: in a6000-qemu the class loads despite
                    // "Could not load classes associated with CameraEx". The timeout on the photo
                    // coming back (and on the UI thread) covers this case on the first shot.
                    step("CameraEx class loaded");
                } catch (Throwable e) {
                    unavailable = "CameraEx does not load (" + cause(e) + ")";
                    step("probe failed: " + cause(e));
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
                    unavailable = "CameraEx does not load (20 s timeout exceeded)";
                    step("probe stuck");
                }
            }
        }, "reva-camera-probe-wd").start();
    }

    // ---------------------------------------------------------------- Live view

    /** Told when the live view starts or stops (to draw the quick Fn screen over it). */
    public interface LiveListener {
        void onLive(boolean on);
    }

    private volatile LiveListener liveListener;

    /** Told of each camera histogram (preview analysis), at most every HIST_MIN_MS; null when the live view stops. */
    public interface HistogramListener {
        void onHistogram(PreviewHistogram h);
    }

    private volatile HistogramListener histogramListener;
    /** Quick Fn redraws at most 5 times a second for the histogram: the camera may send one per frame. */
    private static final long HIST_MIN_MS = 200;
    private volatile long histAt;
    private volatile boolean histLogged;

    public void setHistogramListener(HistogramListener l) { histogramListener = l; }
    /** Surface the app wants the live view on (UI thread); null = no live view (paused, quitting). */
    private volatile SurfaceHolder liveHolder;
    private volatile boolean live;
    /**
     * Just (re)opened, the A6000 refuses startPreview ("startPreview failed") for a moment: asked again until it
     * takes, as recipe-lab does on the same camera (24 tries, 250 ms apart).
     */
    private static final int LIVE_TRIES = 24;
    private static final long LIVE_RETRY_MS = 250;
    private int liveTries;

    public void setLiveListener(LiveListener l) { liveListener = l; }

    /**
     * Gives the live view a new screen surface (the activity hides and shows its SurfaceView). After a series has
     * opened and released its own camera, the old surface no longer takes a preview: startPreview is refused at every
     * try (a6000-qemu, and the A6000 on 2026-12-08), while a fresh surface works as at launch.
     */
    public interface SurfaceRenewer {
        void renew();
    }

    private volatile SurfaceRenewer surfaceRenewer;

    public void setSurfaceRenewer(SurfaceRenewer r) { surfaceRenewer = r; }

    /** After a series: live view on a new surface, which calls setLiveView again (UI thread). */
    private final Runnable liveAfterSeries = new Runnable() {
        public void run() {
            SurfaceRenewer r = surfaceRenewer;
            if (r == null || liveHolder == null || live || session || picturePending) {
                startLive.run();
                return;
            }
            if (diag != null) diag.info("live view: new surface after the series");
            r.renew();
        }
    };

    public boolean live() { return live; }

    private void setLive(boolean on) {
        if (live == on) return;
        live = on;
        LiveListener l = liveListener;
        if (l != null) l.onLive(on);
    }

    /**
     * Shows the camera's live view on this surface, or stops it (null) and hands the camera back. A series
     * (photo, intervalometer…) still starts on a fresh camera without preview, exactly as validated: the live
     * view stops before it and comes back after it.
     */
    public void setLiveView(final SurfaceHolder h) {
        ui.post(new Runnable() {
            public void run() {
                liveHolder = h;
                if (h != null) {
                    startLive.run();
                } else {
                    ui.removeCallbacks(liveRetry);
                    if (!session && !picturePending) {
                        if (cameraEx != null) step("release (live view off)");
                        releaseCamera();
                    }
                }
            }
        });
    }

    private final Runnable startLive = new Runnable() {
        public void run() {
            ui.removeCallbacks(liveRetry);
            if (liveHolder == null || live) {
                if (diag != null && liveHolder == null && cameraEx == null && !session) diag.info("live view: not started (no screen surface)");
                return;
            }
            if (session || picturePending || unavailable != null) {
                if (diag != null) diag.info("live view waits (" + (session ? "series" : picturePending ? "photo pending"
                        : unavailable) + ")");
                return;
            }
            long t0 = System.currentTimeMillis();
            try {
                if (cameraEx == null) {
                    if (diag != null) diag.info("live view: opening the camera");
                    Class<?> cx = Class.forName(CAMERA_EX);
                    Method open = cx.getMethod("open", int.class, Class.forName(CAMERA_EX + "$OpenOptions"));
                    cameraEx = open.invoke(null, 0, null);
                    camera = (Camera) cx.getMethod("getNormalCamera").invoke(cameraEx);
                }
                camera.setPreviewDisplay(liveHolder);
                if (diag != null) diag.info("live view: camera ready in " + (System.currentTimeMillis() - t0) + " ms");
            } catch (Throwable t) {
                if (diag != null) diag.warn("live view: camera not ready (" + cause(t) + ")");
                releaseCamera();
                return;
            }
            liveTries = 0;
            liveRetry.run();
        }
    };

    private final Runnable liveRetry = new Runnable() {
        public void run() {
            if (liveHolder == null || camera == null || session || picturePending) {
                if (diag != null) diag.info("live view: start abandoned (" + (liveHolder == null ? "not wanted"
                        : camera == null ? "camera released" : "series") + ")");
                return;
            }
            long t1 = System.currentTimeMillis();
            try {
                camera.startPreview();
                setLive(true);
                if (framesProbed || diag == null) startAnalysis(false);
                probeFrames();
                if (diag != null) diag.info("live view on" + (liveTries > 0 ? " at try " + (liveTries + 1) : ""));
            } catch (Throwable t) {
                if (diag != null && (liveTries == 0 || liveTries % 4 == 3)) diag.info("live view: try " + (liveTries + 1)
                        + " refused after " + (System.currentTimeMillis() - t1) + " ms (" + cause(t) + ")");
                if (++liveTries < LIVE_TRIES) {
                    ui.postDelayed(this, LIVE_RETRY_MS);
                    return;
                }
                if (diag != null) diag.warn("live view did not start in " + LIVE_TRIES * LIVE_RETRY_MS + " ms: " + cause(t));
            }
        }
    };

    // ------------------------------------------------------------ live view frames (probe)
    /**
     * Zebras and focus peaking need the live view's pixels. recipe-lab found that the A6000 hands none to an app
     * (getPreviewSize fails), without saying whether frames arrive at all. Once per launch, at the first live view,
     * the three ways Android hands out frames are tried for FRAMES_PROBE_MS (recipe-lab's 4 s), and the log says how
     * many came and how big, with the CameraEx methods about the preview.
     */
    private static final int FRAMES_PROBE_MS = 4000;
    private boolean framesProbed;
    private volatile int probeFrames, probeBytes;

    private volatile int probeAnalyses;
    private volatile String probeAnalysis;
    private Object analysisCam;
    private Method analysisSet;

    /**
     * CameraEx.setPreviewAnalizeListener / AnalizedData (listed by the probe in a6000-qemu): what Sony's preview
     * analysis hands out, maybe a histogram. Logs the listener's method and AnalizedData's fields, then listens
     * during the probe and logs the first call's field values.
     */
    private void startAnalysis(boolean probe) {
        if (probe) {
            probeAnalyses = 0;
            probeAnalysis = null;
        }
        if (analysisSet != null) return;
        try {
            Class<?> cx = Class.forName(CAMERA_EX);
            Class<?> lc = Class.forName(CAMERA_EX + "$PreviewAnalizeListener");
            Class<?> dc = Class.forName(CAMERA_EX + "$AnalizedData");
            StringBuilder b = new StringBuilder();
            for (Method m : lc.getMethods()) {
                if (m.getDeclaringClass() == lc) b.append(' ').append(m.getName()).append(java.util.Arrays.toString(m.getParameterTypes()));
            }
            b.append(" | AnalizedData:");
            for (java.lang.reflect.Field f : dc.getFields()) {
                b.append(' ').append(f.getType().getSimpleName()).append(' ').append(f.getName());
                if (!f.getType().isPrimitive() && !f.getType().isArray() && f.getType() != String.class) {
                    b.append(" {");
                    for (java.lang.reflect.Field g : f.getType().getFields()) b.append(' ').append(g.getType().getSimpleName()).append(' ').append(g.getName());
                    b.append(" }");
                }
            }
            if (probe && diag != null) diag.info("frames probe: PreviewAnalizeListener" + b);
            Object listener = java.lang.reflect.Proxy.newProxyInstance(lc.getClassLoader(), new Class<?>[] {lc},
                    new java.lang.reflect.InvocationHandler() {
                        public Object invoke(Object proxy, Method m, Object[] args) {
                            if (m.getDeclaringClass() == Object.class) {
                                if ("hashCode".equals(m.getName())) return System.identityHashCode(proxy);
                                if ("equals".equals(m.getName())) return proxy == args[0];
                                return "PreviewAnalizeProbe";
                            }
                            if (probeAnalyses++ == 0) probeAnalysis = m.getName() + " " + describe(args, 1);
                            onAnalysis(args);
                            return null;
                        }
                    });
            analysisSet = cx.getMethod("setPreviewAnalizeListener", lc);
            analysisCam = cameraEx;
            analysisSet.invoke(analysisCam, listener);
        } catch (Throwable t) {
            if (diag != null) diag.info((probe ? "frames probe: " : "histogram: ") + "preview analysis not available ("
                    + cause(t) + ")");
            analysisSet = null;
        }
    }

    /** One preview analysis: AnalizedData.hist (short[] R, G, B, Y) to the histogram listener, throttled. */
    private void onAnalysis(Object[] args) {
        HistogramListener l = histogramListener;
        if (l == null || args == null || args.length == 0 || args[0] == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (now - histAt < HIST_MIN_MS) return;
        histAt = now;
        try {
            Object hist = args[0].getClass().getField("hist").get(args[0]);
            if (hist == null) return;
            Class<?> hc = hist.getClass();
            PreviewHistogram h = PreviewHistogram.of((short[]) hc.getField("R").get(hist), (short[]) hc.getField("G").get(hist),
                    (short[]) hc.getField("B").get(hist), (short[]) hc.getField("Y").get(hist));
            if (h != null && !histLogged && diag != null) {
                histLogged = true;
                diag.info("histogram: camera histogram shown in quick Fn (" + h.bins + " bins, " + h.total + " pixels)");
            }
            l.onHistogram(h);
        } catch (Throwable t) {
            if (!histLogged && diag != null) {
                histLogged = true;
                diag.info("histogram: AnalizedData not read (" + cause(t) + ")");
            }
        }
    }

    private void stopAnalysis() {
        HistogramListener l = histogramListener;
        if (l != null) l.onHistogram(null);
        if (analysisSet == null) return;
        try {
            if (analysisCam == cameraEx) analysisSet.invoke(analysisCam, new Object[] {null});
        } catch (Throwable t) {
            if (diag != null) diag.info("histogram: preview analysis listener not removed (" + cause(t) + ")");
        }
        analysisSet = null;
        analysisCam = null;
    }

    /** The public fields of each argument, arrays shortened: what a callback carried. */
    private static String describe(Object[] args, int depth) {
        StringBuilder b = new StringBuilder();
        if (args == null) return "()";
        for (Object a : args) {
            if (a == null) { b.append("[null]"); continue; }
            b.append('[').append(a.getClass().getSimpleName());
            for (java.lang.reflect.Field f : a.getClass().getFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                try {
                    Object v = f.get(a);
                    String t;
                    if (v instanceof int[]) {
                        int[] x = (int[]) v;
                        t = "int[" + x.length + "]" + java.util.Arrays.toString(java.util.Arrays.copyOf(x, Math.min(8, x.length)));
                    } else if (v instanceof short[]) {
                        short[] x = (short[]) v;
                        long sum = 0;
                        for (short e : x) sum += e;
                        t = "short[" + x.length + "] sum " + sum;
                    } else if (v instanceof byte[]) {
                        t = "byte[" + ((byte[]) v).length + "]";
                    } else if (depth > 0 && v != null && !(v instanceof Number) && !(v instanceof String) && !(v instanceof Boolean)
                            && v.getClass().getFields().length > 0) {
                        t = describe(new Object[] {v}, depth - 1);
                    } else {
                        t = String.valueOf(v);
                    }
                    b.append(' ').append(f.getName()).append('=').append(t);
                } catch (Throwable t) {
                    b.append(' ').append(f.getName()).append("=?");
                }
            }
            b.append(']');
        }
        return b.toString();
    }

    private void probeFrames() {
        if (framesProbed || camera == null || diag == null) return;
        framesProbed = true;
        final Camera cam = camera;
        String size, format;
        try {
            Camera.Size z = cam.getParameters().getPreviewSize();
            size = z == null ? "null" : z.width + "x" + z.height;
        } catch (Throwable t) {
            size = "refused (" + cause(t) + ")";
        }
        try {
            format = String.valueOf(cam.getParameters().getPreviewFormat());
        } catch (Throwable t) {
            format = "refused (" + cause(t) + ")";
        }
        diag.info("frames probe: preview size " + size + ", format " + format);
        try {
            StringBuilder b = new StringBuilder();
            for (Method m : Class.forName(CAMERA_EX).getMethods()) {
                String n = m.getName();
                if (n.matches("(?i).*(preview|analiz|analyz|histogram|frame|buffer).*")) b.append(' ').append(n);
            }
            for (Class<?> c : Class.forName(CAMERA_EX).getClasses()) {
                String n = c.getSimpleName();
                if (n.matches("(?i).*(preview|analiz|analyz|histogram|frame).*")) b.append(" class:").append(n);
            }
            diag.info("frames probe: CameraEx methods:" + b);
        } catch (Throwable t) {
            diag.info("frames probe: CameraEx not listed (" + cause(t) + ")");
        }
        startAnalysis(true);
        probeFrames = 0;
        probeBytes = 0;
        Camera.PreviewCallback cb = new Camera.PreviewCallback() {
            public void onPreviewFrame(byte[] data, Camera c) {
                probeFrames++;
                if (data != null) {
                    probeBytes = data.length;
                    try { c.addCallbackBuffer(data); } catch (Throwable t) { }
                }
            }
        };
        try { cam.setPreviewCallback(cb); } catch (Throwable t) { diag.info("frames probe: setPreviewCallback refused: " + cause(t)); }
        try { cam.setOneShotPreviewCallback(cb); } catch (Throwable t) { diag.info("frames probe: setOneShotPreviewCallback refused: " + cause(t)); }
        try {
            cam.addCallbackBuffer(new byte[1920 * 1080 * 2]);
            cam.setPreviewCallbackWithBuffer(cb);
        } catch (Throwable t) {
            diag.info("frames probe: setPreviewCallbackWithBuffer refused: " + cause(t));
        }
        ui.postDelayed(new Runnable() {
            public void run() {
                if (diag != null) diag.info("frames probe: " + probeFrames + " frame(s) in " + FRAMES_PROBE_MS + " ms"
                        + (probeFrames > 0 ? ", " + probeBytes + " bytes each" : ""));
                if (diag != null) diag.info("frames probe: " + probeAnalyses + " preview analysis call(s)"
                        + (probeAnalysis != null ? ", first: " + probeAnalysis : ""));
                if (camera == cam) {
                    try { cam.setPreviewCallback(null); } catch (Throwable t) { }
                }
            }
        }, FRAMES_PROBE_MS);
    }

    /** Before a series: the camera is handed back so the series opens a fresh one, as before the live view. */
    private void stopLiveForSeries() throws Exception {
        onUi(new Callable<Void>() {
            public Void call() {
                ui.removeCallbacks(liveRetry);
                if (live || (liveHolder != null && cameraEx != null)) {
                    step("live view stopped for the series");
                    releaseCamera();
                }
                return null;
            }
        });
    }

    // ---------------------------------------------------------------- Capture

    public void open() throws Exception {
        if (sessionListener != null) sessionListener.onSessionStart();
        session = true;
        ui.removeCallbacks(idleRelease);
        try {
            stopLiveForSeries();
            step("ouverture");
            ensureOpen();
            step("ouverte");
            checkDriveMode();
            checkQuality();
        } catch (Exception e) {
            // A refused series (drive mode, RAW only) must end the session it started: the jobs call
            // open() before their try/finally, so close() would never run. Seen in a6000-qemu on
            // 2026-12-07: after a refused photo the menu kept saying "a remote series is running"
            // and auto power-off stayed disabled.
            close();
            throw e;
        }
    }

    /**
     * Shutter release copied TO THE LETTER from RemoteShutter (a6000-fw-decomp, Main.shoot, which
     * saves JPEG + ARW on a real A6000): in a single pass on the UI thread, the camera is RELEASED,
     * REOPENED (400 ms retries) and takePicture is called on this fresh instance, with no parameter
     * call in between; the camera is released in the callback.
     * Real A6000, 2026-12-03: takePicture called right after createParametersModifier(getParameters())
     * on the same instance → the camera rebooted (no Java exception, clock reset to zero).
     * Settings made before (bracketing shutter speed) are kept by the camera (T025).
     */
    public void takePicture() throws Exception {
        final CountDownLatch done = new CountDownLatch(1);
        final AtomicReference<Integer> size = new AtomicReference<Integer>();
        step("shutter: release + reopen + takePicture (as RemoteShutter)");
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
                        Thread.sleep(OPEN_RETRY_MS);   // RemoteShutter also waits on the UI thread
                    }
                }
                if (cameraEx == null) throw new IllegalStateException("cannot reopen the camera: " + cause(last), last);
                picturePending = true;
                camera.takePicture(null, null, new Camera.PictureCallback() {
                    public void onPictureTaken(byte[] data, Camera c) {
                        size.set(data == null ? 0 : data.length);
                        picturePending = false;
                        releaseCamera();                 // as RemoteShutter: released in the callback
                        done.countDown();
                    }
                });
                return null;
            }
        });
        step("waiting for the photo to come back");
        if (!done.await(PICTURE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
            unavailable = "the camera did not return the photo (" + (PICTURE_TIMEOUT_MS / 1000)
                    + " s) — quit and restart the app";
            if (!uiResponds()) unavailable += " (UI thread stuck)";
            step("photo never came back");
            throw new IllegalStateException(unavailable);
        }
        step("photo taken, jpeg " + size.get() + " B (camera released)");
    }

    public void bulb(final long millis) throws Exception {
        ensureOpen();
        onUi(new Callable<Void>() { public Void call() throws Exception { call0("startDirectShutter"); return null; } });
        try {
            if (millis > 0) Thread.sleep(millis);
        } finally {
            // stopDirectShutter(callback): the callback is a Sony interface, created by proxy.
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
            step("release skipped: a photo is still pending (releasing it would hang the camera)");
            if (sessionListener != null) sessionListener.onSessionEnd();
            return;
        }
        if (unavailable != null && unavailable.contains("thread UI")) {
            // The UI thread no longer responds: the release could not run there.
            step("release impossible (UI thread stuck)");
            if (sessionListener != null) sessionListener.onSessionEnd();
            return;
        }
        step("release");
        try {
            onUi(new Callable<Void>() { public Void call() { releaseCamera(); return null; } });
        } catch (Exception e) {
            Log.e(TAG, "release", e);
        } finally {
            if (sessionListener != null) sessionListener.onSessionEnd();
        }
        ui.post(liveAfterSeries);   // does nothing unless the live view is wanted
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
            // Bracketing trace: starting speed, re-read after each step, restore.
            if (diag != null) diag.info("shutter speed read: " + (f == null ? "?" : f[0] + "/" + f[1]));
            return f;
        } finally {
            // One-off read (plan validation): deferred release, not immediate.
            if (transientOpen) {
                ui.removeCallbacks(idleRelease);
                ui.postDelayed(idleRelease, IDLE_RELEASE_MS);
            }
        }
    }

    /**
     * READ-ONLY inventory of what the camera accepts (app menu, docs/app-menu-settings.md):
     * {@code getSupported…}/{@code is…Supported}/{@code getMax…}/{@code getMin…}/{@code get…} reads on
     * {@code Camera.Parameters} and {@code CameraEx.ParametersModifier}, plus {@code flatten()}. No {@code set…},
     * no {@code setParameters}: the camera is only read. One-off open like {@link #getShutterSpeed()}.
     */
    public String supportedJson() throws Exception {
        boolean transientOpen = !session && !isOpen();
        if (diag != null) diag.info("settings inventory: start (read-only)");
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
                    notes.add(new String[] {"mode", "read-only: no set…, no setParameters"});
                    notes.add(new String[] {"not covered", "MediaRecorder.Parameters and AudioManager.Parameters "
                            + "(need an open recorder): separate"});
                    if (pmError != null) notes.add(new String[] {"ParametersModifier", pmError});
                    List<String[]> raw = new ArrayList<String[]>();
                    String flat;
                    try { flat = p.flatten(); } catch (Throwable t) { flat = "!" + cause(t); }
                    raw.add(new String[] {"Camera.Parameters.flatten", flat});
                    return SupportProbe.report(scalarProperty("model.name"), firmwareVersion(),
                            System.currentTimeMillis(), notes, sections, raw);
                }
            });
            if (diag != null) diag.info("settings inventory: end, " + j.length() + " characters");
            return j;
        } finally {
            if (transientOpen) {
                ui.removeCallbacks(idleRelease);
                ui.postDelayed(idleRelease, IDLE_RELEASE_MS);
            }
        }
    }

    // ---------------------------------------------------------------- app menu (docs/app-menu-settings.md §4 step 2)

    /**
     * Reads the menu settings (getters and their lists only, see menu/SettingIO). The camera stays open while
     * the menu is shown; {@link #menuClosed()} hands it back after the usual idle delay.
     */
    public Map<String, SettingIO.Value> menuRead(final List<Setting> settings) throws Exception {
        ensureOpen();
        ui.removeCallbacks(idleRelease);
        return onUi(new Callable<Map<String, SettingIO.Value>>() {
            public Map<String, SettingIO.Value> call() throws Exception {
                Camera.Parameters p = camera.getParameters();
                return SettingIO.readAll(settings, p, modifier(p));
            }
        });
    }

    /**
     * Writes one menu setting (runtime parameter, layer A: lost when the app quits), applies it with
     * {@code setParameters}, then reads it back from fresh parameters. Refused during a remote series or
     * while a photo is pending: the menu must not change a setting under a running shot.
     */
    public SettingIO.Value menuWrite(final Setting s, final Object value) throws Exception {
        if (session || picturePending) throw new IllegalStateException("a remote series is running");
        ensureOpen();
        ui.removeCallbacks(idleRelease);
        if (diag != null) diag.info("menu: " + s.id + " <- " + value);
        return onUi(new Callable<SettingIO.Value>() {
            public SettingIO.Value call() throws Exception {
                Camera.Parameters p = camera.getParameters();
                SettingIO.write(s, p, modifier(p), value);
                camera.setParameters(p);
                Camera.Parameters back = camera.getParameters();
                SettingIO.Value v = SettingIO.read(s, back, modifier(back));
                if (diag != null) diag.info("menu: " + s.id + " read back " + v.current
                        + (v.error == null ? "" : " (" + v.error + ")"));
                return v;
            }
        });
    }

    /** The menu is closed: release the camera after the idle delay (unless a series holds it). */
    public void menuClosed() {
        ui.removeCallbacks(idleRelease);
        ui.postDelayed(idleRelease, IDLE_RELEASE_MS);
    }

    /** ParametersModifier for these parameters, null if CameraEx refuses (then only PARAMS lines work). */
    private Object modifier(Camera.Parameters p) {
        try {
            Method create = cameraEx.getClass().getMethod("createParametersModifier", Camera.Parameters.class);
            return create.invoke(cameraEx, p);
        } catch (Throwable t) {
            if (diag != null) diag.warn("menu: no ParametersModifier (" + cause(t) + ")");
            return null;
        }
    }

    /** Camera model, e.g. "ILCE-6000" (null if unknown). */
    public static String modelName() { return scalarProperty("model.name"); }

    /** Camera firmware version, e.g. "3.21" (null if unknown). */
    public static String firmware() { return firmwareVersion(); }

    /** ScalarProperties property (e.g. "model.name"), null if unavailable (same path as recipe-lab KeyProbe). */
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
        if (diag != null) diag.info("shutter speed: step " + (direction > 0 ? "+1" : "-1"));
        onUi(new Callable<Void>() {
            public Void call() throws Exception {
                cameraEx.getClass().getMethod("adjustShutterSpeed", int.class).invoke(cameraEx, direction);
                return null;
            }
        });
    }

    /** Releases the camera (app exit), unless a photo is still pending (see picturePending). */
    public void shutdown() {
        session = false;
        if (picturePending) {
            Log.w(TAG, "exit: camera release skipped (photo pending)");
            return;
        }
        release();
    }

    public boolean picturePending() {
        return picturePending;
    }

    // ---------------------------------------------------------------- internal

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

    /** Opens the camera if needed. Retries wait HERE (series thread), not on the UI thread. */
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
                Log.w(TAG, "camera open, try " + (i + 1) + ": " + cause(e));
                if (diag != null) diag.warn("camera open, try " + (i + 1) + ": " + cause(e));
                if (e instanceof UiBlocked) {
                    // The UI thread no longer responds (e.g. CameraEx.open stuck): no point insisting.
                    unavailable = "CameraEx.open does not respond (UI thread stuck) — restart the app";
                    throw e;
                }
                release();
                // "Fail to connect to cameraex service" right after a release: retry.
                Thread.sleep(OPEN_RETRY_MS);
            }
        }
        throw new IllegalStateException("cannot open the camera: " + cause(last), last);
    }

    private void releaseCamera() {
        ui.removeCallbacks(liveRetry);
        stopAnalysis();
        setLive(false);
        try {
            if (camera != null) camera.stopPreview();
        } catch (Throwable t) {
            Log.w(TAG, "stopPreview", t);
        }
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
     * A remote series assumes the "single shooting" drive mode: in Continuous, a single
     * takePicture fires a burst (seen on the real A6000 on 2026-12-03). Refuse with a clear message
     * rather than change the user's setting. If the read fails (API missing), carry on and log it.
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
            step("drive mode unreadable (" + cause(e) + "), carrying on");
            return;
        }
        step("drive mode: " + mode);
        if (mode != null && !"single".equals(mode)) {
            throw new IllegalStateException("the camera is in drive mode \"" + mode
                    + "\": switch to \"Single Shooting\" for the remote");
        }
    }

    /**
     * "RAW only" quality is forbidden: an app takePicture with storage-fmt=raw MAKES THE A6000
     * REBOOT (recipe-lab, issue #100; reproduced on 2026-12-03 on the user's camera: in RAW+JPEG
     * the same shot works). Refuse with a clear message, without changing the setting. Read
     * through the ordinary Android parameters, like recipe-lab (Params.java).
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
            step("quality unreadable (" + cause(e) + "): series refused to be safe");
            throw new IllegalStateException("image quality unreadable: cannot check that it is not RAW only");
        }
        step("quality: " + fmt);
        if ("raw".equals(fmt)) {
            throw new IllegalStateException("quality is \"RAW\" only: switch to \"RAW & JPEG\" or \"JPEG\" "
                    + "(MENU → Quality). In RAW only, a shot fired by an app makes the A6000 reboot.");
        }
    }

    /** Does the UI thread still run a posted call (2 s max)? */
    private boolean uiResponds() {
        final CountDownLatch ok = new CountDownLatch(1);
        ui.post(new Runnable() { public void run() { ok.countDown(); } });
        try {
            return ok.await(2000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return false;
        }
    }

    /** The UI thread did not run the call in time. */
    static final class UiBlocked extends IllegalStateException {
        UiBlocked() { super("the camera does not respond (UI thread busy)"); }
    }

    /** Runs on the UI thread and waits for the result (directly if already there). */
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
            unavailable = "the camera no longer responds (UI thread stuck) — quit and restart the app";
            throw new UiBlocked();
        }
        Exception e = error.get();
        if (e instanceof InvocationTargetException && e.getCause() instanceof Exception) throw (Exception) e.getCause();
        if (e != null) throw e;
        return result.get();
    }
}
