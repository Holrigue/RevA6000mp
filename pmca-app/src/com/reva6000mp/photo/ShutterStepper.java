/*
 * RevA6000mp — extended bracketing (backlog #6). GPLv3. See LICENSE.
 *
 * Brings the shutter speed to a {@link ShutterScale} position with adjustShutterSpeed(±1),
 * reading the speed back after each click (same method as RemoteShutter in a6000-fw-decomp,
 * tested on an A6000). The direction of one click is learnt on the first move and then
 * remembered. If the speed does not move (not in M mode, dial locked…), it stops with a
 * clear error instead of looping.
 */
package com.reva6000mp.photo;

public final class ShutterStepper {
    /** Wait after a click before reading back (the camera updates the value with a delay). */
    public static final long STEP_SETTLE_MS = 120;
    /** Safety limit: far more than the full travel of the scale. */
    private static final int MAX_CLICKS = 2 * 52;
    /** Consecutive clicks without effect tolerated before giving up. */
    private static final int MAX_STUCK = 3;

    private final ExposureControl exposure;
    private final Sequencer.Sleeper sleeper;
    /** Effect of an adjust(+1) on the index: +1, −1, or 0 while unknown. */
    private int plusEffect;

    public ShutterStepper(ExposureControl exposure, Sequencer.Sleeper sleeper) {
        if (exposure == null || sleeper == null) throw new IllegalArgumentException("null");
        this.exposure = exposure;
        this.sleeper = sleeper;
    }

    /** Current position on the scale, or an exception if off the scale (BULB, unknown value). */
    public int current() throws Exception {
        int[] f = exposure.getShutterSpeed();
        int idx = f == null || f.length < 2 ? -1 : ShutterScale.indexOf(f[0], f[1]);
        if (idx < 0) {
            throw new IllegalStateException("shutter speed unreadable or outside 1/4000…30 s"
                    + (f != null && f.length >= 2 ? " (" + f[0] + "/" + f[1] + ")" : "")
                    + ": switch to M mode");
        }
        return idx;
    }

    /** Brings the speed to {@code target}. Returns the number of clicks sent. */
    public int moveTo(int target) throws Exception {
        if (target < ShutterScale.fastest() || target > ShutterScale.slowest()) {
            throw new IllegalArgumentException("target off the scale: " + target);
        }
        int cur = current();
        int clicks = 0, stuck = 0;
        while (cur != target) {
            if (clicks >= MAX_CLICKS) {
                throw new IllegalStateException("speed not reached after " + clicks + " clicks ("
                        + ShutterScale.label(cur) + " instead of " + ShutterScale.label(target) + ")");
            }
            int want = target > cur ? 1 : -1;               // wanted direction on the index
            int dir = plusEffect == 0 ? want : want * plusEffect;
            exposure.adjustShutterSpeed(dir);
            clicks++;
            sleeper.sleep(STEP_SETTLE_MS);
            int next = current();
            int moved = next - cur;
            if (moved == 0) {
                if (++stuck >= MAX_STUCK) {
                    throw new IllegalStateException("the shutter speed does not change (" + ShutterScale.label(cur)
                            + "): M mode required, dial not locked");
                }
                continue;
            }
            stuck = 0;
            if (plusEffect == 0) {
                // Learns the direction: an adjust(dir) moved the index by 'moved'.
                plusEffect = Integer.signum(moved) * dir;
            }
            cur = next;
        }
        return clicks;
    }

    /** Learnt direction of an adjust(+1) on the index (+1 = slower), 0 if not learnt yet. */
    public int learnedPlusEffect() {
        return plusEffect;
    }
}
