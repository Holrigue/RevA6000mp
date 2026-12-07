/*
 * RevA6000mp — embedded web server (Phase 1.3). GPLv3. See LICENSE.
 * Design inspired by recipe-lab-sony-pmca (voxivoid, GPLv3).
 */
package com.reva6000mp.web;

import java.io.UnsupportedEncodingException;

/** Safe UTF-8 conversions (the encoding is always present on Dalvik/JVM). */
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
