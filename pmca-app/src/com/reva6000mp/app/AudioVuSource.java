/*
 * RevA6000mp — capture audio pour le VU-mètre (Phase 3.3), glue Android. GPLv3.
 *
 * Lit le micro via android.media.AudioRecord (PCM 16 bits mono) et alimente le cœur
 * testé com.reva6000mp.audio.VuMeter. CE fichier dépend d'android.* et n'est pas
 * compilé/testé ici. La source audio exacte sur le boîtier (micro interne vs API
 * Scalar) et la désactivation de l'AGC restent à établir/valider.
 */
package com.reva6000mp.app;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import com.reva6000mp.audio.VuMeter;

public final class AudioVuSource {
    public interface LevelCallback {
        void onLevels(VuMeter.Levels levels);
    }

    private static final int SAMPLE_RATE = 48000;
    private volatile boolean running;
    private Thread thread;

    public void start(final LevelCallback cb) {
        if (running) return;
        running = true;
        thread = new Thread(new Runnable() {
            public void run() { loop(cb); }
        }, "reva-vu");
        thread.setDaemon(true);
        thread.start();
    }

    private void loop(LevelCallback cb) {
        int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) min = 4096;
        AudioRecord rec = new AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2);
        short[] buf = new short[min];
        try {
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return;   // micro indisponible
            rec.startRecording();
            int errors = 0;
            while (running) {
                int n = rec.read(buf, 0, buf.length);
                if (n > 0) {
                    errors = 0;
                    cb.onLevels(VuMeter.analyze(buf, n));
                } else {
                    // 0 ou code d'erreur (ERROR_INVALID_OPERATION…) : ne pas boucler à vide.
                    if (n < 0 && ++errors >= 10) break;     // erreur persistante : on abandonne
                    try { Thread.sleep(50); } catch (InterruptedException ie) { break; }
                }
            }
        } catch (Throwable t) {
            // silencieux : la glue affiche l'absence de niveau
        } finally {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
    }

    public void stop() {
        running = false;
    }
}
