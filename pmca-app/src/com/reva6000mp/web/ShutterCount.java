/*
 * RevA6000mp — compteur de déclenchements Sony (lecture des métadonnées). GPLv3.
 *
 * Lit le nombre de déclenchements que l'A6000 (et les boîtiers Sony de la même famille)
 * enregistre dans chaque photo : MakerNote Sony, balise 0x9050, bloc CHIFFRÉ.
 * Format repris d'ExifTool (Image::ExifTool::Sony, table Tag9050a — Phil Harvey,
 * licence Perl/Artistic+GPL) :
 *   - chiffrement par substitution d'octets : c = b^3 mod 249 (b <= 248), 249..255 inchangés ;
 *   - ShutterCount  : int32 little-endian à 0x0032, masque 0x00FFFFFF ;
 *   - ShutterCount2 : int32 LE à 0x004C (ILCE-7/7R/7S/7M2/5000/5100/6000/QX1), invalide si
 *     le flash s'est déclenché — FlashStatus = octet 0x0031 du MÊME bloc (bit 0 = déclenché).
 * Lit les JPEG (Exif dans APP1) et les ARW (TIFF). Rien n'est décodé au-delà de quelques
 * Ko ; fichier jamais lu en entier, jamais modifié. Java pur : testable hors boîtier.
 */
package com.reva6000mp.web;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

public final class ShutterCount {

    /** Résultat de lecture. {@code count} = -1 si introuvable. */
    public static final class Result {
        public final String make;
        public final String model;
        /** ShutterCount (0x0032), ou -1. */
        public final int count;
        /** ShutterCount2 (0x004C) si applicable à ce modèle et flash non déclenché, sinon -1. */
        public final int count2;
        /** Vrai si le modèle relève de la table Tag9050a (format connu). */
        public final boolean supportedModel;

        Result(String make, String model, int count, int count2, boolean supportedModel) {
            this.make = make;
            this.model = model;
            this.count = count;
            this.count2 = count2;
            this.supportedModel = supportedModel;
        }

        public boolean found() {
            return count >= 0;
        }
    }

    private static final int TAG_MAKE = 0x010f, TAG_MODEL = 0x0110, TAG_EXIF_IFD = 0x8769,
            TAG_MAKERNOTE = 0x927c, TAG_SONY_9050 = 0x9050;
    static final int OFF_FLASH_STATUS = 0x0031, OFF_COUNT = 0x0032, OFF_COUNT2 = 0x004c;
    private static final int MAX_ENTRIES = 512, MAX_SEGMENTS = 32;

    /** Table de déchiffrement : DECIPHER[c] = b tel que b^3 mod 249 = c (bijection sur 0..248). */
    static final int[] DECIPHER = new int[256];
    static {
        for (int b = 0; b < 256; b++) DECIPHER[b] = b;       // 249..255 inchangés
        for (int b = 0; b < 249; b++) DECIPHER[encipher(b)] = b;
    }

    private ShutterCount() {}

    static int encipher(int b) {
        if (b >= 249) return b;
        return (int) (((long) b * b * b) % 249);
    }

    /** Déchiffre en place un bloc 0x9050/0x94xx. */
    static void decipher(byte[] data) {
        for (int i = 0; i < data.length; i++) data[i] = (byte) DECIPHER[data[i] & 0xff];
    }

    /**
     * Modèles décodés avec la table Tag9050a d'ExifTool (même condition) : tout sauf
     * DSC-*, Stellar, ZV-* et les ILCE/ILCA/ILME récents qui utilisent Tag9050b/c/d.
     */
    static boolean usesTag9050a(String model) {
        if (model == null) return false;
        return !model.matches("^(DSC-|Stellar|ILCE-(1|6100|6300|6400|6500|6600|6700|7C|7M3|7M4|7RM2|7RM3A?|7RM4A?|7RM5|7SM2|7SM3|9|9M2)|ILCA-99M2|ILME-FX3|ZV-).*");
    }

    /** Modèles pour lesquels ShutterCount2 (0x004C) est défini (condition ExifTool). */
    static boolean hasCount2(String model) {
        return model != null && model.matches("^(ILCE-(7(R|S|M2)?|[56]000|5100|QX1))\\b.*");
    }

    /** Lit le compteur d'un JPEG ou d'un ARW. Fichier non pris en charge -> count = -1. */
    public static Result read(File f) throws IOException {
        RandomAccessFile raf = new RandomAccessFile(f, "r");
        try {
            long len = raf.length();
            byte[] sig = new byte[2];
            if (len < 8) return empty();
            raf.seek(0);
            raf.readFully(sig);
            long[] tiff;
            if ((sig[0] & 0xff) == 0xff && (sig[1] & 0xff) == 0xd8) {
                tiff = exifTiff(raf, len);
                if (tiff == null) return empty();
            } else {
                tiff = new long[] { 0, len };          // ARW = TIFF
            }
            return new Tiff(raf, tiff[0], tiff[1]).read();
        } finally {
            raf.close();
        }
    }

    private static Result empty() {
        return new Result(null, null, -1, -1, false);
    }

    /** {début, fin} du TIFF du premier segment APP1 « Exif\0\0 » avant SOS, ou null. */
    private static long[] exifTiff(RandomAccessFile raf, long length) throws IOException {
        byte[] m = new byte[10];
        long p = 2;
        for (int i = 0; i < MAX_SEGMENTS && p + 4 <= length; i++) {
            raf.seek(p);
            raf.readFully(m, 0, 4);
            if ((m[0] & 0xff) != 0xff) return null;
            int marker = m[1] & 0xff;
            if (marker == 0xff) { p++; continue; }
            if (marker == 0xd8 || (marker >= 0xd0 && marker <= 0xd7) || marker == 0x01) { p += 2; continue; }
            if (marker == 0xda || marker == 0xd9) return null;
            int segLen = ((m[2] & 0xff) << 8) | (m[3] & 0xff);
            if (segLen < 2) return null;
            long end = Math.min(p + 2 + segLen, length);
            if (marker == 0xe1 && segLen >= 2 + 6 + 8 && p + 10 <= length) {
                raf.readFully(m, 4, 6);
                if (m[4] == 'E' && m[5] == 'x' && m[6] == 'i' && m[7] == 'f' && m[8] == 0 && m[9] == 0)
                    return new long[] { p + 10, end };
            }
            p = p + 2 + segLen;
        }
        return null;
    }

    /** Lecture bornée d'un TIFF ; offsets relatifs à {@code base}, rien lu au-delà de {@code end}. */
    private static final class Tiff {
        private final RandomAccessFile raf;
        private final long base, end;
        private boolean little;

        Tiff(RandomAccessFile raf, long base, long end) {
            this.raf = raf;
            this.base = base;
            this.end = end;
        }

        Result read() throws IOException {
            byte[] h = new byte[8];
            if (!readAt(0, h)) return empty();
            if (h[0] == 'I' && h[1] == 'I') little = true;
            else if (h[0] == 'M' && h[1] == 'M') little = false;
            else return empty();
            if (u16(h, 0 + 2) != 42) return empty();
            long ifd0 = u32(h, 4);

            String make = null, model = null;
            long exifIfd = -1;
            Entry[] e0 = entries(ifd0);
            for (int i = 0; i < e0.length; i++) {
                if (e0[i].tag == TAG_MAKE) make = ascii(e0[i]);
                else if (e0[i].tag == TAG_MODEL) model = ascii(e0[i]);
                else if (e0[i].tag == TAG_EXIF_IFD) exifIfd = e0[i].value;
            }
            boolean supported = make != null && make.startsWith("SONY") && usesTag9050a(model);
            if (exifIfd <= 0) return new Result(make, model, -1, -1, supported);

            Entry mn = null;
            Entry[] ex = entries(exifIfd);
            for (int i = 0; i < ex.length; i++) {
                if (ex[i].tag == TAG_MAKERNOTE) mn = ex[i];
            }
            if (mn == null || !supported) return new Result(make, model, -1, -1, supported);

            // MakerNote Sony : en-tête « SONY DSC \0\0\0 » (JPEG) -> IFD à +12 ; sinon IFD direct (ARW).
            long mnOff = mn.dataOffset();
            byte[] head = new byte[12];
            long mnIfd = mnOff;
            if (readAt(mnOff, head) && startsWith(head, "SONY ")) mnIfd = mnOff + 12;
            Entry[] me = entries(mnIfd);
            for (int i = 0; i < me.length; i++) {
                if (me[i].tag != TAG_SONY_9050) continue;
                int n = (int) Math.min(me[i].count, 4096);
                if (n < OFF_COUNT2 + 4) n = (int) Math.min(me[i].count, OFF_COUNT + 4);
                if (n < OFF_COUNT + 4) break;
                byte[] data = new byte[n];
                if (!readAt(me[i].dataOffset(), data)) break;
                decipher(data);
                int c1 = (int) (le32(data, OFF_COUNT) & 0x00ffffffL);
                int c2 = -1;
                int flashStatus = data[OFF_FLASH_STATUS] & 0xff;      // comme ExifTool (FlashStatus)
                if (n >= OFF_COUNT2 + 4 && hasCount2(model) && (flashStatus & 0x01) == 0) {
                    c2 = (int) (le32(data, OFF_COUNT2) & 0x00ffffffL);
                }
                return new Result(make, model, c1, c2, supported);
            }
            return new Result(make, model, -1, -1, supported);
        }

        private final class Entry {
            int tag, type;
            long count, value;
            long valueFieldOffset;

            /** Offset (relatif TIFF) des données : en ligne si <= 4 octets, sinon pointeur. */
            long dataOffset() {
                long size = count * typeSize(type);
                return size <= 4 ? valueFieldOffset : value;
            }
        }

        private Entry[] entries(long off) throws IOException {
            byte[] nb = new byte[2];
            if (off < 8 || !readAt(off, nb)) return new Entry[0];
            int n = u16(nb, 0);
            if (n <= 0 || n > MAX_ENTRIES) return new Entry[0];
            byte[] e = new byte[n * 12];
            if (!readAt(off + 2, e)) return new Entry[0];
            Entry[] out = new Entry[n];
            for (int i = 0; i < n; i++) {
                int p = i * 12;
                Entry en = new Entry();
                en.tag = u16(e, p);
                en.type = u16(e, p + 2);
                en.count = u32(e, p + 4);
                en.valueFieldOffset = off + 2 + p + 8;
                en.value = en.type == 3 && en.count <= 2 ? u16(e, p + 8) : u32(e, p + 8);
                out[i] = en;
            }
            return out;
        }

        private String ascii(Entry en) throws IOException {
            int n = (int) Math.min(en.count, 64);
            if (n <= 0) return null;
            byte[] b = new byte[n];
            if (!readAt(en.dataOffset(), b)) return null;
            int len = 0;
            while (len < n && b[len] != 0) len++;
            return new String(b, 0, len, "ISO-8859-1").trim();
        }

        private boolean readAt(long off, byte[] b) throws IOException {
            if (off < 0 || base + off + b.length > end) return false;
            raf.seek(base + off);
            raf.readFully(b);
            return true;
        }

        private int u16(byte[] b, int i) {
            int x = b[i] & 0xff, y = b[i + 1] & 0xff;
            return little ? x | (y << 8) : (x << 8) | y;
        }

        private long u32(byte[] b, int i) {
            long a = b[i] & 0xff, c = b[i + 1] & 0xff, d = b[i + 2] & 0xff, f = b[i + 3] & 0xff;
            return little ? a | (c << 8) | (d << 16) | (f << 24) : (a << 24) | (c << 16) | (d << 8) | f;
        }
    }

    private static int typeSize(int type) {
        switch (type) {
            case 1: case 2: case 6: case 7: return 1;   // BYTE, ASCII, SBYTE, UNDEFINED
            case 3: case 8: return 2;                   // SHORT, SSHORT
            case 4: case 9: case 11: case 13: return 4; // LONG, SLONG, FLOAT, IFD
            case 5: case 10: case 12: return 8;         // RATIONAL, SRATIONAL, DOUBLE
            default: return 1;
        }
    }

    private static long le32(byte[] b, int i) {
        return (b[i] & 0xffL) | ((b[i + 1] & 0xffL) << 8) | ((b[i + 2] & 0xffL) << 16) | ((b[i + 3] & 0xffL) << 24);
    }

    private static boolean startsWith(byte[] b, String s) {
        if (b.length < s.length()) return false;
        for (int i = 0; i < s.length(); i++) if (b[i] != (byte) s.charAt(i)) return false;
        return true;
    }
}
