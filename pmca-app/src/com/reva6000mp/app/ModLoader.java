/*
 * RevA6000mp — SD-card mod loader, Android glue (docs/mod-loader.md). GPLv3, see LICENSE.
 *
 * Reads REVA/MODS through ModPlan, writes body + plan.bin to REVA/MODS/_WORK on the card, hands "librevamod.so apply
 * <dir>" to the root shell and waits for the helper's RESULT line, then appends the whole exchange to
 * REVA/MODS/LOADER.LOG. The work files go on the card, not in the app's data dir: on the A6000 /data is vfat on flash
 * (nflasha17), and nothing here needs to wear it. The helper keeps its undo journal on a tmpfs (/android/revamod).
 *
 * Runs on a background thread; never throws.
 */
package com.reva6000mp.app;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import android.content.Context;
import android.util.Log;

import com.reva6000mp.mods.ModPlan;
import com.reva6000mp.mods.NativeShell;

public final class ModLoader {
    private static final String TAG = "RevA6000mp.mods";
    static final String CARD = "/mnt/sdcard";
    /** 250 ms polls: no log after RESEND_POLLS means the shell was busy and dropped the command (recipe-lab's rule). */
    static final int POLL_MS = 250, RESEND_POLLS = 8, RESENDS = 12, WAIT_POLLS = 240;

    private static final Object LOCK = new Object();

    private ModLoader() {}

    /** On the card, inside MODS: it has no MOD.TXT, so ModPlan never takes it for a mod. */
    static File workDir(Context c) { return new File(CARD, "REVA/" + ModPlan.DIR + "/_WORK"); }
    static File helper(Context c) { return new File(c.getApplicationInfo().nativeLibraryDir, "librevamod.so"); }

    /** Applies the card's mods (op "apply"), or runs "ping", "probe" or "off". Returns the helper's RESULT line. */
    public static String run(Context c, String op, String why) {
        synchronized (LOCK) {
            File reva = new File(CARD, "REVA");
            StringBuilder log = new StringBuilder();
            String result;
            try {
                result = runLocked(c, op, reva, log);
            } catch (Throwable t) {
                result = "ERR " + t;
                log.append("  crashed: ").append(t).append('\n');
            }
            appendLog(reva, why + " " + op + " -> " + result, log);
            Log.i(TAG, op + " -> " + result);
            return result;
        }
    }

    private static String runLocked(Context c, String op, File reva, StringBuilder log) throws Exception {
        String model = CameraExCapture.modelName(), fw = CameraExCapture.firmware();
        log.append("  camera ").append(model).append(' ').append(fw).append('\n');
        if (op.equals("apply")) {
            ModPlan.Result r = ModPlan.read(reva, model, fw);
            for (String n : r.notes) log.append("  ").append(n).append('\n');
            if (r.disabled) return "DISABLED";
            if (r.mods.isEmpty()) return "NOTHING";
            write(new File(workDir(c), "plan.bin"), ModPlan.encode(model, fw, r.mods));
        } else if (!ModPlan.knownBody(model, fw) && !op.equals("ping") && !op.equals("off")) {
            return "REFUSE camera not supported";
        }
        String missing = NativeShell.unavailable();
        if (missing != null) return "NATIVE MISSING " + missing;
        File dir = workDir(c), h = helper(c);
        if (!h.isFile()) return "NATIVE MISSING " + h;
        dir.mkdirs();
        write(new File(dir, "body"), (model + "\n" + fw + "\n").getBytes("US-ASCII"));
        File out = new File(dir, "log");
        out.delete();
        String cmd = NativeShell.ROOT_PREFIX + h.getPath() + " " + op + " " + NativeShell.ROOT_PREFIX + dir.getPath();
        if (cmd.length() > NativeShell.MAX_COMMAND) return "ERR command too long";

        int sent = 0, polls = 0;
        String text = null;
        while (true) {
            if (polls == 0 || (text == null && polls % RESEND_POLLS == 0 && sent <= RESENDS)) {
                int rc = NativeShell.exec(cmd);
                sent++;
                if (rc != 0) log.append("  exec rc=").append(rc).append('\n');
            }
            Thread.sleep(POLL_MS);
            polls++;
            text = readSmall(out);
            if (text != null && resultLine(text) != null) break;
            if (text == null && sent > RESENDS) { log.append("  no answer from the root shell after ").append(sent).append(" sends\n"); return "NO ANSWER"; }
            if (polls > WAIT_POLLS) { log.append("  helper started but never finished\n"); break; }
        }
        if (sent > 1) log.append("  sent ").append(sent).append(" times (shell busy)\n");
        if (text != null) for (String line : text.split("\n")) if (line.length() > 0) log.append("  | ").append(line).append('\n');
        String res = text == null ? null : resultLine(text);
        return res == null ? "TIMEOUT" : res;
    }

    /** The helper's "RESULT ..." line, without the prefix; null while there is none. */
    static String resultLine(String log) {
        int i = log.lastIndexOf("RESULT ");
        if (i < 0) return null;
        int e = log.indexOf('\n', i);
        return e < 0 ? null : log.substring(i + 7, e);
    }

    private static void appendLog(File reva, String head, StringBuilder body) {
        try {
            File d = new File(reva, ModPlan.DIR);
            if (!d.isDirectory()) return;          // no MODS folder: the owner did not ask for mods, write nothing
            String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
            FileOutputStream o = new FileOutputStream(new File(d, ModPlan.LOG), true);
            try { o.write((ModPlan.logLine(stamp, head) + body).getBytes("UTF-8")); } finally { o.close(); }
        } catch (Throwable t) {
            Log.w(TAG, "LOADER.LOG", t);
        }
    }

    private static void write(File f, byte[] b) throws java.io.IOException {
        f.getParentFile().mkdirs();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }

    private static String readSmall(File f) {
        if (!f.isFile()) return null;
        try {
            byte[] b = new byte[(int) Math.min(f.length(), 16384)];
            FileInputStream in = new FileInputStream(f);
            try { int n = in.read(b); return n > 0 ? new String(b, 0, n, "UTF-8") : null; } finally { in.close(); }
        } catch (Throwable t) { return null; }
    }
}
