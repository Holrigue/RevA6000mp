/*
 * RevA6000mp — NAS sync (Phase 1.3). GPLv3. See LICENSE.
 */
package com.reva6000mp.sync;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.HashSet;
import java.util.Set;

/**
 * Remembers the files already transferred, so only new ones are pushed to the NAS.
 * File signature = "path|size|mtime": if one of them changes, the file counts as new
 * again. Stored as UTF-8 text (one signature per line), written under a temporary name
 * and then renamed (the Sony FUSE layer has no fsync).
 */
public final class UploadState {
    private final File file;
    private final Set<String> done = new HashSet<String>();

    public UploadState(File file) {
        this.file = file;
    }

    public static String signature(String relPath, long size, long modified) {
        return relPath + "|" + size + "|" + modified;
    }

    public synchronized boolean contains(String signature) {
        return done.contains(signature);
    }

    public synchronized void add(String signature) {
        done.add(signature);
    }

    public synchronized int size() {
        return done.size();
    }

    /** Loads the state from the file if it exists (otherwise starts empty). */
    public synchronized void load() throws IOException {
        done.clear();
        if (!file.isFile()) return;
        FileInputStream fis = new FileInputStream(file);
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(fis, "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (line.length() > 0) done.add(line);
            }
        } finally {
            fis.close();
        }
    }

    /**
     * 8.3 temporary file next to the state: same name, {@code .TMP} extension (e.g. SYNC.STA →
     * SYNC.TMP). The A6000 card (Sony FUSE "FuFsys") rejects long names such as {@code SYNC.STA.tmp}.
     */
    static File tmpFile(File state) {
        String n = state.getName();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n;
        String ext = n.endsWith(".TMP") || n.endsWith(".tmp") ? ".TM_" : ".TMP";
        return new File(state.getParentFile(), base + ext);
    }

    /** Writes the state (temp file + rename). */
    public synchronized void save() throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        File tmp = tmpFile(file);
        FileOutputStream fos = new FileOutputStream(tmp);
        try {
            Writer w = new OutputStreamWriter(fos, "UTF-8");
            for (String s : done) {
                w.write(s);
                w.write("\n");
            }
            w.flush();
            try { fos.getFD().sync(); } catch (IOException noSync) {}
        } finally {
            fos.close();
        }
        if (file.exists() && !file.delete()) { tmp.delete(); throw new IOException("cannot replace " + file); }
        if (!tmp.renameTo(file)) { tmp.delete(); throw new IOException("cannot write " + file); }
    }
}
