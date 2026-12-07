/*
 * RevA6000mp — extended bracketing (backlog #6). GPLv3. See LICENSE.
 *
 * Exposure bracketing plan (HDR) beyond the A6000's native bracketing (3 frames, 3 EV at
 * most): an odd number of frames, from 3 to 15, centred on the current shutter speed, with a
 * free step in thirds of EV (1/3 to 3 EV). Only the shutter speed changes (M mode: aperture
 * and ISO fixed, so depth of field and noise stay the same from one frame to the next).
 *
 * Deliberate limits: speeds stay within 1/4000 … 30 s. Beyond 30 s, BULB would be needed (not
 * yet validated for this use): the plan is refused with a clear message rather than silently
 * truncated. Pure Java; execution goes through {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class BracketPlan {

    /** Shooting order. */
    public enum Order {
        /** 0, −1, +1, −2, +2… (like the camera): the reference frame first. */
        CENTER_FIRST,
        /** From the darkest to the brightest. */
        DARK_TO_BRIGHT,
        /** From the brightest to the darkest. */
        BRIGHT_TO_DARK
    }

    public static final int MIN_FRAMES = 3;
    public static final int MAX_FRAMES = 15;
    public static final int MAX_STEP_THIRDS = 9;   // 3 EV

    /** One frame of the plan: offset in thirds of EV from the centre, and target speed. */
    public static final class Shot {
        public final int offsetThirds;
        public final int speedIndex;

        Shot(int offsetThirds, int speedIndex) {
            this.offsetThirds = offsetThirds;
            this.speedIndex = speedIndex;
        }

        public String label() {
            return ShutterScale.label(speedIndex);
        }

        /** Readable offset: "0", "+1 2/3 EV", "−2 EV". */
        public String evLabel() {
            return BracketPlan.evLabel(offsetThirds);
        }
    }

    public final int frames;
    public final int stepThirds;
    public final Order order;
    /** Minimum wait after each frame before changing the speed (card write). */
    public final long settleMs;

    public BracketPlan(int frames, int stepThirds, Order order, long settleMs) {
        if (frames < MIN_FRAMES || frames > MAX_FRAMES || frames % 2 == 0) {
            throw new IllegalArgumentException("odd number of frames between " + MIN_FRAMES + " and " + MAX_FRAMES);
        }
        if (stepThirds < 1 || stepThirds > MAX_STEP_THIRDS) {
            throw new IllegalArgumentException("step between 1/3 and 3 EV (1 to " + MAX_STEP_THIRDS + " thirds)");
        }
        if (order == null) throw new IllegalArgumentException("order required");
        if (settleMs < 0) throw new IllegalArgumentException("settleMs >= 0");
        this.frames = frames;
        this.stepThirds = stepThirds;
        this.order = order;
        this.settleMs = settleMs;
    }

    /** Total spread between the darkest and the brightest frame, in thirds of EV. */
    public int spanThirds() {
        return (frames - 1) * stepThirds;
    }

    /**
     * Frames to take, in order, around the speed {@code centerIndex} read on the camera.
     * @throws IllegalArgumentException if a frame falls outside 1/4000 … 30 s (explicit message).
     */
    public List<Shot> shots(int centerIndex) {
        if (centerIndex < ShutterScale.fastest() || centerIndex > ShutterScale.slowest()) {
            throw new IllegalArgumentException("current shutter speed off the scale (BULB?): switch to M mode with a shutter speed");
        }
        int half = (frames - 1) / 2;
        int lo = centerIndex - half * stepThirds;
        int hi = centerIndex + half * stepThirds;
        if (lo < ShutterScale.fastest()) {
            throw new IllegalArgumentException("too bright: the darkest frame would need faster than 1/4000 ("
                    + evLabel(lo - ShutterScale.fastest()) + "). Stop down, lower the ISO or reduce the step.");
        }
        if (hi > ShutterScale.slowest()) {
            throw new IllegalArgumentException("too dark: the brightest frame would exceed 30 s ("
                    + evLabel(hi - ShutterScale.slowest()) + " more). Open up, raise the ISO or reduce the step.");
        }
        List<Integer> offsets = new ArrayList<Integer>();
        switch (order) {
            case CENTER_FIRST:
                offsets.add(0);
                for (int k = 1; k <= half; k++) {
                    offsets.add(-k);
                    offsets.add(k);
                }
                break;
            case DARK_TO_BRIGHT:
                for (int k = -half; k <= half; k++) offsets.add(k);
                break;
            default:
                for (int k = half; k >= -half; k--) offsets.add(k);
                break;
        }
        List<Shot> out = new ArrayList<Shot>();
        for (int i = 0; i < offsets.size(); i++) {
            int off = offsets.get(i) * stepThirds;
            out.add(new Shot(off, centerIndex + off));
        }
        return out;
    }

    /** Total exposure time (ms), excluding processing time. */
    public long totalExposureMs(int centerIndex) {
        long sum = 0;
        for (Shot s : shots(centerIndex)) sum += ShutterScale.millis(s.speedIndex);
        return sum;
    }

    /** "0", "+1/3 EV", "−1 2/3 EV", "+3 EV". */
    public static String evLabel(int thirds) {
        if (thirds == 0) return "0";
        String sign = thirds > 0 ? "+" : "−";
        int a = Math.abs(thirds), whole = a / 3, rest = a % 3;
        StringBuilder sb = new StringBuilder(sign);
        if (whole > 0) sb.append(whole);
        if (rest > 0) {
            if (whole > 0) sb.append(' ');
            sb.append(rest).append("/3");
        }
        return sb.append(" EV").toString();
    }
}
