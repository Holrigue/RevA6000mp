/*
 * RevA6000mp — applies the card's mods at start-up (docs/mod-loader.md). GPLv3, see LICENSE.
 *
 * ScalarA's DAConnectionManagerService sends its own boot-completed event (~20-25 s after power-on, card mounted) in
 * place of Android's BOOT_COMPLETED, and sends it again each time an app opens (recipe-lab's BootReceiver notes). A
 * static flag keeps it to one run per process: the app marks itself opened, and the receiver then does nothing.
 */
package com.reva6000mp.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class ModBootReceiver extends BroadcastReceiver {
    private static volatile boolean ran;

    /**
     * The app is in front: the event that follows is the app-open one, not a boot. If no boot run happened in this
     * process (event missed, or the emulator), the app's opening runs the loader once instead.
     */
    static void appOpened(Context context) { start(context, "OPEN"); }

    @Override
    public void onReceive(Context context, Intent intent) { start(context, "BOOT"); }

    private static synchronized void start(Context context, final String why) {
        if (ran) return;
        ran = true;
        final Context c = context.getApplicationContext();
        new Thread(new Runnable() {
            public void run() { ModLoader.run(c, "apply", why); }
        }, "reva-mods").start();
    }
}
