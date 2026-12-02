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

    /** Horloge injectable (ms, monotone de préférence) : réelle en prod, simulée en test. */
    public interface Clock {
        long now();
    }

    /** Horloge réelle. nanoTime est monotone (insensible aux réglages d'heure, ex. NTP). */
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

    /** Comme {@link #run(IntervalPlan, Capture, Sleeper, Clock, Listener)} avec l'horloge réelle. */
    public int run(IntervalPlan plan, Capture cap, Sleeper sleeper, Listener listener) throws Exception {
        return run(plan, cap, sleeper, SYSTEM_CLOCK, listener);
    }

    /**
     * Exécute un plan d'intervallomètre. La cadence est tenue par rapport au début RÉEL du
     * plan : avant chaque image on attend jusqu'à {@code t0 + startOffsetMs} mesuré sur
     * {@code clock}. Le temps réellement passé à déclencher (latence de takePicture, attente
     * de fin de BULB…) est donc absorbé au lieu de s'accumuler en dérive. Si une image est en
     * retard, la suivante part immédiatement (pas d'attente négative).
     * Renvoie le nombre d'images prises.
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
                    // Les DARK/BIAS se font obturateur fermé côté opérateur ; la pose BULB
                    // reste pilotée pareil (le boîtier n'a pas à « savoir » le type).
                    if (s.exposureSec > 0) {
                        cap.bulb((long) (s.exposureSec * 1000.0));
                    } else {
                        cap.takePicture();
                    }
                    if (plan.settleMs > 0) sleeper.sleep(plan.settleMs);
                    taken++;
                } catch (InterruptedException ie) {
                    throw ie;                    // une interruption arrête la série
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
     * Exécute un bracketing étendu autour de la vitesse ACTUELLE du boîtier (mode M).
     * Avant chaque image, la vitesse est amenée sur sa cible ; après, on attend la fin de la pose
     * plus {@code plan.settleMs}. Contrairement à l'intervallomètre, une erreur ARRÊTE la série
     * (une image à la mauvaise exposition fausserait la fusion HDR). La vitesse d'origine est
     * toujours rétablie à la fin, même en cas d'erreur ou d'annulation.
     * Le plan est vérifié (bornes 1/4000…30 s) AVANT la première image : rien n'est déclenché
     * s'il est irréalisable. Renvoie le nombre d'images prises.
     */
    public int run(BracketPlan plan, Capture cap, ExposureControl exposure, Sleeper sleeper,
                   Listener listener) throws Exception {
        ShutterStepper stepper = new ShutterStepper(exposure, sleeper);
        int original = stepper.current();
        List<BracketPlan.Shot> shots = plan.shots(original);   // lève si irréalisable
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
                if (listener != null) listener.onError(-1, t);   // -1 : restauration de la vitesse
            }
            cap.close();
        }
        if (listener != null) listener.onDone(taken);
        return taken;
    }
}
