/*
 * RevA6000mp — sync NAS (Phase 1.3). GPLv3. Voir LICENSE.
 *
 * Client FTP minimal (mode passif) en Java pur : connexion, login, TYPE I,
 * création de dossiers, STOR avec écriture temporaire + renommage. Aucune
 * dépendance externe ni android.* : testable hors boîtier, compatible Dalvik.
 *
 * Volontairement limité au strict nécessaire pour pousser des fichiers vers un
 * NAS local. Pas de FTPS/TLS (réseau local de confiance ; à ajouter si besoin).
 */
package com.reva6000mp.sync;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;

public final class FtpClient implements Uploader {
    private static final int BUFFER = 32 * 1024;
    private static final String TMP_SUFFIX = ".reva.part";

    private final String host;
    private final int port;
    private final String user;
    private final String pass;
    /** Dossier distant de base (séparé par '/'), ex. "A6000". Peut être vide. */
    private final String baseDir;
    private final int connectTimeoutMs;
    private final int ioTimeoutMs;

    private Socket control;
    private BufferedReader in;
    private BufferedWriter out;

    public FtpClient(String host, int port, String user, String pass, String baseDir,
                     int connectTimeoutMs, int ioTimeoutMs) {
        this.host = host;
        this.port = port <= 0 ? 21 : port;
        this.user = user == null ? "anonymous" : user;
        this.pass = pass == null ? "" : pass;
        this.baseDir = normalize(baseDir);
        this.connectTimeoutMs = connectTimeoutMs <= 0 ? 10000 : connectTimeoutMs;
        this.ioTimeoutMs = ioTimeoutMs <= 0 ? 30000 : ioTimeoutMs;
    }

    public void open() throws IOException {
        control = new Socket();
        control.connect(new InetSocketAddress(host, port), connectTimeoutMs);
        control.setSoTimeout(ioTimeoutMs);
        in = new BufferedReader(new InputStreamReader(control.getInputStream(), "ISO-8859-1"));
        out = new BufferedWriter(new OutputStreamWriter(control.getOutputStream(), "ISO-8859-1"));
        expect(readReply(), 220);
        int r = command("USER " + user);
        if (r == 331) r = command("PASS " + pass);
        if (r != 230 && r != 202) throw new FtpException("login refused: " + r);
        expect(command("TYPE I"), 200);
    }

    public void upload(String relPath, File local) throws IOException {
        if (control == null) throw new IOException("not connected");
        String full = join(baseDir, normalize(relPath));
        int slash = full.lastIndexOf('/');
        String dir = slash < 0 ? "" : full.substring(0, slash);
        String name = slash < 0 ? full : full.substring(slash + 1);
        if (name.length() == 0) throw new FtpException("empty remote file name for " + relPath);
        ensureDirs(dir);
        if (dir.length() > 0) expect(command("CWD /" + dir), 250);
        else expect(command("CWD /"), 250);

        String tmp = name + TMP_SUFFIX;
        Socket data = openPassive();
        try {
            int r = command("STOR " + tmp);
            if (r != 150 && r != 125) throw new FtpException("STOR refused: " + r);
            streamFile(local, data.getOutputStream());
            data.getOutputStream().flush();
            data.close();
            expect(readReply(), 226);
        } finally {
            closeQuietly(data);
        }
        // Renommage atomique côté serveur : écrase une éventuelle version partielle précédente.
        command("DELE " + name);              // ignore l'échec (fichier absent)
        expect(command("RNFR " + tmp), 350);
        expect(command("RNTO " + name), 250);
    }

    public void close() {
        if (out != null) {
            try { command("QUIT"); } catch (IOException ignored) {}
        }
        closeQuietly(control);
        control = null;
        in = null;
        out = null;
    }

    // ---------------------------------------------------------------- interne

    /** Crée chaque segment de {@code dir} (MKD, 550 toléré si déjà présent), depuis la racine. */
    private void ensureDirs(String dir) throws IOException {
        if (dir.length() == 0) return;
        expect(command("CWD /"), 250);
        String[] seg = dir.split("/", -1);
        for (int i = 0; i < seg.length; i++) {
            if (seg[i].length() == 0) continue;
            int r = command("MKD " + seg[i]);
            if (r != 257 && r != 550) throw new FtpException("MKD " + seg[i] + " failed: " + r);
            expect(command("CWD " + seg[i]), 250);
        }
    }

    private Socket openPassive() throws IOException {
        String reply = sendRaw("PASV");
        int code = code(reply);
        if (code != 227) throw new FtpException("PASV refused: " + reply);
        int[] hp = parsePasv(reply);
        String dhost = hp[0] + "." + hp[1] + "." + hp[2] + "." + hp[3];
        int dport = (hp[4] << 8) | hp[5];
        Socket data = new Socket();
        data.connect(new InetSocketAddress(dhost, dport), connectTimeoutMs);
        data.setSoTimeout(ioTimeoutMs);
        return data;
    }

    /** Extrait les 6 octets de « 227 ... (h1,h2,h3,h4,p1,p2) ». */
    public static int[] parsePasv(String reply) throws FtpException {
        int open = reply.indexOf('(');
        int close = reply.indexOf(')', open + 1);
        if (open < 0 || close < 0) throw new FtpException("malformed PASV reply: " + reply);
        String[] parts = reply.substring(open + 1, close).split(",", -1);
        if (parts.length != 6) throw new FtpException("malformed PASV tuple: " + reply);
        int[] v = new int[6];
        for (int i = 0; i < 6; i++) {
            try {
                v[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException e) {
                throw new FtpException("bad PASV number: " + reply);
            }
            if (v[i] < 0 || v[i] > 255) throw new FtpException("PASV byte out of range: " + reply);
        }
        return v;
    }

    private void streamFile(File f, OutputStream dst) throws IOException {
        FileInputStream fis = new FileInputStream(f);
        try {
            byte[] buf = new byte[BUFFER];
            int n;
            while ((n = fis.read(buf)) > 0) dst.write(buf, 0, n);
        } finally {
            fis.close();
        }
    }

    /** Envoie une commande et renvoie le code de réponse. */
    private int command(String cmd) throws IOException {
        return code(sendRaw(cmd));
    }

    /** Envoie une commande et renvoie la ligne de réponse finale complète. */
    private String sendRaw(String cmd) throws IOException {
        out.write(cmd);
        out.write("\r\n");
        out.flush();
        return readReply();
    }

    /**
     * Lit une réponse FTP, gérant le format multi-lignes « 220-... \n ... \n 220 fin ».
     * Renvoie la dernière ligne (code + texte).
     */
    private String readReply() throws IOException {
        String line = in.readLine();
        if (line == null) throw new IOException("connection closed by server");
        if (line.length() >= 4 && line.charAt(3) == '-') {
            String prefix = line.substring(0, 3);
            while (true) {
                String next = in.readLine();
                if (next == null) throw new IOException("connection closed mid-reply");
                if (next.length() >= 4 && next.charAt(3) == ' ' && next.startsWith(prefix)) return next;
            }
        }
        return line;
    }

    static int code(String reply) throws FtpException {
        if (reply == null || reply.length() < 3) throw new FtpException("empty reply");
        try {
            return Integer.parseInt(reply.substring(0, 3));
        } catch (NumberFormatException e) {
            throw new FtpException("non-numeric reply: " + reply);
        }
    }

    private static void expect(String reply, int wanted) throws IOException {
        int c = code(reply);
        if (c != wanted) throw new FtpException("expected " + wanted + " got " + reply);
    }

    private static void expect(int got, int wanted) throws IOException {
        if (got != wanted) throw new FtpException("expected " + wanted + " got " + got);
    }

    /** Normalise un chemin : '\\'→'/', sans '/' initial/final, segments vides retirés. */
    static String normalize(String p) {
        if (p == null) return "";
        p = p.replace('\\', '/');
        String[] seg = p.split("/", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < seg.length; i++) {
            if (seg[i].length() == 0 || seg[i].equals(".")) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(seg[i]);
        }
        return sb.toString();
    }

    static String join(String a, String b) {
        if (a.length() == 0) return b;
        if (b.length() == 0) return a;
        return a + "/" + b;
    }

    private static void closeQuietly(Socket s) {
        try { if (s != null) s.close(); } catch (IOException ignored) {}
    }

    /** Erreur de protocole/transfert FTP. */
    public static final class FtpException extends IOException {
        private static final long serialVersionUID = 1L;
        public FtpException(String m) { super(m); }
    }

    // Lecture d'un flux vers un tableau (utilitaire de test/diagnostic).
    static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[BUFFER];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        return bos.toByteArray();
    }
}
