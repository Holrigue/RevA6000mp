/*
 * RevA6000mp — embedded web server (Phase 1.3). GPLv3. See LICENSE.
 */
package com.reva6000mp.web;

import java.util.Locale;

/** Content type from the file extension. */
public final class Mime {
    private Mime() {}

    public static String forName(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".arw")) return "image/x-sony-arw";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".png")) return "image/png";
        // Default: binary stream (forces a download in the browser).
        return "application/octet-stream";
    }
}
