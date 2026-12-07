/*
 * RevA6000mp — remote (backlog #1). GPLv3. See LICENSE.
 *
 * Runs ONE series at a time from the web remote: single shot, intervalometer, focus stacking,
 * extended bracketing. The series runs on its own thread; {@link #status()} gives a snapshot of
 * it, {@link #stop()} cancels it between two frames.
 * Parameters are validated BEFORE starting (exception = refused, nothing is fired).
 * Pure Java: the hardware sits behind {@link Camera}, replaced by a fake in tests.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class RemoteJobs {

    /** Camera access: provided by the Android glue (CameraEx), or a fake in tests. */
    public interface Camera {
        Capture capture();
        /** Shutter speed control (bracketing); null if unavailable. */
        ExposureControl exposure();
        /** null if the camera is usable, otherwise the reason (shown as is). */
        String unavailableReason();
        /** Current step on the camera side (diagnostics), e.g. "opening", "shutter release". */
        String currentStep();
    }

    /** Beyond this, the status reports that the series seems stuck (without interrupting it). */
    public static final long STUCK_AFTER_MS = 90000;

    public enum Kind { SHOT, INTERVAL, FOCUS_STACK, BRACKET }

    public enum State { IDLE, RUNNING, DONE, CANCELLED, FAILED }

    /** Snapshot of the state (immutable). */
    public static final class Status {
        public final State state;
        public final Kind kind;          // null if IDLE
        public final int index;          // current frame (0-based), -1 before the first
        public final int total;
        public final int taken;
        public final String message;     // error or info, may be null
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

    /** Limits for remotely started series (guards against absurd input). */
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
        // Camera declared unusable during a series: the series fails right away, wherever its
        // thread is stuck (release that never returns, etc.). The thread will not rewrite the state.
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
            msg = "step: " + step + (stuck > STUCK_AFTER_MS ? " — seems stuck for " + (stuck / 1000) + " s" : "");
        }
        return new Status(state, kind, index, total, taken, msg, new ArrayList<String>(errors));
    }

    /** Reason why the camera is unusable, or null. */
    public String unavailableReason() {
        return camera.unavailableReason();
    }

    private void checkAvailable() {
        String why = camera.unavailableReason();
        if (why != null) throw new IllegalStateException("camera unavailable: " + why);
    }

    /** Time given to a series to stop by itself after stop(), before declaring it stopped. */
    public static final long FORCE_STOP_MS = 3000;
    /** Incremented on each series and each forced stop: a stuck thread does not rewrite the later state. */
    private int generation;

    /**
     * Cancels the current series: takes effect between two frames, and interrupts waits. If the
     * series has not ended {@link #FORCE_STOP_MS} later (camera no longer responding), it is
     * declared stopped anyway: the state becomes usable again even if the thread stays stuck.
     */
    public synchronized boolean stop() {
        if (state != State.RUNNING || sequencer == null) return false;
        sequencer.cancel();
        if (worker != null) worker.interrupt();   // cuts an interval wait short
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
                        message = "stopped; the camera stopped responding";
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

    /** Waits for the current series to end (tests, app shutdown). */
    public void join(long millis) throws InterruptedException {
        Thread t;
        synchronized (this) { t = worker; }
        if (t != null) t.join(millis);
    }

    // ------------------------------------------------------------------ start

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
     * Intervalometer: {@code frames} frames every {@code intervalMs}, at the shutter speed set on
     * the camera, after {@code startDelayMs}. BULB (> 30 s) is not offered remotely until it has
     * been validated on the camera.
     */
    public void startInterval(int frames, long intervalMs, long startDelayMs) {
        if (frames < 1 || frames > MAX_INTERVAL_FRAMES) {
            throw new IllegalArgumentException("number of frames between 1 and " + MAX_INTERVAL_FRAMES);
        }
        if (intervalMs < MIN_INTERVAL_MS || intervalMs > MAX_INTERVAL_MS) {
            throw new IllegalArgumentException("interval between 1 s and 24 h");
        }
        if (startDelayMs < 0 || startDelayMs > MAX_START_DELAY_MS) {
            throw new IllegalArgumentException("start delay between 0 and 24 h");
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
            throw new IllegalArgumentException("number of frames between 2 and " + MAX_FOCUS_FRAMES);
        }
        if (stepSize < 1 || stepSize > MAX_FOCUS_STEP) {
            throw new IllegalArgumentException("focus step between 1 and " + MAX_FOCUS_STEP);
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
     * Extended bracketing. The current shutter speed is read and the plan checked HERE, before
     * starting: an infeasible plan is refused (IllegalArgumentException) with an explicit message.
     */
    public void startBracket(final BracketPlan plan) throws Exception {
        checkAvailable();
        final ExposureControl exp = camera.exposure();
        if (exp == null) throw new IllegalStateException("shutter speed control unavailable");
        synchronized (this) {
            if (state == State.RUNNING) throw new IllegalStateException("a series is already running");
        }
        int center = new ShutterStepper(exp, sleeper).current();   // throws if not in M mode / BULB
        plan.shots(center);                                         // throws if infeasible
        start(Kind.BRACKET, plan.frames, new Job() {
            public int run(Sequencer seq, Sequencer.Listener l) throws Exception {
                return seq.run(plan, camera.capture(), exp, sleeper, l);
            }
        });
    }

    // ------------------------------------------------------------------ execution

    private interface Job {
        int run(Sequencer seq, Sequencer.Listener listener) throws Exception;
    }

    private synchronized void start(Kind k, int frames, final Job job) {
        if (state == State.RUNNING) throw new IllegalStateException("a series is already running");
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
                        errors.add((i < 0 ? "restore" : "frame " + (i + 1)) + ": " + describe(t));
                    }
                }
                // The camera became unusable (photo never came back, UI thread stuck):
                // no point continuing the intervalometer, stop the series.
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
                    if (generation != gen) return;     // stop already forced: the state is no longer ours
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
