/*
 * RevA6000mp — outils photo (Phase 1.2). GPLv3. Voir LICENSE.
 *
 * Exécute un IntervalPlan ou un FocusStackPlan contre un {@link Capture}, en
 * respectant la cadence via un {@link Sleeper} injectable (horloge réelle sur
 * boîtier, instantanée en test). Pur Java, testable sans matériel.
 */
package com.reva6000mp.photo;

import java.util.List;

public final class Sequencer {

    /** Attente injectable : System en prod, no-op en test. */
    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public static final Sleeper SYSTEM_SLEEPER = new Sleeper() {
        public void sleep(long millis) throws InterruptedException {
            if (millis > 0) Thread.sleep(millis);
        }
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

    /**
     * Exécute un plan d'intervallomètre. La cadence est tenue par rapport au début du
     * plan : on attend jusqu'à l'offset planifié de chaque image (dérive minimale).
     * Renvoie le nombre d'images prises.
     */
    public int run(IntervalPlan plan, Capture cap, Sleeper sleeper, Listener listener) throws Exception {
        List<IntervalPlan.ScheduledShot> shots = plan.schedule();
        int total = shots.size();
        int taken = 0;
        long elapsed = 0;                 // temps « virtuel » écoulé depuis t0
        cap.open();
        try {
            for (int i = 0; i < shots.size(); i++) {
                if (cancelled) break;
                IntervalPlan.ScheduledShot s = shots.get(i);
                long wait = s.startOffsetMs - elapsed;
                if (wait > 0) {
                    sleeper.sleep(wait);
                    elapsed += wait;
                }
                try {
                    if (listener != null) listener.onShot(s.index, total, s.type);
                    // Les DARK/BIAS se font obturateur fermé côté opérateur ; la pose BULB
                    // reste pilotée pareil (le boîtier n'a pas à « savoir » le type).
                    if (s.exposureSec > 0) {
                        long ms = (long) (s.exposureSec * 1000.0);
                        cap.bulb(ms);
                        elapsed += ms;
                    } else {
                        cap.takePicture();
                    }
                    if (plan.settleMs > 0) {
                        sleeper.sleep(plan.settleMs);
                        elapsed += plan.settleMs;
                    }
                    taken++;
                } catch (Throwable t) {
                    if (listener != null) listener.onError(s.index, t);
                    // on continue la série : une image ratée ne doit pas tout arrêter
                }
            }
        } finally {
            cap.close();
        }
        if (listener != null) listener.onDone(taken);
        return taken;
    }

    /** Exécute un focus stacking. Renvoie le nombre d'images prises. */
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
}
