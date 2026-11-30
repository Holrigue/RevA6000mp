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
import android.widget.TextView;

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
        } catch (Throwable t) {
            Log.e(TAG, "cannot start web server", t);
            show("Erreur au démarrage du serveur :\n" + t);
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
        sb.append("\nDossier servi : ").append(dir.getPath());
        sb.append("\n\n[MENU] pour quitter");
        return sb.toString();
    }

    private void show(final String msg) {
        runOnUiThread(new Runnable() {
            public void run() { if (text != null) text.setText(msg); }
        });
    }

    @Override
    protected void onDestroy() {
        if (server != null) {
            server.stop();
            server = null;
        }
        super.onDestroy();
    }
}
