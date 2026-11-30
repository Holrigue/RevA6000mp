/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 */
package com.reva6000mp.web;

import java.util.Locale;

/** Type de contenu par extension de fichier. */
public final class Mime {
    private Mime() {}

    public static String forName(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".arw")) return "image/x-sony-arw";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".png")) return "image/png";
        // Par défaut : flux binaire (force le téléchargement côté navigateur).
        return "application/octet-stream";
    }
}
