/*
 * RevA6000mp — aide à la visée en log (« Gamma Display Assist »). GPLv3. Voir LICENSE.
 *
 * Quand on filme en S-Log2/S-Log3 (profils écrits dans l'ISP par recipe-lab), l'image
 * live est plate et délavée : difficile de juger contraste et couleurs. Cette classe
 * construit une LUT 1D 8 bits « log -> Rec.709 » à appliquer UNIQUEMENT à l'aperçu
 * affiché (overlay) : l'enregistrement reste en log.
 *
 * Les courbes inversées sont exactement celles qu'écrit recipe-lab (IspProfiles,
 * voxivoid, GPLv3), qui suivent les specs Sony :
 *   S-Log2 : code10 = 64 + 876 * (0.432699*log10(155*x/219 + 0.037584) + 0.616596 + 0.03), x = r/0.9
 *   S-Log3 : code10 = 420 + log10((r+0.01)/0.19)*261.5   (r >= 0.01125, sinon segment linéaire)
 * avec r = réflectance de scène (gris 18 % = 0.18). Sortie : OETF Rec.709 (gris -> ~41 %).
 * Option « roll-off » des hautes lumières : compression en lumière de scène au-dessus d'un
 * genou (pente continue), calibrée pour que la réflectance MAXIMALE enregistrable par la
 * courbe (≈ 13.8 en S-Log2, ≈ 38 en S-Log3) arrive exactement au blanc. Les tons moyens
 * sont intacts et les hautes lumières gardent du détail au lieu d'être écrêtées.
 *
 * Hypothèse À VALIDER dans a6000-qemu : la plage du plan Y du live-view (plein 0..255
 * ou vidéo 16..235). Les deux sont gérées (InputRange).
 */
package com.reva6000mp.monitor;

public final class LogDisplayAssist {

    public enum Curve { SLOG2, SLOG3 }

    /** Plage du signal live-view 8 bits : pleine (0..255) ou vidéo (16..235). */
    public enum InputRange { FULL, VIDEO }

    private static final double SLOG3_BREAK_CODE = 171.2102946929;
    /** Genou du roll-off (réflectance) : en dessous, la vue est une Rec.709 pure. */
    static final double KNEE = 0.5;

    private final int[] lut = new int[256];
    public final Curve curve;

    /**
     * @param exposureStops correction d'exposition appliquée à la vue (0 = neutre ; +1 éclaircit d'un stop)
     * @param highlightRolloff compresser les hautes lumières jusqu'au blanc au lieu d'écrêter à r = 1
     */
    public LogDisplayAssist(Curve curve, InputRange range, double exposureStops, boolean highlightRolloff) {
        if (curve == null || range == null) throw new IllegalArgumentException("curve/range null");
        this.curve = curve;
        double gain = Math.pow(2.0, exposureStops);
        double white = toReflectance(curve, 1023.0) * gain;   // plus haute réflectance enregistrable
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

    /** Valeur par défaut raisonnable : plage pleine, pas de correction, épaule douce. */
    public static LogDisplayAssist of(Curve curve) {
        return new LogDisplayAssist(curve, InputRange.FULL, 0.0, true);
    }

    /** Copie de la LUT (index = valeur affichée en log, valeur = valeur Rec.709). */
    public int[] lut() {
        return lut.clone();
    }

    public int map(int v) {
        return lut[v & 0xff];
    }

    /** Applique la LUT à un plan de luma (aperçu monochrome). */
    public LumaFrame apply(LumaFrame f) {
        int n = f.width * f.height;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) out[i] = (byte) lut[f.luma[i] & 0xff];
        return new LumaFrame(f.width, f.height, out);
    }

    /** Applique la LUT canal par canal (aperçu couleur, approche LUT 1D classique). */
    public RgbFrame apply(RgbFrame f) {
        int n = f.width * f.height;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            int p = f.pixels[i];
            out[i] = (lut[(p >> 16) & 0xff] << 16) | (lut[(p >> 8) & 0xff] << 8) | lut[p & 0xff];
        }
        return new RgbFrame(f.width, f.height, out);
    }

    // ------------------------------------------------------------ courbes

    /** Valeur 8 bits affichée -> code 10 bits de la courbe. */
    static double toCode10(int v, InputRange range) {
        if (range == InputRange.VIDEO) {
            double t = (v - 16) / 219.0;
            if (t < 0) t = 0;
            if (t > 1) t = 1;
            return t * 1023.0;
        }
        return v * 1023.0 / 255.0;
    }

    /** Code 10 bits -> réflectance de scène (inverse exacte de recipe-lab), bornée à >= 0. */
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

    /** Réflectance -> code 10 bits, formules de recipe-lab (sert aux tests et à la démo). */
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
     * Compression rationnelle au-dessus du genou K : r' = K + (r-K) / (1 + (r-K)/(L-K)).
     * Pente 1 au genou (aucune cassure), asymptote L choisie pour que {@code white} -> 1.0.
     * Si {@code white} <= 1 (rien à compresser), r est rendu tel quel.
     */
    static double rolloff(double r, double white) {
        if (r <= KNEE || white <= 1.0) return r;
        double d = white - KNEE, room = 1.0 - KNEE;
        double m = room * d / (d - room);          // L - K
        return KNEE + (r - KNEE) / (1.0 + (r - KNEE) / m);
    }
}
