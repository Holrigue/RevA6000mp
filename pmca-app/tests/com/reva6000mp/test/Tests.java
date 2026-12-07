/*
 * RevA6000mp — suite de tests du cœur Java (Phase 1). GPLv3. Voir LICENSE.
 *
 * Tests autonomes, sans framework : serveurs FTP et NTP factices en-process,
 * dossier temporaire jouant la carte. Lancer via pmca-app/tests/run-tests.sh.
 * Sortie non nulle si un test échoue.
 */
package com.reva6000mp.test;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;

import com.reva6000mp.sync.FtpClient;
import com.reva6000mp.sync.NasSync;
import com.reva6000mp.isp.GammaTable;
import com.reva6000mp.monitor.Desqueeze;
import com.reva6000mp.monitor.FalseColor;
import com.reva6000mp.monitor.FocusPeaking;
import com.reva6000mp.monitor.FramingGuides;
import com.reva6000mp.monitor.Histogram;
import com.reva6000mp.monitor.Level;
import com.reva6000mp.monitor.LumaFrame;
import com.reva6000mp.monitor.Parade;
import com.reva6000mp.monitor.RgbFrame;
import com.reva6000mp.monitor.RgbHistogram;
import com.reva6000mp.monitor.Waveform;
import com.reva6000mp.monitor.Zebra;
import com.reva6000mp.photo.Capture;
import com.reva6000mp.photo.BracketPlan;
import com.reva6000mp.photo.ExposureControl;
import com.reva6000mp.photo.FocusStackPlan;
import com.reva6000mp.photo.RemoteJobs;
import com.reva6000mp.photo.ShutterScale;
import com.reva6000mp.photo.ShutterStepper;
import com.reva6000mp.photo.FrameType;
import com.reva6000mp.photo.IntervalPlan;
import com.reva6000mp.photo.Sequencer;
import com.reva6000mp.sync.Sntp;
import com.reva6000mp.sync.SyncConfig;
import com.reva6000mp.sync.UploadState;
import com.reva6000mp.web.ArwPreview;
import com.reva6000mp.web.MediaIndex;
import com.reva6000mp.web.StorageRoot;

public final class Tests {
    private static int failures = 0;

    public static void main(String[] args) throws Exception {
        run("UploadState load/save", new T() { public void go() throws Exception { testUploadState(); } });
        run("Sntp timestamp codec", new T() { public void go() throws Exception { testSntpCodec(); } });
        run("Sntp vs serveur factice", new T() { public void go() throws Exception { testSntpAgainstMock(); } });
        run("FtpClient.parsePasv", new T() { public void go() throws Exception { testParsePasv(); } });
        run("FTP + NasSync bout-en-bout", new T() { public void go() throws Exception { testFtpNasSync(); } });
        run("NasSync saute le déjà-transféré", new T() { public void go() throws Exception { testNasSyncSkip(); } });
        run("SyncConfig parse", new T() { public void go() throws Exception { testSyncConfig(); } });
        run("IntervalPlan astro schedule", new T() { public void go() throws Exception { testIntervalPlan(); } });
        run("FocusStackPlan steps", new T() { public void go() throws Exception { testFocusStackPlan(); } });
        run("Sequencer intervallomètre (mock)", new T() { public void go() throws Exception { testSequencerInterval(); } });
        run("Sequencer focus stacking (mock)", new T() { public void go() throws Exception { testSequencerFocus(); } });
        run("ShutterScale (échelle 1/3 EV A6000)", new T() { public void go() throws Exception { testShutterScale(); } });
        run("BracketPlan (ordres, bornes)", new T() { public void go() throws Exception { testBracketPlan(); } });
        run("ShutterStepper (sens appris, blocage)", new T() { public void go() throws Exception { testShutterStepper(); } });
        run("Sequencer bracketing (mock)", new T() { public void go() throws Exception { testSequencerBracket(); } });
        run("RemoteJobs (séries, refus, arrêt)", new T() { public void go() throws Exception { testRemoteJobs(); } });
        run("Web : télécommande de bout en bout", new T() { public void go() throws Exception { testWebRemote(); } });
        run("DiagLog + /api/log (PIN)", new T() { public void go() throws Exception { testDiagLog(); } });
        run("GammaTable (vs référence)", new T() { public void go() throws Exception { testGammaTable(); } });
        run("Histogram luma", new T() { public void go() throws Exception { testHistogram(); } });
        run("Zebra seuil/bande", new T() { public void go() throws Exception { testZebra(); } });
        run("FalseColor bandes", new T() { public void go() throws Exception { testFalseColor(); } });
        run("Waveform luma", new T() { public void go() throws Exception { testWaveform(); } });
        run("Level (horizon virtuel)", new T() { public void go() throws Exception { testLevel(); } });
        run("FramingGuides ratios", new T() { public void go() throws Exception { testFraming(); } });
        run("Desqueeze anamorphique", new T() { public void go() throws Exception { testDesqueeze(); } });
        run("FocusPeaking contours", new T() { public void go() throws Exception { testPeaking(); } });
        run("ArwPreview (TIFF fabriqué)", new T() { public void go() throws Exception { testArwPreview(); } });
        run("VuMeter audio", new T() { public void go() throws Exception { testVuMeter(); } });
        run("RgbHistogram + luma601", new T() { public void go() throws Exception { testRgbHistogram(); } });
        run("Parade RGB", new T() { public void go() throws Exception { testParade(); } });
        run("Web : seules les photos sont servies", new T() { public void go() throws Exception { testWebServable(); } });
        run("AccessControl PIN + verrouillage", new T() { public void go() throws Exception { testAccessControl(); } });
        run("Web : PIN exigé de bout en bout", new T() { public void go() throws Exception { testWebAuth(); } });
        run("LogDisplayAssist S-Log2/S-Log3 -> Rec.709", new T() { public void go() throws Exception { testLogAssist(); } });
        run("ShutterCount Sony (JPEG/ARW, chiffré)", new T() { public void go() throws Exception { testShutterCount(); } });
        run("Web : compteur dans la galerie + /api/shutter", new T() { public void go() throws Exception { testWebShutter(); } });
        run("Web : ZIP groupé (originaux / aperçus) + JPEG d'un RAW", new T() { public void go() throws Exception { testWebZip(); } });
        run("Sntp rejette KoD / originate faux", new T() { public void go() throws Exception { testSntpRejects(); } });
        run("Sequencer sans dérive (horloge réelle)", new T() { public void go() throws Exception { testSequencerNoDrift(); } });
        run("SupportProbe : lectures seules, jamais de set", new T() { public void go() throws Exception { testSupportProbe(); } });
        run("Web : /api/diag/supported (PIN, erreurs)", new T() { public void go() throws Exception { testWebSupported(); } });
        run("I18n : English by default, French as an option", new T() { public void go() throws Exception { testI18n(); } });
        if (failures > 0) {
            System.out.println("\n" + failures + " test(s) en échec.");
            System.exit(1);
        }
        System.out.println("\nTous les tests OK.");
    }

    // ----------------------------------------------------------- UploadState

    private static void testUploadState() throws Exception {
        File dir = tmpDir("state");
        File f = new File(dir, "sync.state");
        UploadState s = new UploadState(f);
        s.load();
        assertTrue(s.size() == 0, "état initial vide");
        String sig = UploadState.signature("DCIM/100/A.ARW", 1234, 999000);
        assertTrue(!s.contains(sig), "signature absente");
        s.add(sig);
        s.save();
        UploadState s2 = new UploadState(f);
        s2.load();
        assertTrue(s2.contains(sig), "signature persistée et relue");
        assertTrue(s2.size() == 1, "une seule entrée");
        // Carte FuFsys : le temporaire doit rester au format 8.3 (SYNC.STA -> SYNC.TMP), pas SYNC.STA.tmp.
        File sta = new File(dir, "SYNC.STA");
        UploadState s3 = new UploadState(sta);
        s3.add(sig);
        s3.save();
        assertTrue(sta.isFile() && !new File(dir, "SYNC.TMP").exists() && !new File(dir, "SYNC.STA.tmp").exists(),
                "état écrit, temporaire supprimé");
        String[] left = dir.list();
        for (String n : left) {
            int dot = n.indexOf('.');
            String base = dot < 0 ? n : n.substring(0, dot), ext = dot < 0 ? "" : n.substring(dot + 1);
            if (n.startsWith("SYNC")) assertTrue(base.length() <= 8 && ext.length() <= 3 && n.indexOf('.', dot + 1) < 0, "8.3 : " + n);
        }
    }

    // ------------------------------------------------------------------ SNTP

    private static void testSntpCodec() throws Exception {
        byte[] b = new byte[48];
        long when = 1800000000123L; // epoch ms arbitraire
        Sntp.writeTimestamp(b, 40, when);
        long back = Sntp.readTimestamp(b, 40);
        long diff = Math.abs(back - when);
        assertTrue(diff <= 1, "codec timestamp inverse (diff=" + diff + "ms)");
    }

    private static void testSntpAgainstMock() throws Exception {
        final long serverAheadMs = 60000L; // le « serveur » est 60 s en avance
        DatagramSocket server = new DatagramSocket(0);
        final int port = server.getLocalPort();
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    DatagramPacket req = new DatagramPacket(new byte[48], 48);
                    server.receive(req);
                    byte[] resp = new byte[48];
                    resp[0] = (byte) 0x1C;      // LI=0 VN=3 Mode=4 (serveur)
                    resp[1] = 2;                // stratum 2
                    long now = System.currentTimeMillis() + serverAheadMs;
                    System.arraycopy(req.getData(), 40, resp, 24, 8); // originate = notre transmit
                    writeTs(resp, 32, now);     // receive timestamp
                    writeTs(resp, 40, now);     // transmit timestamp
                    server.send(new DatagramPacket(resp, 48, req.getAddress(), req.getPort()));
                } catch (Exception ignored) {
                } finally {
                    server.close();
                }
            }
        });
        t.setDaemon(true);
        t.start();

        Sntp.TimeResult r = Sntp.request("127.0.0.1", port, 3000);
        assertTrue(r.stratum == 2, "strate lue = 2 (eu " + r.stratum + ")");
        assertTrue(r.offsetMillis > 58000 && r.offsetMillis < 62000,
                "décalage ~ +60 s (eu " + r.offsetMillis + "ms)");
        long nowLocal = System.currentTimeMillis();
        assertTrue(Math.abs(r.ntpTimeMillis - (nowLocal + serverAheadMs)) < 3000,
                "heure corrigée ~ locale+60s");
    }

    /** Même codage que Sntp.writeTimestamp, recopié pour piloter le serveur factice. */
    private static void writeTs(byte[] b, int off, long unixMillis) {
        long sec = unixMillis / 1000L + 2208988800L;
        long frac = ((unixMillis % 1000L) << 32) / 1000L;
        b[off] = (byte) (sec >>> 24); b[off + 1] = (byte) (sec >>> 16);
        b[off + 2] = (byte) (sec >>> 8); b[off + 3] = (byte) sec;
        b[off + 4] = (byte) (frac >>> 24); b[off + 5] = (byte) (frac >>> 16);
        b[off + 6] = (byte) (frac >>> 8); b[off + 7] = (byte) frac;
    }

    // ------------------------------------------------------------------- FTP

    private static void testParsePasv() throws Exception {
        int[] v = FtpClient.parsePasv("227 Entering Passive Mode (127,0,0,1,195,80)");
        assertTrue(v[0] == 127 && v[3] == 1 && v[4] == 195 && v[5] == 80, "tuple PASV");
        int dport = (v[4] << 8) | v[5];
        assertTrue(dport == 50000, "port passif = 50000 (eu " + dport + ")");
    }

    private static void testFtpNasSync() throws Exception {
        // Carte factice : deux photos dans DCIM, une à ignorer dans PRIVATE.
        File card = tmpDir("card");
        File dcim = new File(card, "DCIM/100MSDCF"); dcim.mkdirs();
        new File(card, "PRIVATE").mkdirs();
        writeFile(new File(dcim, "DSC00001.JPG"), "jpeg-contenu");
        writeFile(new File(dcim, "DSC00002.ARW"), "raw-contenu-plus-long-0123456789");
        writeFile(new File(card, "PRIVATE/skip.JPG"), "a-ignorer");

        MockFtp ftp = new MockFtp();
        ftp.start();
        try {
            StorageRoot root = new StorageRoot(card);
            UploadState state = new UploadState(new File(card, "reva-sync.state"));
            NasSync sync = new NasSync(root, state);
            FtpClient client = new FtpClient("127.0.0.1", ftp.port(), "user", "pass", "A6000", 3000, 3000);
            NasSync.Result res = sync.run(client, null);

            assertTrue(res.scanned == 2, "2 photos scannées (PRIVATE ignoré) — eu " + res.scanned);
            assertTrue(res.uploaded == 2, "2 transférées — eu " + res.uploaded);
            assertTrue(res.failed == 0, "aucun échec — eu " + res.failed);

            Map<String, byte[]> stored = ftp.stored();
            assertTrue(stored.containsKey("A6000/DCIM/100MSDCF/DSC00001.JPG"), "JPEG rangé au bon chemin");
            assertTrue(stored.containsKey("A6000/DCIM/100MSDCF/DSC00002.ARW"), "ARW rangé au bon chemin");
            assertTrue(!stored.containsKey("A6000/PRIVATE/skip.JPG"), "PRIVATE non transféré");
            String arw = new String(stored.get("A6000/DCIM/100MSDCF/DSC00002.ARW"), "UTF-8");
            assertTrue(arw.equals("raw-contenu-plus-long-0123456789"), "contenu ARW intact");
        } finally {
            ftp.stop();
        }
    }

    private static void testNasSyncSkip() throws Exception {
        File card = tmpDir("card2");
        File dcim = new File(card, "DCIM/100MSDCF"); dcim.mkdirs();
        writeFile(new File(dcim, "DSC00010.JPG"), "x");
        StorageRoot root = new StorageRoot(card);
        File stateFile = new File(card, "reva-sync.state");

        MockFtp ftp1 = new MockFtp(); ftp1.start();
        try {
            NasSync s = new NasSync(root, new UploadState(stateFile));
            NasSync.Result r = s.run(new FtpClient("127.0.0.1", ftp1.port(), "u", "p", "", 3000, 3000), null);
            assertTrue(r.uploaded == 1, "1er passage : 1 transféré");
        } finally { ftp1.stop(); }

        MockFtp ftp2 = new MockFtp(); ftp2.start();
        try {
            NasSync s = new NasSync(root, new UploadState(stateFile));
            NasSync.Result r = s.run(new FtpClient("127.0.0.1", ftp2.port(), "u", "p", "", 3000, 3000), null);
            assertTrue(r.uploaded == 0, "2e passage : 0 transféré (eu " + r.uploaded + ")");
            assertTrue(r.skipped == 1, "2e passage : 1 ignoré (eu " + r.skipped + ")");
            assertTrue(ftp2.stored().isEmpty(), "rien renvoyé au serveur au 2e passage");
        } finally { ftp2.stop(); }
    }

    // ------------------------------------------------------------ SyncConfig

    private static void testSyncConfig() throws Exception {
        String conf = "# commentaire\n"
                + "ftp.host = 192.168.1.20\n"
                + "ftp.port = 2121\n"
                + "ftp.user = cam\n"
                + "ftp.pass = s3cr3t\n"
                + "remote.dir = A6000/photos\n"
                + "ntp.server = pool.ntp.org\n"
                + "auto = true\n"
                + "ligne-sans-egal-ignoree\n";
        SyncConfig c = SyncConfig.fromString(conf);
        assertTrue(c.ftpHost.equals("192.168.1.20"), "host");
        assertTrue(c.ftpPort == 2121, "port (eu " + c.ftpPort + ")");
        assertTrue(c.ftpUser.equals("cam"), "user");
        assertTrue(c.ftpPass.equals("s3cr3t"), "pass");
        assertTrue(c.remoteDir.equals("A6000/photos"), "dir");
        assertTrue(c.ntpServer.equals("pool.ntp.org"), "ntp");
        assertTrue(c.auto, "auto=true");
        assertTrue(c.hasFtp() && c.hasNtp(), "hasFtp/hasNtp");

        SyncConfig def = SyncConfig.fromString("");
        assertTrue(!def.auto && !def.hasFtp() && def.ftpPort == 21, "valeurs par défaut");
    }

    // --------------------------------------------------- compteur de déclenchements

    private static File fixture(File dir, String name, byte[] data) throws Exception {
        File f = new File(dir, name);
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(data); } finally { o.close(); }
        return f;
    }

    private static void testShutterCount() throws Exception {
        // Le chiffrement Sony est une bijection : déchiffrer(chiffrer(b)) = b pour tout octet.
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (int b = 0; b < 256; b++) {
            int c = SonyFixtures.encipher(b);
            assertTrue(seen.add(c), "chiffrement injectif (collision sur " + b + ")");
        }
        File dir = tmpDir("shutter");
        com.reva6000mp.web.ShutterCount.Result j = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "a.JPG", SonyFixtures.jpeg("ILCE-6000", 23456, 23450, false)));
        assertTrue(j.found() && j.count == 23456 && j.count2 == 23450, "JPEG A6000 (eu " + j.count + "/" + j.count2 + ")");
        assertTrue("ILCE-6000".equals(j.model) && j.supportedModel, "modèle lu");
        com.reva6000mp.web.ShutterCount.Result a = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "a.ARW", SonyFixtures.arw("ILCE-6000", 23456, 23450, false)));
        assertTrue(a.count == 23456 && a.count2 == 23450, "ARW A6000 (MakerNote sans en-tête)");
        com.reva6000mp.web.ShutterCount.Result fl = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "f.JPG", SonyFixtures.jpeg("ILCE-6000", 777, 770, true)));
        assertTrue(fl.count == 777 && fl.count2 == -1, "flash déclenché : ShutterCount2 ignoré (comme ExifTool)");
        com.reva6000mp.web.ShutterCount.Result big = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "b.JPG", SonyFixtures.jpeg("ILCE-6000", 0x00ABCDEF, 5, false)));
        assertTrue(big.count == 11259375, "valeur 24 bits (eu " + big.count + ")");
        com.reva6000mp.web.ShutterCount.Result other = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "c.JPG", SonyFixtures.jpeg("ILCE-6300", 1234, 1234, false)));
        assertTrue(!other.found() && !other.supportedModel, "A6300 (autre table) : non pris en charge, pas de faux chiffre");
        com.reva6000mp.web.ShutterCount.Result junk = com.reva6000mp.web.ShutterCount.read(
                fixture(dir, "junk.JPG", new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9 }));
        assertTrue(!junk.found(), "JPEG sans Exif : rien");
        com.reva6000mp.web.ShutterCount.Result tiny = com.reva6000mp.web.ShutterCount.read(fixture(dir, "t.ARW", new byte[] { 1, 2 }));
        assertTrue(!tiny.found(), "fichier tronqué : rien, sans exception");
    }

    private static void testWebShutter() throws Exception {
        File card = tmpDir("scard");
        File old = fixture(card, "DCIM/100MSDCF/DSC00001.JPG", SonyFixtures.jpeg("ILCE-6000", 100, 100, false));
        File neu = fixture(card, "DCIM/100MSDCF/DSC00002.ARW", SonyFixtures.arw("ILCE-6000", 12345, 12340, false));
        old.setLastModified(1700000000000L);
        neu.setLastModified(1800000000000L);
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("112233", null));
        int port = srv.start(0);
        try {
            assertTrue(http(port, "GET", "/api/shutter", null, null).status == 401, "/api/shutter exige le PIN");
            String cookie = loginCookie(port, "112233");
            Resp api = http(port, "GET", "/api/shutter", cookie, null);
            assertTrue(api.status == 200 && api.body.contains("\"shutterCount\":12345")
                    && api.body.contains("DSC00002.ARW"), "API : photo la plus récente (eu " + api.body + ")");
            Resp home = http(port, "GET", "/", cookie, null);
            assertTrue(home.body.contains("Shutter count") && home.body.contains("12\u202f345"),
                    "galerie affiche le compteur");
        } finally {
            srv.stop();
        }
    }

    // ------------------------------------------------------- téléchargement groupé

    /** Même TIFF « ARW » que testArwPreview : JPEG embarqué 32x16 à l'offset 40. */
    static final byte[] EMBEDDED_JPEG = {
        (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xC0, 0x00, 0x0B, 0x08,
        0x00, 0x10, 0x00, 0x20, 0x01, 0x01, 0x11, 0x00, (byte) 0xFF, (byte) 0xD9 };

    static byte[] arwWithPreview() {
        int off = 40;
        byte[] t = new byte[off + EMBEDDED_JPEG.length];
        t[0] = 'I'; t[1] = 'I';
        le16(t, 2, 42); le32(t, 4, 8); le16(t, 8, 2);
        ifdEntry(t, 10, 0x0201, 4, 1, off);
        ifdEntry(t, 22, 0x0202, 4, 1, EMBEDDED_JPEG.length);
        le32(t, 34, 0);
        System.arraycopy(EMBEDDED_JPEG, 0, t, off, EMBEDDED_JPEG.length);
        return t;
    }

    private static java.util.Map<String, byte[]> unzip(byte[] zip) throws Exception {
        java.util.Map<String, byte[]> m = new java.util.LinkedHashMap<String, byte[]>();
        java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(zip));
        java.util.zip.ZipEntry e;
        while ((e = z.getNextEntry()) != null) m.put(e.getName(), MockFtp.readAll(z));
        return m;
    }

    private static void testWebZip() throws Exception {
        File card = tmpDir("zipcard");
        String d = "DCIM/100MSDCF/";
        byte[] jpg1 = "jpeg-original-1".getBytes("UTF-8");
        byte[] arw2 = arwWithPreview();
        byte[] jpg3 = "jpeg-original-3".getBytes("UTF-8");
        fixture(card, d + "DSC00001.JPG", jpg1);
        fixture(card, d + "DSC00002.ARW", arw2);
        fixture(card, d + "DSC00003.ARW", arwWithPreview());
        fixture(card, d + "DSC00003.JPG", jpg3);
        fixture(card, "REVA/SYNC.CFG", "ftp.pass = secret".getBytes("UTF-8"));
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("424242", null));
        int port = srv.start(0);
        try {
            String sel12 = "mode=originals&f=" + enc(d + "DSC00001.JPG") + "&f=" + enc(d + "DSC00002.ARW");
            assertTrue(http(port, "POST", "/zip", null, sel12).status == 401, "ZIP sans session -> 401");
            String cookie = loginCookie(port, "424242");

            Resp z = http(port, "POST", "/zip", cookie, sel12);
            assertTrue(z.status == 200, "ZIP originaux -> 200 (eu " + z.status + " " + z.body + ")");
            assertTrue(z.disposition != null && z.disposition.contains("RevA6000mp-2-photos.zip"), "nom du ZIP");
            java.util.Map<String, byte[]> m = unzip(z.raw);
            assertTrue(m.size() == 2, "2 entrées (eu " + m.keySet() + ")");
            assertTrue(java.util.Arrays.equals(m.get(d + "DSC00001.JPG"), jpg1), "JPEG intact dans le ZIP");
            assertTrue(java.util.Arrays.equals(m.get(d + "DSC00002.ARW"), arw2), "ARW intact dans le ZIP");

            String selPrev = "mode=previews&f=" + enc(d + "DSC00002.ARW") + "&f=" + enc(d + "DSC00003.ARW")
                    + "&f=" + enc(d + "DSC00003.JPG");
            java.util.Map<String, byte[]> p = unzip(http(port, "POST", "/zip", cookie, selPrev).raw);
            assertTrue(java.util.Arrays.equals(p.get(d + "DSC00002-apercu.JPG"), EMBEDDED_JPEG),
                    "aperçu = JPEG embarqué du RAW (eu " + p.keySet() + ")");
            assertTrue(java.util.Arrays.equals(p.get(d + "DSC00003.JPG"), jpg3), "RAW+JPEG : le JPEG du boîtier est gardé");
            assertTrue(!p.containsKey(d + "DSC00003-apercu.JPG") && !p.containsKey(d + "DSC00003.ARW"),
                    "RAW+JPEG : pas de doublon d'aperçu");

            assertTrue(http(port, "POST", "/zip", cookie, "f=" + enc("REVA/SYNC.CFG")).status == 403, "SYNC.CFG -> 403");
            assertTrue(http(port, "POST", "/zip", cookie, "f=" + enc("../../etc/passwd")).status == 400, "traversée -> 400");
            assertTrue(http(port, "POST", "/zip", cookie, "mode=originals").status == 400, "sélection vide -> 400");
            assertTrue(http(port, "GET", "/zip", cookie, null).status == 405, "GET /zip -> 405");
            srv.setZipLimits(10, 100);
            assertTrue(http(port, "POST", "/zip", cookie, sel12).status == 413, "au-delà de la limite -> 413");
            srv.setZipLimits(1L << 40, 1);
            assertTrue(http(port, "POST", "/zip", cookie, sel12).status == 413, "trop de fichiers -> 413");

            Resp t = http(port, "GET", "/thumb?path=" + enc(d + "DSC00002.ARW") + "&size=large&dl=1", cookie, null);
            assertTrue(t.status == 200 && java.util.Arrays.equals(t.raw, EMBEDDED_JPEG), "JPEG d'un RAW téléchargé");
            assertTrue(t.disposition != null && t.disposition.contains("DSC00002-apercu.JPG"), "nom du JPEG d'aperçu");

            Resp home = http(port, "GET", "/", cookie, null);
            assertTrue(home.body.contains("action=\"/zip\"") && home.body.contains("name=\"f\""), "galerie : sélection + ZIP");
            assertTrue(home.body.contains("dl=1"), "galerie : lien JPEG sur les RAW");
        } finally {
            srv.stop();
        }
    }

    private static String enc(String s) throws Exception {
        return java.net.URLEncoder.encode(s, "UTF-8");
    }

    // ------------------------------------------------------ aide à la visée log

    private static void testLogAssist() throws Exception {
        com.reva6000mp.monitor.LogDisplayAssist.Curve[] curves = com.reva6000mp.monitor.LogDisplayAssist.Curve.values();
        double[] refl = { 0.02, 0.18, 0.9, 2.0, 5.0 };
        for (int c = 0; c < curves.length; c++) {
            for (int i = 0; i < refl.length; i++) {
                double code = com.reva6000mp.monitor.LogDisplayAssist.toCode10(curves[c], refl[i]);
                double back = com.reva6000mp.monitor.LogDisplayAssist.toReflectance(curves[c], code);
                assertTrue(Math.abs(back - refl[i]) / refl[i] < 1e-9,
                        curves[c] + " aller-retour r=" + refl[i] + " (eu " + back + ")");
            }
        }
        // Points de référence Sony : gris 18 % S-Log3 = code 420 ; S-Log2 gris ≈ 347 (legal).
        double g3 = com.reva6000mp.monitor.LogDisplayAssist.toCode10(com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG3, 0.18);
        assertTrue(Math.abs(g3 - 420.0) < 1e-9, "S-Log3 gris = 420 (eu " + g3 + ")");
        double g2 = com.reva6000mp.monitor.LogDisplayAssist.toCode10(com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG2, 0.18);
        assertTrue(Math.abs(g2 - 347.0) < 3.0, "S-Log2 gris ~347 (eu " + g2 + ")");

        int expectedGrey = (int) Math.round((1.099 * Math.pow(0.18, 0.45) - 0.099) * 255.0); // ~104
        for (int c = 0; c < curves.length; c++) {
            com.reva6000mp.monitor.LogDisplayAssist a = new com.reva6000mp.monitor.LogDisplayAssist(
                    curves[c], com.reva6000mp.monitor.LogDisplayAssist.InputRange.FULL, 0.0, false);
            int[] lut = a.lut();
            for (int v = 1; v < 256; v++) assertTrue(lut[v] >= lut[v - 1], curves[c] + " LUT monotone");
            double code = com.reva6000mp.monitor.LogDisplayAssist.toCode10(curves[c], 0.18);
            int v = (int) Math.round(code * 255.0 / 1023.0);
            assertTrue(Math.abs(a.map(v) - expectedGrey) <= 3,
                    curves[c] + " gris -> ~" + expectedGrey + " (eu " + a.map(v) + ")");
            assertTrue(lut[0] <= 5, curves[c] + " noir reste noir (eu " + lut[0] + ")");
        }
        com.reva6000mp.monitor.LogDisplayAssist soft = com.reva6000mp.monitor.LogDisplayAssist.of(
                com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG2);
        assertTrue(soft.map(255) >= 254, "max enregistrable -> blanc (eu " + soft.map(255) + ")");
        // Roll-off : hautes lumières +2.5 / +3.5 / +5.5 stops au-dessus du gris restent DISTINCTES
        // (pas de plateau écrêté), alors qu'une Rec.709 brute les écrêterait toutes à 255.
        com.reva6000mp.monitor.LogDisplayAssist hard = new com.reva6000mp.monitor.LogDisplayAssist(
                com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG2, com.reva6000mp.monitor.LogDisplayAssist.InputRange.FULL, 0.0, false);
        double[] hi = { 1.0, 2.0, 8.0 };
        int prev = -1;
        for (int i = 0; i < hi.length; i++) {
            int vv = (int) Math.round(com.reva6000mp.monitor.LogDisplayAssist.toCode10(
                    com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG2, hi[i]) * 255.0 / 1023.0);
            int m = soft.map(vv);
            assertTrue(m > prev && m < 255, "roll-off r=" + hi[i] + " -> " + m + " (doit croître, < 255)");
            prev = m;
            if (hi[i] > 1.0) assertTrue(hard.map(vv) == 255, "sans roll-off r=" + hi[i] + " écrêté");
        }
        // Les tons moyens ne bougent pas avec le roll-off.
        int vg = (int) Math.round(g2 * 255.0 / 1023.0);
        assertTrue(soft.map(vg) == hard.map(vg), "gris identique avec/sans roll-off");

        com.reva6000mp.monitor.LogDisplayAssist bright = new com.reva6000mp.monitor.LogDisplayAssist(
                com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG2, com.reva6000mp.monitor.LogDisplayAssist.InputRange.FULL, 1.0, false);
        int vGrey = (int) Math.round(g2 * 255.0 / 1023.0);
        assertTrue(bright.map(vGrey) > soft.map(vGrey) + 10, "+1 stop éclaircit le gris");

        com.reva6000mp.monitor.LogDisplayAssist video = new com.reva6000mp.monitor.LogDisplayAssist(
                com.reva6000mp.monitor.LogDisplayAssist.Curve.SLOG3, com.reva6000mp.monitor.LogDisplayAssist.InputRange.VIDEO, 0.0, false);
        assertTrue(video.map(0) == video.map(16), "plage vidéo : <16 = noir");

        // Application couleur canal par canal.
        RgbFrame f = new RgbFrame(1, 1, new int[] { (vGrey << 16) | (vGrey << 8) | vGrey });
        RgbFrame o = soft.apply(f);
        int p = o.pixels[0];
        assertTrue(((p >> 16) & 0xff) == soft.map(vGrey) && (p & 0xff) == soft.map(vGrey), "RGB par canal");
    }

    // ------------------------------------------------------------ outils photo

    private static void testIntervalPlan() throws Exception {
        java.util.List<IntervalPlan.Phase> phases = new java.util.ArrayList<IntervalPlan.Phase>();
        phases.add(new IntervalPlan.Phase(FrameType.LIGHT, 3, 2.0, 5000)); // 3 poses 2s, cadence 5s
        phases.add(new IntervalPlan.Phase(FrameType.DARK, 2, 2.0, 5000));  // 2 darks
        IntervalPlan plan = new IntervalPlan(phases, 1000, 500);           // 1s de délai, 0.5s de stab

        assertTrue(plan.totalFrames() == 5, "5 images au total");
        java.util.List<IntervalPlan.ScheduledShot> s = plan.schedule();
        assertTrue(s.size() == 5, "5 images planifiées");
        // offsets : départ 1000, puis +5000 par cycle
        assertTrue(s.get(0).startOffsetMs == 1000, "1re image à t=1000 (eu " + s.get(0).startOffsetMs + ")");
        assertTrue(s.get(1).startOffsetMs == 6000, "2e image à t=6000 (eu " + s.get(1).startOffsetMs + ")");
        assertTrue(s.get(2).startOffsetMs == 11000, "3e image à t=11000");
        assertTrue(s.get(3).type == FrameType.DARK, "4e image = DARK");
        assertTrue(s.get(4).startOffsetMs == 21000, "dernière image à t=21000");
        assertTrue(plan.warnings().isEmpty(), "pas d'avertissement (cadence suffisante)");

        // Cadence trop courte : pose 4s + stab 0.5s > intervalle 3s -> avertissement
        java.util.List<IntervalPlan.Phase> bad = new java.util.ArrayList<IntervalPlan.Phase>();
        bad.add(new IntervalPlan.Phase(FrameType.LIGHT, 3, 4.0, 3000));
        IntervalPlan p2 = new IntervalPlan(bad, 0, 500);
        assertTrue(p2.warnings().size() == 1, "un avertissement de cadence");
        assertTrue(p2.schedule().get(1).startOffsetMs == 4500, "cadence relevée à pose+stab=4500 (eu "
                + p2.schedule().get(1).startOffsetMs + ")");
    }

    private static void testFocusStackPlan() throws Exception {
        FocusStackPlan plan = new FocusStackPlan(4, 10, 1, 200);
        java.util.List<FocusStackPlan.Step> steps = plan.steps();
        assertTrue(steps.size() == 4, "4 étapes");
        assertTrue(steps.get(0).focusDeltaAfter == 10, "delta +10 après img 1");
        assertTrue(steps.get(2).focusDeltaAfter == 10, "delta +10 après img 3");
        assertTrue(steps.get(3).focusDeltaAfter == 0, "pas de delta après la dernière");
        assertTrue(plan.totalFocusTravel() == 30, "course MAP = 30");
        FocusStackPlan rev = new FocusStackPlan(3, 7, -1, 0);
        assertTrue(rev.signedStep() == -7, "pas signé -7");
    }

    private static void testSequencerInterval() throws Exception {
        java.util.List<IntervalPlan.Phase> phases = new java.util.ArrayList<IntervalPlan.Phase>();
        phases.add(new IntervalPlan.Phase(FrameType.LIGHT, 2, 3.0, 4000)); // 2 BULB 3s
        phases.add(new IntervalPlan.Phase(FrameType.LIGHT, 1, 0.0, 0));    // 1 pose normale
        IntervalPlan plan = new IntervalPlan(phases, 0, 100);
        MockCapture cap = new MockCapture();
        Sequencer seq = new Sequencer();
        int taken = seq.run(plan, cap, INSTANT, null);
        assertTrue(taken == 3, "3 images prises (eu " + taken + ")");
        assertTrue(cap.opened == 1 && cap.closed == 1, "open/close une fois");
        // 2 bulb de 3000 ms puis 1 takePicture
        assertTrue(cap.log.toString().equals("open;bulb:3000;bulb:3000;take;close;"),
                "séquence attendue, eu : " + cap.log);
    }

    private static void testSequencerFocus() throws Exception {
        FocusStackPlan plan = new FocusStackPlan(3, 5, 1, 0);
        MockCapture cap = new MockCapture();
        Sequencer seq = new Sequencer();
        int taken = seq.run(plan, cap, INSTANT, null);
        assertTrue(taken == 3, "3 images (eu " + taken + ")");
        assertTrue(cap.log.toString().equals("open;take;focus:5;take;focus:5;take;close;"),
                "séquence focus attendue, eu : " + cap.log);
    }

    // ----------------------------------------------------------- bracketing étendu (#6)

    private static void testShutterScale() throws Exception {
        assertTrue(ShutterScale.size() == 52, "52 positions 1/4000..30s (eu " + ShutterScale.size() + ")");
        assertTrue(ShutterScale.label(0).equals("1/4000") && ShutterScale.label(51).equals("30\""), "bornes");
        assertTrue(ShutterScale.label(ShutterScale.indexOf(4, 10)).equals("0.4\""), "0.4\"");
        assertTrue(ShutterScale.label(ShutterScale.indexOf(13, 10)).equals("1.3\""), "1.3\"");
        // Chaque cran ~ 1/3 EV (tolérance de l'arrondi Sony : 1/3 ± 0,13)
        for (int i = 1; i < ShutterScale.size(); i++) {
            double ev = Math.log(ShutterScale.seconds(i) / ShutterScale.seconds(i - 1)) / Math.log(2);
            assertTrue(ev > 0.2 && ev < 0.47, "cran " + i + " = " + ev + " EV");
        }
        // 3 crans = 1 EV : 1/250 -> 1/125 -> 1/60
        int i250 = ShutterScale.indexOf(1, 250);
        assertTrue(ShutterScale.label(i250 + 3).equals("1/125") && ShutterScale.label(i250 + 6).equals("1/60"), "1 EV = 3 crans");
        assertTrue(ShutterScale.indexOf(1, 252) == i250, "lecture proche arrondie");
        assertTrue(ShutterScale.indexOf(60, 1) == -1 && ShutterScale.indexOf(0, 1) == -1, "hors échelle -> -1");
        assertTrue(ShutterScale.millis(ShutterScale.indexOf(1, 4000)) == 1, "millis min 1");
    }

    private static void testBracketPlan() throws Exception {
        int c = ShutterScale.indexOf(1, 125);
        BracketPlan p = new BracketPlan(5, 3, BracketPlan.Order.CENTER_FIRST, 0);
        java.util.List<BracketPlan.Shot> sh = p.shots(c);
        StringBuilder l = new StringBuilder();
        for (BracketPlan.Shot s : sh) l.append(s.label()).append(' ');
        assertTrue(l.toString().equals("1/125 1/250 1/60 1/500 1/30 "), "centre d'abord, eu " + l);
        assertTrue(sh.get(4).evLabel().equals("+2 EV") && sh.get(3).evLabel().equals("−2 EV"), "libellés EV");
        assertTrue(p.spanThirds() == 12, "4 EV d'amplitude");

        BracketPlan d = new BracketPlan(9, 2, BracketPlan.Order.DARK_TO_BRIGHT, 0);
        java.util.List<BracketPlan.Shot> ds = d.shots(c);
        assertTrue(ds.size() == 9 && ds.get(0).offsetThirds == -8 && ds.get(8).offsetThirds == 8, "9 images ±2 2/3 EV");
        for (int i = 1; i < ds.size(); i++) assertTrue(ds.get(i).speedIndex == ds.get(i - 1).speedIndex + 2, "croissant");
        assertTrue(BracketPlan.evLabel(-8).equals("−2 2/3 EV") && BracketPlan.evLabel(1).equals("+1/3 EV"), "evLabel");

        BracketPlan b = new BracketPlan(3, 9, BracketPlan.Order.BRIGHT_TO_DARK, 0);
        assertTrue(b.shots(c).get(0).offsetThirds == 9, "clair d'abord");

        // Bornes : refus explicite, jamais tronqué en silence
        expectIae(new Runnable() { public void run() { new BracketPlan(4, 3, BracketPlan.Order.CENTER_FIRST, 0); } }, "pair refusé");
        expectIae(new Runnable() { public void run() { new BracketPlan(17, 3, BracketPlan.Order.CENTER_FIRST, 0); } }, "> 15 refusé");
        expectIae(new Runnable() { public void run() { new BracketPlan(5, 10, BracketPlan.Order.CENTER_FIRST, 0); } }, "> 3 EV refusé");
        final BracketPlan wide = new BracketPlan(9, 9, BracketPlan.Order.CENTER_FIRST, 0);
        expectIae(new Runnable() { public void run() { wide.shots(ShutterScale.indexOf(1, 1000)); } }, "trop rapide refusé");
        expectIae(new Runnable() { public void run() { wide.shots(ShutterScale.indexOf(2, 1)); } }, "> 30 s refusé");
        try { wide.shots(ShutterScale.indexOf(1, 1000)); } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage().contains("1/4000"), "message explicite : " + e.getMessage());
        }
    }

    private static void expectIae(Runnable r, String what) {
        try { r.run(); } catch (IllegalArgumentException e) { return; }
        throw new RuntimeException("IllegalArgumentException attendue : " + what);
    }

    /** Faux boîtier : vitesse sur l'échelle ; un adjust(+1) déplace l'index de {@code plusEffect}. */
    static final class FakeExposure implements ExposureControl {
        int index;
        final int plusEffect;
        boolean locked;
        int adjusts;
        final StringBuilder log;
        FakeExposure(int index, int plusEffect, StringBuilder log) { this.index = index; this.plusEffect = plusEffect; this.log = log; }
        public int[] getShutterSpeed() {
            String l = ShutterScale.label(index);
            // Renvoie la fraction comme le boîtier : 1/250 -> {1,250}, 0.4" -> {4,10}, 30" -> {30,1}
            if (l.startsWith("1/")) return new int[] {1, Integer.parseInt(l.substring(2))};
            String v = l.substring(0, l.length() - 1);
            if (v.contains(".")) return new int[] {Integer.parseInt(v.replace(".", "")), 10};
            return new int[] {Integer.parseInt(v), 1};
        }
        public void adjustShutterSpeed(int dir) {
            adjusts++;
            if (locked) return;
            index = Math.max(0, Math.min(ShutterScale.slowest(), index + dir * plusEffect));
        }
    }

    private static void testShutterStepper() throws Exception {
        for (int effect = -1; effect <= 1; effect += 2) {
            FakeExposure fe = new FakeExposure(ShutterScale.indexOf(1, 125), effect, null);
            ShutterStepper st = new ShutterStepper(fe, INSTANT);
            int target = ShutterScale.indexOf(1, 30);
            st.moveTo(target);
            assertTrue(fe.index == target, "cible atteinte (sens " + effect + ")");
            assertTrue(st.learnedPlusEffect() == effect, "sens appris " + effect);
            // Sens inversé : au pire un cran perdu au premier mouvement
            assertTrue(fe.adjusts <= 6 + 2, "pas de boucle (" + fe.adjusts + " crans)");
            int before = fe.adjusts;
            st.moveTo(ShutterScale.indexOf(1, 500));
            assertTrue(fe.adjusts - before == 12, "sens mémorisé : 12 crans exacts (eu " + (fe.adjusts - before) + ")");
        }
        FakeExposure stuck = new FakeExposure(ShutterScale.indexOf(1, 125), 1, null);
        stuck.locked = true;
        try {
            new ShutterStepper(stuck, INSTANT).moveTo(ShutterScale.indexOf(1, 60));
            throw new RuntimeException("blocage non détecté");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("mode M") && stuck.adjusts == 3, "abandon après 3 crans sans effet");
        }
    }

    private static void testSequencerBracket() throws Exception {
        final StringBuilder log = new StringBuilder();
        final FakeExposure fe = new FakeExposure(ShutterScale.indexOf(1, 125), -1, log);
        Capture cap = new Capture() {
            public void open() { log.append("open;"); }
            public void takePicture() { log.append("take@").append(ShutterScale.label(fe.index)).append(';'); }
            public void bulb(long ms) { log.append("bulb;"); }
            public void focusShift(int n) { log.append("focus;"); }
            public void close() { log.append("close@").append(ShutterScale.label(fe.index)).append(';'); }
        };
        BracketPlan plan = new BracketPlan(5, 3, BracketPlan.Order.CENTER_FIRST, 0);
        int taken = new Sequencer().run(plan, cap, fe, INSTANT, null);
        assertTrue(taken == 5, "5 images (eu " + taken + ")");
        assertTrue(log.toString().equals("open;take@1/125;take@1/250;take@1/60;take@1/500;take@1/30;close@1/125;"),
                "vitesses + restauration, eu : " + log);

        // Plan irréalisable : rien n'est déclenché, rien n'est ouvert
        log.setLength(0);
        fe.index = ShutterScale.indexOf(1, 2000);
        try {
            new Sequencer().run(plan, cap, fe, INSTANT, null);
            throw new RuntimeException("plan irréalisable accepté");
        } catch (IllegalArgumentException e) {
            assertTrue(log.length() == 0, "aucun déclenchement, eu : " + log);
        }

        // Blocage en cours de série : arrêt + erreur signalée, pas d'image à la mauvaise vitesse
        log.setLength(0);
        fe.index = ShutterScale.indexOf(1, 125);
        final int[] errors = {0};
        Capture lockAfterFirst = new Capture() {
            public void open() { log.append("open;"); }
            public void takePicture() { log.append("take;"); fe.locked = true; }
            public void bulb(long ms) {}
            public void focusShift(int n) {}
            public void close() { log.append("close;"); }
        };
        taken = new Sequencer().run(plan, lockAfterFirst, fe, INSTANT, new Sequencer.Listener() {
            public void onShot(int i, int t, FrameType ty) {}
            public void onError(int i, Throwable t) { errors[0]++; }
            public void onDone(int n) {}
        });
        fe.locked = false;
        assertTrue(taken == 1 && log.toString().equals("open;take;close;"), "arrêt après blocage, eu : " + log);
        assertTrue(errors[0] >= 1, "erreur signalée");
    }

    private static final Sequencer.Sleeper INSTANT = new Sequencer.Sleeper() {
        public void sleep(long millis) { /* instantané en test */ }
    };

    /** Faux Capture : journalise les appels, ne touche aucun matériel. */
    static final class MockCapture implements Capture {
        final StringBuilder log = new StringBuilder();
        int opened, closed;
        public void open() { opened++; log.append("open;"); }
        public void takePicture() { log.append("take;"); }
        public void bulb(long millis) { log.append("bulb:").append(millis).append(';'); }
        public void focusShift(int steps) { log.append("focus:").append(steps).append(';'); }
        public void close() { closed++; log.append("close;"); }
    }

    // ----------------------------------------------------------- ISP gamma

    private static void testGammaTable() throws Exception {
        assertTrue(GammaTable.KNOTS.length == 96, "96 knots");
        assertTrue(GammaTable.KNOTS[0] == 2 && GammaTable.KNOTS[95] == 2047, "bornes knots");

        // Valeurs de référence extraites de make_hwgamma.py (identiques octet-à-octet, vérifié hors test).
        int[] slog2 = GammaTable.build(GammaTable.Look.SLOG2, 76.0, GammaTable.Range.LEGAL);
        assertTrue(slog2.length == 96, "slog2 len 96");
        assertTrue(slog2[0] == 106 && slog2[31] == 325 && slog2[95] == 852,
                "slog2 codes ref (eu " + slog2[0] + "," + slog2[31] + "," + slog2[95] + ")");
        assertMonotone(slog2, "slog2");

        int[] id = GammaTable.build(GammaTable.Look.IDENTITY, 76.0, GammaTable.Range.LEGAL);
        assertTrue(id[0] == 1 && id[31] == 32 && id[95] == 1023, "identity codes ref");

        int[] cine4 = GammaTable.build(GammaTable.Look.CINE4, 76.0, GammaTable.Range.LEGAL);
        assertTrue(cine4[0] == 12 && cine4[31] == 187 && cine4[95] == 945, "cine4 codes ref");
        assertMonotone(cine4, "cine4");

        // Sérialisation : 384 octets, little-endian.
        byte[] b = GammaTable.toBytes(id);
        assertTrue(b.length == 384, "384 octets");
        int v0 = (b[0] & 0xff) | ((b[1] & 0xff) << 8) | ((b[2] & 0xff) << 16) | ((b[3] & 0xff) << 24);
        assertTrue(v0 == 1, "u32[0] little-endian = 1 (eu " + v0 + ")");
    }

    private static void assertMonotone(int[] t, String name) {
        for (int i = 1; i < t.length; i++) {
            if (t[i] < t[i - 1]) throw new RuntimeException(name + " non monotone à " + i);
        }
    }

    // ------------------------------------------------------------ monitoring

    /** Frame plate w*h, tous pixels à {@code v}. */
    private static LumaFrame flat(int w, int h, int v) {
        byte[] b = new byte[w * h];
        for (int i = 0; i < b.length; i++) b[i] = (byte) v;
        return new LumaFrame(w, h, b);
    }

    /** Dégradé horizontal 256x1 : pixel x a le luma x. */
    private static LumaFrame ramp256() {
        byte[] b = new byte[256];
        for (int x = 0; x < 256; x++) b[x] = (byte) x;
        return new LumaFrame(256, 1, b);
    }

    private static void testHistogram() throws Exception {
        LumaFrame f = flat(10, 10, 128);
        Histogram h = Histogram.ofLuma(f);
        assertTrue(h.total == 100, "total 100");
        assertTrue(h.bins[128] == 100, "tout dans le bin 128");
        assertTrue(Math.abs(h.mean() - 128.0) < 0.001, "moyenne 128");
        assertTrue(h.clippedHighlightsFraction(255) == 0.0, "pas d'écrêtage haut");
        assertTrue(h.clippedShadowsFraction(0) == 0.0, "pas d'écrêtage bas");

        Histogram hr = Histogram.ofLuma(ramp256());
        assertTrue(hr.total == 256 && hr.peakBinValue() == 1, "ramp : 1 par bin");
        assertTrue(hr.countAtOrAbove(255) == 1, "un seul pixel à 255");
    }

    private static void testZebra() throws Exception {
        LumaFrame ramp = ramp256();
        Zebra clip = Zebra.threshold(100.0);           // luma >= 255
        assertTrue(clip.count(ramp) == 1, "zébra 100% = 1 pixel (eu " + clip.count(ramp) + ")");
        Zebra skin = Zebra.band(70.0, 2.0);            // 68..72 %
        int lo = LumaFrame.percentToLuma(68), hi = LumaFrame.percentToLuma(72);
        assertTrue(skin.count(ramp) == (hi - lo + 1),
                "zébra bande peau = largeur de bande (eu " + skin.count(ramp) + ", attendu " + (hi - lo + 1) + ")");
        // motif rayé : au moins une rayure posée là où ça matche
        boolean[] m = clip.mask(ramp, 6, 0);
        assertTrue(m.length == 256, "masque taille frame");
    }

    private static void testFalseColor() throws Exception {
        FalseColor fc = new FalseColor();
        assertTrue(fc.argbFor(0) == 0xFF000000, "luma 0 -> clip noir");
        assertTrue(fc.argbFor(255) == 0xFFFF0000, "luma 255 -> clip blanc (rouge)");
        int[] lut = fc.lut();
        assertTrue(lut.length == 256, "lut 256");
        long[] counts = fc.bandCounts(ramp256());
        long sum = 0;
        for (int i = 0; i < counts.length; i++) sum += counts[i];
        assertTrue(sum == 256, "somme des bandes = nb pixels");
    }

    private static void testWaveform() throws Exception {
        LumaFrame ramp = ramp256();
        Waveform w = Waveform.ofLuma(ramp, 256, 256, 1);
        assertTrue(w.outWidth == 256 && w.levels == 256, "dimensions waveform");
        assertTrue(w.maxCount == 1, "ramp : 1 par cellule (eu " + w.maxCount + ")");
        // colonne x a le luma x -> cellule [x][x] remplie, [x][autre] vide
        assertTrue(w.counts[10][10] == 1, "diagonale remplie");
        assertTrue(w.counts[10][20] == 0, "hors diagonale vide");
        assertTrue(w.intensity(100, 100) == 1.0, "intensité normalisée");
    }

    private static void testLevel() throws Exception {
        // Au repos à plat : gravité vers le bas (y haut +) -> (0,-1,0) -> roll/pitch = 0.
        Level flat = Level.fromGravity(0, -1, 0);
        assertTrue(Math.abs(flat.rollDeg) < 1e-6 && Math.abs(flat.pitchDeg) < 1e-6, "à plat = 0/0");
        assertTrue(flat.isLevel(0.5) && flat.isHorizontal(0.5), "détecté droit+horizontal");
        // Inclinaison : g=(1,-1,0) -> roll = atan2(1,1) = 45°
        Level roll45 = Level.fromGravity(1, -1, 0);
        assertTrue(Math.abs(roll45.rollDeg - 45.0) < 1e-6, "roll 45° (eu " + roll45.rollDeg + ")");
        assertTrue(!roll45.isLevel(5.0), "pas droit à 5° près");
        // Plongée : g=(0,-1,1) -> pitch = atan2(1,1) = 45°
        Level pitch45 = Level.fromGravity(0, -1, 1);
        assertTrue(Math.abs(pitch45.pitchDeg - 45.0) < 1e-6, "pitch 45° (eu " + pitch45.pitchDeg + ")");
    }

    private static void testFraming() throws Exception {
        // 1920x1080 (16:9), cible 2.39 -> bandes haut/bas, pleine largeur
        FramingGuides.Rect r = FramingGuides.fit(1920, 1080, FramingGuides.R_239);
        assertTrue(r.x == 0 && r.w == 1920, "scope : pleine largeur");
        assertTrue(r.h == 803, "hauteur scope ~803 (eu " + r.h + ")");  // round(1920/2.39)
        assertTrue(r.y == (1080 - r.h) / 2, "centré verticalement");
        // cible 9:16 verticale -> pillarbox
        FramingGuides.Rect v = FramingGuides.fit(1920, 1080, FramingGuides.R_916);
        assertTrue(v.h == 1080 && v.w == 608, "9:16 : pleine hauteur, w=608 (eu " + v.w + ")"); // round(1080*0.5625)
        assertTrue(v.y == 0, "pas de bande haut/bas");
    }

    private static void testDesqueeze() throws Exception {
        Desqueeze d = new Desqueeze(Desqueeze.X133);
        assertTrue(d.displayedWidth(1920) == 2554, "1920*1.33 = 2554 (eu " + d.displayedWidth(1920) + ")");
        double eff = d.effectiveAspect(1920, 1080);
        assertTrue(Math.abs(eff - (16.0 / 9.0) * 1.33) < 1e-9, "ratio effectif 16:9 x1.33");
        Desqueeze d15 = new Desqueeze(Desqueeze.X150);
        assertTrue(d15.displayedWidth(1000) == 1500, "1000*1.5 = 1500");
    }

    private static void testPeaking() throws Exception {
        // Image 8x4 : moitié gauche 0, moitié droite 255 -> bord vertical au milieu
        int w = 8, h = 4;
        byte[] b = new byte[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                b[y * w + x] = (byte) (x < w / 2 ? 0 : 255);
        LumaFrame edge = new LumaFrame(w, h, b);
        FocusPeaking fp = new FocusPeaking(200);
        int c = fp.count(edge);
        assertTrue(c > 0, "contour détecté (eu " + c + ")");
        // frame plate : aucun contour
        FocusPeaking fp2 = new FocusPeaking(50);
        assertTrue(fp2.count(flat(8, 4, 128)) == 0, "aucun contour sur frame plate");
    }

    // ----------------------------------------------------------- RGB monitoring

    private static void testRgbHistogram() throws Exception {
        // 2x2 : rouge pur, vert pur, bleu pur, blanc.
        int[] px = { 0xFF0000, 0x00FF00, 0x0000FF, 0xFFFFFF };
        RgbFrame f = new RgbFrame(2, 2, px);
        RgbHistogram h = RgbHistogram.of(f);
        assertTrue(h.total == 4, "4 pixels");
        // rouge=255 sur rouge pur et blanc -> bin 255 = 2 ; bin 0 = 2 (vert, bleu)
        assertTrue(h.red[255] == 2 && h.red[0] == 2, "canal R (eu 255:" + h.red[255] + " 0:" + h.red[0] + ")");
        assertTrue(h.green[255] == 2 && h.blue[255] == 2, "canaux G/B");
        // luma601 : blanc = 255, rouge pur = 76
        assertTrue(RgbFrame.luma601(0xFFFFFF) == 255, "luma blanc 255");
        assertTrue(RgbFrame.luma601(0xFF0000) == 76, "luma rouge pur 76 (eu " + RgbFrame.luma601(0xFF0000) + ")");
        // toLuma cohérent
        LumaFrame lf = f.toLuma();
        assertTrue(lf.at(0, 0) == 76 && lf.at(1, 1) == 255, "toLuma");
    }

    private static void testParade() throws Exception {
        // 2x1 : rouge pur puis bleu pur.
        int[] px = { 0xFF0000, 0x0000FF };
        RgbFrame f = new RgbFrame(2, 1, px);
        Parade p = Parade.of(f, 2, 256, 1);
        // colonne 0 (rouge) : R au niveau max, B à 0
        assertTrue(p.counts[0][0][255] == 1, "R colonne0 au max");
        assertTrue(p.counts[2][0][0] == 1, "B colonne0 à 0");
        // colonne 1 (bleu) : B au max, R à 0
        assertTrue(p.counts[2][1][255] == 1, "B colonne1 au max");
        assertTrue(p.counts[0][1][0] == 1, "R colonne1 à 0");
        assertTrue(p.maxCount == 1, "max 1");
    }

    // ------------------------------------------------------- régressions revue

    private static void testWebServable() throws Exception {
        assertTrue(MediaIndex.servable("DCIM/100MSDCF/DSC00001.JPG"), "JPEG servable");
        assertTrue(MediaIndex.servable("DCIM/100MSDCF/DSC00002.ARW"), "ARW servable");
        assertTrue(!MediaIndex.servable("REVA/SYNC.CFG"), "SYNC.CFG refusé");
        assertTrue(!MediaIndex.servable("reva/x.JPG"), "dossier REVA (toute casse) refusé");
        assertTrue(!MediaIndex.servable("PRIVATE/M4ROOT/x.JPG"), "PRIVATE refusé");
        assertTrue(!MediaIndex.servable(".hidden/x.JPG"), "dot-dir refusé");
        assertTrue(!MediaIndex.servable("DCIM/notes.txt"), "non-photo refusé");

        // Bout-en-bout : vrai serveur HTTP sur un port libre.
        File card = tmpDir("webcard");
        writeFile(new File(card, "DCIM/100MSDCF/DSC00001.JPG"), "jpeg");
        writeFile(new File(card, "REVA/SYNC.CFG"), "ftp.pass = secret");
        writeFile(new File(card, "PRIVATE/x.JPG"), "prive");
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("246810", null));
        int port = srv.start(0);
        try {
            String cookie = loginCookie(port, "246810");
            assertTrue(cookie != null, "connexion avec le bon PIN");
            assertTrue(http(port, "GET", "/files/DCIM/100MSDCF/DSC00001.JPG", cookie, null).status == 200, "photo -> 200");
            assertTrue(http(port, "GET", "/files/REVA/SYNC.CFG", cookie, null).status == 403, "SYNC.CFG -> 403");
            assertTrue(http(port, "GET", "/files/PRIVATE/x.JPG", cookie, null).status == 403, "PRIVATE -> 403");
            assertTrue(http(port, "GET", "/thumb?path=REVA%2FSYNC.CFG", cookie, null).status == 403, "thumb SYNC.CFG -> 403");
            assertTrue(http(port, "GET", "/files/%2e%2e/etc/passwd", cookie, null).status == 400, "traversée -> 400");
        } finally {
            srv.stop();
        }
    }

    // ----------------------------------------------------------- télécommande (#1)

    /** Faux boîtier pour la télécommande : journalise ; peut bloquer takePicture jusqu'à libération. */
    static final class FakeCamera implements RemoteJobs.Camera {
        final StringBuilder log = new StringBuilder();
        final FakeExposure exposure;
        final java.util.concurrent.Semaphore gate;   // null = pas de blocage
        FakeCamera(int speedIndex, java.util.concurrent.Semaphore gate) {
            this.exposure = new FakeExposure(speedIndex, 1, null);
            this.gate = gate;
        }
        public Capture capture() {
            return new Capture() {
                public void open() { synchronized (log) { log.append("open;"); } }
                public void takePicture() throws Exception {
                    if (gate != null) gate.acquire();
                    synchronized (log) { log.append("take@").append(ShutterScale.label(exposure.index)).append(';'); }
                }
                public void bulb(long ms) { synchronized (log) { log.append("bulb;"); } }
                public void focusShift(int n) { synchronized (log) { log.append("focus:").append(n).append(';'); } }
                public void close() { synchronized (log) { log.append("close;"); } }
            };
        }
        public ExposureControl exposure() { return exposure; }
        volatile String unavailable;
        public String unavailableReason() { return unavailable; }
        public String currentStep() { return "test"; }
        String log() { synchronized (log) { return log.toString(); } }
    }

    private static void waitIdle(RemoteJobs r) throws Exception {
        r.join(5000);
        assertTrue(!r.status().running(), "série terminée à temps");
    }

    private static void testRemoteJobs() throws Exception {
        FakeCamera cam = new FakeCamera(ShutterScale.indexOf(1, 125), null);
        RemoteJobs r = new RemoteJobs(cam, INSTANT, Sequencer.SYSTEM_CLOCK);
        assertTrue(r.status().state == RemoteJobs.State.IDLE, "IDLE au départ");

        r.startShot();
        waitIdle(r);
        assertTrue(cam.log().equals("open;take@1/125;close;"), "photo simple, eu " + cam.log());
        assertTrue(r.status().state == RemoteJobs.State.DONE && r.status().taken == 1, "DONE, 1 prise");

        cam.log.setLength(0);
        r.startFocusStack(3, 4, -1, 0);
        waitIdle(r);
        assertTrue(cam.log().equals("open;take@1/125;focus:-4;take@1/125;focus:-4;take@1/125;close;"), "focus, eu " + cam.log());

        cam.log.setLength(0);
        r.startBracket(new BracketPlan(3, 3, BracketPlan.Order.DARK_TO_BRIGHT, 0));
        waitIdle(r);
        assertTrue(cam.log().equals("open;take@1/250;take@1/125;take@1/60;close;"), "bracket, eu " + cam.log());
        assertTrue(ShutterScale.label(cam.exposure.index).equals("1/125"), "vitesse restaurée");

        // Refus AVANT déclenchement : paramètres aberrants, plan irréalisable
        cam.log.setLength(0);
        final RemoteJobs rr = r;
        expectIae(new Runnable() { public void run() { rr.startInterval(0, 5000, 0); } }, "0 image");
        expectIae(new Runnable() { public void run() { rr.startInterval(10, 200, 0); } }, "intervalle < 1 s");
        expectIae(new Runnable() { public void run() { rr.startFocusStack(1, 5, 1, 0); } }, "focus 1 image");
        cam.exposure.index = ShutterScale.indexOf(1, 2000);
        try {
            r.startBracket(new BracketPlan(9, 9, BracketPlan.Order.CENTER_FIRST, 0));
            throw new RuntimeException("bracket irréalisable accepté");
        } catch (IllegalArgumentException e) {
            assertTrue(cam.log().length() == 0, "rien déclenché");
        }

        // Une seule série à la fois, et arrêt pendant une attente d'intervalle (horloge réelle)
        cam.exposure.index = ShutterScale.indexOf(1, 125);
        RemoteJobs real = new RemoteJobs(cam, Sequencer.SYSTEM_SLEEPER, Sequencer.SYSTEM_CLOCK);
        cam.log.setLength(0);
        real.startInterval(100, 60000, 0);
        long t0 = System.currentTimeMillis();
        while (real.status().taken == 0 && real.status().index < 0 && System.currentTimeMillis() - t0 < 3000) Thread.sleep(10);
        try {
            real.startShot();
            throw new RuntimeException("deuxième série acceptée");
        } catch (IllegalStateException expected) { }
        assertTrue(real.stop(), "stop accepté");
        real.join(3000);
        RemoteJobs.Status st = real.status();
        assertTrue(st.state == RemoteJobs.State.CANCELLED, "CANCELLED (eu " + st.state + ")");
        assertTrue(cam.log().startsWith("open;take@1/125;") && cam.log().endsWith("close;"), "1 image puis fermeture, eu " + cam.log());

        // Caméra qui ne rend jamais la photo et ignore les interruptions : stop() doit quand même
        // rendre la main (arrêt forcé) et permettre une nouvelle série.
        final java.util.concurrent.CountDownLatch freeze = new java.util.concurrent.CountDownLatch(1);
        RemoteJobs.Camera frozen = new RemoteJobs.Camera() {
            public Capture capture() {
                return new Capture() {
                    public void open() {}
                    public void takePicture() {
                        while (true) {
                            try { freeze.await(); return; } catch (InterruptedException ignored) { }
                        }
                    }
                    public void bulb(long ms) {}
                    public void focusShift(int n) {}
                    public void close() {}
                };
            }
            public ExposureControl exposure() { return null; }
            public String unavailableReason() { return null; }
            public String currentStep() { return "attente du retour de la photo"; }
        };
        RemoteJobs fr = new RemoteJobs(frozen, Sequencer.SYSTEM_SLEEPER, Sequencer.SYSTEM_CLOCK);
        fr.startShot();
        Thread.sleep(100);
        assertTrue(fr.status().running() && fr.status().message.contains("attente du retour"), "étape visible");
        assertTrue(fr.stop(), "stop accepté");
        long t1 = System.currentTimeMillis();
        while (fr.status().running() && System.currentTimeMillis() - t1 < 6000) Thread.sleep(50);
        RemoteJobs.Status fs = fr.status();
        assertTrue(fs.state == RemoteJobs.State.CANCELLED && fs.message.contains("ne répondait plus"),
                "arrêt forcé, eu " + fs.state + " / " + fs.message);
        fr.startShot();                                    // une nouvelle série est possible
        assertTrue(fr.status().running(), "nouvelle série après arrêt forcé");
        freeze.countDown();                                // le vieux fil se termine sans écraser l'état
        fr.join(3000);
        Thread.sleep(100);
        assertTrue(fr.status().state == RemoteJobs.State.DONE, "état de la nouvelle série, eu " + fr.status().state);

        // Caméra déclarée indisponible PENDANT une série dont le fil reste bloqué : FAILED tout de suite
        java.util.concurrent.Semaphore g2 = new java.util.concurrent.Semaphore(0);
        FakeCamera stuckCam = new FakeCamera(ShutterScale.indexOf(1, 125), g2);
        RemoteJobs sj = new RemoteJobs(stuckCam, INSTANT, Sequencer.SYSTEM_CLOCK);
        sj.startShot();
        Thread.sleep(50);
        assertTrue(sj.status().running(), "série en cours (fil bloqué)");
        stuckCam.unavailable = "la caméra n'a pas renvoyé la photo";
        RemoteJobs.Status ss = sj.status();
        assertTrue(ss.state == RemoteJobs.State.FAILED && ss.message.contains("pas renvoyé"), "FAILED, eu " + ss.state);
        g2.release(10);                                    // le vieux fil finit sans réécrire l'état
        Thread.sleep(100);
        assertTrue(sj.status().state == RemoteJobs.State.FAILED, "état conservé");
        stuckCam.unavailable = null;

        // Appareil photo indisponible : refus immédiat, rien n'est lancé
        cam.log.setLength(0);
        cam.unavailable = "CameraEx ne se charge pas";
        try {
            r.startShot();
            throw new RuntimeException("série lancée sans appareil photo");
        } catch (IllegalStateException e) {
            assertTrue(e.getMessage().contains("CameraEx ne se charge pas") && cam.log().length() == 0, "refus clair : " + e.getMessage());
        }
        cam.unavailable = null;
    }

    private static void testWebRemote() throws Exception {
        File card = tmpDir("remotecard");
        java.util.concurrent.Semaphore gate = new java.util.concurrent.Semaphore(0);
        FakeCamera cam = new FakeCamera(ShutterScale.indexOf(1, 60), gate);
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("975310", null));
        int port = srv.start(0);
        try {
            // Sans télécommande : 503 ; sans session : 401
            String cookie = loginCookie(port, "975310");
            assertTrue(http(port, "POST", "/api/remote/shoot", cookie, "").status == 503, "pas de remote -> 503");
            assertTrue(http(port, "GET", "/remote", cookie, null).body.contains("Remote unavailable"), "page : indisponible");
            RemoteJobs r = new RemoteJobs(cam, INSTANT, Sequencer.SYSTEM_CLOCK);
            srv.setRemote(r);
            assertTrue(http(port, "POST", "/api/remote/shoot", null, "").status == 401, "sans PIN -> 401");
            assertTrue(http(port, "GET", "/api/remote/status", null, null).status == 401, "état sans PIN -> 401");

            Resp page = http(port, "GET", "/remote", cookie, null);
            assertTrue(page.status == 200 && page.body.contains("Bracketing") && page.body.contains("/api/remote/"), "page télécommande");
            assertTrue(http(port, "GET", "/", cookie, null).body.contains("href=\"/remote\""), "lien depuis la galerie");

            // Une photo : la requête démarre la série et rend l'état RUNNING (photo bloquée par la gate)
            Resp shot = http(port, "POST", "/api/remote/shoot", cookie, "");
            assertTrue(shot.status == 200 && shot.body.contains("\"state\":\"RUNNING\"") && shot.body.contains("\"kind\":\"SHOT\""),
                    "shoot -> RUNNING, eu " + shot.body);
            assertTrue(http(port, "POST", "/api/remote/interval", cookie, "frames=5&interval=2").status == 409, "occupé -> 409");
            gate.release();
            r.join(3000);
            Resp st = http(port, "GET", "/api/remote/status", cookie, null);
            assertTrue(st.body.contains("\"state\":\"DONE\"") && st.body.contains("\"taken\":1"), "DONE, eu " + st.body);

            // Paramètres refusés (400), message lisible ; plan de bracketing irréalisable (400)
            Resp bad = http(port, "POST", "/api/remote/interval", cookie, "frames=abc&interval=2");
            assertTrue(bad.status == 400 && bad.body.contains("frames"), "frames invalide -> 400, eu " + bad.body);
            assertTrue(http(port, "POST", "/api/remote/interval", cookie, "frames=5&interval=0.2").status == 400, "intervalle trop court");
            cam.exposure.index = ShutterScale.indexOf(1, 2000);
            Resp br = http(port, "POST", "/api/remote/bracket", cookie, "frames=9&step=9&order=center");
            assertTrue(br.status == 400 && br.body.contains("1/4000"), "bracket irréalisable -> 400, eu " + br.body);
            assertTrue(http(port, "POST", "/api/remote/nope", cookie, "").status == 404, "commande inconnue -> 404");
            cam.unavailable = "test indisponible";
            Resp na = http(port, "POST", "/api/remote/shoot", cookie, "");
            assertTrue(na.status == 409 && na.body.contains("test indisponible"), "indisponible -> 409, eu " + na.body);
            cam.unavailable = null;

            // Bracketing accepté, vitesse restaurée
            cam.exposure.index = ShutterScale.indexOf(1, 60);
            gate.release(3);
            Resp ok = http(port, "POST", "/api/remote/bracket", cookie, "frames=3&step=3&order=dark");
            assertTrue(ok.status == 200, "bracket -> 200, eu " + ok.status + " " + ok.body);
            r.join(3000);
            assertTrue(cam.log().contains("take@1/125;take@1/60;take@1/30;") && ShutterScale.label(cam.exposure.index).equals("1/60"),
                    "bracket via web, eu " + cam.log());

            // Requête d'une autre origine (page tierce) : refusée avant toute action
            String raw = rawHttp(port, "POST /api/remote/shoot HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nOrigin: http://evil.example\r\nCookie: " + cookie
                    + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            assertTrue(raw.startsWith("HTTP/1.1 403"), "origine tierce -> 403, eu " + raw.split("\r\n")[0]);
            String same = rawHttp(port, "POST /api/remote/stop HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nOrigin: http://127.0.0.1:" + port + "\r\nCookie: " + cookie
                    + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n");
            assertTrue(same.startsWith("HTTP/1.1 200"), "même origine -> 200, eu " + same.split("\r\n")[0]);
            String nobody = rawHttp(port, "POST /api/remote/stop HTTP/1.1\r\nHost: 127.0.0.1:" + port
                    + "\r\nCookie: " + cookie + "\r\nConnection: close\r\n\r\n");
            assertTrue(nobody.startsWith("HTTP/1.1 200"), "POST sans Content-Length -> 200, eu " + nobody.split("\r\n")[0]);
        } finally {
            gate.release(100);
            srv.stop();
        }
    }

    /** Fausse classe de paramètres : lectures de toutes sortes, et des méthodes qu'on ne doit JAMAIS appeler. */
    public static final class FakeParams {
        public static int writes = 0;
        public static final class Range { public final int first, second; Range(int a, int b) { first = a; second = b; } }
        public java.util.List<String> getSupportedDriveModes() { return java.util.Arrays.asList("single", "burst"); }
        public boolean isSupportedSilentShutterMode() { return false; }
        public boolean isRGBMatrixSupported() { return true; }
        public int getMaxSharpness() { return 3; }
        public int getMinSharpness() { return -3; }
        public Range getShutterSpeed() { return new Range(1, 250); }
        public int[] getRGBMatrix() { return new int[] {1, 2, 3}; }
        public String getDriveMode() { return "single \"un\""; }
        public Object getNothing() { return null; }
        public int getBoom() { throw new IllegalStateException("refusé"); }
        public boolean isFlip() { return false; }
        public void setDriveMode(String m) { writes++; }
        public String setLike() { writes++; return "x"; }
        public String startThing() { writes++; return "x"; }
        public String tryIgnoreInhibit() { writes++; return "x"; }
        public String getWith(int a) { writes++; return "x"; }
        public static String getStaticThing() { writes++; return "x"; }
    }

    private static void testSupportProbe() throws Exception {
        FakeParams.writes = 0;
        java.util.List<com.reva6000mp.diag.SupportProbe.Entry> es = com.reva6000mp.diag.SupportProbe.probe(new FakeParams());
        assertTrue(FakeParams.writes == 0, "aucune méthode d'écriture / à argument / statique appelée : " + FakeParams.writes);
        java.util.Map<String, com.reva6000mp.diag.SupportProbe.Entry> m = new java.util.HashMap<String, com.reva6000mp.diag.SupportProbe.Entry>();
        for (com.reva6000mp.diag.SupportProbe.Entry e : es) m.put(e.name, e);
        assertTrue(!m.containsKey("getClass") && !m.containsKey("hashCode"), "méthodes d'Object exclues");
        assertTrue("[\"single\",\"burst\"]".equals(m.get("getSupportedDriveModes").json), "liste : " + m.get("getSupportedDriveModes").json);
        assertTrue("supported".equals(m.get("isSupportedSilentShutterMode").kind) && "supported".equals(m.get("isRGBMatrixSupported").kind), "catégorie supported");
        assertTrue("limits".equals(m.get("getMaxSharpness").kind) && "3".equals(m.get("getMaxSharpness").json), "bornes");
        assertTrue("{\"first\":1,\"second\":250}".equals(m.get("getShutterSpeed").json), "objet à champs : " + m.get("getShutterSpeed").json);
        assertTrue("[1,2,3]".equals(m.get("getRGBMatrix").json), "tableau primitif");
        assertTrue("\"single \\\"un\\\"\"".equals(m.get("getDriveMode").json), "échappement : " + m.get("getDriveMode").json);
        assertTrue("null".equals(m.get("getNothing").json), "null");
        assertTrue(m.get("getBoom").json == null && m.get("getBoom").error.contains("refusé"), "erreur capturée");
        String j = com.reva6000mp.diag.SupportProbe.report("ILCE-6000", "3.21", 42L,
                java.util.Collections.singletonList(new String[] {"mode", "lecture seule"}),
                java.util.Arrays.asList(new Object[] {"Fake", new FakeParams()}, new Object[] {"Absent", null}),
                java.util.Collections.singletonList(new String[] {"flatten", "a=1;b=2"}));
        assertTrue(FakeParams.writes == 0, "rapport : toujours aucune écriture");
        assertTrue(j.startsWith("{\"format\":\"reva-supported-1\",\"model\":\"ILCE-6000\",\"firmware\":\"3.21\""), "tête : " + j);
        assertTrue(j.contains("\"Absent\":null") && j.contains("\"raw\":{\"flatten\":\"a=1;b=2\"}"), "sections et brut");
        assertTrue(j.contains("\"errors\":1") && j.contains("\"getBoom\":{\"error\":"), "compte des erreurs");
        int depth = 0;
        boolean inStr = false;
        for (int i = 0; i < j.length(); i++) {
            char c = j.charAt(i);
            if (inStr) { if (c == '\\') i++; else if (c == '"') inStr = false; continue; }
            if (c == '"') inStr = true; else if (c == '{' || c == '[') depth++; else if (c == '}' || c == ']') depth--;
            assertTrue(depth >= 0, "JSON équilibré");
        }
        assertTrue(depth == 0 && !inStr, "JSON fermé");
        // Noms de copie 8.3 (FuFsys) : numéro suivant, casse quelconque, intrus ignorés, rebouclage.
        assertTrue("SUP00001.JSN".equals(com.reva6000mp.diag.SupportProbe.copyName(null)), "premier nom");
        assertTrue("SUP00008.JSN".equals(com.reva6000mp.diag.SupportProbe.copyName(new String[] {
                "REVA-LOG.TXT", "sup00007.jsn", "SUP00003.JSN", "SUPXXXXX.JSN", "SUP000010.JSN", "DIAG"})), "suivant");
        assertTrue("SUP00001.JSN".equals(com.reva6000mp.diag.SupportProbe.copyName(new String[] {"SUP99999.JSN"})), "rebouclage");
        String n = com.reva6000mp.diag.SupportProbe.copyName(new String[] {"SUP00041.JSN"});
        assertTrue(n.length() == 12 && n.indexOf('.') == 8 && n.equals(n.toUpperCase()), "format 8.3 : " + n);
    }

    private static void testWebSupported() throws Exception {
        File card = tmpDir("supportedcard");
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("864209", null));
        int port = srv.start(0);
        try {
            assertTrue(http(port, "GET", "/api/diag/supported", null, null).status == 401, "sans PIN -> 401");
            String cookie = loginCookie(port, "864209");
            assertTrue(http(port, "GET", "/api/diag/supported", cookie, null).status == 404, "sans source -> 404");
            srv.setSupportSource(new com.reva6000mp.web.WebServer.SupportSource() {
                public String supportedJson() { return "{\"format\":\"reva-supported-1\"}"; }
            });
            Resp r = http(port, "GET", "/api/diag/supported", cookie, null);
            assertTrue(r.status == 200 && r.body.contains("reva-supported-1"), "inventaire servi, eu " + r.status);
            assertTrue(http(port, "POST", "/api/diag/supported", cookie, "x").status == 405, "lecture seulement (GET)");
            srv.setSupportSource(new com.reva6000mp.web.WebServer.SupportSource() {
                public String supportedJson() throws Exception { throw new IllegalStateException("caméra occupée"); }
            });
            assertTrue(http(port, "GET", "/api/diag/supported", cookie, null).status == 503, "échec de la caméra -> 503");
        } finally {
            srv.stop();
        }
    }

    private static void testI18n() throws Exception {
        // Catalogue: every key in both languages, same placeholders, no empty text.
        for (java.util.Map.Entry<String, String[]> e : com.reva6000mp.web.I18n.all().entrySet()) {
            String[] v = e.getValue();
            assertTrue(v.length == 2 && !v[0].isEmpty() && !v[1].isEmpty(), "two texts for " + e.getKey());
            assertTrue(count(v[0], "%s") == count(v[1], "%s"), "same placeholders for " + e.getKey());
        }
        com.reva6000mp.web.I18n.Lang EN = com.reva6000mp.web.I18n.Lang.EN, FR = com.reva6000mp.web.I18n.Lang.FR;
        assertTrue(com.reva6000mp.web.I18n.fromRequest(null, null) == EN, "default EN");
        assertTrue(com.reva6000mp.web.I18n.fromRequest(null, "fr-CA,fr;q=0.9,en;q=0.8") == FR, "browser fr -> FR");
        assertTrue(com.reva6000mp.web.I18n.fromRequest(null, "de-DE,fr;q=0.5") == EN, "first language only");
        assertTrue(com.reva6000mp.web.I18n.fromRequest("a=1; reva_lang=en", "fr") == EN, "cookie wins");
        assertTrue(com.reva6000mp.web.I18n.fromRequest("reva_lang=xx", "fr") == FR, "bad cookie ignored");
        assertTrue(com.reva6000mp.web.I18n.Lang.fromLocale(java.util.Locale.CANADA_FRENCH) == FR, "locale fr_CA");
        assertTrue(com.reva6000mp.web.I18n.Lang.fromLocale(java.util.Locale.JAPAN) == EN, "locale ja -> EN");
        assertTrue(com.reva6000mp.web.I18n.t(FR, "login.locked", 30).equals("Trop d'essais. Réessaie dans 30 s."), "format FR");

        File card = tmpDir("i18ncard");
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("246810", null));
        int port = srv.start(0);
        try {
            Resp en = http(port, "GET", "/login", null, null);
            assertTrue(en.body.contains("lang=\"en\"") && en.body.contains("Enter the PIN"), "login EN by default");
            Resp fr = http(port, "GET", "/login", null, null, "fr-FR,fr;q=0.9");
            assertTrue(fr.body.contains("lang=\"fr\"") && fr.body.contains("Saisis le PIN"), "login FR from browser");
            String bad = rawHttp(port, "POST /login HTTP/1.1\r\nHost: x\r\nAccept-Language: fr\r\n"
                    + "Content-Type: application/x-www-form-urlencoded\r\nContent-Length: 10\r\nConnection: close\r\n\r\npin=000000");
            assertTrue(bad.startsWith("HTTP/1.1 401") && bad.contains("PIN incorrect."), "error in FR, got " + bad);
            // Switch: cookie set, redirect only to a known page.
            Resp sw = http(port, "GET", "/lang?l=fr&r=%2Fremote", null, null);
            assertTrue(sw.status == 303 && "/remote".equals(sw.location) && sw.setCookie.startsWith("reva_lang=fr"),
                    "switch -> cookie + /remote, got " + sw.status + " " + sw.location);
            Resp open = http(port, "GET", "/lang?l=en&r=https%3A%2F%2Fevil.example", null, null);
            assertTrue(open.status == 303 && "/".equals(open.location), "no open redirect");
            assertTrue(http(port, "GET", "/lang?l=de", null, null).status == 400, "unknown language -> 400");
            String cookie = loginCookie(port, "246810");
            Resp g = http(port, "GET", "/", cookie + "; reva_lang=fr", null, "en");
            assertTrue(g.body.contains("Aucune photo trouvée") && g.body.contains(">FR</b>"), "gallery FR by cookie");
            Resp g2 = http(port, "GET", "/", cookie, null);
            assertTrue(g2.body.contains("No photos found") && g2.body.contains(">EN</b>"), "gallery EN");
        } finally {
            srv.stop();
        }
    }

    private static int count(String s, String sub) {
        int n = 0;
        for (int i = s.indexOf(sub); i >= 0; i = s.indexOf(sub, i + 1)) n++;
        return n;
    }

    private static void testDiagLog() throws Exception {
        File card = tmpDir("diagcard");
        com.reva6000mp.web.DiagLog d = new com.reva6000mp.web.DiagLog(new File(card, "REVA/reva-log.txt"));
        d.info("caméra : ouverture");
        d.error("PLANTAGE", new IllegalStateException("boum"));
        String all = new String(d.tail(100000), "UTF-8");
        assertTrue(all.contains("I caméra : ouverture") && all.contains("IllegalStateException: boum"), "contenu : " + all);
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 2000; i++) big.append("x");
        for (int i = 0; i < 400; i++) d.info(big.toString());
        assertTrue(d.file().length() <= com.reva6000mp.web.DiagLog.MAX_BYTES + 4096, "taille bornée : " + d.file().length());

        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("864209", null));
        int port = srv.start(0);
        try {
            assertTrue(http(port, "GET", "/api/log", null, null).status == 401, "journal sans PIN -> 401");
            String cookie = loginCookie(port, "864209");
            assertTrue(http(port, "GET", "/api/log", cookie, null).status == 404, "sans journal branché -> 404");
            srv.setDiagLog(d);
            d.info("fin du test");
            Resp r = http(port, "GET", "/api/log", cookie, null);
            assertTrue(r.status == 200 && r.body.endsWith("I fin du test\n"), "journal lisible, eu " + r.status);
            assertTrue(http(port, "GET", "/files/REVA/reva-log.txt", cookie, null).status == 403, "jamais via /files");
        } finally {
            srv.stop();
        }
    }

    /** Requête HTTP brute (pour les en-têtes que HttpURLConnection filtre, comme Origin). */
    private static String rawHttp(int port, String request) throws Exception {
        java.net.Socket s = new java.net.Socket(java.net.Proxy.NO_PROXY);
        try {
            s.connect(new java.net.InetSocketAddress("127.0.0.1", port), 3000);
            s.setSoTimeout(3000);
            s.getOutputStream().write(request.getBytes("UTF-8"));
            s.getOutputStream().flush();
            return new String(MockFtp.readAll(s.getInputStream()), "UTF-8");
        } finally {
            s.close();
        }
    }

    /** Réponse HTTP minimale pour les tests. */
    static final class Resp {
        int status;
        String setCookie;
        String location;
        String disposition;
        String body;
        byte[] raw;
    }

    private static Resp http(int port, String method, String path, String cookie, String form) throws Exception {
        return http(port, method, path, cookie, form, null);
    }

    private static Resp http(int port, String method, String path, String cookie, String form, String acceptLang)
            throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                java.net.URI.create("http://127.0.0.1:" + port + path).toURL().openConnection(java.net.Proxy.NO_PROXY);
        c.setConnectTimeout(3000);
        c.setReadTimeout(3000);
        c.setInstanceFollowRedirects(false);
        c.setRequestMethod(method);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        if (acceptLang != null) c.setRequestProperty("Accept-Language", acceptLang);
        if (form != null) {
            byte[] b = form.getBytes("UTF-8");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setFixedLengthStreamingMode(b.length);
            c.getOutputStream().write(b);
        }
        try {
            Resp r = new Resp();
            r.status = c.getResponseCode();
            r.setCookie = c.getHeaderField("Set-Cookie");
            r.location = c.getHeaderField("Location");
            r.disposition = c.getHeaderField("Content-Disposition");
            java.io.InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
            r.raw = in == null ? new byte[0] : MockFtp.readAll(in);
            r.body = new String(r.raw, "UTF-8");
            return r;
        } finally {
            c.disconnect();
        }
    }

    /** POST /login ; renvoie « reva_session=… » si succès, sinon null. */
    private static String loginCookie(int port, String pin) throws Exception {
        Resp r = http(port, "POST", "/login", null, "pin=" + pin);
        if (r.status != 303 || r.setCookie == null) return null;
        return r.setCookie.split(";")[0];
    }

    private static void testAccessControl() throws Exception {
        final long[] now = { 0 };
        com.reva6000mp.web.AccessControl.Clock clock = new com.reva6000mp.web.AccessControl.Clock() {
            public long now() { return now[0]; }
        };
        com.reva6000mp.web.AccessControl ac = com.reva6000mp.web.AccessControl.withPin("1234", clock);
        assertTrue(ac.login("1234").token != null, "bon PIN -> jeton");
        assertTrue(ac.login(" 1234 ").token != null, "espaces tolérés");
        for (int i = 0; i < 4; i++) {
            com.reva6000mp.web.AccessControl.Login l = ac.login("0000");
            assertTrue(l.token == null && !l.locked, "échec " + (i + 1) + " non verrouillé");
        }
        com.reva6000mp.web.AccessControl.Login fifth = ac.login("0000");
        assertTrue(fifth.locked && fifth.retryAfterMs == 30000, "5e échec -> verrou 30 s (eu " + fifth.retryAfterMs + ")");
        assertTrue(ac.login("1234").locked, "même le bon PIN est refusé pendant le verrou");
        now[0] = 30001;
        com.reva6000mp.web.AccessControl.Login sixth = ac.login("9999");
        assertTrue(sixth.locked && sixth.retryAfterMs == 60000, "6e échec -> verrou doublé 60 s (eu " + sixth.retryAfterMs + ")");
        now[0] = 100000;
        assertTrue(ac.login("1234").token != null, "après le verrou, le bon PIN passe");
        assertTrue(!ac.login("0000").locked, "succès -> compteur remis à zéro");

        com.reva6000mp.web.AccessControl rnd = com.reva6000mp.web.AccessControl.withRandomPin();
        assertTrue(rnd.pin().matches("\\d{6}"), "PIN aléatoire à 6 chiffres (" + rnd.pin() + ")");
        boolean threw = false;
        try { com.reva6000mp.web.AccessControl.withPin("12a4", null); } catch (IllegalArgumentException e) { threw = true; }
        assertTrue(threw, "PIN non numérique refusé");
    }

    private static void testWebAuth() throws Exception {
        File card = tmpDir("authcard");
        writeFile(new File(card, "DCIM/100MSDCF/DSC00001.JPG"), "jpeg");
        com.reva6000mp.web.WebServer srv = new com.reva6000mp.web.WebServer(new StorageRoot(card), "test", null,
                com.reva6000mp.web.AccessControl.withPin("135790", null));
        int port = srv.start(0);
        try {
            String photo = "/files/DCIM/100MSDCF/DSC00001.JPG";
            assertTrue(http(port, "GET", photo, null, null).status == 401, "photo sans session -> 401");
            assertTrue(http(port, "GET", "/api/files", null, null).status == 401, "API sans session -> 401");
            Resp home = http(port, "GET", "/", null, null);
            assertTrue(home.status == 200 && home.body.contains("action=\"/login\""), "/ sans session -> formulaire PIN");
            assertTrue(!home.body.contains("DSC00001"), "le formulaire ne révèle aucun fichier");
            assertTrue(http(port, "POST", "/login", null, "pin=000000").status == 401, "mauvais PIN -> 401");
            assertTrue(http(port, "GET", photo, "reva_session=deadbeef", null).status == 401, "cookie forgé -> 401");
            String cookie = loginCookie(port, "135790");
            assertTrue(cookie != null && cookie.startsWith("reva_session="), "bon PIN -> cookie de session");
            assertTrue(http(port, "GET", photo, cookie, null).status == 200, "photo avec session -> 200");
            assertTrue(http(port, "GET", "/", cookie, null).body.contains("DSC00001"), "galerie avec session");
            Resp out = http(port, "GET", "/logout", cookie, null);
            assertTrue(out.status == 303, "déconnexion -> 303");
            assertTrue(http(port, "GET", photo, cookie, null).status == 401, "session fermée -> 401");
            assertTrue(http(port, "PUT", photo, cookie, null).status == 405, "autre méthode -> 405");
        } finally {
            srv.stop();
        }
    }

    private static void testSntpRejects() throws Exception {
        byte[] req = new byte[48];
        req[0] = 0x1B;
        Sntp.writeTimestamp(req, 40, 1800000000000L);
        // réponse valide de référence
        byte[] ok = new byte[48];
        ok[0] = 0x1C; ok[1] = 2;
        System.arraycopy(req, 40, ok, 24, 8);
        Sntp.writeTimestamp(ok, 32, 1800000000500L);
        Sntp.writeTimestamp(ok, 40, 1800000000500L);
        expectNtpReject(req, kod(ok), "KoD strate 0");
        byte[] zero = ok.clone();
        for (int i = 40; i < 48; i++) zero[i] = 0;
        expectNtpReject(req, zero, "transmit nul");
        byte[] wrongOrig = ok.clone();
        wrongOrig[24] ^= 0x55;
        expectNtpReject(req, wrongOrig, "originate faux");
        byte[] clientMode = ok.clone();
        clientMode[0] = 0x1B;
        expectNtpReject(req, clientMode, "mode client");
    }

    private static byte[] kod(byte[] ok) {
        byte[] k = ok.clone();
        k[1] = 0;
        return k;
    }

    private static void expectNtpReject(byte[] req, byte[] resp, String what) throws Exception {
        // Serveur factice qui renvoie exactement {@code resp}, tel quel.
        final DatagramSocket server = new DatagramSocket(0);
        final byte[] payload = resp;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    DatagramPacket in = new DatagramPacket(new byte[48], 48);
                    server.receive(in);
                    byte[] out = payload.clone();
                    server.send(new DatagramPacket(out, 48, in.getAddress(), in.getPort()));
                } catch (Exception ignored) {
                } finally {
                    server.close();
                }
            }
        });
        t.setDaemon(true);
        t.start();
        try {
            Sntp.request("127.0.0.1", server.getLocalPort(), 2000);
            throw new RuntimeException("assertion: réponse NTP acceptée à tort (" + what + ")");
        } catch (java.io.IOException expected) {
            // OK : rejetée
        }
    }

    private static void testSequencerNoDrift() throws Exception {
        // Horloge simulée : le sleeper ET chaque déclenchement font avancer le temps.
        final long[] now = { 0 };
        final java.util.List<Long> shotTimes = new java.util.ArrayList<Long>();
        Sequencer.Clock clock = new Sequencer.Clock() { public long now() { return now[0]; } };
        Sequencer.Sleeper sleeper = new Sequencer.Sleeper() {
            public void sleep(long ms) { now[0] += ms; }
        };
        Capture slow = new Capture() {
            public void open() {}
            public void takePicture() { shotTimes.add(now[0]); now[0] += 300; } // 300 ms de latence
            public void bulb(long ms) { shotTimes.add(now[0]); now[0] += ms + 2000; } // + attente callback
            public void focusShift(int s) {}
            public void close() {}
        };
        java.util.List<IntervalPlan.Phase> ph = new java.util.ArrayList<IntervalPlan.Phase>();
        ph.add(new IntervalPlan.Phase(FrameType.LIGHT, 10, 0.0, 2000));   // timelapse 2 s
        new Sequencer().run(new IntervalPlan(ph, 0, 0), slow, sleeper, clock, null);
        assertTrue(shotTimes.size() == 10, "10 images");
        for (int i = 0; i < 10; i++) {
            assertTrue(shotTimes.get(i) == i * 2000L,
                    "image " + i + " à t=" + (i * 2000) + " (eu " + shotTimes.get(i) + ") : pas de dérive");
        }
        // BULB : la latence de fin de pose ne décale pas la suite au-delà de la cadence.
        shotTimes.clear();
        now[0] = 0;
        java.util.List<IntervalPlan.Phase> astro = new java.util.ArrayList<IntervalPlan.Phase>();
        astro.add(new IntervalPlan.Phase(FrameType.LIGHT, 3, 30.0, 40000));
        new Sequencer().run(new IntervalPlan(astro, 0, 0), slow, sleeper, clock, null);
        assertTrue(shotTimes.get(1) == 40000L && shotTimes.get(2) == 80000L,
                "BULB à 0/40/80 s (eu " + shotTimes + ")");
    }

    // --------------------------------------------------------------- audio

    private static void testVuMeter() throws Exception {
        // Silence -> plancher.
        com.reva6000mp.audio.VuMeter.Levels sil = com.reva6000mp.audio.VuMeter.analyze(new short[1024], 1024);
        assertTrue(sil.peakDb == com.reva6000mp.audio.VuMeter.FLOOR_DB, "silence -> plancher");
        // Pleine échelle (carré ±32767) -> ~0 dBFS crête et RMS.
        short[] full = new short[1000];
        for (int i = 0; i < full.length; i++) full[i] = (short) (i % 2 == 0 ? 32767 : -32767);
        com.reva6000mp.audio.VuMeter.Levels lv = com.reva6000mp.audio.VuMeter.analyze(full, full.length);
        assertTrue(lv.peakDb > -0.1 && lv.peakDb <= 0.0, "crête ~0 dBFS (eu " + lv.peakDb + ")");
        assertTrue(lv.rmsDb > -0.2 && lv.rmsDb <= 0.0, "RMS ~0 dBFS pour un carré (eu " + lv.rmsDb + ")");
        // -6 dBFS environ à mi-amplitude.
        short[] half = new short[1000];
        for (int i = 0; i < half.length; i++) half[i] = (short) (i % 2 == 0 ? 16384 : -16384);
        double p = com.reva6000mp.audio.VuMeter.analyze(half, half.length).peakDb;
        assertTrue(Math.abs(p - (-6.02)) < 0.1, "mi-amplitude ~ -6 dBFS (eu " + p + ")");
        // Extraction de canal entrelacé.
        short[] inter = new short[] {10, 20, 30, 40};
        short[] left = com.reva6000mp.audio.VuMeter.extractChannel(inter, 0, 2);
        short[] right = com.reva6000mp.audio.VuMeter.extractChannel(inter, 1, 2);
        assertTrue(left[0] == 10 && left[1] == 30, "canal gauche");
        assertTrue(right[0] == 20 && right[1] == 40, "canal droit");
    }

    // ------------------------------------------------------------ ArwPreview

    private static void testArwPreview() throws Exception {
        // TIFF little-endian minimal : header + 1 IFD (JPEG_OFFSET/LENGTH) + JPEG embarqué 32x16.
        byte[] jpeg = new byte[] {
            (byte) 0xFF, (byte) 0xD8,                          // SOI
            (byte) 0xFF, (byte) 0xC0, 0x00, 0x0B, 0x08,        // SOF0, len 11, precision 8
            0x00, 0x10,                                        // height = 16
            0x00, 0x20,                                        // width = 32
            0x01, 0x01, 0x11, 0x00,                            // 1 composante
            (byte) 0xFF, (byte) 0xD9                           // EOI
        };
        int jpegOffset = 40, jpegLen = jpeg.length;            // 17
        byte[] tiff = new byte[jpegOffset + jpegLen];
        // header
        tiff[0] = 'I'; tiff[1] = 'I';
        le16(tiff, 2, 42);
        le32(tiff, 4, 8);                                      // IFD à l'offset 8
        // IFD : 2 entrées
        le16(tiff, 8, 2);
        ifdEntry(tiff, 10, 0x0201, 4, 1, jpegOffset);         // JPEGInterchangeFormat
        ifdEntry(tiff, 22, 0x0202, 4, 1, jpegLen);            // JPEGInterchangeFormatLength
        le32(tiff, 34, 0);                                     // next IFD = 0
        System.arraycopy(jpeg, 0, tiff, jpegOffset, jpegLen);

        File dir = tmpDir("arw");
        File f = new File(dir, "DSC09999.ARW");
        FileOutputStream fos = new FileOutputStream(f);
        try { fos.write(tiff); } finally { fos.close(); }

        ArwPreview.Previews pv = ArwPreview.locate(f);
        assertTrue(pv.large != null, "aperçu trouvé");
        assertTrue(pv.large.width == 32 && pv.large.height == 16,
                "dimensions 32x16 (eu " + pv.large.width + "x" + pv.large.height + ")");
        assertTrue(pv.large.offset == jpegOffset && pv.large.length == jpegLen, "offset/longueur du JPEG embarqué");

        // Un fichier non-TIFF -> aperçus vides, pas d'exception.
        File bad = new File(dir, "bad.ARW");
        FileOutputStream b2 = new FileOutputStream(bad);
        try { b2.write(new byte[] {1, 2, 3, 4}); } finally { b2.close(); }
        ArwPreview.Previews empty = ArwPreview.locate(bad);
        assertTrue(empty.large == null && empty.small == null, "non-TIFF = vide");
    }

    private static void le16(byte[] b, int o, int v) {
        b[o] = (byte) (v & 0xff); b[o + 1] = (byte) ((v >> 8) & 0xff);
    }

    private static void le32(byte[] b, int o, long v) {
        b[o] = (byte) (v & 0xff); b[o + 1] = (byte) ((v >> 8) & 0xff);
        b[o + 2] = (byte) ((v >> 16) & 0xff); b[o + 3] = (byte) ((v >> 24) & 0xff);
    }

    private static void ifdEntry(byte[] b, int o, int tag, int type, int count, int value) {
        le16(b, o, tag); le16(b, o + 2, type); le32(b, o + 4, count); le32(b, o + 8, value);
    }

    // --------------------------------------------------- serveur FTP factice

    /** Serveur FTP passif minimal pour les tests : un client à la fois. */
    static final class MockFtp {
        private ServerSocket control;
        private Thread thread;
        private final Map<String, byte[]> files = new HashMap<String, byte[]>();
        private volatile boolean running;

        void start() throws IOException {
            control = new ServerSocket(0);
            running = true;
            thread = new Thread(new Runnable() { public void run() { serveLoop(); } }, "mock-ftp");
            thread.setDaemon(true);
            thread.start();
        }

        int port() { return control.getLocalPort(); }
        synchronized Map<String, byte[]> stored() { return new HashMap<String, byte[]>(files); }

        void stop() {
            running = false;
            try { if (control != null) control.close(); } catch (IOException ignored) {}
        }

        private void serveLoop() {
            while (running) {
                Socket s = null;
                try {
                    s = control.accept();
                    handle(s);
                } catch (IOException e) {
                    // control fermé à l'arrêt
                } finally {
                    try { if (s != null) s.close(); } catch (IOException ignored) {}
                }
            }
        }

        private void handle(Socket s) throws IOException {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), "ISO-8859-1"));
            OutputStream rawOut = s.getOutputStream();
            reply(rawOut, "220 mock ready");
            String cwd = "";
            String rnfr = null;
            ServerSocket passive = null;
            String line;
            while ((line = in.readLine()) != null) {
                String cmd = line;
                String arg = "";
                int sp = line.indexOf(' ');
                if (sp >= 0) { cmd = line.substring(0, sp); arg = line.substring(sp + 1); }
                cmd = cmd.toUpperCase();
                if (cmd.equals("USER")) { reply(rawOut, "331 need pass"); }
                else if (cmd.equals("PASS")) { reply(rawOut, "230 ok"); }
                else if (cmd.equals("TYPE")) { reply(rawOut, "200 ok"); }
                else if (cmd.equals("CWD")) { cwd = applyCwd(cwd, arg); reply(rawOut, "250 ok"); }
                else if (cmd.equals("MKD")) { reply(rawOut, "257 \"" + arg + "\" created"); }
                else if (cmd.equals("DELE")) { files.remove(join(cwd, arg)); reply(rawOut, "250 ok"); }
                else if (cmd.equals("RNFR")) { rnfr = join(cwd, arg); reply(rawOut, "350 ok"); }
                else if (cmd.equals("RNTO")) {
                    byte[] data = files.remove(rnfr);
                    if (data != null) files.put(join(cwd, arg), data);
                    reply(rawOut, "250 ok");
                }
                else if (cmd.equals("PASV")) {
                    passive = new ServerSocket(0);
                    int p = passive.getLocalPort();
                    reply(rawOut, "227 Entering Passive Mode (127,0,0,1," + (p >> 8) + "," + (p & 0xff) + ")");
                }
                else if (cmd.equals("STOR")) {
                    reply(rawOut, "150 ok");
                    Socket d = passive.accept();
                    byte[] data = readAll(d.getInputStream());
                    d.close();
                    passive.close();
                    passive = null;
                    synchronized (this) { files.put(join(cwd, arg), data); }
                    reply(rawOut, "226 done");
                }
                else if (cmd.equals("QUIT")) { reply(rawOut, "221 bye"); break; }
                else { reply(rawOut, "502 not implemented"); }
            }
        }

        private static String applyCwd(String cwd, String arg) {
            if (arg.startsWith("/")) {
                String a = arg.substring(1);
                return stripSlashes(a);
            }
            return cwd.length() == 0 ? arg : cwd + "/" + arg;
        }

        private static String stripSlashes(String s) {
            while (s.startsWith("/")) s = s.substring(1);
            while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
            return s;
        }

        private static String join(String a, String b) {
            return a.length() == 0 ? b : a + "/" + b;
        }

        private static void reply(OutputStream out, String msg) throws IOException {
            out.write((msg + "\r\n").getBytes("ISO-8859-1"));
            out.flush();
        }

        private static byte[] readAll(InputStream in) throws IOException {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        }
    }

    // ---------------------------------------------------------------- outils

    private interface T { void go() throws Exception; }

    private static void run(String name, T t) {
        try {
            t.go();
            System.out.println("  OK   " + name);
        } catch (Throwable e) {
            failures++;
            System.out.println("  FAIL " + name + " : " + e);
        }
    }

    private static void assertTrue(boolean c, String msg) {
        if (!c) throw new RuntimeException("assertion: " + msg);
    }

    private static File tmpDir(String prefix) throws IOException {
        File d = File.createTempFile("reva-" + prefix, "");
        if (!d.delete() || !d.mkdirs()) throw new IOException("cannot make temp dir");
        d.deleteOnExit();
        return d;
    }

    private static void writeFile(File f, String content) throws IOException {
        f.getParentFile().mkdirs();
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(content.getBytes("UTF-8"));
        } finally {
            fos.close();
        }
    }
}
