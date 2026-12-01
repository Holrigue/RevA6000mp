/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 * Adapté de StorageRoot.java de recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

import java.io.File;
import java.io.IOException;

/**
 * La racine de la carte mémoire et le seul endroit où un chemin de requête devient
 * un fichier. Un chemin doit être relatif, séparé par '/', sans segment vide, "."
 * ou "..", et se résoudre canoniquement (liens suivis) strictement à l'intérieur de
 * la racine ; tout le reste est un 400. Barrière anti-traversée de répertoire.
 */
public final class StorageRoot {
    private static final int MAX_PATH = 1024;

    private final File dir;
    private final String prefix; // chemin racine canonique terminé par un séparateur

    public StorageRoot(File dir) throws IOException {
        this.dir = dir.getCanonicalFile();
        String p = this.dir.getPath();
        this.prefix = p.endsWith(File.separator) ? p : p + File.separator;
    }

    public File dir() {
        return dir;
    }

    /** Vrai si {@code canonical} (déjà canonique) est strictement sous la racine. */
    public boolean contains(File canonical) {
        return canonical.getPath().startsWith(prefix);
    }

    /** Résout un chemin de requête relatif en un fichier canonique sous la racine. Le fichier peut ne pas exister. */
    public File resolve(String rel) throws HttpException {
        if (rel == null || rel.length() == 0) throw new HttpException(400, "empty path");
        if (rel.length() > MAX_PATH) throw new HttpException(400, "path too long");
        if (rel.charAt(0) == '/') throw new HttpException(400, "absolute path");
        if (rel.indexOf('\\') >= 0 || rel.indexOf('\0') >= 0) throw new HttpException(400, "bad character in path");
        String[] segments = rel.split("/", -1);
        for (int i = 0; i < segments.length; i++) {
            String s = segments[i];
            if (s.length() == 0 || s.equals(".") || s.equals("..")) throw new HttpException(400, "bad path segment");
        }
        File canonical;
        try {
            canonical = new File(dir, rel.replace('/', File.separatorChar)).getCanonicalFile();
        } catch (IOException e) {
            throw new HttpException(400, "unresolvable path");
        }
        if (!contains(canonical)) throw new HttpException(400, "path escapes storage");
        return canonical;
    }
}
