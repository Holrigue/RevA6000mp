/*
 * RevA6000mp — audio capture for the VU meter (Phase 3.3), Android glue. GPLv3.
 *
 * Reads the microphone through android.media.AudioRecord (16-bit mono PCM) and feeds the
 * tested core com.reva6000mp.audio.VuMeter. THIS file depends on android.* and is not
 * compiled/tested here. The exact audio source on the camera (internal mic vs Scalar
 * API) and disabling the AGC remain to be established/validated.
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
            if (rec.getState() != AudioRecord.STATE_INITIALIZED) return;   // microphone unavailable
            rec.startRecording();
            int errors = 0;
            while (running) {
                int n = rec.read(buf, 0, buf.length);
                if (n > 0) {
                    errors = 0;
                    cb.onLevels(VuMeter.analyze(buf, n));
                } else {
                    // 0 or error code (ERROR_INVALID_OPERATION…): do not spin.
                    if (n < 0 && ++errors >= 10) break;     // persistent error: give up
                    try { Thread.sleep(50); } catch (InterruptedException ie) { break; }
                }
            }
        } catch (Throwable t) {
            // silent: the glue shows the missing level
        } finally {
            try { rec.stop(); } catch (Throwable ignored) {}
            try { rec.release(); } catch (Throwable ignored) {}
        }
    }

    public void stop() {
        running = false;
    }
}
