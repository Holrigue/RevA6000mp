/*
 * RevA6000mp — extended bracketing (backlog #6). GPLv3. See LICENSE.
 *
 * The A6000 shutter speed scale in 1/3 EV steps, from 1/4000 to 30 s, as the camera
 * shows it. One position (index) = 1/3 EV; +3 = one more EV of light. The values follow
 * Sony's rounding (1/13, 0.4 s, 1.3 s, 3.2 s…), as in
 * CameraEx.ParametersModifier.getShutterSpeed(), which returns a fraction (num, den).
 * Pure Java, tested off-camera.
 */
package com.reva6000mp.photo;

public final class ShutterScale {
    private ShutterScale() {}

    /** {numerator, denominator} in seconds, from the fastest to the slowest. */
    private static final int[][] SPEEDS = {
        {1, 4000}, {1, 3200}, {1, 2500}, {1, 2000}, {1, 1600}, {1, 1250}, {1, 1000},
        {1, 800}, {1, 640}, {1, 500}, {1, 400}, {1, 320}, {1, 250}, {1, 200}, {1, 160},
        {1, 125}, {1, 100}, {1, 80}, {1, 60}, {1, 50}, {1, 40}, {1, 30}, {1, 25}, {1, 20},
        {1, 15}, {1, 13}, {1, 10}, {1, 8}, {1, 6}, {1, 5}, {1, 4}, {1, 3},
        {4, 10}, {5, 10}, {6, 10}, {8, 10}, {1, 1}, {13, 10}, {16, 10}, {2, 1}, {25, 10},
        {32, 10}, {4, 1}, {5, 1}, {6, 1}, {8, 1}, {10, 1}, {13, 1}, {15, 1}, {20, 1},
        {25, 1}, {30, 1},
    };

    /** Number of positions (1/4000 … 30 s). */
    public static int size() {
        return SPEEDS.length;
    }

    public static int fastest() {
        return 0;
    }

    public static int slowest() {
        return SPEEDS.length - 1;
    }

    public static double seconds(int index) {
        check(index);
        return (double) SPEEDS[index][0] / SPEEDS[index][1];
    }

    /** Duration in milliseconds, rounded (at least 1). */
    public static long millis(int index) {
        return Math.max(1L, Math.round(seconds(index) * 1000.0));
    }

    /** Camera-style label: "1/250", "0.4\"", "30\"". */
    public static String label(int index) {
        check(index);
        int n = SPEEDS[index][0], d = SPEEDS[index][1];
        if (n == 1 && d > 1) return "1/" + d;
        if (d == 1) return n + "\"";
        // n/10 : 0.4" 1.3" 2.5" 3.2"
        return (n / 10) + "." + (n % 10) + "\"";
    }

    /**
     * Closest position to a fraction read on the camera (log comparison, i.e. in EV).
     * Returns -1 if the value is off the scale by more than 1/6 EV (BULB, invalid value…).
     */
    public static int indexOf(int num, int den) {
        if (num <= 0 || den <= 0) return -1;
        double ev = Math.log((double) num / den) / Math.log(2);
        int best = -1;
        double bestErr = Double.MAX_VALUE;
        for (int i = 0; i < SPEEDS.length; i++) {
            double e = Math.abs(Math.log(seconds(i)) / Math.log(2) - ev);
            if (e < bestErr) {
                bestErr = e;
                best = i;
            }
        }
        return bestErr <= 1.0 / 6 + 1e-9 ? best : -1;
    }

    private static void check(int index) {
        if (index < 0 || index >= SPEEDS.length) {
            throw new IndexOutOfBoundsException("shutter speed off the scale: " + index);
        }
    }
}
