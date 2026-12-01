/*
 * RevA6000mp — sync NAS (Phase 1.3). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.sync;

import java.io.File;
import java.io.IOException;

/**
 * Abstraction d'une destination de transfert (FTP aujourd'hui, SMB plus tard).
 * {@link NasSync} ne dépend que de cette interface, pas du protocole concret.
 */
public interface Uploader {
    /** Ouvre la connexion / session. */
    void open() throws IOException;

    /**
     * Téléverse {@code local} vers le chemin distant relatif {@code relPath} (séparé par '/'),
     * en créant les dossiers intermédiaires au besoin. Doit être atomique côté distant autant
     * que possible (écriture sous nom temporaire puis renommage) ou, à défaut, écraser proprement.
     */
    void upload(String relPath, File local) throws IOException;

    /** Ferme la session (idempotent). */
    void close();
}
