/*
 * RevA6000mp — serveur web embarqué (Phase 1.3)
 * Copyright (C) 2026 RevA6000mp contributors
 * Conception inspirée du package transfer/ de recipe-lab-sony-pmca (voxivoid, GPLv3).
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */
package com.reva6000mp.web;

/** Une erreur HTTP transportant son statut et d'éventuels en-têtes de réponse. */
public final class HttpException extends Exception {
    private static final long serialVersionUID = 1L;
    public final int status;
    /** Paires nom/valeur d'en-têtes additionnels (longueur paire), jamais null. */
    public final String[] headers;

    public HttpException(int status, String message) {
        this(status, message, new String[0]);
    }

    public HttpException(int status, String message, String... headers) {
        super(message);
        this.status = status;
        this.headers = headers == null ? new String[0] : headers;
    }
}
