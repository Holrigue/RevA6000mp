/*
 * RevA6000mp — sync NAS (Phase 1.3). GPLv3. Voir LICENSE.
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
 * Mémoire des fichiers déjà transférés, pour ne pousser au NAS que le nouveau.
 * Signature d'un fichier = « chemin|taille|mtime » : si l'un change, le fichier
 * est reconsidéré comme nouveau. Persisté en texte UTF-8 (une signature par ligne),
 * écrit sous nom temporaire puis renommé (la couche FUSE Sony n'a pas de fsync).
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

    /** Charge l'état depuis le fichier s'il existe (sinon démarre vide). */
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
     * Fichier temporaire au format 8.3 à côté de l'état : même nom, extension {@code .TMP} (ex. SYNC.STA →
     * SYNC.TMP). La carte de l'A6000 (FUSE Sony « FuFsys ») refuse les noms longs comme {@code SYNC.STA.tmp}.
     */
    static File tmpFile(File state) {
        String n = state.getName();
        int dot = n.lastIndexOf('.');
        String base = dot > 0 ? n.substring(0, dot) : n;
        String ext = n.endsWith(".TMP") || n.endsWith(".tmp") ? ".TM_" : ".TMP";
        return new File(state.getParentFile(), base + ext);
    }

    /** Écrit l'état (temp + renommage). */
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
