/*
 * RevA6000mp — NAS sync (Phase 1.3). GPLv3. See LICENSE.
 */
package com.reva6000mp.sync;

import java.io.File;
import java.io.IOException;
import java.util.List;

import com.reva6000mp.web.MediaIndex;
import com.reva6000mp.web.StorageRoot;

/**
 * Drives the transfer to the NAS: scans the card (RAW + JPEG), skips what was already
 * transferred (UploadState) and pushes the new files through an {@link Uploader} (FTP
 * today, SMB later). Designed to run on a background thread.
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
            return "scanned=" + scanned + " uploaded=" + uploaded + " skipped=" + skipped + " failed=" + failed;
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
     * Transfers all the new photos. The state is saved after each file (clean resume
     * after an interruption). A failure on one file does not stop the others.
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
                    // carry on with the next file
                }
            }
        } finally {
            uploader.close();
        }
        return res;
    }
}
