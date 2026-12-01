/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 * Adapté de ByteRange.java de recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

/**
 * Un en-tête {@code Range: bytes=…} d'une seule plage, interprété pour un fichier de
 * {@code total} octets. Permet la reprise de téléchargement et le streaming navigateur.
 */
public final class ByteRange {
    public enum Kind { NONE, PARTIAL, UNSATISFIABLE }

    public final Kind kind;
    public final long first; // premier octet inclus (PARTIAL)
    public final long last;  // dernier octet inclus (PARTIAL)
    public final long total;

    private ByteRange(Kind kind, long first, long last, long total) {
        this.kind = kind;
        this.first = first;
        this.last = last;
        this.total = total;
    }

    public long length() {
        return last - first + 1;
    }

    public String contentRange() {
        return "bytes " + first + "-" + last + "/" + total;
    }

    /**
     * Interprète {@code header} (la valeur de Range, ou null) pour un fichier de {@code total} octets.
     * On ne gère qu'une plage unique « bytes=a-b », « bytes=a- » ou « bytes=-n ». Tout format non
     * reconnu => NONE (réponse 200 complète). Une plage hors limites => UNSATISFIABLE (416).
     */
    public static ByteRange parse(String header, long total) {
        if (header == null) return new ByteRange(Kind.NONE, 0, 0, total);
        String h = header.trim();
        final String pfx = "bytes=";
        if (!h.regionMatches(true, 0, pfx, 0, pfx.length())) return new ByteRange(Kind.NONE, 0, 0, total);
        String spec = h.substring(pfx.length()).trim();
        if (spec.indexOf(',') >= 0) return new ByteRange(Kind.NONE, 0, 0, total); // multi-plages non gérées
        int dash = spec.indexOf('-');
        if (dash < 0) return new ByteRange(Kind.NONE, 0, 0, total);
        String a = spec.substring(0, dash).trim();
        String b = spec.substring(dash + 1).trim();
        try {
            long first, last;
            if (a.length() == 0) {
                // suffixe : les n derniers octets
                if (b.length() == 0) return new ByteRange(Kind.NONE, 0, 0, total);
                long n = Long.parseLong(b);
                if (n <= 0) return new ByteRange(Kind.UNSATISFIABLE, 0, 0, total);
                if (n > total) n = total;
                first = total - n;
                last = total - 1;
            } else {
                first = Long.parseLong(a);
                last = b.length() == 0 ? total - 1 : Long.parseLong(b);
                if (last > total - 1) last = total - 1;
            }
            if (first < 0 || total == 0 || first > last || first >= total) {
                return new ByteRange(Kind.UNSATISFIABLE, 0, 0, total);
            }
            return new ByteRange(Kind.PARTIAL, first, last, total);
        } catch (NumberFormatException e) {
            return new ByteRange(Kind.NONE, 0, 0, total);
        }
    }
}
