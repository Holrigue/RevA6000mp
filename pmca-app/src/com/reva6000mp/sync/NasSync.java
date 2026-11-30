/*
 * RevA6000mp — sync NAS (Phase 1.3). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.sync;

import java.io.File;
import java.io.IOException;
import java.util.List;

import com.reva6000mp.web.MediaIndex;
import com.reva6000mp.web.StorageRoot;

/**
 * Orchestration du transfert vers le NAS : scanne la carte (RAW + JPEG), saute ce
 * qui est déjà transféré (UploadState) et pousse le nouveau via un {@link Uploader}
 * (FTP aujourd'hui, SMB demain). Conçu pour tourner sur un thread d'arrière-plan.
 */
public final class NasSync {
    public interface Listener {
        void onFile(String relPath, int index, int total);
        void onError(String relPath, Throwable t);
    }

    public static final class Result {
        public int scanned;
        public int uploaded;
        public int skipped;
        public int failed;

        public String toString() {
            return "scanné=" + scanned + " transféré=" + uploaded + " ignoré=" + skipped + " échec=" + failed;
        }
    }

    private final StorageRoot root;
    private final UploadState state;
    private volatile boolean cancelled;

    public NasSync(StorageRoot root, UploadState state) {
        this.root = root;
        this.state = state;
    }

    public void cancel() {
        cancelled = true;
    }

    /**
     * Transfère toutes les photos nouvelles. L'état est sauvegardé après chaque fichier
     * (reprise propre si interruption). Un échec sur un fichier n'arrête pas les autres.
     */
    public Result run(Uploader uploader, Listener listener) throws IOException {
        Result res = new Result();
        List<MediaIndex.Entry> entries = MediaIndex.scan(root);
        res.scanned = entries.size();
        state.load();
        uploader.open();
        try {
            int total = entries.size();
            for (int i = 0; i < entries.size(); i++) {
                if (cancelled) break;
                MediaIndex.Entry e = entries.get(i);
                String sig = UploadState.signature(e.path, e.size, e.modified);
                if (state.contains(sig)) {
                    res.skipped++;
                    continue;
                }
                if (listener != null) listener.onFile(e.path, i + 1, total);
                try {
                    File local = root.resolve(e.path);
                    uploader.upload(e.path, local);
                    state.add(sig);
                    state.save();
                    res.uploaded++;
                } catch (Throwable t) {
                    res.failed++;
                    if (listener != null) listener.onError(e.path, t);
                    // on continue avec le fichier suivant
                }
            }
        } finally {
            uploader.close();
        }
        return res;
    }
}
