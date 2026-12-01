/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 * Conception inspirée de recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

import java.io.UnsupportedEncodingException;

/** Conversions UTF-8 sûres (l'encodage est toujours présent sur Dalvik/JVM). */
public final class Utf8 {
    private Utf8() {}

    public static byte[] bytes(String s) {
        try {
            return s.getBytes("UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }

    public static String string(byte[] b) {
        try {
            return new String(b, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new RuntimeException(e);
        }
    }
}
