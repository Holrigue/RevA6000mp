/*
 * RevA6000mp — injection de la table gamma ISP (Phase 2.1), glue Android. GPLv3.
 *
 * Écrit une table gamma (fabriquée par le cœur testé com.reva6000mp.isp.GammaTable)
 * dans la SRAM ISP 0xF3215300 en appelant le binaire `gammamod` sur le boîtier.
 *
 * ⚠️ NÉCESSITE un root shell (Telnet/ADB via OpenMemories-Tweak) et le binaire
 * gammamod poussé sur le boîtier. À VALIDER d'abord dans a6000-qemu puis sur un
 * boîtier que tu possèdes, APRÈS sauvegarde (gammamod hwdump). RAM uniquement :
 * retrait batterie = stock. Ce fichier dépend de l'environnement boîtier et n'est
 * pas testé ici.
 */
package com.reva6000mp.app;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import com.reva6000mp.isp.GammaTable;

public final class IspInjector {
    /** Adresse physique de la table gamma ISP (vérifiée A6000 FW 3.21). */
    public static final String GAMMA_PA = "0xF3215300";

    private final String gammamodPath;   // ex. "/android/gammamod"
    private final File workDir;          // ex. /mnt/sdcard ou app storage

    public IspInjector(String gammamodPath, File workDir) {
        this.gammamodPath = gammamodPath;
        this.workDir = workDir;
    }

    /**
     * Sauvegarde l'original puis écrit {@code look}, et maintient la table pendant
     * {@code holdMs} (gammamod réécrit à chaque restauration par le boîtier).
     * Retourne le code de sortie de l'écriture. NON validé : voir en-tête.
     */
    public int apply(GammaTable.Look look, double greyX, GammaTable.Range range, long holdMs) throws IOException, InterruptedException {
        byte[] table = GammaTable.toBytes(GammaTable.build(look, greyX, range));
        File tableFile = new File(workDir, "reva_gamma.bin");
        writeFile(tableFile, table);

        // 1) sauvegarde de l'original — UNE SEULE FOIS : si une sauvegarde valide existe déjà,
        //    on ne la réécrit jamais (sinon un 2e apply sauverait la courbe custom encore active
        //    comme « original » et revert() ne reviendrait plus au stock).
        File orig = new File(workDir, "reva_gamma_orig.bin");
        if (!isValidBackup(orig)) {
            File tmp = new File(workDir, "reva_gamma_orig.tmp");
            tmp.delete();
            int rc = run(new String[] { gammamodPath, "hwdump", GAMMA_PA, "96", tmp.getAbsolutePath() });
            if (rc != 0 || !isValidBackup(tmp)) {
                tmp.delete();
                // Règle projet : pas d'écriture sans sauvegarde. On abandonne.
                throw new IOException("sauvegarde gamma impossible (gammamod hwdump rc=" + rc + ") : écriture annulée");
            }
            if (!tmp.renameTo(orig)) throw new IOException("impossible de finaliser la sauvegarde " + orig);
        }

        // 2) écriture + maintien
        return run(new String[] { gammamodPath, "hwwr", GAMMA_PA, tableFile.getAbsolutePath(), Long.toString(holdMs) });
    }

    /** Restaure la table sauvegardée (sinon : retrait batterie). */
    public int revert() throws IOException, InterruptedException {
        File orig = new File(workDir, "reva_gamma_orig.bin");
        if (!isValidBackup(orig)) throw new IOException("sauvegarde absente ou invalide : " + orig);
        return run(new String[] { gammamodPath, "hwwr", GAMMA_PA, orig.getAbsolutePath() });
    }

    /** Une sauvegarde valide = exactement 96 x u32 = 384 octets. */
    static boolean isValidBackup(File f) {
        return f.isFile() && f.length() == GammaTable.SIZE * 4;
    }

    private int run(String[] cmd) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        // Vider la sortie : sinon gammamod peut bloquer sur un pipe plein (hwwr avec durée).
        java.io.InputStream in = p.getInputStream();
        byte[] buf = new byte[4096];
        while (in.read(buf) >= 0) { /* jeté ; à journaliser si besoin */ }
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
