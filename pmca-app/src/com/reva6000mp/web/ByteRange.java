/*
 * RevA6000mp — embedded web server (Phase 1.3). GPLv3. See LICENSE.
 * Adapted from ByteRange.java de recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

/**
 * A single-range {@code Range: bytes=…} header, interpreted for a file of {@code total}
 * bytes. Allows download resume and browser streaming.
 */
public final class ByteRange {
    public enum Kind { NONE, PARTIAL, UNSATISFIABLE }

    public final Kind kind;
    public final long first; // first byte, inclusive (PARTIAL)
    public final long last;  // last byte, inclusive (PARTIAL)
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
     * Interprets {@code header} (the Range value, or null) for a file of {@code total} bytes.
     * Only a single range "bytes=a-b", "bytes=a-" or "bytes=-n" is handled. Any unknown format
     * => NONE (full 200 response). An out-of-bounds range => UNSATISFIABLE (416).
     */
    public static ByteRange parse(String header, long total) {
        if (header == null) return new ByteRange(Kind.NONE, 0, 0, total);
        String h = header.trim();
        final String pfx = "bytes=";
        if (!h.regionMatches(true, 0, pfx, 0, pfx.length())) return new ByteRange(Kind.NONE, 0, 0, total);
        String spec = h.substring(pfx.length()).trim();
        if (spec.indexOf(',') >= 0) return new ByteRange(Kind.NONE, 0, 0, total); // multiple ranges not handled
        int dash = spec.indexOf('-');
        if (dash < 0) return new ByteRange(Kind.NONE, 0, 0, total);
        String a = spec.substring(0, dash).trim();
        String b = spec.substring(dash + 1).trim();
        try {
            long first, last;
            if (a.length() == 0) {
                // suffix: the last n bytes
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
