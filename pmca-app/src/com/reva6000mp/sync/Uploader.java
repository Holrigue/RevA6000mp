/*
 * RevA6000mp — NAS sync (Phase 1.3). GPLv3. See LICENSE.
 */
package com.reva6000mp.sync;

import java.io.File;
import java.io.IOException;

/**
 * A transfer destination (FTP today, SMB later).
 * {@link NasSync} only depends on this interface, not on the concrete protocol.
 */
public interface Uploader {
    /** Opens the connection / session. */
    void open() throws IOException;

    /**
     * Uploads {@code local} to the relative remote path {@code relPath} ('/'-separated),
     * creating intermediate folders as needed. Should be atomic on the remote side as far as
     * possible (write under a temporary name, then rename) or, failing that, overwrite cleanly.
     */
    void upload(String relPath, File local) throws IOException;

    /** Closes the session (idempotent). */
    void close();
}
