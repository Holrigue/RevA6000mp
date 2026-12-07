/*
 * RevA6000mp — photo tools (Phase 1.2). GPLv3. See LICENSE.
 *
 * Focus stacking plan: N frames, moving the focus by a relative step between shots
 * (through CameraEx.shiftFocusPosition on the camera). Pure computation; execution
 * goes through {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class FocusStackPlan {

    /** One step: take a frame, then (except the last) move the focus by {@code focusDeltaAfter}. */
    public static final class Step {
        public final int index;             // 0-based
        public final int focusDeltaAfter;   // relative step applied AFTER this frame (0 for the last one)

        Step(int index, int focusDeltaAfter) {
            this.index = index;
            this.focusDeltaAfter = focusDeltaAfter;
        }
    }

    public final int frames;
    /** Size of the focus step (CameraEx units), always > 0. */
    public final int stepSize;
    /** Direction: +1 (towards infinity) or -1 (towards close). */
    public final int direction;
    public final long settleMs;

    public FocusStackPlan(int frames, int stepSize, int direction, long settleMs) {
        if (frames < 1) throw new IllegalArgumentException("frames >= 1");
        if (stepSize <= 0) throw new IllegalArgumentException("stepSize > 0");
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction = +1 or -1");
        if (settleMs < 0) throw new IllegalArgumentException("settleMs >= 0");
        this.frames = frames;
        this.stepSize = stepSize;
        this.direction = direction;
        this.settleMs = settleMs;
    }

    /** Focus shift applied between two frames (signed). */
    public int signedStep() {
        return stepSize * direction;
    }

    /** Steps: one per frame; {@code focusDeltaAfter} = 0 on the last one. */
    public List<Step> steps() {
        List<Step> out = new ArrayList<Step>();
        for (int i = 0; i < frames; i++) {
            int delta = (i < frames - 1) ? signedStep() : 0;
            out.add(new Step(i, delta));
        }
        return out;
    }

    /** Total focus travel (sum of the steps between frames). */
    public int totalFocusTravel() {
        return (frames - 1) * stepSize;
    }
}
