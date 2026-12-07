/*
 * RevA6000mp — diagnostic log. GPLv3. See LICENSE.
 *
 * The real A6000 has no logcat without tooling: so the app writes its own log on the card
 * (REVA/reva-log.txt, never served by /files) and makes it readable through /api/log (PIN).
 * One line per event, written and flushed at once (a crash does not lose it). Bounded size:
 * beyond MAX_BYTES, the file is cut down to its second half.
 * Pure Java (tested off-camera); the Android glue feeds it in addition to android.util.Log.
 */
package com.reva6000mp.web;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.RandomAccessFile;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class DiagLog {
    public static final long MAX_BYTES = 512 * 1024;

    private final File file;
    private final long t0 = System.nanoTime();

    public DiagLog(File file) {
        this.file = file;
    }

    public File file() {
        return file;
    }

    /** Appends a timestamped line (camera time + seconds since start). */
    public synchronized void line(String level, String msg) {
        try {
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            if (file.length() > MAX_BYTES) shrink();
            String ts = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date());
            long up = (System.nanoTime() - t0) / 1000000L;
            String l = ts + " +" + (up / 1000) + "." + String.format(Locale.US, "%03d", up % 1000)
                    + " " + level + " " + msg + "\n";
            OutputStream out = new FileOutputStream(file, true);
            try {
                out.write(Utf8.bytes(l));
                out.flush();
            } finally {
                out.close();
            }
        } catch (IOException ignored) {
            // card missing or read-only: the log is optional
        }
    }

    public void info(String msg) { line("I", msg); }

    public void warn(String msg) { line("W", msg); }

    public void error(String msg, Throwable t) {
        if (t == null) {
            line("E", msg);
            return;
        }
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        line("E", msg + "\n" + sw.toString().trim());
    }

    /** The last {@code max} bytes of the log (empty if missing). */
    public synchronized byte[] tail(int max) throws IOException {
        if (!file.isFile()) return new byte[0];
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            long len = raf.length();
            int n = (int) Math.min(len, max);
            byte[] b = new byte[n];
            raf.seek(len - n);
            raf.readFully(b);
            return b;
        } finally {
            raf.close();
        }
    }

    private void shrink() throws IOException {
        byte[] keep = tail((int) (MAX_BYTES / 2));
        OutputStream out = new FileOutputStream(file, false);
        try {
            out.write(Utf8.bytes("… (log truncated)\n"));
            out.write(keep);
        } finally {
            out.close();
        }
    }
}
