/*
 * RevA6000mp — log viewing assist ("Gamma Display Assist"). GPLv3. See LICENSE.
 *
 * When shooting in S-Log2/S-Log3 (profiles written into the ISP by recipe-lab), the live
 * image is flat and washed out: contrast and colours are hard to judge. This class builds
 * an 8-bit 1D "log -> Rec.709" LUT to apply ONLY to the displayed preview (overlay): the
 * recording stays in log.
 *
 * The inverted curves are exactly the ones recipe-lab writes (IspProfiles, voxivoid,
 * GPLv3), which follow Sony's specs:
 *   S-Log2 : code10 = 64 + 876 * (0.432699*log10(155*x/219 + 0.037584) + 0.616596 + 0.03), x = r/0.9
 *   S-Log3 : code10 = 420 + log10((r+0.01)/0.19)*261.5   (r >= 0.01125, otherwise linear segment)
 * with r = scene reflectance (18 % grey = 0.18). Output: Rec.709 OETF (grey -> ~41 %).
 * Highlight "roll-off" option: compression in scene light above a knee (continuous slope),
 * calibrated so that the MAXIMUM reflectance the curve can record (≈ 13.8 in S-Log2, ≈ 38 in
 * S-Log3) lands exactly on white. Mid-tones are untouched and highlights keep detail
 * instead of clipping.
 *
 * Hypothesis TO VALIDATE in a6000-qemu: the range of the live-view Y plane (full 0..255
 * or video 16..235). Both are handled (InputRange).
 */
package com.reva6000mp.monitor;

public final class LogDisplayAssist {

    public enum Curve { SLOG2, SLOG3 }

    /** Range of the 8-bit live-view signal: full (0..255) or video (16..235). */
    public enum InputRange { FULL, VIDEO }

    private static final double SLOG3_BREAK_CODE = 171.2102946929;
    /** Roll-off knee (reflectance): below it, the view is plain Rec.709. */
    static final double KNEE = 0.5;

    private final int[] lut = new int[256];
    public final Curve curve;

    /**
     * @param exposureStops exposure correction applied to the view (0 = neutral; +1 brightens by one stop)
     * @param highlightRolloff compress highlights up to white instead of clipping at r = 1
     */
    public LogDisplayAssist(Curve curve, InputRange range, double exposureStops, boolean highlightRolloff) {
        if (curve == null || range == null) throw new IllegalArgumentException("curve/range null");
        this.curve = curve;
        double gain = Math.pow(2.0, exposureStops);
        double white = toReflectance(curve, 1023.0) * gain;   // highest recordable reflectance
        for (int v = 0; v < 256; v++) {
            double code10 = toCode10(v, range);
            double r = toReflectance(curve, code10) * gain;
            if (highlightRolloff) r = rolloff(r, white);
            double y = rec709(r);
            int out = (int) Math.round(y * 255.0);
            lut[v] = out < 0 ? 0 : (out > 255 ? 255 : out);
        }
        for (int v = 1; v < 256; v++) if (lut[v] < lut[v - 1]) lut[v] = lut[v - 1]; // monotone
    }

    /** Sensible default: full range, no correction, soft shoulder. */
    public static LogDisplayAssist of(Curve curve) {
        return new LogDisplayAssist(curve, InputRange.FULL, 0.0, true);
    }

    /** Copy of the LUT (index = displayed log value, value = Rec.709 value). */
    public int[] lut() {
        return lut.clone();
    }

    public int map(int v) {
        return lut[v & 0xff];
    }

    /** Applies the LUT to a luma plane (monochrome preview). */
    public LumaFrame apply(LumaFrame f) {
        int n = f.width * f.height;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) out[i] = (byte) lut[f.luma[i] & 0xff];
        return new LumaFrame(f.width, f.height, out);
    }

    /** Applies the LUT channel by channel (colour preview, classic 1D LUT approach). */
    public RgbFrame apply(RgbFrame f) {
        int n = f.width * f.height;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int p = f.pixels[i];
            out[i] = (lut[(p >> 16) & 0xff] << 16) | (lut[(p >> 8) & 0xff] << 8) | lut[p & 0xff];
        }
        return new RgbFrame(f.width, f.height, out);
    }

    // ------------------------------------------------------------ curves

    /** Displayed 8-bit value -> 10-bit code of the curve. */
    static double toCode10(int v, InputRange range) {
        if (range == InputRange.VIDEO) {
            double t = (v - 16) / 219.0;
            if (t < 0) t = 0;
            if (t > 1) t = 1;
            return t * 1023.0;
        }
        return v * 1023.0 / 255.0;
    }

    /** 10-bit code -> scene reflectance (exact inverse of recipe-lab), bounded to >= 0. */
    public static double toReflectance(Curve curve, double code10) {
        double r;
        if (curve == Curve.SLOG2) {
            double y = (code10 - 64.0) / 876.0;
            double arg = Math.pow(10.0, (y - 0.616596 - 0.03) / 0.432699);
            double x = (arg - 0.037584) * 219.0 / 155.0;
            r = 0.9 * x;
        } else {
            if (code10 >= SLOG3_BREAK_CODE) {
                r = Math.pow(10.0, (code10 - 420.0) / 261.5) * (0.18 + 0.01) - 0.01;
            } else {
                r = (code10 - 95.0) * 0.01125 / (SLOG3_BREAK_CODE - 95.0);
            }
        }
        return r < 0 ? 0 : r;
    }

    /** Reflectance -> 10-bit code, recipe-lab formulas (used by the tests and the demo). */
    public static double toCode10(Curve curve, double r) {
        if (curve == Curve.SLOG2) {
            double x = r / 0.9;
            return 64.0 + 876.0 * (0.432699 * Math.log10(155.0 * x / 219.0 + 0.037584) + 0.616596 + 0.03);
        }
        if (r >= 0.01125) return 420.0 + Math.log10((r + 0.01) / (0.18 + 0.01)) * 261.5;
        return r * (SLOG3_BREAK_CODE - 95.0) / 0.01125 + 95.0;
    }

    static double rec709(double r) {
        if (r <= 0) return 0;
        return r < 0.018 ? 4.5 * r : 1.099 * Math.pow(r, 0.45) - 0.099;
    }

    /**
     * Rational compression above the knee K: r' = K + (r-K) / (1 + (r-K)/(L-K)).
     * Slope 1 at the knee (no break), asymptote L chosen so that {@code white} -> 1.0.
     * If {@code white} <= 1 (nothing to compress), r is returned unchanged.
     */
    static double rolloff(double r, double white) {
        if (r <= KNEE || white <= 1.0) return r;
        double d = white - KNEE, room = 1.0 - KNEE;
        double m = room * d / (d - room);          // L - K
        return KNEE + (r - KNEE) / (1.0 + (r - KNEE) / m);
    }
}
