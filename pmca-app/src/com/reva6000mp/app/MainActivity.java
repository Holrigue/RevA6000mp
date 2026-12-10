/*
 * RevA6000mp — PMCA application (Phase 1.3). GPLv3. See LICENSE.
 *
 * Android glue: starts the embedded web server and shows the URL to open from
 * a browser on the same Wi-Fi network as the camera.
 *
 * NOTE: this file depends on android.* and so does NOT compile in the dev
 * container (no SDK); it is built by pmca-app/build.sh on a machine with the
 * SDK/NDK. The core (package com.reva6000mp.web) is pure Java, tested
 * off-camera.
 */
package com.reva6000mp.app;

import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.reva6000mp.menu.Catalog;
import com.reva6000mp.menu.FnState;
import com.reva6000mp.menu.MenuState;
import com.reva6000mp.menu.MenuText;
import com.reva6000mp.menu.Setting;
import com.reva6000mp.menu.SettingIO;
import com.reva6000mp.photo.RemoteJobs;

import com.reva6000mp.sync.FtpClient;
import com.reva6000mp.sync.NasSync;
import com.reva6000mp.sync.Sntp;
import com.reva6000mp.sync.SyncConfig;
import com.reva6000mp.sync.UploadState;
import com.reva6000mp.web.I18n;
import com.reva6000mp.web.NetUtil;
import com.reva6000mp.web.StorageRoot;
import com.reva6000mp.web.DiagLog;
import com.reva6000mp.diag.SupportProbe;
import com.reva6000mp.web.WebServer;

public class MainActivity extends Activity {
    private static final String TAG = "RevA6000mp";
    /** Camera-screen language: follows the system (camera menu) language, English otherwise. */
    private final I18n.Lang lang = I18n.Lang.fromLocale(java.util.Locale.getDefault());
    /** FUSE mount of the card on these Sony bodies (libInfraFuFsys). */
    private static final String SONY_CARD = "/mnt/sdcard";
    private static final int PORT = 8080;

    private WebServer server;
    private TextView text;
    /** Running sync (cancelled when the app closes). */
    private volatile NasSync activeSync;
    /** Web remote: shutter, intervalometer, focus stacking, bracketing. */
    private CameraExCapture cameraGlue;
    private RemoteJobs remote;
    /** The camera does not stay connected to the saved AP: the app must turn Wi-Fi on itself. */
    private WifiManager wifi;
    /** True if the app turned Wi-Fi on (it is then turned off on exit). */
    private boolean wifiTurnedOnByUs;
    private final Handler handler = new Handler();
    private File servedDir;
    private int servedPort;
    private String lastIps = "";
    /** Refreshes the screen when the camera gets (or loses) an IP address. */
    private int noIpTicks;
    private volatile DiagLog diag;

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        updateLiveView();        // the camera is handed back to the system while the app is paused
        if (diag != null) diag.info("activity paused" + (isFinishing() ? " (finishing)" : " (system taking over?)"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumedAt = android.os.SystemClock.uptimeMillis();
        resumed = true;
        updateLiveView();
    }

    private SurfaceHolder liveHolder;
    private SurfaceView liveSurface;
    private boolean surfaceReady, resumed;
    /** When the app came to the front (uptime ms): a key pressed before that was meant for the Sony screen. */
    private long resumedAt;

    /** Live view wanted while the app is in front and its surface exists (UI thread). */
    private void updateLiveView() {
        if (cameraGlue != null) cameraGlue.setLiveView(resumed && surfaceReady ? liveHolder : null);
    }

    /** Any uncaught crash is written to the card log before the process ends. */
    private void installCrashLog(final DiagLog d) {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                try { d.error("CRASH in thread " + t.getName(), e); } catch (Throwable ignored) { }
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
     * Watchdog: if the UI thread processes nothing for 45 s (seen in a6000-qemu after a shot: the
     * MENU key no longer got through), the app ends by itself to hand the camera back, like an
     * exit through MENU. The web server stops with it.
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
                    // Monotonic clock: unaffected by changes to the camera's time.
                    long stalled = android.os.SystemClock.elapsedRealtime() - uiAliveAt;
                    if (watchdogOn && stalled > 10000) {
                        Log.w(TAG, "UI thread unresponsive for " + (stalled / 1000) + " s");
                    }
                    if (watchdogOn && stalled > UI_STALL_MS) {
                        Log.e(TAG, "UI thread stuck for " + (stalled / 1000) + " s: ending the app");
                        if (diag != null) diag.line("E", "UI thread stuck for " + (stalled / 1000) + " s: ending the app");
                        setAutoPowerOff(true);                  // asynchronous, does not block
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
            // Wi-Fi without an address for 30 s (e.g. after a series): ask to connect again.
            if (list.isEmpty()) {
                if (++noIpTicks % 15 == 0) reconnectWifi();
            } else {
                noIpTicks = 0;
            }
            handler.postDelayed(this, 2000);
        }
    };

    // Announcements to the Sony framework, like recipe-lab (TransferMode): the activity in the
    // foreground before using Wi-Fi, and auto power-off disabled during a series.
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

    /** Asynchronous: a stuck system call must never block a series or the watchdog. */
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

    /** Off the UI thread: a call to the Wi-Fi service can block (and freeze the screen and MENU). */
    private void reconnectWifi() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    if (wifi != null && wifi.getWifiState() == WifiManager.WIFI_STATE_ENABLED) {
                        Log.i(TAG, "wifi without address: reconnect " + wifi.reconnect());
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
        // SD-card mods (docs/mod-loader.md): marks the app open so the re-sent boot event is ignored, and runs the
        // loader once if no boot run happened in this process. Background thread; no-op without REVA/MODS.
        ModBootReceiver.appOpened(this);
        text = new TextView(this);
        text.setGravity(Gravity.CENTER);
        text.setTextSize(18);
        text.setPadding(24, 24, 24, 24);
        // Readable over the live view: a shadow, and the image dimmed behind the text.
        text.setShadowLayer(3f, 0f, 0f, 0xFF000000);
        text.setBackgroundColor(0x66000000);
        // Live view (2026-12-08): a full-screen SurfaceView behind everything. Remote shots still run on a
        // fresh camera without preview, as RemoteShutter (CameraExCapture stops the live view around them).
        final SurfaceView surface = new SurfaceView(this);
        liveSurface = surface;
        liveHolder = surface.getHolder();
        liveHolder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        liveHolder.addCallback(new SurfaceHolder.Callback() {
            public void surfaceCreated(SurfaceHolder h) { surfaceReady = true; updateLiveView(); }
            public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { }
            public void surfaceDestroyed(SurfaceHolder h) { surfaceReady = false; updateLiveView(); }
        });
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(text, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.FILL_PARENT, 0, 1f));
        // App menu (path 1, mockup validated on 2026-12-07): drawn over the info screen, hidden at start.
        menuView = new MenuView(this, menu, fn, lang);
        menuView.setVisibility(View.GONE);
        FrameLayout root = new FrameLayout(this);
        root.addView(surface, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.FILL_PARENT, FrameLayout.LayoutParams.FILL_PARENT));
        root.addView(layout, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.FILL_PARENT, FrameLayout.LayoutParams.FILL_PARENT));
        root.addView(menuView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.FILL_PARENT, FrameLayout.LayoutParams.FILL_PARENT));
        setContentView(root);
        enableWifi();
        startServer();
        startUiWatchdog();
    }

    /** Turns Wi-Fi station on: the camera then reconnects to the saved AP (MENU -> Wireless). */
    private void enableWifi() {
        // No more AppInfoReceive: RemoteShutter, which saves its photos on A6000, never sends
        // one, and the camera rebooted after our shots (2026-12-03). Bisection in progress.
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
            // Log on the card (REVA/ is never served by /files); readable via /api/log.
            final DiagLog d = new DiagLog(new File(dir, "REVA/reva-log.txt"));
            diag = d;
            installCrashLog(d);
            if (new File(dir, "REVA/STATE.ON").isFile()) stateFile = new File(dir, "REVA/STATE.TXT");
            d.info("=== starting RevA6000mp " + appVersion() + " (Android " + android.os.Build.VERSION.RELEASE
                    + ", " + android.os.Build.MODEL + ")");
            server = new WebServer(root, "Sony A6000", new WebServer.Logger() {
                public void info(String m) { Log.i(TAG, m); d.info(m); }
                public void error(String m, Throwable t) { Log.e(TAG, m, t); d.error(m, t); }
            });
            server.setDiagLog(d);
            cameraGlue = new CameraExCapture(new CameraExCapture.SessionListener() {
                // Auto power-off disabled during a series, restored at the end (user agreement,
                // 2026-12-03): otherwise the A6000 turns off ~1 min into a long series.
                // The reboot seen on 2026-12-03 came from RAW-only quality, not from this announcement.
                // AppInfoReceive stays removed (RemoteShutter sends none). To validate on the camera.
                public void onSessionStart() {
                    if (d != null) d.info("auto power-off: disabled (series running)");
                    setAutoPowerOff(false);
                }
                public void onSessionEnd() {
                    if (d != null) d.info("auto power-off: restored");
                    setAutoPowerOff(true);
                    handler.post(new Runnable() { public void run() { noIpTicks = 14; } });   // quick Wi-Fi check
                }
            }, d);
            cameraGlue.setLiveListener(new CameraExCapture.LiveListener() {
                public void onLive(boolean on) { if (menuView != null) menuView.setLive(on); dumpState(); }
            });
            cameraGlue.setHistogramListener(new CameraExCapture.HistogramListener() {
                public void onHistogram(com.reva6000mp.monitor.PreviewHistogram h) { if (menuView != null) menuView.setHistogram(h); }
            });
            cameraGlue.setSurfaceRenewer(new CameraExCapture.SurfaceRenewer() {
                public void renew() {
                    // GONE destroys the surface (setLiveView(null)); VISIBLE creates a new one (setLiveView again).
                    liveSurface.setVisibility(View.GONE);
                    handler.post(new Runnable() { public void run() { liveSurface.setVisibility(View.VISIBLE); } });
                }
            });
            cameraGlue.probe();                  // CameraEx loaded off the UI thread, with a timeout
            handler.post(new Runnable() { public void run() { updateLiveView(); } });
            remote = new RemoteJobs(cameraGlue);
            server.setRemote(remote);
            // Inventory of the accepted settings (read-only), copied to the card: REVA/SUPnnnnn.JSN, next to the
            // log. The card goes through Sony's "FuFsys" FUSE, which only accepts 8.3 names (measured in the
            // emulator on 2026-12-07): see SupportProbe.copyName.
            final File reva = d.file().getParentFile();
            server.setSupportSource(new WebServer.SupportSource() {
                public String supportedJson() throws Exception {
                    String j = cameraGlue.supportedJson();
                    File f = new File(reva, SupportProbe.copyName(reva == null ? null : reva.list()));
                    try {
                        byte[] b = j.getBytes("UTF-8");
                        java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                        try { o.write(b); } finally { o.close(); }
                        d.info("inventory: copied to the card " + f.getName() + " (" + b.length + " B written, "
                                + f.length() + " B read back)");
                    } catch (Throwable t) {
                        d.error("inventory: cannot copy to the card (" + f + ", folder exists: "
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
            showHeader(I18n.t(lang, "cam.port.busy", PORT));
        } catch (Throwable t) {
            Log.e(TAG, "cannot start web server", t);
            showHeader(I18n.t(lang, "cam.server.error", t));
        }
    }

    /** Opt-in sync: does nothing without REVA/SYNC.CFG (8.3 name: the FuFsys card refuses long names). 'auto=true' starts the transfer at launch. */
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
            appendLine("\n" + I18n.t(lang, "cam.sync.manual"));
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
        // Wi-Fi was just turned on: wait for an IP address (60 s max) before NTP/FTP.
        for (int i = 0; i < 60 && NetUtil.ipv4Addresses().isEmpty() && !isFinishing(); i++) {
            try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
        }
        if (cfg.hasNtp()) {
            try {
                Sntp.TimeResult tr = Sntp.request(cfg.ntpServer, 5000);
                Log.i(TAG, "NTP " + cfg.ntpServer + " offset=" + tr.offsetMillis + "ms stratum=" + tr.stratum);
                appendLine("\n" + I18n.t(lang, "cam.ntp.offset", tr.offsetMillis));
                // TODO: set the camera clock (root 'date' or Scalar API). Non-destructive until wired.
            } catch (Throwable t) {
                Log.e(TAG, "NTP failed", t);
                appendLine("\n" + I18n.t(lang, "cam.ntp.fail", cfg.ntpServer));
            }
        }
        if (cfg.hasFtp()) {
            appendLine("\n" + I18n.t(lang, "cam.ftp.start", cfg.ftpHost));
            NasSync sync = new NasSync(root, new UploadState(stateFile));
            activeSync = sync;
            FtpClient client = new FtpClient(cfg.ftpHost, cfg.ftpPort, cfg.ftpUser, cfg.ftpPass,
                    cfg.remoteDir, 10000, 30000);
            try {
                NasSync.Result r = sync.run(client, new NasSync.Listener() {
                    public void onFile(String rel, int i, int total) { appendLine("  " + i + "/" + total + " " + rel); }
                    public void onError(String rel, Throwable t) { Log.e(TAG, "upload " + rel, t); }
                });
                appendLine("\n" + I18n.t(lang, "cam.ftp.done", r));
            } catch (Throwable t) {
                Log.e(TAG, "FTP sync failed", t);
                appendLine("\n" + I18n.t(lang, "cam.ftp.fail", t));
            }
        }
    }

    /** Sony card if present, otherwise Android external storage. */
    private File resolveCardRoot() {
        File sony = new File(SONY_CARD);
        if (sony.isDirectory()) return sony;
        File ext = Environment.getExternalStorageDirectory();
        return ext != null ? ext : sony;
    }

    private String buildUrls(int port, File dir) {
        StringBuilder sb = new StringBuilder();
        sb.append(I18n.t(lang, "cam.running")).append("\n\n");
        List<String> ips = NetUtil.ipv4Addresses();
        if (ips.isEmpty()) {
            sb.append(I18n.t(lang, "cam.wifi.wait")).append('\n');
        } else {
            sb.append(I18n.t(lang, "cam.open")).append('\n');
            for (int i = 0; i < ips.size(); i++) {
                sb.append("http://").append(ips.get(i)).append(':').append(port).append("/\n");
            }
            sb.append(I18n.t(lang, "cam.remote")).append(I18n.colon(lang)).append("http://").append(ips.get(0)).append(':').append(port).append("/remote\n");
        }
        if (server != null && server.accessControl().enabled()) {
            // Only someone who sees this screen can open the gallery.
            sb.append('\n').append(I18n.t(lang, "cam.pin")).append(I18n.colon(lang)).append(server.accessControl().pin()).append('\n');
        }
        sb.append('\n').append(I18n.t(lang, "cam.dir")).append(I18n.colon(lang)).append(dir.getPath());
        sb.append("\n\n").append(I18n.t(lang, "cam.keys"));
        return sb.toString();
    }

    /** Screen = header (URL, PIN; replaced when the IP changes) + log (sync, appended). */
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

    /** Short, translated reason for the two refusals a user can fix on the camera; others as they are. */
    private String photoReason(String why) {
        if (why == null) return "?";
        if (why.contains("\"RAW\" only")) return I18n.t(lang, "cam.ok.raw");
        if (why.contains("drive mode")) return I18n.t(lang, "cam.ok.drive");
        return why;
    }

    /** Outcome of the last photo: replaces the previous one (the info screen does not scroll). */
    private String photoLine = "";

    private void setPhotoLine(String line) {
        synchronized (screen) { photoLine = line; }
        render();
    }

    private void render() {
        final String msg;
        synchronized (screen) { msg = header + screen.toString() + photoLine; }
        runOnUiThread(new Runnable() {
            public void run() { if (text != null) text.setText(msg); }
        });
        dumpState();
    }

    /** The MENU button quits the app, as announced on screen. */
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        // A key still held from the Sony screen that launched the app arrives here too (quick Fn opened by
        // itself about 1 s after start on the A6000, 2026-12-07/08): it was not pressed for the app.
        if (event.getDownTime() < resumedAt) {
            if (diag != null && event.getRepeatCount() == 0) diag.info("key ignored: pressed before the app was shown (code "
                    + keyCode + ", scan " + event.getScanCode() + ", " + (resumedAt - event.getDownTime()) + " ms before)");
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            finish();
            return true;
        }
        int scan = event.getScanCode();
        MenuState.Key mk = menuKey(keyCode, scan);
        boolean shown = menuView != null && menuView.getVisibility() == View.VISIBLE;
        // Shutter button, as on Sony's own screens: half-press leaves the menu / quick Fn; full press also
        // takes one photo (same path as OK; RemoteJobs/CameraExCapture refuse RAW-only quality, which makes
        // the A6000 reboot, and any drive mode other than single shooting).
        if (scan == SCAN_S1 || scan == SCAN_S2) {
            if (shown) closeMenu();
            if (scan == SCAN_S2 && event.getRepeatCount() == 0) onePhoto("the shutter button");
            return true;
        }
        // Fn key: opens quick Fn, closes it, or goes from the menu to quick Fn (once per press).
        if (scan == SCAN_FN && menuView != null) {
            if (event.getRepeatCount() == 0) {
                if (diag != null) diag.info("key Fn (scan " + scan + ")");
                if (!shown) openMenu(true);
                else if (menuView.fnMode()) closeMenu();
                else {
                    synchronized (menu) { fn.reset(); }
                    menuView.setFnMode(true);
                }
            }
            return true;
        }
        if (shown) {
            if (mk != null) onMenuKey(mk);
            else if (diag != null) diag.info("menu: key not used, code " + keyCode + ", scan " + scan);   // learn the Sony keys
            return true;
        }
        // ▼ opens the quick Fn screen, ◀▶▲ the menu (until the real Fn key code is measured on the
        // camera); OK keeps taking one photo (unchanged).
        if (mk != null && mk != MenuState.Key.OK && mk != MenuState.Key.NEXT && mk != MenuState.Key.PREV
                && event.getRepeatCount() == 0) {
            if (diag != null) diag.info("key " + mk + " (code " + keyCode + ", scan " + scan + ")");
            openMenu(mk == MenuState.Key.DOWN);
            return true;
        }
        // OK / centre key: one photo, without a browser (reboot bisection test: fire without any
        // web request during the shot, like RemoteShutter's SHUTTER button).
        if ((keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
                && event.getRepeatCount() == 0 && remote != null) {
            onePhoto("the OK key");
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    /** One photo through RemoteJobs (refused with a message: RAW only, drive mode, series running). */
    private void onePhoto(String source) {
        if (remote == null) return;
        try {
            if (diag != null) diag.info("photo requested by " + source);
            remote.startShot();
            setPhotoLine("\n" + I18n.t(lang, "cam.ok.requested"));
            watchPhoto();
        } catch (Throwable t) {
            setPhotoLine("\n" + I18n.t(lang, "cam.ok.refused", photoReason(t.getMessage())));
        }
    }

    /**
     * Shows the outcome of the photo on the camera screen: until now a refusal (drive mode, RAW only)
     * was only visible on the web page. Follows RemoteJobs' own status (which already ends a series
     * whose camera became unusable); no deadline of its own.
     */
    private void watchPhoto() {
        Thread t = new Thread(new Runnable() {
            public void run() {
                RemoteJobs.Status st;
                try {
                    do {
                        Thread.sleep(250);
                        st = remote.status();
                    } while (st.running());
                } catch (InterruptedException e) {
                    return;
                }
                if (st.state == RemoteJobs.State.DONE && st.taken > 0) {
                    setPhotoLine("\n" + I18n.t(lang, "cam.ok.taken"));
                } else if (st.state == RemoteJobs.State.FAILED || st.state == RemoteJobs.State.DONE) {
                    String why = st.message != null ? st.message : st.errors.isEmpty() ? "?" : st.errors.get(0);
                    if (diag != null) diag.info("photo refused: " + why);
                    setPhotoLine("\n" + I18n.t(lang, "cam.ok.refused", photoReason(why)));
                }
            }
        }, "reva-photo-watch");
        t.setDaemon(true);
        t.start();
    }

    // ---------------------------------------------------------------- app menu

    private final MenuState menu = new MenuState(new Catalog());
    /** Quick Fn screen: same values as the menu; guarded by the same lock (menu). */
    private final FnState fn = new FnState(menu);
    private MenuView menuView;
    /** One worker for camera reads/writes and the favourites file: never the UI thread. */
    private final java.util.concurrent.ExecutorService menuWorker =
            java.util.concurrent.Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "reva-menu");
                    t.setDaemon(true);
                    return t;
                }
            });

    // Scan codes of com.sony.scalar.sysutil.ScalarInput (the Sony keys arrive with key code 0, measured on
    // the A6000 on 2026-12-07). Rotary pairs: clockwise, then counter-clockwise.
    static final int SCAN_UP = 103, SCAN_DOWN = 108, SCAN_LEFT = 105, SCAN_RIGHT = 106, SCAN_ENTER = 232;
    static final int SCAN_FN = 520;
    static final int SCAN_S1 = 516, SCAN_S2 = 518;   // shutter half-press, full press
    static final int SCAN_WHEEL_CW = 522, SCAN_WHEEL_CCW = 523, SCAN_DIAL_CW = 525, SCAN_DIAL_CCW = 526,
            SCAN_DIAL2_CW = 528, SCAN_DIAL2_CCW = 529, SCAN_DIAL3_CW = 635, SCAN_DIAL3_CCW = 634;

    private static MenuState.Key menuKey(int keyCode, int scan) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP: return MenuState.Key.UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return MenuState.Key.DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return MenuState.Key.LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return MenuState.Key.RIGHT;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER: return MenuState.Key.OK;
            default: break;
        }
        switch (scan) {
            case SCAN_UP: return MenuState.Key.UP;
            case SCAN_DOWN: return MenuState.Key.DOWN;
            case SCAN_LEFT: return MenuState.Key.LEFT;
            case SCAN_RIGHT: return MenuState.Key.RIGHT;
            case SCAN_ENTER: return MenuState.Key.OK;
            // Any wheel or dial walks the menu: clockwise = next (down, or the next value).
            case SCAN_WHEEL_CW: case SCAN_DIAL_CW: case SCAN_DIAL2_CW: case SCAN_DIAL3_CW: return MenuState.Key.NEXT;
            case SCAN_WHEEL_CCW: case SCAN_DIAL_CCW: case SCAN_DIAL2_CCW: case SCAN_DIAL3_CCW: return MenuState.Key.PREV;
            default: return null;
        }
    }

    private File favsFile() {
        return diag == null ? null : new File(diag.file().getParentFile(), "FAVS.CFG");   // 8.3 name (FuFsys)
    }

    private void openMenu(boolean quickFn) {
        if (diag != null) diag.info(quickFn ? "menu: open quick Fn" : "menu: open");
        synchronized (menu) { fn.reset(); }
        menuView.setFnMode(quickFn);
        menuView.setAppInfo(appInfo(), null);
        menuView.setLoading(true);
        menuView.setVisibility(View.VISIBLE);
        text.setVisibility(View.INVISIBLE);    // not through quick Fn's clear live-view area
        menuView.invalidate();
        menuShown = true;
        dumpState();
        menuWorker.execute(new Runnable() {
            public void run() {
                File f = favsFile();
                if (f != null && f.isFile()) {
                    try {
                        String t = new String(readAll(f), "UTF-8");
                        synchronized (menu) { menu.setFavourites(MenuState.parseFavourites(t)); }
                    } catch (Throwable t) {
                        if (diag != null) diag.error("menu: cannot read " + f.getName(), t);
                    }
                }
                String model = CameraExCapture.modelName(), fw = CameraExCapture.firmware();
                Map<String, String> info = appInfo();
                info.put("model", model == null ? "—" : model);
                info.put("firmware", fw == null ? "—" : fw);
                menuView.setAppInfo(info, (model == null ? "" : model) + (fw == null ? "" : " · " + fw));
                try {
                    if (cameraGlue == null) throw new IllegalStateException("camera glue not started");
                    Map<String, SettingIO.Value> v = cameraGlue.menuRead(menu.catalog().all());
                    synchronized (menu) { menu.setValues(v); }
                    if (diag != null) diag.info("menu: " + v.size() + " settings read");
                } catch (Throwable t) {
                    if (diag != null) diag.error("menu: camera read failed", t);
                    synchronized (menu) { menu.setStatus("ui.failed", String.valueOf(t.getMessage())); }
                }
                menuView.setLoading(false);
                dumpState();
            }
        });
    }

    private void closeMenu() {
        if (diag != null) diag.info("menu: close");
        menuView.setVisibility(View.GONE);
        text.setVisibility(View.VISIBLE);
        if (cameraGlue != null) cameraGlue.menuClosed();
        menuShown = false;
        dumpState();
    }

    private void onMenuKey(MenuState.Key k) {
        final MenuState.Action a;
        final boolean quickFn = menuView.fnMode();
        synchronized (menu) { a = quickFn ? fn.key(k) : menu.key(k); }
        switch (a.type) {
            case CLOSE:
                closeMenu();
                return;
            case APPLY:
                menuWorker.execute(new Runnable() {
                    public void run() {
                        try {
                            SettingIO.Value v = cameraGlue.menuWrite(a.setting, a.value);
                            boolean same = v.current != null && String.valueOf(v.current).equals(String.valueOf(a.value));
                            synchronized (menu) {
                                menu.setValue(a.setting.id, v);
                                // The camera may keep its own value: say so instead of claiming success.
                                // Kept by the camera: the mode dial (Auto) locks the setting.
                                String st = same ? "ui.applied" : menu.keptStatus(a.setting);
                                String detail = null;
                                if (quickFn) fn.setStatus(st, detail); else menu.setStatus(st, detail);
                            }
                        } catch (Throwable t) {
                            if (diag != null) diag.error("menu: write " + a.setting.id + " failed", t);
                            synchronized (menu) {
                                if (quickFn) fn.setStatus("ui.failed", String.valueOf(t.getMessage()));
                                else menu.setStatus("ui.failed", String.valueOf(t.getMessage()));
                            }
                        }
                        menuView.postInvalidate();
                        dumpState();
                    }
                });
                break;
            case FAVS_CHANGED:
                final String text;
                synchronized (menu) { text = menu.favouritesText(); }
                menuWorker.execute(new Runnable() {
                    public void run() {
                        File f = favsFile();
                        if (f == null) return;
                        try {
                            java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                            try { o.write(text.getBytes("UTF-8")); } finally { o.close(); }
                        } catch (Throwable t) {
                            if (diag != null) diag.error("menu: cannot write " + f.getName(), t);
                        }
                    }
                });
                break;
            default:
                break;
        }
        menuView.invalidate();
        dumpState();
    }

    // ------------------------------------------------------------- state as text (emulator tests)
    /**
     * For testing in a6000-qemu without screenshots: what the app shows, as text, in REVA/STATE.TXT. Off unless
     * the card holds REVA/STATE.ON (nobody creates it on a real camera).
     */
    private volatile File stateFile;
    private volatile boolean menuShown;

    private void dumpState() {
        final File f = stateFile;
        if (f == null) return;
        final StringBuilder b = new StringBuilder();
        boolean quick = menuShown && menuView != null && menuView.fnMode();
        b.append("screen: ").append(!menuShown ? "info" : quick ? "fn" : "menu").append('\n');
        b.append("live: ").append(cameraGlue != null && cameraGlue.live() ? "on" : "off").append('\n');
        synchronized (menu) {
            if (quick) {
                Setting t = fn.tile(fn.selected());
                b.append("tile: ").append(fn.selected()).append(' ').append(t == null ? "-" : t.id)
                        .append(" editing=").append(fn.editing()).append(" pending=").append(fn.pending()).append('\n');
                if (t != null) b.append("value: ").append(valueText(menu.value(t.id))).append('\n');
                b.append("status: ").append(fn.status()).append(fn.statusDetail() == null ? "" : " (" + fn.statusDetail() + ")").append('\n');
            } else if (menuShown) {
                List<Setting> items = menu.items();
                int sel = menu.selected();
                Setting it = sel >= 0 && sel < items.size() ? items.get(sel) : null;
                b.append("focus: ").append(menu.focus()).append(" category: ").append(menu.category()).append(' ')
                        .append(menu.catalog().category(menu.category()).id).append('\n');
                b.append("item: ").append(sel).append(' ').append(it == null ? "-" : it.id)
                        .append(" pending=").append(menu.pending()).append('\n');
                if (it != null) b.append("value: ").append(valueText(menu.value(it.id))).append('\n');
                b.append("status: ").append(menu.status()).append(menu.statusDetail() == null ? "" : " (" + menu.statusDetail() + ")").append('\n');
            }
        }
        synchronized (screen) { b.append("info:\n").append(header).append(screen).append(photoLine).append('\n'); }
        menuWorker.execute(new Runnable() {
            public void run() {
                try {
                    java.io.FileOutputStream o = new java.io.FileOutputStream(f);
                    try { o.write(b.toString().getBytes("UTF-8")); } finally { o.close(); }
                } catch (Throwable t) {
                    Log.w(TAG, "state file", t);
                }
            }
        });
    }

    private static String valueText(SettingIO.Value v) {
        if (v == null) return "-";
        if (v.error != null) return "error: " + v.error;
        return v.current + " (index " + v.index + (v.options == null ? "" : " of " + v.options.size()) + ")";
    }

    /** Values of the Network / Setup lines. */
    private Map<String, String> appInfo() {
        Map<String, String> m = new HashMap<String, String>();
        List<String> ips = NetUtil.ipv4Addresses();
        m.put("url", ips.isEmpty() ? I18n.t(lang, "cam.wifi.wait") : "http://" + ips.get(0) + ":" + servedPort + "/");
        m.put("pin", server != null && server.accessControl().enabled() ? server.accessControl().pin() : "—");
        m.put("wifi", ips.isEmpty() ? "—" : ips.get(0));
        m.put("appversion", appVersion());
        m.put("language", lang == I18n.Lang.FR ? "Français" : "English");
        return m;
    }

    private static byte[] readAll(File f) throws java.io.IOException {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        try {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
            return b.toByteArray();
        } finally {
            in.close();
        }
    }

    @Override
    protected void onDestroy() {
        menuWorker.shutdownNow();
        if (diag != null) diag.info("app exit (onDestroy" + (isFinishing() ? ", finish" : ", by the system") + ")");
        watchdogOn = false;
        handler.removeCallbacks(uiHeartbeat);
        handler.removeCallbacks(ipWatcher);
        if (remote != null) remote.stop();   // series interrupted between two frames
        if (cameraGlue != null) cameraGlue.shutdown();
        setAutoPowerOff(true);
        NasSync sync = activeSync;
        if (sync != null) sync.cancel();   // sync does not continue in the background without UI
        if (server != null) {
            server.stop();
            server = null;
        }
        if (wifiTurnedOnByUs && wifi != null) {
            try { wifi.setWifiEnabled(false); } catch (Throwable t) { Log.e(TAG, "wifi off", t); }
        }
        super.onDestroy();
        // Like RemoteShutter (tested on A6000): ending the process frees port 8080 and the camera
        // for good, otherwise a leftover thread can block the next app launch.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
