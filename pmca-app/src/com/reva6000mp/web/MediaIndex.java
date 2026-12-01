/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 * Adapté de FileIndex.java de recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Chaque photo (RAW .ARW et JPEG) de la carte, pour le listing et le téléchargement. */
public final class MediaIndex {
    private static final int MAX_DEPTH = 8;
    public static final String TYPE_ARW = "arw", TYPE_JPG = "jpg";

    public static final class Entry {
        public final String path; // relatif à la racine, séparé par '/'
        public final long size;
        public final long modified; // ms epoch
        public final String type;   // TYPE_ARW ou TYPE_JPG

        public Entry(String path, long size, long modified, String type) {
            this.path = path;
            this.size = size;
            this.modified = modified;
            this.type = type;
        }
    }

    /** Plus récent d'abord ; à temps égal, chemin décroissant (DSC01543 avant DSC01542). */
    public static final Comparator<Entry> NEWEST_FIRST = new Comparator<Entry>() {
        public int compare(Entry a, Entry b) {
            if (a.modified != b.modified) return a.modified > b.modified ? -1 : 1;
            return b.path.compareTo(a.path);
        }
    };

    private MediaIndex() {}

    public static boolean isArw(String name) {
        return hasExtension(name, ".arw");
    }

    public static boolean isJpeg(String name) {
        return hasExtension(name, ".jpg") || hasExtension(name, ".jpeg");
    }

    private static boolean hasExtension(String name, String ext) {
        return name.length() > ext.length() && name.toLowerCase(Locale.US).endsWith(ext) && !name.startsWith(".");
    }

    public static String type(String name) {
        return isArw(name) ? TYPE_ARW : isJpeg(name) ? TYPE_JPG : null;
    }

    /** Arbres base de données / vidéo Sony et dot-répertoires : pas des photos. */
    static boolean skipDir(String name) {
        String n = name.toUpperCase(Locale.US);
        return n.equals("PRIVATE") || n.equals("AVF_INFO") || n.equals(APP_DIR) || name.startsWith(".");
    }

    /** Dossier de l'app sur la carte (sync.conf avec mot de passe FTP, état) : jamais servi. */
    public static final String APP_DIR = "REVA";

    /**
     * Vrai si {@code rel} désigne une photo (ARW/JPEG) que le serveur a le droit de servir :
     * aucun segment de dossier exclu (PRIVATE, AVF_INFO, REVA, dot-dirs), feuille de type photo.
     * Tout le reste de la carte (config, base Sony, vidéos…) est refusé.
     */
    public static boolean servable(String rel) {
        if (rel == null || rel.length() == 0) return false;
        String[] seg = rel.split("/", -1);
        for (int i = 0; i < seg.length - 1; i++) if (skipDir(seg[i])) return false;
        String leaf = seg[seg.length - 1];
        return !leaf.startsWith(".") && type(leaf) != null;
    }

    public static List<Entry> scan(StorageRoot root) {
        List<Entry> out = new ArrayList<Entry>();
        Set<String> seen = new HashSet<String>();
        seen.add(root.dir().getPath());
        walk(root, root.dir(), "", 0, out, seen);
        Collections.sort(out, NEWEST_FIRST);
        return out;
    }

    private static void walk(StorageRoot root, File dir, String rel, int depth, List<Entry> out, Set<String> seen) {
        String[] names = dir.list();
        if (names == null) return;
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            File f = new File(dir, name);
            String childRel = rel.length() == 0 ? name : rel + "/" + name;
            if (f.isDirectory()) {
                if (depth + 1 >= MAX_DEPTH || skipDir(name)) continue;
                File canonical = canonical(f);
                if (canonical == null || !root.contains(canonical) || !seen.add(canonical.getPath())) continue;
                walk(root, f, childRel, depth + 1, out, seen);
            } else if (type(name) != null && f.isFile()) {
                File canonical = canonical(f);
                if (canonical == null || !root.contains(canonical)) continue;
                out.add(new Entry(childRel, f.length(), f.lastModified(), type(name)));
            }
        }
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException e) {
            return null;
        }
    }

    /** {@code {"files":[{"path":…,"size":…,"modified":…,"type":…}, …]}} */
    public static String toJson(List<Entry> entries) {
        StringBuilder sb = new StringBuilder(32 + entries.size() * 100);
        sb.append("{\"files\":[");
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"path\":");
            jsonQuote(sb, e.path);
            sb.append(",\"size\":").append(e.size).append(",\"modified\":").append(e.modified);
            sb.append(",\"type\":");
            jsonQuote(sb, e.type);
            sb.append('}');
        }
        sb.append("]}");
        return sb.toString();
    }

    /** Échappement JSON minimal d'une chaîne (guillemets inclus). */
    public static void jsonQuote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }
}
