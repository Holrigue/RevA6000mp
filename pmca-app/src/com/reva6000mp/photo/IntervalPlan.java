/*
 * RevA6000mp — outils photo (Phase 1.2). GPLv3. Voir LICENSE.
 *
 * Plan d'intervallomètre / astrophotographie : une suite de phases, chacune
 * produisant N images d'un type donné, avec une pose (BULB si > 0) et un
 * intervalle entre déclenchements. Purement calculatoire et testable ; l'exécution
 * (déclenchement réel) est confiée à un {@link Capture} via {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class IntervalPlan {

    /** Une phase homogène : {@code count} images de type {@code type}. */
    public static final class Phase {
        public final FrameType type;
        public final int count;
        /** Pose en secondes : > 0 => BULB de cette durée ; 0 => vitesse réglée sur le boîtier. */
        public final double exposureSec;
        /** Intervalle entre deux débuts de déclenchement, en ms. */
        public final long intervalMs;

        public Phase(FrameType type, int count, double exposureSec, long intervalMs) {
            if (type == null) throw new IllegalArgumentException("type null");
            if (count < 1) throw new IllegalArgumentException("count >= 1");
            if (exposureSec < 0) throw new IllegalArgumentException("exposureSec >= 0");
            if (intervalMs < 0) throw new IllegalArgumentException("intervalMs >= 0");
            this.type = type;
            this.count = count;
            this.exposureSec = exposureSec;
            this.intervalMs = intervalMs;
        }

        public long exposureMs() {
            return (long) (exposureSec * 1000.0);
        }
    }

    /** Une image planifiée, résolue dans le temps depuis le début du plan. */
    public static final class ScheduledShot {
        public final int index;          // 0-based, global
        public final FrameType type;
        public final double exposureSec;
        public final long startOffsetMs; // depuis le début du plan

        ScheduledShot(int index, FrameType type, double exposureSec, long startOffsetMs) {
            this.index = index;
            this.type = type;
            this.exposureSec = exposureSec;
            this.startOffsetMs = startOffsetMs;
        }
    }

    private final List<Phase> phases;
    /** Délai initial avant la première image (ex. attendre la nuit / éviter les vibrations). */
    public final long startDelayMs;
    /** Temps de stabilisation après chaque pose (anti-vibration), compté dans la cadence. */
    public final long settleMs;

    public IntervalPlan(List<Phase> phases, long startDelayMs, long settleMs) {
        if (phases == null || phases.isEmpty()) throw new IllegalArgumentException("au moins une phase");
        if (startDelayMs < 0 || settleMs < 0) throw new IllegalArgumentException("délais >= 0");
        this.phases = new ArrayList<Phase>(phases);
        this.startDelayMs = startDelayMs;
        this.settleMs = settleMs;
    }

    public List<Phase> phases() {
        return new ArrayList<Phase>(phases);
    }

    public int totalFrames() {
        int n = 0;
        for (int i = 0; i < phases.size(); i++) n += phases.get(i).count;
        return n;
    }

    /**
     * Durée minimale d'un cycle de déclenchement dans une phase : la cadence demandée
     * ne peut pas être plus courte que pose + stabilisation. On la relève au minimum
     * si besoin (et {@link #warnings()} le signale).
     */
    long effectiveIntervalMs(Phase p) {
        long floor = p.exposureMs() + settleMs;
        return Math.max(p.intervalMs, floor);
    }

    /** Messages d'avertissement (cadence relevée, etc.), vide si tout est cohérent. */
    public List<String> warnings() {
        List<String> w = new ArrayList<String>();
        for (int i = 0; i < phases.size(); i++) {
            Phase p = phases.get(i);
            long floor = p.exposureMs() + settleMs;
            if (p.count > 1 && p.intervalMs < floor) {
                w.add("Phase " + (i + 1) + " (" + p.type + ") : intervalle " + p.intervalMs
                        + " ms < pose+stab " + floor + " ms, relevé à " + floor + " ms.");
            }
        }
        return w;
    }

    /** Développe le plan en images horodatées (offset depuis t0). */
    public List<ScheduledShot> schedule() {
        List<ScheduledShot> out = new ArrayList<ScheduledShot>();
        long t = startDelayMs;
        int index = 0;
        for (int pi = 0; pi < phases.size(); pi++) {
            Phase p = phases.get(pi);
            long interval = effectiveIntervalMs(p);
            for (int k = 0; k < p.count; k++) {
                out.add(new ScheduledShot(index++, p.type, p.exposureSec, t));
                boolean lastOfAll = (pi == phases.size() - 1) && (k == p.count - 1);
                if (!lastOfAll) {
                    // Entre deux images de la même phase : la cadence « interval ».
                    // Pour la toute dernière image d'une phase, on avance d'un cycle aussi,
                    // afin que la phase suivante démarre après stabilisation.
                    t += interval;
                }
            }
        }
        return out;
    }

    /** Estimation de la durée totale (début du plan -> fin de la dernière pose + stab). */
    public long totalDurationMs() {
        List<ScheduledShot> s = schedule();
        if (s.isEmpty()) return 0;
        ScheduledShot last = s.get(s.size() - 1);
        return last.startOffsetMs + (long) (last.exposureSec * 1000.0) + settleMs;
    }
}
