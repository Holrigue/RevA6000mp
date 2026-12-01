/*
 * RevA6000mp — fichiers de test synthétiques « façon Sony » (JPEG et ARW). GPLv3.
 *
 * Construit un TIFF/Exif minimal : IFD0 (Make, Model, ExifIFD) -> ExifIFD (Flash,
 * MakerNote) -> MakerNote Sony (avec ou sans en-tête « SONY DSC ») -> bloc 0x9050 de
 * 944 octets CHIFFRÉ (b^3 mod 249), compteur à 0x32 et 0x4C. Sert aux tests Java ET à
 * la vérification croisée avec ExifTool (main() écrit les fichiers sur disque).
 */
package com.reva6000mp.test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;

public final class SonyFixtures {
    private SonyFixtures() {}

    /** JPEG minimal avec Exif dans APP1 (MakerNote avec en-tête « SONY DSC \0\0\0 »). */
    public static byte[] jpeg(String model, int count, int count2, boolean flashFired) throws Exception {
        byte[] tiff = tiff(model, count, count2, flashFired, true);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0xFF); out.write(0xD8);                       // SOI
        int segLen = 2 + 6 + tiff.length;
        out.write(0xFF); out.write(0xE1);                       // APP1
        out.write((segLen >> 8) & 0xff); out.write(segLen & 0xff);
        out.write(new byte[] { 'E', 'x', 'i', 'f', 0, 0 });
        out.write(tiff);
        out.write(0xFF); out.write(0xD9);                       // EOI
        return out.toByteArray();
    }

    /** « ARW » minimal : TIFF dont le MakerNote n'a pas d'en-tête (comme les ARW réels). */
    public static byte[] arw(String model, int count, int count2, boolean flashFired) throws Exception {
        return tiff(model, count, count2, flashFired, false);
    }

    static byte[] tiff(String model, int count, int count2, boolean flashFired, boolean sonyHeader) {
        byte[] t = new byte[4096];
        t[0] = 'I'; t[1] = 'I'; le16(t, 2, 42); le32(t, 4, 8);
        // IFD0 @8 : Make, Model, ExifIFD
        int ifd0 = 8, ifd0Size = 2 + 3 * 12 + 4;
        int makeOff = ifd0 + ifd0Size;                          // 50
        byte[] make = ascii("SONY");
        int modelOff = even(makeOff + make.length);
        byte[] mdl = ascii(model);
        int exifOff = even(modelOff + mdl.length);
        le16(t, ifd0, 3);
        entry(t, ifd0 + 2, 0x010f, 2, make.length, makeOff);
        entry(t, ifd0 + 14, 0x0110, 2, mdl.length, modelOff);
        entry(t, ifd0 + 26, 0x8769, 4, 1, exifOff);
        le32(t, ifd0 + 38, 0);
        System.arraycopy(make, 0, t, makeOff, make.length);
        System.arraycopy(mdl, 0, t, modelOff, mdl.length);
        // ExifIFD : Flash (0x9209) puis MakerNote (0x927c), triés.
        int exifSize = 2 + 2 * 12 + 4;
        int mnOff = even(exifOff + exifSize);
        int mnHeader = sonyHeader ? 12 : 0;
        int mnIfd = mnOff + mnHeader;
        int mnEntries = 3;                                       // > 1 : un IFD Sony réel n'en a jamais 1
        int mnIfdSize = 2 + mnEntries * 12 + 4;
        int dataOff = even(mnIfd + mnIfdSize);
        int dataLen = 944;
        int mnLen = (dataOff + dataLen) - mnOff;
        le16(t, exifOff, 2);
        entry(t, exifOff + 2, 0x9209, 3, 1, flashFired ? 0x0001 : 0x0010);
        entry(t, exifOff + 14, 0x927c, 7, mnLen, mnOff);
        le32(t, exifOff + 26, 0);
        if (sonyHeader) {
            byte[] h = { 'S', 'O', 'N', 'Y', ' ', 'D', 'S', 'C', ' ', 0, 0, 0 };
            System.arraycopy(h, 0, t, mnOff, 12);
        }
        // IFD MakerNote : 2 balises neutres + 0x9050.
        le16(t, mnIfd, mnEntries);
        entry(t, mnIfd + 2, 0x0102, 4, 1, 0);                   // Quality (neutre)
        entry(t, mnIfd + 14, 0x0104, 4, 1, 0);                  // FlashExposureComp (neutre)
        entry(t, mnIfd + 26, 0x9050, 7, dataLen, dataOff);
        le32(t, mnIfd + 38, 0);
        // Bloc 0x9050 en clair puis chiffré.
        byte[] plain = new byte[dataLen];
        plain[0x31] = (byte) (flashFired ? 65 : 64);           // FlashStatus : flash intégré (bit0 = déclenché)
        le32(plain, 0x32, count);
        le32(plain, 0x4c, count2);
        for (int i = 0; i < dataLen; i++) t[dataOff + i] = (byte) encipher(plain[i] & 0xff);
        byte[] out = new byte[dataOff + dataLen];
        System.arraycopy(t, 0, out, 0, out.length);
        return out;
    }

    static int encipher(int b) {
        return b >= 249 ? b : (int) (((long) b * b * b) % 249);
    }

    private static int even(int v) { return (v + 1) & ~1; }

    private static byte[] ascii(String s) {
        byte[] b = new byte[s.length() + 1];
        for (int i = 0; i < s.length(); i++) b[i] = (byte) s.charAt(i);
        return b;
    }

    private static void entry(byte[] b, int o, int tag, int type, int count, int value) {
        le16(b, o, tag); le16(b, o + 2, type); le32(b, o + 4, count);
        if (type == 3 && count == 1) { le16(b, o + 8, value); le16(b, o + 10, 0); } else le32(b, o + 8, value);
    }

    private static void le16(byte[] b, int o, int v) { b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); }

    private static void le32(byte[] b, int o, long v) {
        b[o] = (byte) v; b[o + 1] = (byte) (v >> 8); b[o + 2] = (byte) (v >> 16); b[o + 3] = (byte) (v >> 24);
    }

    /** Écrit les fichiers de vérification croisée : java ... SonyFixtures <dossier>. */
    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        dir.mkdirs();
        write(new File(dir, "a6000.jpg"), jpeg("ILCE-6000", 23456, 23450, false));
        write(new File(dir, "a6000.arw"), arw("ILCE-6000", 23456, 23450, false));
        write(new File(dir, "a6000-flash.jpg"), jpeg("ILCE-6000", 777, 770, true));
        write(new File(dir, "big.jpg"), jpeg("ILCE-6000", 0x00ABCDEF, 5, false));
        write(new File(dir, "a6300.jpg"), jpeg("ILCE-6300", 1234, 1234, false));
    }

    private static void write(File f, byte[] b) throws Exception {
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(b); } finally { o.close(); }
    }
}
