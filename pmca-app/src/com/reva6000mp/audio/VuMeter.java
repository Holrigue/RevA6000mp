/*
 * RevA6000mp — audio VU meter (Phase 3.3, computable half). GPLv3. See LICENSE.
 *
 * Computes the peak and RMS levels (in dBFS) of a block of 16-bit PCM samples. Pure
 * computation: audio capture (AudioRecord / Scalar API) and display are glue.
 * Disabling the AGC is a low-level setting (RAM/register) to document and validate
 * separately; here we provide the reliable measurement to display.
 */
package com.reva6000mp.audio;

public final class VuMeter {
    /** Floor in dB for total silence (avoids -Infinity). */
    public static final double FLOOR_DB = -96.0;
    private static final double FULL_SCALE = 32768.0; // |min| of an s16

    public static final class Levels {
        public final double peakDb;  // peak, dBFS (<= 0)
        public final double rmsDb;   // RMS, dBFS (<= 0)
        public final int peakSample; // raw peak amplitude (0..32768)

        Levels(double peakDb, double rmsDb, int peakSample) {
            this.peakDb = peakDb;
            this.rmsDb = rmsDb;
            this.peakSample = peakSample;
        }
    }

    private VuMeter() {}

    /** Measures a signed 16-bit mono PCM block (or a single channel already extracted). */
    public static Levels analyze(short[] samples, int count) {
        if (samples == null) throw new IllegalArgumentException("samples null");
        int n = Math.min(count, samples.length);
        if (n <= 0) return new Levels(FLOOR_DB, FLOOR_DB, 0);
        int peak = 0;
        double sumSquares = 0.0;
        for (int i = 0; i < n; i++) {
            int s = samples[i];
            int a = s < 0 ? -s : s;          // |s| (−32768 -> 32768, clamped below)
            if (a > peak) peak = a;
            double norm = s / FULL_SCALE;
            sumSquares += norm * norm;
        }
        if (peak > 32768) peak = 32768;
        double rms = Math.sqrt(sumSquares / n);
        double peakNorm = peak / FULL_SCALE;
        return new Levels(toDb(peakNorm), toDb(rms), peak);
    }

    /** Linear (0..1) -> dBFS, bounded by the floor. */
    public static double toDb(double linear) {
        if (linear <= 0.0) return FLOOR_DB;
        double db = 20.0 * Math.log10(linear);
        return db < FLOOR_DB ? FLOOR_DB : db;
    }

    /** Extracts one channel from an interleaved stereo buffer (channel 0 = left, 1 = right). */
    public static short[] extractChannel(short[] interleaved, int channel, int channels) {
        if (channels < 1) channels = 1;
        int frames = interleaved.length / channels;
        short[] out = new short[frames];
        for (int i = 0; i < frames; i++) out[i] = interleaved[i * channels + channel];
        return out;
    }
}
