/*
 * RevA6000mp — vumètre audio (Phase 3.3, moitié calculable). GPLv3. Voir LICENSE.
 *
 * Calcule les niveaux crête et RMS (en dBFS) d'un bloc d'échantillons PCM 16 bits.
 * Pur calcul : la capture audio (AudioRecord / API Scalar) et l'affichage sont de
 * la glue. La désactivation de l'AGC est un réglage bas niveau (RAM/registre) à
 * documenter et valider à part ; ici on fournit la mesure fiable à afficher.
 */
package com.reva6000mp.audio;

public final class VuMeter {
    /** Plancher en dB pour un silence total (évite -Infini). */
    public static final double FLOOR_DB = -96.0;
    private static final double FULL_SCALE = 32768.0; // |min| d'un s16

    public static final class Levels {
        public final double peakDb;  // crête, dBFS (<= 0)
        public final double rmsDb;   // RMS, dBFS (<= 0)
        public final int peakSample; // amplitude crête brute (0..32768)

        Levels(double peakDb, double rmsDb, int peakSample) {
            this.peakDb = peakDb;
            this.rmsDb = rmsDb;
            this.peakSample = peakSample;
        }
    }

    private VuMeter() {}

    /** Mesure un bloc PCM 16 bits signé mono (ou un seul canal déjà extrait). */
    public static Levels analyze(short[] samples, int count) {
        if (samples == null) throw new IllegalArgumentException("samples null");
        int n = Math.min(count, samples.length);
        if (n <= 0) return new Levels(FLOOR_DB, FLOOR_DB, 0);
        int peak = 0;
        double sumSquares = 0.0;
        for (int i = 0; i < n; i++) {
            int s = samples[i];
            int a = s < 0 ? -s : s;          // |s| (−32768 -> 32768, saturé plus bas)
            if (a > peak) peak = a;
            double norm = s / FULL_SCALE;
            sumSquares += norm * norm;
        }
        if (peak > 32768) peak = 32768;
        double rms = Math.sqrt(sumSquares / n);
        double peakNorm = peak / FULL_SCALE;
        return new Levels(toDb(peakNorm), toDb(rms), peak);
    }

    /** Linéaire (0..1) -> dBFS, borné au plancher. */
    public static double toDb(double linear) {
        if (linear <= 0.0) return FLOOR_DB;
        double db = 20.0 * Math.log10(linear);
        return db < FLOOR_DB ? FLOOR_DB : db;
    }

    /** Extrait un canal d'un buffer entrelacé stéréo (channel 0 = gauche, 1 = droite). */
    public static short[] extractChannel(short[] interleaved, int channel, int channels) {
        if (channels < 1) channels = 1;
        int frames = interleaved.length / channels;
        short[] out = new short[frames];
        for (int i = 0; i < frames; i++) out[i] = interleaved[i * channels + channel];
        return out;
    }
}
