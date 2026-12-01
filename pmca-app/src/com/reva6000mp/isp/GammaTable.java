/*
 * RevA6000mp — fabrique de tables gamma ISP (Phase 2.1). GPLv3. Voir LICENSE.
 *
 * Portage fidèle en Java de a6000-qemu/mods/look/make_hwgamma.py (voxivoid, GPLv3)
 * — lui-même fondé sur la RE de la gamma ISP A6000/A6400 par ivica00/bionz-x-research.
 *
 * Construit la table matérielle de gamma ISP de l'A6000 : 96 x u32, OUTPUT 0..1023
 * à 96 knots d'entrée fixes (linéaire 11 bits, 0..2047), à écrire en SRAM
 * PA 0xF3215300 (via gammamod hwwr). CÔTÉ FABRICATION UNIQUEMENT : l'injection et
 * le rendu se valident dans a6000-qemu puis sur boîtier (protocole de sécurité).
 *
 * NB (décision projet) : pour les Picture Profiles / S-Log « clés en main »
 * (courbes + gamuts + réglages PP, gel des setters, persistance au boot, testé sur
 * A6000), la solution du projet est recipe-lab (voir docs/picture-profiles-phase2.md).
 * Cette classe reste un UTILITAIRE de génération de courbe, pas cette solution.
 *
 * ÉCARTS CONNUS vs spec Sony (hérités tels quels de make_hwgamma.py, conservés pour rester
 * octet-identique à la référence) : SLOG2 utilise 219.9 au lieu de 219.0 ; SLOG3 est
 * ré-encodé en 64 + 876*y alors que la formule S-Log3 donne déjà un code 10 bits.
 * recipe-lab (IspProfiles) et LogDisplayAssist suivent la spec (219.0 ; S-Log3 en code direct).
 *
 * Java pur, aucune dépendance : testable hors boîtier et exécutable sur le Dalvik
 * du boîtier (pour générer la table sans PC).
 */
package com.reva6000mp.isp;

public final class GammaTable {
    /** Nombre d'entrées de la table matérielle. */
    public static final int SIZE = 96;
    /** Valeur de sortie maximale (10 bits). */
    public static final int MAX_CODE = 1023;

    /** Courbes de transfert disponibles. */
    public enum Look { SLOG2, SLOG3, LOGC3, ARRI709, REC709, HLG, SCINETONE,
        MOVIE, STILL, CINE1, CINE2, CINE3, CINE4, IDENTITY }

    /** Plage de codage des courbes log (S-Log) : legal (64..940) ou full (0..1023). */
    public enum Range { LEGAL, FULL }

    /** Les 96 knots d'entrée (linéaire 11 bits), même layout que la table matérielle. */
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

    // ----------------------------------------------------- courbes de transfert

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

    /** (gamma, headroom, début d'épaule, pente d'épaule) — approximations des PP Sony. */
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

    /** Construit la table (96 codes 0..1023), monotone non décroissante, comme le script de référence. */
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

    /** Sérialise 96 codes en 96 u32 little-endian (384 octets), prêt pour `gammamod hwwr 0xF3215300`. */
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
