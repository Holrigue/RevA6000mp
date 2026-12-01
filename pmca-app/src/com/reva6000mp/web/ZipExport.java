/*
 * RevA6000mp — téléchargement groupé en ZIP (point 7). GPLv3. Voir LICENSE.
 *
 * Écrit une sélection de photos dans un ZIP envoyé EN FLUX (rien n'est mis en mémoire,
 * une seule lecture de la carte). Les photos sont déjà compressées : entrées DEFLATED au
 * niveau 0 (« stocké » dans des blocs deflate) — pas de recompression inutile, et pas
 * besoin de connaître le CRC à l'avance, donc pas de double lecture.
 *
 * Deux modes : ORIGINALS (fichiers tels quels) ou PREVIEWS (un ARW est remplacé par son
 * JPEG embarqué 1616 px, nommé « <base>-apercu.JPG » ; ignoré si le JPEG de la même prise
 * est aussi sélectionné, car le JPEG du boîtier est meilleur).
 *
 * Limite 4 Go / 65 535 entrées : le java.util.zip de l'Android 2.3 du boîtier ne gère pas
 * le ZIP64. La sélection est validée AVANT d'envoyer le moindre octet.
 */
package com.reva6000mp.web;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class ZipExport {
    public enum Mode { ORIGINALS, PREVIEWS }

    /** Taille maximale de l'archive (marge sous 4 Gio, pas de ZIP64). */
    public static final long DEFAULT_MAX_BYTES = 3900L * 1024 * 1024;
    public static final int DEFAULT_MAX_FILES = 5000;

    /** Une entrée planifiée : quelle portion de quel fichier, sous quel nom. */
    public static final class Item {
        public final String name;     // chemin dans le ZIP
        public final File file;
        public final long offset, length;
        public final long modified;

        Item(String name, File file, long offset, long length, long modified) {
            this.name = name;
            this.file = file;
            this.offset = offset;
            this.length = length;
            this.modified = modified;
        }
    }

    private ZipExport() {}

    /**
     * Construit la liste d'entrées après validation de chaque chemin (photo servable,
     * dans la carte). Lève 400 si la sélection est vide, 403 si un chemin est interdit,
     * 404 s'il n'existe pas, 413 si les limites sont dépassées.
     */
    public static List<Item> plan(StorageRoot root, List<String> paths, Mode mode, long maxBytes, int maxFiles)
            throws HttpException, IOException {
        Set<String> unique = new LinkedHashSet<String>(paths);
        if (unique.isEmpty()) throw new HttpException(400, "aucune photo sélectionnée");
        if (unique.size() > maxFiles) throw new HttpException(413, "trop de fichiers (max " + maxFiles + ")");

        // Bases (dossier + nom sans extension) des JPEG sélectionnés, pour le mode PREVIEWS.
        Set<String> jpegBases = new HashSet<String>();
        for (String rel : unique) if (MediaIndex.isJpeg(leaf(rel))) jpegBases.add(base(rel));

        List<Item> items = new ArrayList<Item>();
        long total = 0;
        for (String rel : unique) {
            File f = root.resolve(rel);                         // 400 si traversée
            if (!MediaIndex.servable(rel)) throw new HttpException(403, "interdit : " + rel);
            if (!f.isFile()) throw new HttpException(404, "introuvable : " + rel);
            Item it;
            if (mode == Mode.PREVIEWS && MediaIndex.isArw(leaf(rel))) {
                if (jpegBases.contains(base(rel))) continue;    // le JPEG de la même prise suffit
                ArwPreview.Jpeg j = ArwPreview.locate(f).pick(false);
                if (j == null) {                                // pas d'aperçu : on garde le RAW
                    it = new Item(rel, f, 0, f.length(), f.lastModified());
                } else {
                    it = new Item(base(rel) + "-apercu.JPG", f, j.offset, j.length, f.lastModified());
                }
            } else {
                it = new Item(rel, f, 0, f.length(), f.lastModified());
            }
            total += it.length + 200;                           // + en-têtes ZIP (approx.)
            if (total > maxBytes) throw new HttpException(413, "sélection trop volumineuse (max "
                    + (maxBytes / (1024 * 1024)) + " Mo) : télécharge en plusieurs fois");
            items.add(it);
        }
        return items;
    }

    /** Écrit l'archive. N'appelle que finish() : le flux sous-jacent reste ouvert. */
    public static void write(List<Item> items, OutputStream out) throws IOException {
        ZipOutputStream zos = new ZipOutputStream(out);
        zos.setMethod(ZipOutputStream.DEFLATED);
        zos.setLevel(Deflater.NO_COMPRESSION);
        byte[] buf = new byte[WebServer.BUFFER_SIZE];
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            ZipEntry e = new ZipEntry(it.name);
            e.setTime(it.modified);
            zos.putNextEntry(e);
            RandomAccessFile raf = new RandomAccessFile(it.file, "r");
            try {
                raf.seek(it.offset);
                long left = it.length;
                while (left > 0) {
                    int n = raf.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) throw new IOException("fichier raccourci pendant l'envoi : " + it.name);
                    zos.write(buf, 0, n);
                    left -= n;
                }
            } finally {
                raf.close();
            }
            zos.closeEntry();
        }
        zos.finish();
        zos.flush();
    }

    /** Nom de fichier sûr pour Content-Disposition (ASCII DCF : lettres, chiffres, . _ -). */
    public static String safeFileName(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-' ? c : '_');
        }
        return sb.toString();
    }

    static String leaf(String rel) {
        return rel.substring(rel.lastIndexOf('/') + 1);
    }

    /** « DCIM/100MSDCF/DSC00001.ARW » -> « DCIM/100MSDCF/DSC00001 » (casse du nom conservée). */
    static String base(String rel) {
        int dot = rel.lastIndexOf('.');
        int slash = rel.lastIndexOf('/');
        return dot > slash ? rel.substring(0, dot) : rel;
    }
}
