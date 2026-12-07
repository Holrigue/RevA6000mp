/*
 * RevA6000mp — application PMCA (Phase 1.3). GPLv3. Voir LICENSE.
 *
 * Glue Android : démarre le serveur web embarqué et affiche l'URL à ouvrir
 * depuis un navigateur sur le même réseau Wi-Fi que le boîtier.
 *
 * NOTE : ce fichier dépend d'android.* et ne se compile donc PAS dans le
 * conteneur de dev (pas de SDK) ; il est bâti par pmca-app/build.sh sur une
 * machine équipée du SDK/NDK. Le cœur (package com.reva6000mp.web) est, lui,
 * du Java pur testé hors boîtier.
 */
package com.reva6000mp.app;

import java.io.File;
import java.util.List;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.reva6000mp.photo.RemoteJobs;

import com.reva6000mp.sync.FtpClient;
import com.reva6000mp.sync.NasSync;
import com.reva6000mp.sync.Sntp;
import com.reva6000mp.sync.SyncConfig;
import com.reva6000mp.sync.UploadState;
import com.reva6000mp.web.NetUtil;
import com.reva6000mp.web.StorageRoot;
import com.reva6000mp.web.DiagLog;
import com.reva6000mp.diag.SupportProbe;
import com.reva6000mp.web.WebServer;

public class MainActivity extends Activity {
    private static final String TAG = "RevA6000mp";
    /** Montage FUSE de la carte sur ces boîtiers Sony (libInfraFuFsys). */
    private static final String SONY_CARD = "/mnt/sdcard";
    private static final int PORT = 8080;

    private WebServer server;
    private TextView text;
    /** Sync en cours (annulée à la fermeture de l'app). */
    private volatile NasSync activeSync;
    /** Télécommande web : déclenchement, intervallomètre, focus stacking, bracketing. */
    private CameraExCapture cameraGlue;
    private RemoteJobs remote;
    /** Le boîtier ne reste pas connecté à l'AP enregistré : l'app doit allumer le Wi-Fi elle-même. */
    private WifiManager wifi;
    /** Vrai si c'est l'app qui a allumé le Wi-Fi (on l'éteint alors à la sortie). */
    private boolean wifiTurnedOnByUs;
    private final Handler handler = new Handler();
    private File servedDir;
    private int servedPort;
    private String lastIps = "";
    /** Rafraîchit l'écran quand le boîtier obtient (ou perd) une adresse IP. */
    private int noIpTicks;
    private volatile DiagLog diag;

    @Override
    protected void onPause() {
        super.onPause();
        if (diag != null) diag.info("activité en pause" + (isFinishing() ? " (fin)" : " (le système reprend la main ?)"));
    }

    /** Tout plantage non rattrapé est écrit dans le journal de la carte avant la fin du processus. */
    private void installCrashLog(final DiagLog d) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try { d.error("PLANTAGE dans le fil " + t.getName(), e); } catch (Throwable ignored) { }
                if (previous != null) previous.uncaughtException(t, e);
                else System.exit(1);
            }
        });
    }

    private String appVersion() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "?";
        }
    }

    /**
     * Garde-fou : si le thread UI ne traite plus rien pendant 45 s (vu dans a6000-qemu après un
     * déclenchement : la touche MENU ne passait plus), l'app se termine d'elle-même pour rendre le
     * boîtier, comme une sortie par MENU. Le serveur web s'arrête avec elle.
     */
    private static final long UI_STALL_MS = 45000;
    private volatile long uiAliveAt = android.os.SystemClock.elapsedRealtime();
    private volatile boolean watchdogOn = true;
    private final Runnable uiHeartbeat = new Runnable() {
        public void run() {
            uiAliveAt = android.os.SystemClock.elapsedRealtime();
            handler.postDelayed(this, 2000);
        }
    };

    private void startUiWatchdog() {
        handler.post(uiHeartbeat);
        Thread wd = new Thread(new Runnable() {
            public void run() {
                Log.i(TAG, "garde-fou UI actif (" + (UI_STALL_MS / 1000) + " s)");
                while (watchdogOn) {
                    try { Thread.sleep(5000); } catch (InterruptedException e) { return; }
                    // Horloge monotone : insensible aux changements d'heure du boîtier.
                    long stalled = android.os.SystemClock.elapsedRealtime() - uiAliveAt;
                    if (watchdogOn && stalled > 10000) {
                        Log.w(TAG, "thread UI sans réponse depuis " + (stalled / 1000) + " s");
                    }
                    if (watchdogOn && stalled > UI_STALL_MS) {
                        Log.e(TAG, "thread UI bloqué depuis " + (stalled / 1000) + " s : fin de l'app");
                        if (diag != null) diag.line("E", "thread UI bloqué depuis " + (stalled / 1000) + " s : fin de l'app");
                        setAutoPowerOff(true);                  // asynchrone, ne bloque pas
                        try { Thread.sleep(1500); } catch (InterruptedException ignored) { }
                        android.os.Process.killProcess(android.os.Process.myPid());
                    }
                }
            }
        }, "reva-ui-watchdog");
        wd.setDaemon(true);
        wd.start();
    }
    private final Runnable ipWatcher = new Runnable() {
        public void run() {
            List<String> list = NetUtil.ipv4Addresses();
            String ips = String.valueOf(list);
            if (!ips.equals(lastIps) && server != null) {
                lastIps = ips;
                showHeader(buildUrls(servedPort, servedDir));
            }
            // Wi-Fi sans adresse depuis 30 s (ex. après une série) : on redemande la connexion.
            if (list.isEmpty()) {
                if (++noIpTicks % 15 == 0) reconnectWifi();
            } else {
                noIpTicks = 0;
            }
            handler.postDelayed(this, 2000);
        }
    };

    // Annonces au framework Sony, comme recipe-lab (TransferMode) : l'activité au premier plan
    // avant d'utiliser le Wi-Fi, et l'extinction automatique coupée pendant une série.
    private static final String ACTION_APO = "com.android.server.DAConnectionManagerService.apo";
    private static final String ACTION_APP_INFO = "com.android.server.DAConnectionManagerService.AppInfoReceive";

    private void notifyAppInfo() {
        try {
            Intent i = new Intent(ACTION_APP_INFO);
            i.putExtra("package_name", getComponentName().getPackageName());
            i.putExtra("class_name", getComponentName().getClassName());
            sendBroadcast(i);
        } catch (Throwable t) {
            Log.e(TAG, "app info", t);
        }
    }

    /** Asynchrone : un appel système bloqué ne doit jamais bloquer une série ni le garde-fou. */
    private void setAutoPowerOff(final boolean enable) {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    Intent i = new Intent(ACTION_APO);
                    i.putExtra("apo_info", enable ? "APO/NORMAL" : "APO/NO");
                    sendBroadcast(i);
                } catch (Throwable t) {
                    Log.e(TAG, "apo", t);
                }
            }
        }, "reva-apo");
        t.setDaemon(true);
        t.start();
    }

    /** Hors du thread UI : un appel au service Wi-Fi peut bloquer (et figer l'écran et MENU). */
    private void reconnectWifi() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    if (wifi != null && wifi.getWifiState() == WifiManager.WIFI_STATE_ENABLED) {
                        Log.i(TAG, "wifi sans adresse : reconnect " + wifi.reconnect());
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "wifi reconnect", t);
                }
            }
        }, "reva-wifi-reconnect");
        t.setDaemon(true);
        t.start();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        text = new TextView(this);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(18);
        text.setPadding(24, 24, 24, 24);
        // Comme RemoteShutter (a6000-fw-decomp, testé sur A6000) : une SurfaceView de 1 px à côté
        // du texte ; le déclenchement à distance se fait sans afficher de preview.
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(text, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, 0, 1f));
        layout.addView(new SurfaceView(this), new LinearLayout.LayoutParams(1, 1));
        setContentView(layout);
        enableWifi();
        startServer();
        startUiWatchdog();
    }

    /** Allume le Wi-Fi station : le boîtier se reconnecte alors à l'AP enregistré (MENU -> Sans fil). */
    private void enableWifi() {
        // Plus d'AppInfoReceive : RemoteShutter, qui enregistre ses photos sur A6000, n'en envoie
        // jamais, et le boîtier redémarre après nos prises (2026-12-03). Bissection en cours.
        try {
            wifi = (WifiManager) getSystemService(Context.WIFI_SERVICE);
            if (wifi == null) return;
            int st = wifi.getWifiState();
            if (st != WifiManager.WIFI_STATE_ENABLED && st != WifiManager.WIFI_STATE_ENABLING) {
                wifiTurnedOnByUs = wifi.setWifiEnabled(true);
                Log.i(TAG, "wifi on: " + wifiTurnedOnByUs + " state " + wifi.getWifiState());
            }
        } catch (Throwable t) {
            Log.e(TAG, "wifi on", t);
        }
    }

    private void startServer() {
        try {
            File dir = resolveCardRoot();
            StorageRoot root = new StorageRoot(dir);
            // Journal sur la carte (REVA/ n'est jamais servi par /files) ; lisible via /api/log.
            final DiagLog d = new DiagLog(new File(dir, "REVA/reva-log.txt"));
            diag = d;
            installCrashLog(d);
            d.info("=== démarrage RevA6000mp " + appVersion() + " (Android " + android.os.Build.VERSION.RELEASE
                    + ", " + android.os.Build.MODEL + ")");
            server = new WebServer(root, "Sony A6000", new WebServer.Logger() {
                public void info(String m) { Log.i(TAG, m); d.info(m); }
                public void error(String m, Throwable t) { Log.e(TAG, m, t); d.error(m, t); }
            });
            server.setDiagLog(d);
            cameraGlue = new CameraExCapture(new CameraExCapture.SessionListener() {
                // Extinction auto coupée pendant une série, rétablie à la fin (accord utilisateur,
                // 2026-12-03) : sinon l'A6000 s'éteint ~1 min après le début d'une longue série.
                // Le redémarrage vu le 2026-12-03 venait de la qualité RAW seul, pas de cette annonce.
                // AppInfoReceive reste retiré (RemoteShutter n'en envoie pas). À valider sur boîtier.
                public void onSessionStart() {
                    if (d != null) d.info("extinction auto : coupée (série en cours)");
                    setAutoPowerOff(false);
                }
                public void onSessionEnd() {
                    if (d != null) d.info("extinction auto : rétablie");
                    setAutoPowerOff(true);
                    handler.post(new Runnable() { public void run() { noIpTicks = 14; } });   // vérif Wi-Fi rapide
                }
            }, d);
            cameraGlue.probe();                  // CameraEx chargé hors du thread UI, avec délai
            remote = new RemoteJobs(cameraGlue);
            server.setRemote(remote);
            // Inventaire des réglages acceptés (lecture seule), copie sur la carte : REVA/SUPnnnnn.JSN, à côté du
            // journal. La carte passe par le FUSE Sony « FuFsys », qui n'accepte que des noms 8.3 (mesuré dans
            // l'émulateur le 2026-12-07) : voir SupportProbe.copyName.
            final File reva = d.file().getParentFile();
            server.setSupportSource(new WebServer.SupportSource() {
                public String supportedJson() throws Exception {
                    String j = cameraGlue.supportedJson();
                    File f = new File(reva, SupportProbe.copyName(reva == null ? null : reva.list()));
                    try {
                        byte[] b = j.getBytes("UTF-8");
                        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                        try { o.write(b); } finally { o.close(); }
                        d.info("inventaire : copie sur la carte " + f.getName() + " (" + b.length + " o écrits, "
                                + f.length() + " o relus)");
                    } catch (Throwable t) {
                        d.error("inventaire : copie sur la carte impossible (" + f + ", dossier existant : "
                                + (reva != null && reva.isDirectory()) + ")", t);
                    }
                    return j;
                }
            });
            int port = server.start(PORT);
            servedPort = port;
            servedDir = dir;
            lastIps = String.valueOf(NetUtil.ipv4Addresses());
            showHeader(buildUrls(port, dir));
            handler.postDelayed(ipWatcher, 2000);
            maybeStartSync(root, dir);
        } catch (java.net.BindException be) {
            Log.e(TAG, "port " + PORT + " busy", be);
            showHeader("Le port " + PORT + " est déjà utilisé :\nune autre instance de RevA6000mp tourne"
                    + " sans doute.\nÉteins puis rallume le boîtier, et relance l'app depuis le menu."
                    + "\n\n[MENU] pour quitter");
        } catch (Throwable t) {
            Log.e(TAG, "cannot start web server", t);
            showHeader("Erreur au démarrage du serveur :\n" + t);
        }
    }

    /** Sync opt-in : ne fait rien sans REVA/SYNC.CFG (nom 8.3 : la carte FuFsys refuse les noms longs). 'auto=true' lance le transfert au démarrage. */
    private void maybeStartSync(final StorageRoot root, File dir) {
        File conf = new File(dir, "REVA/SYNC.CFG");
        if (!conf.isFile()) return;
        final SyncConfig cfg;
        try {
            cfg = SyncConfig.fromFile(conf);
        } catch (Throwable t) {
            Log.e(TAG, "SYNC.CFG illisible", t);
            return;
        }
        if (!cfg.auto) {
            appendLine("\nSync configurée (auto=false) : transfert manuel non encore câblé.");
            return;
        }
        final File stateFile = new File(dir, "REVA/SYNC.STA");
        Thread worker = new Thread(new Runnable() {
            public void run() { runSync(root, cfg, stateFile); }
        }, "reva-sync");
        worker.setDaemon(true);
        worker.start();
    }

    private void runSync(StorageRoot root, SyncConfig cfg, File stateFile) {
        // Le Wi-Fi vient d'être allumé : attendre une adresse IP (60 s max) avant NTP/FTP.
        for (int i = 0; i < 60 && NetUtil.ipv4Addresses().isEmpty() && !isFinishing(); i++) {
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
        if (cfg.hasNtp()) {
            try {
                Sntp.TimeResult tr = Sntp.request(cfg.ntpServer, 5000);
                Log.i(TAG, "NTP " + cfg.ntpServer + " offset=" + tr.offsetMillis + "ms stratum=" + tr.stratum);
                appendLine("\nNTP : décalage horloge " + tr.offsetMillis + " ms."
                        + " (réglage de l'heure boîtier : voir docs — nécessite root/Scalar)");
                // TODO: régler l'horloge du boîtier (root 'date' ou API Scalar). Non destructif tant que non câblé.
            } catch (Throwable t) {
                Log.e(TAG, "NTP échec", t);
                appendLine("\nNTP indisponible (" + cfg.ntpServer + ").");
            }
        }
        if (cfg.hasFtp()) {
            appendLine("\nSync FTP vers " + cfg.ftpHost + "…");
            NasSync sync = new NasSync(root, new UploadState(stateFile));
            activeSync = sync;
            FtpClient client = new FtpClient(cfg.ftpHost, cfg.ftpPort, cfg.ftpUser, cfg.ftpPass,
                    cfg.remoteDir, 10000, 30000);
            try {
                NasSync.Result r = sync.run(client, new NasSync.Listener() {
                    public void onFile(String rel, int i, int total) { appendLine("  " + i + "/" + total + " " + rel); }
                    public void onError(String rel, Throwable t) { Log.e(TAG, "upload " + rel, t); }
                });
                appendLine("\nSync terminée : " + r);
            } catch (Throwable t) {
                Log.e(TAG, "sync FTP échec", t);
                appendLine("\nSync FTP échouée : " + t);
            }
        }
    }

    /** Carte Sony si présente, sinon le stockage externe Android. */
    private File resolveCardRoot() {
        File sony = new File(SONY_CARD);
        if (sony.isDirectory()) return sony;
        File ext = Environment.getExternalStorageDirectory();
        return ext != null ? ext : sony;
    }

    private String buildUrls(int port, File dir) {
        StringBuilder sb = new StringBuilder();
        sb.append("RevA6000mp — serveur web actif\n\n");
        List<String> ips = NetUtil.ipv4Addresses();
        if (ips.isEmpty()) {
            sb.append("Wi-Fi : connexion en cours…\n(si rien ne vient : enregistre ton point d'accès\n"
                    + "dans MENU -> Sans fil -> Réglage point d'accès)\n");
        } else {
            sb.append("Ouvre dans un navigateur :\n");
            for (int i = 0; i < ips.size(); i++) {
                sb.append("http://").append(ips.get(i)).append(':').append(port).append("/\n");
            }
            sb.append("Télécommande : http://").append(ips.get(0)).append(':').append(port).append("/remote\n");
        }
        if (server != null && server.accessControl().enabled()) {
            // Seul quelqu'un qui voit cet écran peut ouvrir la galerie.
            sb.append("\nPIN d'accès : ").append(server.accessControl().pin()).append('\n');
        }
        sb.append("\nDossier servi : ").append(dir.getPath());
        sb.append("\n\n[OK] une photo   [MENU] pour quitter");
        return sb.toString();
    }

    /** Écran = en-tête (URL, PIN ; remplacé quand l'IP change) + journal (sync, ajouté). */
    private final StringBuilder screen = new StringBuilder();
    private String header = "";

    private void showHeader(final String msg) {
        synchronized (screen) { header = msg; }
        render();
    }

    private void appendLine(String line) {
        synchronized (screen) {
            screen.append(line);
        }
        render();
    }

    private void render() {
        final String msg;
        synchronized (screen) { msg = header + screen.toString(); }
        runOnUiThread(new Runnable() {
            public void run() { if (text != null) text.setText(msg); }
        });
    }

    /** Le bouton MENU quitte l'app, comme annoncé à l'écran. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            finish();
            return true;
        }
        // Touche OK / centre : une photo, sans navigateur (test de bissection du redémarrage :
        // déclencher sans aucune requête web pendant la prise, comme le bouton SHUTTER de RemoteShutter).
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                && event.getRepeatCount() == 0 && remote != null) {
            try {
                if (diag != null) diag.info("photo demandée par la touche OK");
                remote.startShot();
                appendLine("\n[OK] photo demandée…");
            } catch (Throwable t) {
                appendLine("\n[OK] refusé : " + t.getMessage());
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (diag != null) diag.info("sortie de l'app (onDestroy" + (isFinishing() ? ", finish" : ", par le système") + ")");
        watchdogOn = false;
        handler.removeCallbacks(uiHeartbeat);
        handler.removeCallbacks(ipWatcher);
        if (remote != null) remote.stop();   // série interrompue entre deux images
        if (cameraGlue != null) cameraGlue.shutdown();
        setAutoPowerOff(true);
        NasSync sync = activeSync;
        if (sync != null) sync.cancel();   // la sync ne continue pas en fond sans UI
        if (server != null) {
            server.stop();
            server = null;
        }
        if (wifiTurnedOnByUs && wifi != null) {
            try { wifi.setWifiEnabled(false); } catch (Throwable t) { Log.e(TAG, "wifi off", t); }
        }
        super.onDestroy();
        // Comme RemoteShutter (testé sur A6000) : terminer le processus libère pour de bon le port
        // 8080 et la caméra, sinon un thread restant peut bloquer la prochaine ouverture de l'app.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
