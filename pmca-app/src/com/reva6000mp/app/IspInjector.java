/*
 * RevA6000mp — ISP gamma table injection (Phase 2.1), glue Android. GPLv3.
 *
 * Writes a gamma table (built by the tested core com.reva6000mp.isp.GammaTable) into
 * the ISP SRAM 0xF3215300 by calling the `gammamod` binary on the camera.
 *
 * ⚠️ REQUIRES a root shell (Telnet/ADB through OpenMemories-Tweak) and the gammamod
 * binary pushed to the camera. VALIDATE first in a6000-qemu, then on a camera you own,
 * AFTER a backup (gammamod hwdump). RAM only: removing the battery = stock. This file
 * depends on the camera environment and is not tested here.
 */
package com.reva6000mp.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import com.reva6000mp.isp.GammaTable;

public final class IspInjector {
    /** Physical address of the ISP gamma table (verified on A6000 FW 3.21). */
    public static final String GAMMA_PA = "0xF3215300";

    private final String gammamodPath;   // e.g. "/android/gammamod"
    private final File workDir;          // e.g. /mnt/sdcard or app storage

    public IspInjector(String gammamodPath, File workDir) {
        this.gammamodPath = gammamodPath;
        this.workDir = workDir;
    }

    /**
     * Backs up the original, then writes {@code look} and holds the table for {@code holdMs}
     * (gammamod rewrites it each time the camera restores it). Returns the exit code of the
     * write. NOT validated: see the header.
     */
    public int apply(GammaTable.Look look, double greyX, GammaTable.Range range, long holdMs) throws IOException, InterruptedException {
        byte[] table = GammaTable.toBytes(GammaTable.build(look, greyX, range));
        File tableFile = new File(workDir, "reva_gamma.bin");
        writeFile(tableFile, table);

        // 1) back up the original — ONCE ONLY: if a valid backup already exists, it is never
        //    rewritten (otherwise a 2nd apply would save the still-active custom curve as the
        //    "original" and revert() would no longer go back to stock).
        File orig = new File(workDir, "reva_gamma_orig.bin");
        if (!isValidBackup(orig)) {
            File tmp = new File(workDir, "reva_gamma_orig.tmp");
            tmp.delete();
            int rc = run(new String[] { gammamodPath, "hwdump", GAMMA_PA, "96", tmp.getAbsolutePath() });
            if (rc != 0 || !isValidBackup(tmp)) {
                tmp.delete();
                // Project rule: no write without a backup. Give up.
                throw new IOException("gamma backup failed (gammamod hwdump rc=" + rc + "): write cancelled");
            }
            if (!tmp.renameTo(orig)) throw new IOException("cannot finalise the backup " + orig);
        }

        // 2) write + hold
        return run(new String[] { gammamodPath, "hwwr", GAMMA_PA, tableFile.getAbsolutePath(), Long.toString(holdMs) });
    }

    /** Restores the saved table (otherwise: remove the battery). */
    public int revert() throws IOException, InterruptedException {
        File orig = new File(workDir, "reva_gamma_orig.bin");
        if (!isValidBackup(orig)) throw new IOException("backup missing or invalid: " + orig);
        return run(new String[] { gammamodPath, "hwwr", GAMMA_PA, orig.getAbsolutePath() });
    }

    /** A valid backup = exactly 96 x u32 = 384 bytes. */
    static boolean isValidBackup(File f) {
        return f.isFile() && f.length() == GammaTable.SIZE * 4;
    }

    private int run(String[] cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        // Drain the output: otherwise gammamod may block on a full pipe (hwwr with a duration).
        java.io.InputStream in = p.getInputStream();
        byte[] buf = new byte[4096];
        while (in.read(buf) >= 0) { /* discarded; log it if needed */ }
        return p.waitFor();
    }

    private static void writeFile(File f, byte[] data) throws IOException {
        FileOutputStream fos = new FileOutputStream(f);
        try {
            fos.write(data);
            fos.flush();
        } finally {
            fos.close();
        }
    }
}
