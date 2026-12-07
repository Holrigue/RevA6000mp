/*
 * RevA6000mp — photo tools (Phase 1.2). GPLv3. See LICENSE.
 *
 * Intervalometer / astrophotography plan: a sequence of phases, each producing N frames
 * of a given type, with an exposure (BULB if > 0) and an interval between shots. Pure
 * computation, testable; execution (the real shutter release) is delegated to a
 * {@link Capture} through {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class IntervalPlan {

    /** A uniform phase: {@code count} frames of type {@code type}. */
    public static final class Phase {
        public final FrameType type;
        public final int count;
        /** Exposure in seconds: > 0 => BULB of this length; 0 => speed set on the camera. */
        public final double exposureSec;
        /** Interval between the starts of two shots, in ms. */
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

    /** A scheduled frame, placed in time from the start of the plan. */
    public static final class ScheduledShot {
        public final int index;          // 0-based, global
        public final FrameType type;
        public final double exposureSec;
        public final long startOffsetMs; // from the start of the plan

        ScheduledShot(int index, FrameType type, double exposureSec, long startOffsetMs) {
            this.index = index;
            this.type = type;
            this.exposureSec = exposureSec;
            this.startOffsetMs = startOffsetMs;
        }
    }

    private final List<Phase> phases;
    /** Initial delay before the first frame (e.g. wait for night / avoid vibrations). */
    public final long startDelayMs;
    /** Settling time after each exposure (anti-vibration), counted in the cadence. */
    public final long settleMs;

    public IntervalPlan(List<Phase> phases, long startDelayMs, long settleMs) {
        if (phases == null || phases.isEmpty()) throw new IllegalArgumentException("at least one phase");
        if (startDelayMs < 0 || settleMs < 0) throw new IllegalArgumentException("delays >= 0");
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
     * Minimum length of a shooting cycle in a phase: the requested cadence cannot be shorter
     * than exposure + settling. It is raised to the minimum if needed (and
     * {@link #warnings()} reports it).
     */
    long effectiveIntervalMs(Phase p) {
        long floor = p.exposureMs() + settleMs;
        return Math.max(p.intervalMs, floor);
    }

    /** Warning messages (cadence raised, etc.), empty if everything is consistent. */
    public List<String> warnings() {
        List<String> w = new ArrayList<String>();
        for (int i = 0; i < phases.size(); i++) {
            Phase p = phases.get(i);
            long floor = p.exposureMs() + settleMs;
            if (p.count > 1 && p.intervalMs < floor) {
                w.add("Phase " + (i + 1) + " (" + p.type + "): interval " + p.intervalMs
                        + " ms < exposure+settle " + floor + " ms, raised to " + floor + " ms.");
            }
        }
        return w;
    }

    /** Expands the plan into timestamped frames (offset from t0). */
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
                    // Between two frames of the same phase: the "interval" cadence.
                    // For the very last frame of a phase, move on by one cycle too,
                    // so that the next phase starts after settling.
                    t += interval;
                }
            }
        }
        return out;
    }

    /** Estimated total length (start of the plan -> end of the last exposure + settling). */
    public long totalDurationMs() {
        List<ScheduledShot> s = schedule();
        if (s.isEmpty()) return 0;
        ScheduledShot last = s.get(s.size() - 1);
        return last.startOffsetMs + (long) (last.exposureSec * 1000.0) + settleMs;
    }
}
