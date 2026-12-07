/*
 * RevA6000mp — batch ZIP download (item 7). GPLv3. See LICENSE.
 *
 * Writes a selection of photos into a ZIP sent AS A STREAM (nothing is buffered in memory,
 * a single read of the card). Photos are already compressed: DEFLATED entries at level 0
 * ("stored" in deflate blocks) — no pointless recompression, and no need to know the CRC
 * in advance, so no double read.
 *
 * Two modes: ORIGINALS (files as they are) or PREVIEWS (an ARW is replaced by its embedded
 * 1616 px JPEG, named "<base>-preview.JPG"; skipped if the JPEG of the same shot is also
 * selected, since the camera's JPEG is better).
 *
 * 4 GB / 65,535 entries limit: the java.util.zip of the camera's Android 2.3 does not
 * handle ZIP64. The selection is validated BEFORE a single byte is sent.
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

    /** Maximum archive size (margin below 4 GiB, no ZIP64). */
    public static final long DEFAULT_MAX_BYTES = 3900L * 1024 * 1024;
    public static final int DEFAULT_MAX_FILES = 5000;

    /** A planned entry: which part of which file, under which name. */
    public static final class Item {
        public final String name;     // path inside the ZIP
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
     * Builds the entry list after validating each path (servable photo, inside the card).
     * Throws 400 if the selection is empty, 403 if a path is forbidden, 404 if it does not
     * exist, 413 if the limits are exceeded.
     */
    public static List<Item> plan(StorageRoot root, List<String> paths, Mode mode, long maxBytes, int maxFiles)
            throws HttpException, IOException {
        Set<String> unique = new LinkedHashSet<String>(paths);
        if (unique.isEmpty()) throw new HttpException(400, "no photo selected");
        if (unique.size() > maxFiles) throw new HttpException(413, "too many files (max " + maxFiles + ")");

        // Bases (folder + name without extension) of the selected JPEGs, for the PREVIEWS mode.
        Set<String> jpegBases = new HashSet<String>();
        for (String rel : unique) if (MediaIndex.isJpeg(leaf(rel))) jpegBases.add(base(rel));

        List<Item> items = new ArrayList<Item>();
        long total = 0;
        for (String rel : unique) {
            File f = root.resolve(rel);                         // 400 on traversal
            if (!MediaIndex.servable(rel)) throw new HttpException(403, "forbidden: " + rel);
            if (!f.isFile()) throw new HttpException(404, "not found: " + rel);
            Item it;
            if (mode == Mode.PREVIEWS && MediaIndex.isArw(leaf(rel))) {
                if (jpegBases.contains(base(rel))) continue;    // the JPEG of the same shot is enough
                ArwPreview.Jpeg j = ArwPreview.locate(f).pick(false);
                if (j == null) {                                // no preview: keep the RAW
                    it = new Item(rel, f, 0, f.length(), f.lastModified());
                } else {
                    it = new Item(base(rel) + "-preview.JPG", f, j.offset, j.length, f.lastModified());
                }
            } else {
                it = new Item(rel, f, 0, f.length(), f.lastModified());
            }
            total += it.length + 200;                           // + ZIP headers (approx.)
            if (total > maxBytes) throw new HttpException(413, "selection too large (max "
                    + (maxBytes / (1024 * 1024)) + " MB): download it in several parts");
            items.add(it);
        }
        return items;
    }

    /** Writes the archive. Only calls finish(): the underlying stream stays open. */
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
                    if (n < 0) throw new IOException("file shrank while sending: " + it.name);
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

    /** Safe file name for Content-Disposition (DCF ASCII: letters, digits, . _ -). */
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

    /** "DCIM/100MSDCF/DSC00001.ARW" -> "DCIM/100MSDCF/DSC00001" (name case kept). */
    static String base(String rel) {
        int dot = rel.lastIndexOf('.');
        int slash = rel.lastIndexOf('/');
        return dot > slash ? rel.substring(0, dot) : rel;
    }
}
