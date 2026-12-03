/*
 * RevA6000mp — journal de diagnostic. GPLv3. Voir LICENSE.
 *
 * Le vrai A6000 n'offre pas de logcat sans outillage : l'app écrit donc son propre journal sur
 * la carte (REVA/reva-log.txt, jamais servi par /files) et le rend lisible via /api/log (PIN).
 * Une ligne par événement, écrite et vidée tout de suite (un plantage ne la perd pas). Taille
 * bornée : au-delà de MAX_BYTES, le fichier est réduit à sa seconde moitié.
 * Pur Java (testé hors boîtier) ; la glue Android l'alimente en plus de android.util.Log.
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

    /** Ajoute une ligne horodatée (heure du boîtier + secondes depuis le lancement). */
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
            // carte absente ou en lecture seule : le journal est facultatif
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

    /** Les derniers {@code max} octets du journal (vide si absent). */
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
            out.write(Utf8.bytes("… (journal raccourci)\n"));
            out.write(keep);
        } finally {
            out.close();
        }
    }
}
