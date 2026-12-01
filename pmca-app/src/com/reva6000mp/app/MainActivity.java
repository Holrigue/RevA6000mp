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
import android.os.Bundle;
import android.os.Environment;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.TextView;

import com.reva6000mp.sync.FtpClient;
import com.reva6000mp.sync.NasSync;
import com.reva6000mp.sync.Sntp;
import com.reva6000mp.sync.SyncConfig;
import com.reva6000mp.sync.UploadState;
import com.reva6000mp.web.NetUtil;
import com.reva6000mp.web.StorageRoot;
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

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        text = new TextView(this);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(18);
        text.setPadding(24, 24, 24, 24);
        setContentView(text);
        startServer();
    }

    private void startServer() {
        try {
            File dir = resolveCardRoot();
            StorageRoot root = new StorageRoot(dir);
            server = new WebServer(root, "Sony A6000", new WebServer.Logger() {
                public void info(String m) { Log.i(TAG, m); }
                public void error(String m, Throwable t) { Log.e(TAG, m, t); }
            });
            int port = server.start(PORT);
            show(buildUrls(port, dir));
            maybeStartSync(root, dir);
        } catch (Throwable t) {
            Log.e(TAG, "cannot start web server", t);
            show("Erreur au démarrage du serveur :\n" + t);
        }
    }

    /** Sync opt-in : ne fait rien sans REVA/sync.conf. 'auto=true' lance le transfert au démarrage. */
    private void maybeStartSync(final StorageRoot root, File dir) {
        File conf = new File(dir, "REVA/sync.conf");
        if (!conf.isFile()) return;
        final SyncConfig cfg;
        try {
            cfg = SyncConfig.fromFile(conf);
        } catch (Throwable t) {
            Log.e(TAG, "sync.conf illisible", t);
            return;
        }
        if (!cfg.auto) {
            appendLine("\nSync configurée (auto=false) : transfert manuel non encore câblé.");
            return;
        }
        final File stateFile = new File(dir, "REVA/sync.state");
        Thread worker = new Thread(new Runnable() {
            public void run() { runSync(root, cfg, stateFile); }
        }, "reva-sync");
        worker.setDaemon(true);
        worker.start();
    }

    private void runSync(StorageRoot root, SyncConfig cfg, File stateFile) {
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
            sb.append("(Wi-Fi non connecté — active le Wi-Fi/point d'accès du boîtier)\n");
        } else {
            sb.append("Ouvre dans un navigateur :\n");
            for (int i = 0; i < ips.size(); i++) {
                sb.append("http://").append(ips.get(i)).append(':').append(port).append("/\n");
            }
        }
        if (server != null && server.accessControl().enabled()) {
            // Seul quelqu'un qui voit cet écran peut ouvrir la galerie.
            sb.append("\nPIN d'accès : ").append(server.accessControl().pin()).append('\n');
        }
        sb.append("\nDossier servi : ").append(dir.getPath());
        sb.append("\n\n[MENU] pour quitter");
        return sb.toString();
    }

    private final StringBuilder screen = new StringBuilder();

    private void show(final String msg) {
        synchronized (screen) {
            screen.setLength(0);
            screen.append(msg);
        }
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
        synchronized (screen) { msg = screen.toString(); }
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
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        NasSync sync = activeSync;
        if (sync != null) sync.cancel();   // la sync ne continue pas en fond sans UI
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }
}
