/*
 * RevA6000mp — JNI binding to the camera's root shell (librevamp.so, jni/revamp.c). GPLv3, see LICENSE.
 *
 * The command runs as root outside Android's chroot: a path the app sees as /x is /android/x there. It returns at once
 * and prints nothing (the command reports through a file), takes at most 255 characters, and the shell runs one
 * command at a time: a command sent while it is busy is dropped silently.
 */
package com.reva6000mp.mods;

public final class NativeShell {
    private NativeShell() {}

    public static final String ROOT_PREFIX = "/android";
    public static final int MAX_COMMAND = 255;

    private static Throwable loadError;
    static {
        try { System.loadLibrary("revamp"); } catch (Throwable t) { loadError = t; }
    }

    /** null when the native part is there, else why not (APK built without the NDK, or not a camera). */
    public static String unavailable() { return loadError == null ? null : String.valueOf(loadError); }

    /** 0 when the message was handed to the shell; negative or OSAL error code otherwise. */
    public static native int exec(String cmd);
}
