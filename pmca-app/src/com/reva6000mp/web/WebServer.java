/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 * Conception (boucle d'acceptation, streaming par morceaux, anti-traversée,
 * Range) adaptée de LinkServer.java de recipe-lab-sony-pmca (voxivoid, GPLv3).
 *
 * Cœur Java pur, sans dépendance android.* : il tourne tel quel sous une JVM de
 * bureau (tests) comme sous le Dalvik Android 2.3 du boîtier A6000.
 *
 * Routes :
 *   GET/HEAD /                      la page navigateur (galerie HTML)
 *   GET/HEAD /api/files             toutes les photos (JSON), plus récentes d'abord
 *   GET/HEAD /files/REL  (+ Range)  le fichier lui-même (RAW ou JPEG), reprise possible
 *   GET      /remote                 télécommande (page) ; /api/remote/* : état + commandes
 */
package com.reva6000mp.web;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.FilterOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Semaphore;

import com.reva6000mp.photo.BracketPlan;
import com.reva6000mp.photo.RemoteJobs;

public final class WebServer {
    public static final int MAX_CONNECTIONS = 6;
    public static final int BUFFER_SIZE = 32 * 1024;
    private static final int READ_TIMEOUT_MS = 20000;

    /** Journal minimal, pour découpler le cœur d'Android (android.util.Log). */
    public interface Logger {
        void info(String msg);
        void error(String msg, Throwable t);
    }

    /** Logger silencieux par défaut. */
    public static final Logger SILENT = new Logger() {
        public void info(String msg) {}
        public void error(String msg, Throwable t) {}
    };

    private final StorageRoot root;
    private final String cameraName;
    private final Logger log;
    private final AccessControl access;
    private final Semaphore slots = new Semaphore(MAX_CONNECTIONS);
    private final Set<Socket> open = new HashSet<Socket>();
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private volatile boolean running;
    /** Télécommande (null = boîtier non piloté : les routes /api/remote/* répondent 503). */
    private volatile RemoteJobs remote;
    /** Journal de diagnostic lisible via /api/log (null = route absente). */
    private volatile DiagLog diagLog;
    /** Inventaire des réglages acceptés par le boîtier (null = route absente). */
    private volatile SupportSource supportSource;

    /** Produit l'inventaire JSON en LECTURE SEULE de ce que le boîtier accepte (menu de l'app). */
    public interface SupportSource {
        String supportedJson() throws Exception;
    }

    /** Sécurisé par défaut : PIN aléatoire à 6 chiffres (voir {@link #accessControl()}). */
    public WebServer(StorageRoot root, String cameraName, Logger log) {
        this(root, cameraName, log, AccessControl.withRandomPin());
    }

    public WebServer(StorageRoot root, String cameraName, Logger log, AccessControl access) {
        this.root = root;
        this.cameraName = cameraName == null ? "A6000" : cameraName;
        this.log = log == null ? SILENT : log;
        this.access = access == null ? AccessControl.withRandomPin() : access;
    }

    /** Rend le journal de diagnostic lisible via GET /api/log (après connexion par PIN). */
    public void setDiagLog(DiagLog log) {
        this.diagLog = log;
    }

    /** Rend l'inventaire des réglages lisible via GET /api/diag/supported (après connexion par PIN). */
    public void setSupportSource(SupportSource source) {
        this.supportSource = source;
    }

    /** Active la télécommande (déclenchement, intervallomètre, focus stacking, bracketing). */
    public void setRemote(RemoteJobs remote) {
        this.remote = remote;
    }

    /** Le contrôle d'accès (le PIN est à afficher sur l'écran du boîtier). */
    public AccessControl accessControl() {
        return access;
    }

    /** Écoute sur toutes les interfaces, port donné (0 = port libre). Retourne le port lié. */
    public synchronized int start(int port) throws IOException {
        if (running) return serverSocket.getLocalPort();
        final ServerSocket ss = new ServerSocket();
        try {
            ss.setReuseAddress(true);
            ss.bind(new InetSocketAddress(port), 16);
        } catch (IOException e) {
            try { ss.close(); } catch (IOException ignored) { }
            throw e;                      // ex. BindException : port déjà pris
        }
        serverSocket = ss;
        running = true;
        acceptThread = new Thread(new Runnable() {
            public void run() { acceptLoop(ss); }
        }, "reva-web-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
        log.info("serving " + root.dir() + " on port " + ss.getLocalPort());
        return ss.getLocalPort();
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized void stop() {
        if (!running) return;
        running = false;
        closeQuietly(serverSocket);
        if (acceptThread != null) acceptThread.interrupt();
        synchronized (open) {
            for (Iterator<Socket> it = open.iterator(); it.hasNext(); ) closeQuietly(it.next());
            open.clear();
        }
        serverSocket = null;
        acceptThread = null;
        log.info("server stopped");
    }

    private void acceptLoop(ServerSocket ss) {
        while (running) {
            try {
                slots.acquire();
            } catch (InterruptedException e) {
                return;
            }
            final Socket s;
            try {
                s = ss.accept();
            } catch (IOException e) {
                slots.release();
                if (running) log.error("accept failed", e);
                if (ss.isClosed()) return;
                continue;
            }
            synchronized (open) { open.add(s); }
            Thread t = new Thread(new Runnable() {
                public void run() {
                    try {
                        serve(s);
                    } finally {
                        synchronized (open) { open.remove(s); }
                        closeQuietly(s);
                        slots.release();
                    }
                }
            }, "reva-web-conn");
            t.setDaemon(true);
            t.start();
        }
    }

    private void serve(Socket s) {
        CountingOutputStream out = null;
        try {
            s.setSoTimeout(READ_TIMEOUT_MS);
            InputStream in = new BufferedInputStream(s.getInputStream(), 4096);
            out = new CountingOutputStream(s.getOutputStream());
            HttpRequest req;
            try {
                req = HttpRequest.read(in);
            } catch (HttpException e) {
                writeError(out, e, false);
                return;
            }
            if (req == null) return;
            handleOrError(req, in, out);
        } catch (SocketException e) {
            // client parti, ou stop() a fermé la socket
        } catch (IOException e) {
            log.info("connection dropped: " + e);
        } finally {
            if (out != null) {
                try { out.flush(); } catch (IOException ignored) {}
            }
            try { s.shutdownOutput(); } catch (IOException ignored) {}
        }
    }

    int handleOrError(HttpRequest req, InputStream in, CountingOutputStream out) throws IOException {
        boolean head = "HEAD".equals(req.method);
        try {
            return handle(req, in, out, head);
        } catch (HttpException e) {
            if (out.count() > 0) throw new IOException("failed after response started: " + e.getMessage());
            writeError(out, e, head);
            return e.status;
        } catch (RuntimeException e) {
            log.error("internal error on " + req.target, e);
            if (out.count() > 0) throw new IOException("failed after response started: " + e);
            writeError(out, new HttpException(500, "internal error"), head);
            return 500;
        }
    }

    private int handle(HttpRequest req, InputStream in, OutputStream out, boolean head) throws IOException, HttpException {
        String p = req.path;
        I18n.Lang lang = I18n.fromRequest(req.header("Cookie"), req.header("Accept-Language"));
        if (p.equals("/lang")) return switchLang(req, out);
        // --- Routes publiques : connexion / déconnexion -----------------------------
        if (p.equals("/login")) {
            if ("POST".equals(req.method)) return login(req, in, out, lang);
            if (!head && !"GET".equals(req.method))
                throw new HttpException(405, "method not allowed", "Allow", "GET, HEAD, POST");
            return send(out, 200, "text/html; charset=utf-8", Utf8.bytes(HtmlUi.loginPage(cameraName, null, lang)), head);
        }
        if (p.equals("/zip")) {
            if (!access.isAuthorized(req)) throw new HttpException(401, "authentification requise (PIN affiché sur le boîtier)");
            if (!"POST".equals(req.method)) throw new HttpException(405, "method not allowed", "Allow", "POST");
            return zip(req, in, out);
        }
        if (p.startsWith("/api/remote/") && "POST".equals(req.method)) {
            if (!access.isAuthorized(req)) throw new HttpException(401, "authentification requise (PIN affiché sur le boîtier)");
            return remoteCommand(req, p.substring("/api/remote/".length()), in, out);
        }
        if (!head && !"GET".equals(req.method))
            throw new HttpException(405, "method not allowed", "Allow", "GET, HEAD");
        if (p.equals("/logout")) {
            access.logout(req);
            writeHead(out, 303, "text/plain; charset=utf-8", 0, "Location", "/login",
                    "Set-Cookie", AccessControl.COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");
            return 303;
        }
        // --- Tout le reste exige une session --------------------------------------
        if (!access.isAuthorized(req)) {
            if (p.equals("/")) {        // navigateur : on montre le formulaire plutôt qu'une erreur
                return send(out, 200, "text/html; charset=utf-8", Utf8.bytes(HtmlUi.loginPage(cameraName, null, lang)), head);
            }
            throw new HttpException(401, "authentification requise (PIN affiché sur le boîtier)");
        }
        if (p.equals("/")) {
            List<MediaIndex.Entry> entries = MediaIndex.scan(root);
            Shutter sh = latestShutter(entries);
            String html = HtmlUi.page(cameraName, entries, sh == null ? null : sh.result, sh == null ? null : sh.path, lang);
            return send(out, 200, "text/html; charset=utf-8", Utf8.bytes(html), head);
        }
        if (p.equals("/api/shutter")) {
            Shutter sh = latestShutter(MediaIndex.scan(root));
            StringBuilder j = new StringBuilder("{");
            if (sh != null) {
                j.append("\"file\":");
                MediaIndex.jsonQuote(j, sh.path);
                j.append(",\"model\":");
                MediaIndex.jsonQuote(j, sh.result.model == null ? "" : sh.result.model);
                j.append(",\"shutterCount\":").append(sh.result.count);
                if (sh.result.count2 >= 0) j.append(",\"shutterCount2\":").append(sh.result.count2);
            } else {
                j.append("\"shutterCount\":null");
            }
            j.append('}');
            return send(out, 200, "application/json; charset=utf-8", Utf8.bytes(j.toString()), head);
        }
        if (p.equals("/remote")) {
            return send(out, 200, "text/html; charset=utf-8", Utf8.bytes(HtmlUi.remotePage(cameraName, remote != null, lang)), head);
        }
        if (p.equals("/api/log")) {
            DiagLog d = diagLog;
            if (d == null) throw new HttpException(404, "pas de journal");
            byte[] b = d.tail(64 * 1024);
            writeHead(out, 200, "text/plain; charset=utf-8", b.length, "Cache-Control", "no-store");
            if (!head) out.write(b);
            return 200;
        }
        if (p.equals("/api/diag/supported")) {
            SupportSource src = supportSource;
            if (src == null) throw new HttpException(404, "inventaire indisponible");
            String j;
            try {
                j = src.supportedJson();
            } catch (Exception e) {
                log.error("inventaire des réglages", e);
                throw new HttpException(503, "inventaire impossible : " + e);
            }
            byte[] b = Utf8.bytes(j);
            writeHead(out, 200, "application/json; charset=utf-8", b.length, "Cache-Control", "no-store");
            if (!head) out.write(b);
            return 200;
        }
        if (p.equals("/api/remote/status")) {
            return send(out, 200, "application/json; charset=utf-8", Utf8.bytes(remoteStatusJson()), head);
        }
        if (p.equals("/api/files")) {
            byte[] b = Utf8.bytes(MediaIndex.toJson(MediaIndex.scan(root)));
            return send(out, 200, "application/json; charset=utf-8", b, head);
        }
        if (p.equals("/thumb")) {
            return thumb(req, out, head);
        }
        if (p.startsWith("/files/")) {
            return file(req, p.substring("/files/".length()), out, head);
        }
        throw new HttpException(404, "not found");
    }

    /** Vignette : pour un JPEG, le fichier ; pour un ARW, son JPEG embarqué (large|small). */
    private int thumb(HttpRequest req, OutputStream out, boolean head) throws IOException, HttpException {
        String rel = req.queryParam("path");
        if (rel == null || rel.length() == 0) throw new HttpException(400, "missing path");
        File f = photoFile(rel);
        String leaf = rel.substring(rel.lastIndexOf('/') + 1);
        if (MediaIndex.isJpeg(leaf)) {
            long total = f.length();
            writeHead(out, 200, "image/jpeg", total, "Accept-Ranges", "bytes");
            if (!head) copy(f, 0, total, out);
            return 200;
        }
        if (!MediaIndex.isArw(leaf)) throw new HttpException(404, "no preview");
        boolean small = "small".equals(req.queryParam("size"));
        ArwPreview.Previews pv = ArwPreview.locate(f);
        ArwPreview.Jpeg j = pv.pick(small);
        if (j == null) throw new HttpException(404, "no embedded preview");
        if ("1".equals(req.queryParam("dl"))) {
            // Téléchargement de l'aperçu JPEG d'un RAW, nommé « <base>-apercu.JPG ».
            String fname = ZipExport.safeFileName(ZipExport.leaf(ZipExport.base(rel)) + "-apercu.JPG");
            writeHead(out, 200, "image/jpeg", j.length, "X-Orientation", String.valueOf(pv.orientation),
                    "Content-Disposition", "attachment; filename=\"" + fname + "\"");
            if (!head) copy(f, j.offset, j.length, out);
            return 200;
        }
        writeHead(out, 200, "image/jpeg", j.length, "X-Orientation", String.valueOf(pv.orientation));
        if (!head) copy(f, j.offset, j.length, out);
        return 200;
    }

    /** Corps max d'un POST /zip (liste des chemins cochés). */
    private static final int MAX_ZIP_FORM = 512 * 1024;
    private volatile long zipMaxBytes = ZipExport.DEFAULT_MAX_BYTES;
    private volatile int zipMaxFiles = ZipExport.DEFAULT_MAX_FILES;

    /** Ajuste les limites du ZIP (tests, ou réglage utilisateur). */
    public void setZipLimits(long maxBytes, int maxFiles) {
        this.zipMaxBytes = maxBytes;
        this.zipMaxFiles = maxFiles;
    }

    /**
     * POST /zip : champs « f » (chemins cochés, répétés) et « mode » (originals|previews).
     * Toute la sélection est validée avant le premier octet envoyé ; l'archive part ensuite en
     * flux, sans Content-Length (fin = fermeture de la connexion).
     */
    private int zip(HttpRequest req, InputStream in, OutputStream out) throws IOException, HttpException {
        String form = Utf8.string(req.body(in, MAX_ZIP_FORM));
        List<String> paths = HttpRequest.formParams(form, "f");
        ZipExport.Mode mode = "previews".equals(HttpRequest.formParam(form, "mode"))
                ? ZipExport.Mode.PREVIEWS : ZipExport.Mode.ORIGINALS;
        List<ZipExport.Item> items = ZipExport.plan(root, paths, mode, zipMaxBytes, zipMaxFiles);
        String name = "RevA6000mp-" + items.size() + (mode == ZipExport.Mode.PREVIEWS ? "-apercus" : "-photos") + ".zip";
        StringBuilder sb = new StringBuilder(256);
        sb.append("HTTP/1.1 200 OK\r\n");
        sb.append("Content-Type: application/zip\r\n");
        sb.append("Content-Disposition: attachment; filename=\"").append(ZipExport.safeFileName(name)).append("\"\r\n");
        sb.append("Cache-Control: no-store\r\n");
        sb.append("Connection: close\r\n\r\n");
        out.write(Utf8.bytes(sb.toString()));
        ZipExport.write(items, out);
        return 200;
    }

    // ------------------------------------------------------------------ télécommande

    private static final int MAX_REMOTE_FORM = 2048;

    /**
     * POST /api/remote/{shoot|interval|focus|bracket|stop}. Réponse : l'état (JSON).
     * 400 = paramètres refusés (rien n'est déclenché), 409 = série déjà en cours ou boîtier pas
     * dans le bon mode, 503 = télécommande indisponible. Une requête venant d'une autre origine
     * (page tierce ouverte dans le même navigateur) est refusée en 403.
     */
    private int remoteCommand(HttpRequest req, String cmd, InputStream in, OutputStream out)
            throws IOException, HttpException {
        String origin = req.header("Origin");
        String host = req.header("Host");
        if (origin != null && (host == null || !origin.equals("http://" + host))) {
            throw new HttpException(403, "origine refusée");
        }
        RemoteJobs r = remote;
        if (r == null) throw new HttpException(503, "télécommande indisponible sur ce boîtier");
        // Corps facultatif pour ces commandes (curl -X POST n'envoie pas de Content-Length).
        String form = req.header("Content-Length") == null && req.header("Transfer-Encoding") == null
                ? "" : Utf8.string(req.body(in, MAX_REMOTE_FORM));
        try {
            if (cmd.equals("shoot")) {
                r.startShot();
            } else if (cmd.equals("interval")) {
                r.startInterval(intParam(form, "frames"), secondsParam(form, "interval"),
                        secondsParam(form, "delay"));
            } else if (cmd.equals("focus")) {
                String dir = HttpRequest.formParam(form, "dir");
                r.startFocusStack(intParam(form, "frames"), intParam(form, "step"),
                        "near".equals(dir) ? -1 : 1, 300);
            } else if (cmd.equals("bracket")) {
                String o = HttpRequest.formParam(form, "order");
                BracketPlan.Order order = "dark".equals(o) ? BracketPlan.Order.DARK_TO_BRIGHT
                        : "bright".equals(o) ? BracketPlan.Order.BRIGHT_TO_DARK : BracketPlan.Order.CENTER_FIRST;
                r.startBracket(new BracketPlan(intParam(form, "frames"), intParam(form, "step"), order, 500));
            } else if (cmd.equals("stop")) {
                r.stop();
            } else {
                throw new HttpException(404, "commande inconnue");
            }
        } catch (IllegalArgumentException e) {
            throw new HttpException(400, e.getMessage());
        } catch (IllegalStateException e) {
            throw new HttpException(409, e.getMessage());
        } catch (HttpException e) {
            throw e;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            log.error("remote " + cmd, e);
            throw new HttpException(500, "échec : " + e.getMessage());
        }
        return send(out, 200, "application/json; charset=utf-8", Utf8.bytes(remoteStatusJson()), false);
    }

    private static int intParam(String form, String name) throws HttpException {
        String v = HttpRequest.formParam(form, name);
        try {
            return Integer.parseInt(v == null ? "" : v.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("paramètre « " + name + " » invalide");
        }
    }

    /** Secondes (décimales acceptées, virgule ou point) -> millisecondes. Vide = 0. */
    private static long secondsParam(String form, String name) throws HttpException {
        String v = HttpRequest.formParam(form, name);
        if (v == null || v.trim().length() == 0) return 0;
        try {
            double d = Double.parseDouble(v.trim().replace(',', '.'));
            if (Double.isNaN(d) || Double.isInfinite(d) || d < 0 || d > 1e7) throw new NumberFormatException();
            return Math.round(d * 1000.0);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("paramètre « " + name + " » invalide");
        }
    }

    String remoteStatusJson() {
        RemoteJobs r = remote;
        StringBuilder j = new StringBuilder("{\"available\":").append(r != null);
        if (r != null) {
            RemoteJobs.Status st = r.status();
            String why = r.unavailableReason();
            j.append(",\"unavailable\":");
            if (why == null) j.append("null"); else MediaIndex.jsonQuote(j, why);
            j.append(",\"state\":\"").append(st.state.name()).append('"');
            j.append(",\"kind\":");
            if (st.kind == null) j.append("null"); else j.append('"').append(st.kind.name()).append('"');
            j.append(",\"index\":").append(st.index);
            j.append(",\"total\":").append(st.total);
            j.append(",\"taken\":").append(st.taken);
            j.append(",\"message\":");
            if (st.message == null) j.append("null"); else MediaIndex.jsonQuote(j, st.message);
            j.append(",\"errors\":[");
            for (int i = 0; i < st.errors.size(); i++) {
                if (i > 0) j.append(',');
                MediaIndex.jsonQuote(j, st.errors.get(i));
            }
            j.append(']');
        }
        return j.append('}').toString();
    }

    /** Nombre max de photos récentes examinées pour trouver un compteur (lecture bornée). */
    private static final int SHUTTER_PROBE = 20;

    static final class Shutter {
        final String path;
        final ShutterCount.Result result;
        Shutter(String path, ShutterCount.Result result) { this.path = path; this.result = result; }
    }

    /** Compteur lu dans la photo la plus récente qui en porte un (null si aucune). */
    Shutter latestShutter(List<MediaIndex.Entry> entries) {
        int n = Math.min(entries.size(), SHUTTER_PROBE);
        for (int i = 0; i < n; i++) {
            MediaIndex.Entry e = entries.get(i);
            try {
                ShutterCount.Result r = ShutterCount.read(root.resolve(e.path));
                if (r.found()) return new Shutter(e.path, r);
            } catch (Exception ignored) {
                // fichier illisible : on passe au suivant
            }
        }
        return null;
    }

    /** Pages the language switch may come back to (no open redirect). */
    private static final String[] LANG_BACK = {"/", "/remote", "/login"};

    /**
     * GET /lang?l=en|fr&r=/path: remembers the language in a cookie (one year) and comes back to the page.
     * Public route (the sign-in page has the switch too). Only "en"/"fr" and the known pages are accepted.
     */
    private int switchLang(HttpRequest req, OutputStream out) throws IOException, HttpException {
        String l = req.queryParam("l");
        if (l == null || !(l.equals("en") || l.equals("fr"))) throw new HttpException(400, "unknown language");
        String r = req.queryParam("r");
        String back = "/";
        for (String ok : LANG_BACK) if (ok.equals(r)) back = ok;
        writeHead(out, 303, "text/plain; charset=utf-8", 0, "Location", back,
                "Set-Cookie", I18n.COOKIE + "=" + l + "; Path=/; Max-Age=31536000; SameSite=Strict");
        return 303;
    }

    /** Longueur maximale du corps d'un POST /login (formulaire « pin=123456 »). */
    private static final int MAX_LOGIN_BODY = 256;

    /** POST /login : vérifie le PIN, pose le cookie de session et redirige vers la galerie. */
    private int login(HttpRequest req, InputStream in, OutputStream out, I18n.Lang lang) throws IOException, HttpException {
        byte[] body = req.body(in, MAX_LOGIN_BODY);
        String pin = HttpRequest.formParam(Utf8.string(body), "pin");
        AccessControl.Login r = access.login(pin);
        if (r.token != null) {
            writeHead(out, 303, "text/plain; charset=utf-8", 0, "Location", "/",
                    "Set-Cookie", AccessControl.COOKIE + "=" + r.token + "; Path=/; HttpOnly; SameSite=Strict");
            return 303;
        }
        String msg = r.locked
                ? I18n.t(lang, "login.locked", (r.retryAfterMs + 999) / 1000)
                : I18n.t(lang, "login.wrong");
        int status = r.locked ? 429 : 401;
        byte[] page = Utf8.bytes(HtmlUi.loginPage(cameraName, msg, lang));
        if (r.locked) {
            writeHead(out, status, "text/html; charset=utf-8", page.length,
                    "Retry-After", Long.toString((r.retryAfterMs + 999) / 1000));
        } else {
            writeHead(out, status, "text/html; charset=utf-8", page.length);
        }
        out.write(page);
        return status;
    }

    private int send(OutputStream out, int status, String type, byte[] body, boolean head) throws IOException {
        writeHead(out, status, type, body.length);
        if (!head) out.write(body);
        return status;
    }

    /**
     * Résout une photo servable : chemin validé par StorageRoot (anti-traversée) ET restreint
     * aux ARW/JPEG hors dossiers exclus. Tout autre fichier de la carte (REVA/SYNC.CFG avec le
     * mot de passe FTP, PRIVATE/, vidéos…) est refusé en 403, même s'il existe.
     */
    private File photoFile(String rel) throws HttpException {
        File f = root.resolve(rel);                       // 400 si chemin invalide/évasion
        if (!MediaIndex.servable(rel)) throw new HttpException(403, "forbidden");
        if (!f.isFile()) throw new HttpException(404, "not found");
        return f;
    }

    private int file(HttpRequest req, String rel, OutputStream out, boolean head) throws IOException, HttpException {
        File f = photoFile(rel);
        String leaf = rel.substring(rel.lastIndexOf('/') + 1);
        String type = Mime.forName(leaf);
        long total = f.length();
        ByteRange range = ByteRange.parse(req.header("Range"), total);
        switch (range.kind) {
            case UNSATISFIABLE:
                throw new HttpException(416, "range not satisfiable",
                        "Content-Range", "bytes */" + total, "Accept-Ranges", "bytes");
            case PARTIAL:
                writeHead(out, 206, type, range.length(),
                        "Accept-Ranges", "bytes", "Content-Range", range.contentRange());
                if (!head) copy(f, range.first, range.length(), out);
                return 206;
            default:
                writeHead(out, 200, type, total, "Accept-Ranges", "bytes");
                if (!head) copy(f, 0, total, out);
                return 200;
        }
    }

    /** Diffuse {@code length} octets de {@code f} depuis {@code offset} par petits morceaux. */
    static void copy(File f, long offset, long length, OutputStream out) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            raf.seek(offset);
            byte[] buf = new byte[BUFFER_SIZE];
            long left = length;
            while (left > 0) {
                int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
                if (n < 0) throw new IOException("file shrank while sending");
                out.write(buf, 0, n);
                left -= n;
            }
            out.flush();
        } finally {
            raf.close();
        }
    }

    static void writeHead(OutputStream out, int status, String contentType, long length, String... headers)
            throws IOException {
        StringBuilder sb = new StringBuilder(256);
        sb.append("HTTP/1.1 ").append(status).append(' ').append(reason(status)).append("\r\n");
        sb.append("Content-Type: ").append(contentType).append("\r\n");
        sb.append("Content-Length: ").append(length).append("\r\n");
        for (int i = 0; i + 1 < headers.length; i += 2) {
            sb.append(headers[i]).append(": ").append(headers[i + 1]).append("\r\n");
        }
        sb.append("Connection: close\r\n\r\n");
        out.write(Utf8.bytes(sb.toString()));
    }

    static void writeError(OutputStream out, HttpException e, boolean head) throws IOException {
        StringBuilder j = new StringBuilder();
        j.append("{\"error\":");
        MediaIndex.jsonQuote(j, String.valueOf(e.getMessage()));
        j.append('}');
        byte[] body = Utf8.bytes(j.toString());
        writeHead(out, e.status, "application/json; charset=utf-8", body.length, e.headers);
        if (!head) out.write(body);
        out.flush();
    }

    static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 206: return "Partial Content";
            case 303: return "See Other";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 403: return "Forbidden";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 409: return "Conflict";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 416: return "Range Not Satisfiable";
            case 429: return "Too Many Requests";
            case 500: return "Internal Server Error";
            case 503: return "Service Unavailable";
            default: return "Status";
        }
    }

    private static void closeQuietly(Socket s) {
        try { if (s != null) s.close(); } catch (IOException ignored) {}
    }

    private static void closeQuietly(ServerSocket s) {
        try { if (s != null) s.close(); } catch (IOException ignored) {}
    }

    /** Compte les octets envoyés : sert à savoir si une réponse a déjà commencé. */
    static final class CountingOutputStream extends FilterOutputStream {
        private long count;

        CountingOutputStream(OutputStream out) {
            super(out);
        }

        long count() {
            return count;
        }

        public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
            count += len;
        }
    }

    /** Point d'entrée hors-boîtier pour tester : {@code java … WebServer <dossier> [port]}. */
    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("usage: WebServer <dossier> [port]");
            System.exit(2);
        }
        int port = args.length >= 2 ? Integer.parseInt(args[1]) : 8080;
        StorageRoot root = new StorageRoot(new File(args[0]));
        WebServer srv = new WebServer(root, "A6000 (test local)", new Logger() {
            public void info(String m) { System.out.println("[web] " + m); }
            public void error(String m, Throwable t) { System.out.println("[web!] " + m + ": " + t); }
        });
        int bound = srv.start(port);
        System.out.println("PIN d'accès : " + srv.accessControl().pin());
        System.out.println("RevA6000mp web test sur http://localhost:" + bound + "/  (Ctrl-C pour quitter)");
        Thread.sleep(Long.MAX_VALUE);
    }
}
