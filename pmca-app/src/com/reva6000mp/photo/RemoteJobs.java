/*
 * RevA6000mp — télécommande (backlog #1). GPLv3. Voir LICENSE.
 *
 * Exécute UNE série à la fois depuis la télécommande web : déclenchement simple,
 * intervallomètre, focus stacking, bracketing étendu. La série tourne sur son propre thread ;
 * {@link #status()} en donne une photo instantanée, {@link #stop()} l'annule entre deux images.
 * Les paramètres sont validés AVANT de démarrer (exception = refus, rien n'est déclenché).
 * Pur Java : le matériel est derrière {@link Camera}, remplacé par un faux en test.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class RemoteJobs {

    /** Accès au boîtier : fourni par la glue Android (CameraEx), ou un faux en test. */
    public interface Camera {
        Capture capture();
        /** Contrôle de la vitesse (bracketing) ; null si indisponible. */
        ExposureControl exposure();
        /** null si l'appareil photo est utilisable, sinon la raison (affichée telle quelle). */
        String unavailableReason();
        /** Étape en cours côté boîtier (diagnostic), ex. « ouverture », « déclenchement ». */
        String currentStep();
    }

    /** Au-delà, l'état signale que la série semble bloquée (sans l'interrompre). */
    public static final long STUCK_AFTER_MS = 90000;

    public enum Kind { SHOT, INTERVAL, FOCUS_STACK, BRACKET }

    public enum State { IDLE, RUNNING, DONE, CANCELLED, FAILED }

    /** Photo instantanée de l'état (immuable). */
    public static final class Status {
        public final State state;
        public final Kind kind;          // null si IDLE
        public final int index;          // image en cours (0-based), -1 avant la première
        public final int total;
        public final int taken;
        public final String message;     // erreur ou info, peut être null
        public final List<String> errors;

        Status(State state, Kind kind, int index, int total, int taken, String message, List<String> errors) {
            this.state = state;
            this.kind = kind;
            this.index = index;
            this.total = total;
            this.taken = taken;
            this.message = message;
            this.errors = errors;
        }

        public boolean running() {
            return state == State.RUNNING;
        }
    }

    /** Limites des séries lancées à distance (garde-fous contre une saisie aberrante). */
    public static final int MAX_INTERVAL_FRAMES = 9999;
    public static final long MIN_INTERVAL_MS = 1000;
    public static final long MAX_INTERVAL_MS = 24L * 3600 * 1000;
    public static final long MAX_START_DELAY_MS = 24L * 3600 * 1000;
    public static final int MAX_FOCUS_FRAMES = 300;
    public static final int MAX_FOCUS_STEP = 100;
    private static final int MAX_ERRORS_KEPT = 10;

    private final Camera camera;
    private final Sequencer.Sleeper sleeper;
    private final Sequencer.Clock clock;

    private Thread worker;
    private Sequencer sequencer;
    private State state = State.IDLE;
    private Kind kind;
    private int index = -1, total, taken;
    private String message;
    private final List<String> errors = new ArrayList<String>();

    public RemoteJobs(Camera camera) {
        this(camera, Sequencer.SYSTEM_SLEEPER, Sequencer.SYSTEM_CLOCK);
    }

    public RemoteJobs(Camera camera, Sequencer.Sleeper sleeper, Sequencer.Clock clock) {
        if (camera == null || sleeper == null || clock == null) throw new IllegalArgumentException("null");
        this.camera = camera;
        this.sleeper = sleeper;
        this.clock = clock;
    }

    private long stepSinceMs;
    private String lastStep;

    public synchronized Status status() {
        // Caméra déclarée inutilisable pendant une série : la série échoue tout de suite, où que
        // son fil soit bloqué (libération qui ne revient pas, etc.). Le fil ne réécrira pas l'état.
        if (state == State.RUNNING) {
            String why = camera.unavailableReason();
            if (why != null) {
                generation++;
                state = State.FAILED;
                message = why;
                sequencer = null;
                worker = null;
            }
        }
        String msg = message;
        if (state == State.RUNNING) {
            String step = camera.currentStep();
            long now = clock.now();
            if (step == null || !step.equals(lastStep)) {
                lastStep = step;
                stepSinceMs = now;
            }
            long stuck = now - stepSinceMs;
            msg = "étape : " + step + (stuck > STUCK_AFTER_MS ? " — semble bloqué depuis " + (stuck / 1000) + " s" : "");
        }
        return new Status(state, kind, index, total, taken, msg, new ArrayList<String>(errors));
    }

    /** Raison pour laquelle l'appareil photo est inutilisable, ou null. */
    public String unavailableReason() {
        return camera.unavailableReason();
    }

    private void checkAvailable() {
        String why = camera.unavailableReason();
        if (why != null) throw new IllegalStateException("appareil photo indisponible : " + why);
    }

    /** Délai laissé à une série pour s'arrêter d'elle-même après stop(), avant de la déclarer arrêtée. */
    public static final long FORCE_STOP_MS = 3000;
    /** Incrémenté à chaque série et à chaque arrêt forcé : un fil bloqué ne réécrit pas l'état d'après. */
    private int generation;

    /**
     * Annule la série en cours : effet entre deux images, et interruption des attentes. Si la série
     * ne s'est pas terminée {@link #FORCE_STOP_MS} plus tard (caméra qui ne répond plus), elle est
     * déclarée arrêtée quand même : l'état redevient utilisable même si le fil reste bloqué.
     */
    public synchronized boolean stop() {
        if (state != State.RUNNING || sequencer == null) return false;
        sequencer.cancel();
        if (worker != null) worker.interrupt();   // abrège une attente d'intervalle
        final int gen = generation;
        Thread force = new Thread(new Runnable() {
            public void run() {
                try {
                    sleeper.sleep(FORCE_STOP_MS);
                } catch (InterruptedException e) {
                    return;
                }
                synchronized (RemoteJobs.this) {
                    if (generation == gen && state == State.RUNNING) {
                        generation++;
                        state = State.CANCELLED;
                        message = "arrêtée ; la caméra ne répondait plus";
                        sequencer = null;
                        worker = null;
                    }
                }
            }
        }, "reva-remote-force-stop");
        force.setDaemon(true);
        force.start();
        return true;
    }

    /** Attend la fin de la série en cours (tests, arrêt de l'app). */
    public void join(long millis) throws InterruptedException {
        Thread t;
        synchronized (this) { t = worker; }
        if (t != null) t.join(millis);
    }

    // ------------------------------------------------------------------ lancement

    public void startShot() {
        checkAvailable();
        start(Kind.SHOT, 1, new Job() {
            public int run(Sequencer seq, Sequencer.Listener l) throws Exception {
                Capture cap = camera.capture();
                cap.open();
                try {
                    l.onShot(0, 1, FrameType.LIGHT);
                    cap.takePicture();
                } finally {
                    cap.close();
                }
                return 1;
            }
        });
    }

    /**
     * Intervallomètre : {@code frames} images toutes les {@code intervalMs}, à la vitesse réglée
     * sur le boîtier, après {@code startDelayMs}. Le BULB (> 30 s) n'est pas proposé à distance
     * tant qu'il n'est pas validé sur boîtier.
     */
    public void startInterval(int frames, long intervalMs, long startDelayMs) {
        if (frames < 1 || frames > MAX_INTERVAL_FRAMES) {
            throw new IllegalArgumentException("nombre d'images entre 1 et " + MAX_INTERVAL_FRAMES);
        }
        if (intervalMs < MIN_INTERVAL_MS || intervalMs > MAX_INTERVAL_MS) {
            throw new IllegalArgumentException("intervalle entre 1 s et 24 h");
        }
        if (startDelayMs < 0 || startDelayMs > MAX_START_DELAY_MS) {
            throw new IllegalArgumentException("délai de départ entre 0 et 24 h");
        }
        List<IntervalPlan.Phase> phases = new ArrayList<IntervalPlan.Phase>();
        phases.add(new IntervalPlan.Phase(FrameType.LIGHT, frames, 0.0, intervalMs));
        final IntervalPlan plan = new IntervalPlan(phases, startDelayMs, 0);
        checkAvailable();
        start(Kind.INTERVAL, frames, new Job() {
            public int run(Sequencer seq, Sequencer.Listener l) throws Exception {
                return seq.run(plan, camera.capture(), sleeper, clock, l);
            }
        });
    }

    public void startFocusStack(int frames, int stepSize, int direction, long settleMs) {
        if (frames < 2 || frames > MAX_FOCUS_FRAMES) {
            throw new IllegalArgumentException("nombre d'images entre 2 et " + MAX_FOCUS_FRAMES);
        }
        if (stepSize < 1 || stepSize > MAX_FOCUS_STEP) {
            throw new IllegalArgumentException("pas de mise au point entre 1 et " + MAX_FOCUS_STEP);
        }
        final FocusStackPlan plan = new FocusStackPlan(frames, stepSize, direction, settleMs);
        checkAvailable();
        start(Kind.FOCUS_STACK, frames, new Job() {
            public int run(Sequencer seq, Sequencer.Listener l) throws Exception {
                return seq.run(plan, camera.capture(), sleeper, l);
            }
        });
    }

    /**
     * Bracketing étendu. La vitesse actuelle est lue et le plan vérifié ICI, avant de démarrer :
     * un plan irréalisable est refusé (IllegalArgumentException) avec un message explicite.
     */
    public void startBracket(final BracketPlan plan) throws Exception {
        checkAvailable();
        final ExposureControl exp = camera.exposure();
        if (exp == null) throw new IllegalStateException("réglage de la vitesse indisponible");
        synchronized (this) {
            if (state == State.RUNNING) throw new IllegalStateException("une série est déjà en cours");
        }
        int center = new ShutterStepper(exp, sleeper).current();   // lève si hors mode M / BULB
        plan.shots(center);                                         // lève si irréalisable
        start(Kind.BRACKET, plan.frames, new Job() {
            public int run(Sequencer seq, Sequencer.Listener l) throws Exception {
                return seq.run(plan, camera.capture(), exp, sleeper, l);
            }
        });
    }

    // ------------------------------------------------------------------ exécution

    private interface Job {
        int run(Sequencer seq, Sequencer.Listener listener) throws Exception;
    }

    private synchronized void start(Kind k, int frames, final Job job) {
        if (state == State.RUNNING) throw new IllegalStateException("une série est déjà en cours");
        final Sequencer seq = new Sequencer();
        final int gen = ++generation;
        sequencer = seq;
        state = State.RUNNING;
        kind = k;
        index = -1;
        total = frames;
        taken = 0;
        message = null;
        lastStep = null;
        errors.clear();
        final Sequencer.Listener listener = new Sequencer.Listener() {
            public void onShot(int i, int t, FrameType type) {
                synchronized (RemoteJobs.this) { index = i; total = t; }
            }
            public void onError(int i, Throwable t) {
                synchronized (RemoteJobs.this) {
                    if (errors.size() < MAX_ERRORS_KEPT) {
                        errors.add((i < 0 ? "restauration" : "image " + (i + 1)) + " : " + describe(t));
                    }
                }
                // La caméra est devenue inutilisable (photo jamais revenue, thread UI bloqué) :
                // inutile de continuer l'intervallomètre, on arrête la série.
                if (camera.unavailableReason() != null) seq.cancel();
            }
            public void onDone(int n) {
                synchronized (RemoteJobs.this) { taken = n; }
            }
        };
        worker = new Thread(new Runnable() {
            public void run() {
                State end;
                String msg = null;
                int n = -1;
                try {
                    n = job.run(seq, listener);
                    end = seq.isCancelled() ? State.CANCELLED : State.DONE;
                } catch (InterruptedException ie) {
                    end = State.CANCELLED;
                } catch (Throwable t) {
                    end = seq.isCancelled() ? State.CANCELLED : State.FAILED;
                    msg = describe(t);
                }
                synchronized (RemoteJobs.this) {
                    if (generation != gen) return;     // arrêt déjà forcé : l'état n'est plus le nôtre
                    if (n >= 0) taken = n;
                    String why = camera.unavailableReason();
                    if (why != null && taken == 0) {
                        end = State.FAILED;
                        if (msg == null) msg = why;
                    } else if (end == State.DONE && !errors.isEmpty() && taken == 0) {
                        end = State.FAILED;
                    }
                    state = end;
                    message = msg;
                    sequencer = null;
                }
            }
        }, "reva-remote-" + k.name().toLowerCase());
        worker.setDaemon(true);
        worker.start();
    }

    static String describe(Throwable t) {
        while (t.getCause() != null && t.getMessage() == null) t = t.getCause();
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m;
    }
}
