/*
 * RevA6000mp — photo tools (Phase 1.2). GPLv3. See LICENSE.
 *
 * Runs an IntervalPlan or a FocusStackPlan against a {@link Capture}, keeping the cadence
 * through an injectable {@link Sleeper} (real clock on the camera, instant in tests).
 * Pure Java, testable without hardware.
 */
package com.reva6000mp.photo;

import java.util.List;

public final class Sequencer {

    /** Injectable wait: System in production, no-op in tests. */
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public static final Sleeper SYSTEM_SLEEPER = new Sleeper() {
        public void sleep(long millis) throws InterruptedException {
            if (millis > 0) Thread.sleep(millis);
        }
    };

    /** Injectable clock (ms, monotonic preferably): real in production, simulated in tests. */
    public interface Clock {
        long now();
    }

    /** Real clock. nanoTime is monotonic (unaffected by time changes, e.g. NTP). */
    public static final Clock SYSTEM_CLOCK = new Clock() {
        public long now() { return System.nanoTime() / 1000000L; }
    };

    public interface Listener {
        void onShot(int index, int total, FrameType type);
        void onError(int index, Throwable t);
        void onDone(int taken);
    }

    private volatile boolean cancelled;

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    /** Like {@link #run(IntervalPlan, Capture, Sleeper, Clock, Listener)} with the real clock. */
    public int run(IntervalPlan plan, Capture cap, Sleeper sleeper, Listener listener) throws Exception {
        return run(plan, cap, sleeper, SYSTEM_CLOCK, listener);
    }

    /**
     * Runs an intervalometer plan. The cadence is kept relative to the REAL start of the
     * plan: before each frame, it waits until {@code t0 + startOffsetMs} measured on
     * {@code clock}. The time actually spent shooting (takePicture latency, waiting for the
     * end of BULB…) is thus absorbed instead of piling up as drift. If a frame is late, the
     * next one starts at once (no negative wait).
     * Returns the number of frames taken.
     */
    public int run(IntervalPlan plan, Capture cap, Sleeper sleeper, Clock clock, Listener listener) throws Exception {
        List<IntervalPlan.ScheduledShot> shots = plan.schedule();
        int total = shots.size();
        int taken = 0;
        cap.open();
        long t0 = clock.now();
        try {
            for (int i = 0; i < shots.size(); i++) {
                if (cancelled) break;
                IntervalPlan.ScheduledShot s = shots.get(i);
                long wait = t0 + s.startOffsetMs - clock.now();
                if (wait > 0) sleeper.sleep(wait);
                if (cancelled) break;
                try {
                    if (listener != null) listener.onShot(s.index, total, s.type);
                    // DARK/BIAS frames are shot with the shutter closed by the operator; the BULB
                    // exposure is driven the same way (the camera does not need to "know" the type).
                    if (s.exposureSec > 0) {
                        cap.bulb((long) (s.exposureSec * 1000.0));
                    } else {
                        cap.takePicture();
                    }
                    if (plan.settleMs > 0) sleeper.sleep(plan.settleMs);
                    taken++;
                } catch (InterruptedException ie) {
                    throw ie;                    // an interruption stops the series
                } catch (Throwable t) {
                    if (listener != null) listener.onError(s.index, t);
                    // keep the series going: one failed frame must not stop everything
                }
            }
        } finally {
            cap.close();
        }
        if (listener != null) listener.onDone(taken);
        return taken;
    }

    /** Runs a focus stack. Returns the number of frames taken. */
    public int run(FocusStackPlan plan, Capture cap, Sleeper sleeper, Listener listener) throws Exception {
        List<FocusStackPlan.Step> steps = plan.steps();
        int total = steps.size();
        int taken = 0;
        cap.open();
        try {
            for (int i = 0; i < steps.size(); i++) {
                if (cancelled) break;
                FocusStackPlan.Step st = steps.get(i);
                try {
                    if (listener != null) listener.onShot(st.index, total, FrameType.LIGHT);
                    cap.takePicture();
                    taken++;
                    if (st.focusDeltaAfter != 0) {
                        cap.focusShift(st.focusDeltaAfter);
                        if (plan.settleMs > 0) sleeper.sleep(plan.settleMs);
                    }
                } catch (InterruptedException ie) {
                    throw ie;
                } catch (Throwable t) {
                    if (listener != null) listener.onError(st.index, t);
                }
            }
        } finally {
            cap.close();
        }
        if (listener != null) listener.onDone(taken);
        return taken;
    }

    /**
     * Runs an extended bracketing around the camera's CURRENT shutter speed (M mode).
     * Before each frame, the speed is brought to its target; afterwards, it waits for the end
     * of the exposure plus {@code plan.settleMs}. Unlike the intervalometer, an error STOPS the
     * series (a frame at the wrong exposure would spoil the HDR merge). The original speed is
     * always restored at the end, even after an error or a cancel.
     * The plan is checked (1/4000…30 s bounds) BEFORE the first frame: nothing is shot if it
     * cannot be done. Returns the number of frames taken.
     */
    public int run(BracketPlan plan, Capture cap, ExposureControl exposure, Sleeper sleeper,
                   Listener listener) throws Exception {
        ShutterStepper stepper = new ShutterStepper(exposure, sleeper);
        int original = stepper.current();
        List<BracketPlan.Shot> shots = plan.shots(original);   // throws if it cannot be done
        int total = shots.size();
        int taken = 0;
        cap.open();
        try {
            for (int i = 0; i < total; i++) {
                if (cancelled) break;
                BracketPlan.Shot s = shots.get(i);
                try {
                    stepper.moveTo(s.speedIndex);
                    if (listener != null) listener.onShot(i, total, FrameType.LIGHT);
                    cap.takePicture();
                    taken++;
                    sleeper.sleep(ShutterScale.millis(s.speedIndex) + plan.settleMs);
                } catch (InterruptedException ie) {
                    throw ie;
                } catch (Throwable t) {
                    if (listener != null) listener.onError(i, t);
                    break;
                }
            }
        } finally {
            try {
                stepper.moveTo(original);
            } catch (Throwable t) {
                if (listener != null) listener.onError(-1, t);   // -1: restoring the speed
            }
            cap.close();
        }
        if (listener != null) listener.onDone(taken);
        return taken;
    }
}
