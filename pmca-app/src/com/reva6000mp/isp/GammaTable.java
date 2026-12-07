/*
 * RevA6000mp — ISP gamma table builder (Phase 2.1). GPLv3. See LICENSE.
 *
 * Faithful Java port of a6000-qemu/mods/look/make_hwgamma.py (voxivoid, GPLv3)
 * — itself based on the reverse engineering of the A6000/A6400 ISP gamma by ivica00/bionz-x-research.
 *
 * Builds the A6000 hardware ISP gamma table: 96 x u32, OUTPUT 0..1023 at 96 fixed input
 * knots (11-bit linear, 0..2047), to be written to SRAM PA 0xF3215300 (through gammamod
 * hwwr). BUILDING SIDE ONLY: injection and rendering are validated in a6000-qemu, then
 * on the camera (safety protocol).
 *
 * NB (project decision): for turnkey Picture Profiles / S-Log (curves + gamuts + PP
 * settings, frozen setters, persistence at boot, tested on A6000), the project's solution
 * is recipe-lab (see docs/picture-profiles-phase2.md). This class stays a curve generation
 * UTILITY, not that solution.
 *
 * KNOWN DEVIATIONS from Sony's spec (inherited as-is from make_hwgamma.py, kept to stay
 * byte-identical to the reference): SLOG2 uses 219.9 instead of 219.0; SLOG3 is re-encoded
 * as 64 + 876*y although the S-Log3 formula already gives a 10-bit code.
 * recipe-lab (IspProfiles) and LogDisplayAssist follow the spec (219.0; S-Log3 as a direct code).
 *
 * Plain Java, no dependency: testable off-camera and runnable on the camera's Dalvik
 * (to build the table without a PC).
 */
package com.reva6000mp.isp;

public final class GammaTable {
    /** Number of entries of the hardware table. */
    public static final int SIZE = 96;
    /** Maximum output value (10 bits). */
    public static final int MAX_CODE = 1023;

    /** Available transfer curves. */
    public enum Look { SLOG2, SLOG3, LOGC3, ARRI709, REC709, HLG, SCINETONE,
        MOVIE, STILL, CINE1, CINE2, CINE3, CINE4, IDENTITY }

    /** Coding range of the log curves (S-Log): legal (64..940) or full (0..1023). */
    public enum Range { LEGAL, FULL }

    /** The 96 input knots (11-bit linear), same layout as the hardware table. */
    public static final int[] KNOTS = buildKnots();

    private GammaTable() {}

    private static int[] buildKnots() {
        int[] k = new int[SIZE];
        int i = 0;
        for (int n = 1; n <= 32; n++) k[i++] = 2 * n;           // 2..64
        for (int v = 68; v <= 128; v += 4) k[i++] = v;          // 16
        for (int v = 136; v <= 256; v += 8) k[i++] = v;         // 16
        for (int v = 272; v <= 512; v += 16) k[i++] = v;        // 16
        for (int v = 576; v <= 1024; v += 64) k[i++] = v;       // 8
        for (int v = 1152; v <= 1920; v += 128) k[i++] = v;     // 7
        k[i++] = 2047;                                          // 1
        if (i != SIZE) throw new IllegalStateException("knots=" + i);
        return k;
    }

    // ----------------------------------------------------- transfer curves

    static double slog2(double r) {
        double x = r / 0.9;
        return 0.432699 * log10(155.0 * x / 219.9 + 0.037584) + 0.616596 + 0.03;
    }

    static double slog3(double r) {
        if (r >= 0.01125) return (420.0 + log10((r + 0.01) / (0.18 + 0.01)) * 261.5) / 1023.0;
        return (r * (171.2102946929 - 95.0) / 0.01125 + 95.0) / 1023.0;
    }

    static double logc3(double r) {
        if (r > 0.010591) return 0.247190 * log10(5.555556 * r + 0.052272) + 0.385537;
        return 5.367655 * r + 0.092809;
    }

    static double arri709(double r) {
        r *= 0.5;
        double L = r * (2.51 * r + 0.03) / (r * (2.43 * r + 0.59) + 0.14);
        return Math.pow(clamp01(L), 1.0 / 2.4);
    }

    static double rec709(double r) {
        r = clamp01(r);
        return r < 0.018 ? 4.5 * r : 1.099 * Math.pow(r, 0.45) - 0.099;
    }

    static double hlg(double r) {
        r = clamp01(r);
        double a = 0.17883277, b = 0.28466892, c = 0.55991073;
        return r <= 1.0 / 12.0 ? Math.sqrt(3 * r) : a * Math.log(12 * r - b) + c;
    }

    static double scinetone(double r) {
        r *= 0.6;
        double L = r * (2.51 * r + 0.03) / (r * (2.43 * r + 0.59) + 0.14);
        return Math.pow(clamp01(L), 1.0 / 2.2);
    }

    /** (gamma, headroom, shoulder start, shoulder slope) — approximations of Sony's PPs. */
    private static double[] ppParams(Look look) {
        switch (look) {
            case MOVIE: return new double[] {0.45, 1.2, 0.80, 0.35};
            case STILL: return new double[] {0.45, 1.0, 0.90, 0.50};
            case CINE1: return new double[] {0.50, 1.5, 0.60, 0.25};
            case CINE2: return new double[] {0.45, 1.4, 0.75, 0.30};
            case CINE3: return new double[] {0.50, 1.8, 0.50, 0.30};
            case CINE4: return new double[] {0.55, 1.8, 0.55, 0.30};
            default: return null;
        }
    }

    static double ppApprox(Look look, double r) {
        double[] p = ppParams(look);
        double g = p[0], head = p[1], ks = p[2], kl = p[3];
        double x = Math.max(0.0, r / head);
        double y = x < 0.018 ? 4.5 * x : 1.099 * Math.pow(x, g) - 0.099;
        y = Math.max(0.0, y);
        return y <= ks ? y : ks + (y - ks) * kl;
    }

    // ----------------------------------------------------------------- build

    /** Builds the table (96 codes 0..1023), monotonic non-decreasing, like the reference script. */
    public static int[] build(Look look, double greyX, Range range) {
        int[] out = new int[SIZE];
        for (int i = 0; i < SIZE; i++) {
            double r = 0.18 * KNOTS[i] / greyX;
            double code;
            switch (look) {
                case SLOG2: {
                    double y = slog2(r);
                    code = range == Range.LEGAL ? (64 + 876 * y) : y * 1023;
                    break;
                }
                case SLOG3: {
                    double y = slog3(r);
                    code = range == Range.LEGAL ? (64 + 876 * y) : y * 1023;
                    break;
                }
                case LOGC3: code = logc3(r) * 1023; break;
                case ARRI709: code = arri709(r) * 1023; break;
                case HLG: code = hlg(r / 4.0) * 1023; break;
                case SCINETONE: code = scinetone(r) * 1023; break;
                case REC709: code = rec709(r / 5.0) * 1023; break;
                case IDENTITY: code = KNOTS[i] * 1023.0 / 2047.0; break;
                default: code = ppApprox(look, r) * 1023; break; // MOVIE/STILL/CINE1..4
            }
            out[i] = clampCode((int) Math.round(code));
        }
        for (int i = 1; i < SIZE; i++) out[i] = Math.max(out[i], out[i - 1]);
        return out;
    }

    /** Serialises 96 codes as 96 little-endian u32 (384 bytes), ready for `gammamod hwwr 0xF3215300`. */
    public static byte[] toBytes(int[] table) {
        if (table.length != SIZE) throw new IllegalArgumentException("table size != 96");
        byte[] b = new byte[SIZE * 4];
        for (int i = 0; i < SIZE; i++) {
            int v = table[i];
            b[i * 4] = (byte) (v & 0xff);
            b[i * 4 + 1] = (byte) ((v >>> 8) & 0xff);
            b[i * 4 + 2] = (byte) ((v >>> 16) & 0xff);
            b[i * 4 + 3] = (byte) ((v >>> 24) & 0xff);
        }
        return b;
    }

    private static int clampCode(int v) {
        return v < 0 ? 0 : (v > MAX_CODE ? MAX_CODE : v);
    }

    private static double clamp01(double v) {
        return v < 0.0 ? 0.0 : (v > 1.0 ? 1.0 : v);
    }

    private static double log10(double v) {
        return Math.log(v) / Math.log(10.0);
    }
}
