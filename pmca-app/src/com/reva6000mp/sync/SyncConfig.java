/*
 * RevA6000mp — sync NAS (Phase 1.3). GPLv3. Voir LICENSE.
 *
 * Configuration pilotée par un fichier texte sur la carte (REVA/sync.conf),
 * format « clé = valeur », '#' en commentaire. Opt-in : pas de fichier => pas
 * de sync (le serveur web reste actif). 'auto = true' autorise le transfert
 * automatique au lancement.
 *
 * Exemple :
 *   ftp.host = 192.168.1.20
 *   ftp.port = 21
 *   ftp.user = camera
 *   ftp.pass = secret
 *   remote.dir = A6000
 *   ntp.server = pool.ntp.org
 *   auto = true
 */
package com.reva6000mp.sync;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;

public final class SyncConfig {
    public String ftpHost = "";
    public int ftpPort = 21;
    public String ftpUser = "anonymous";
    public String ftpPass = "";
    public String remoteDir = "A6000";
    public String ntpServer = "";
    public boolean auto = false;

    public boolean hasFtp() {
        return ftpHost != null && ftpHost.length() > 0;
    }

    public boolean hasNtp() {
        return ntpServer != null && ntpServer.length() > 0;
    }

    public static SyncConfig fromFile(File f) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try {
            return parse(new BufferedReader(new InputStreamReader(fis, "UTF-8")));
        } finally {
            fis.close();
        }
    }

    public static SyncConfig fromString(String s) throws IOException {
        return parse(new BufferedReader(new StringReader(s)));
    }

    public static SyncConfig parse(Reader reader) throws IOException {
        BufferedReader r = (reader instanceof BufferedReader) ? (BufferedReader) reader : new BufferedReader(reader);
        SyncConfig c = new SyncConfig();
        String line;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.length() == 0 || line.charAt(0) == '#') continue;
            int eq = line.indexOf('=');
            if (eq < 0) continue;
            String key = line.substring(0, eq).trim().toLowerCase();
            String val = line.substring(eq + 1).trim();
            if (key.equals("ftp.host")) c.ftpHost = val;
            else if (key.equals("ftp.port")) c.ftpPort = parseInt(val, 21);
            else if (key.equals("ftp.user")) c.ftpUser = val;
            else if (key.equals("ftp.pass")) c.ftpPass = val;
            else if (key.equals("remote.dir")) c.remoteDir = val;
            else if (key.equals("ntp.server")) c.ntpServer = val;
            else if (key.equals("auto")) c.auto = val.equalsIgnoreCase("true") || val.equals("1") || val.equalsIgnoreCase("yes");
        }
        return c;
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }
}
