/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * One menu line: what it shows and, for a camera setting, which runtime-parameter methods read and
 * write it (layer A, docs/app-menu-settings.md §2). Pure Java, no android.*: tested off-camera.
 */
package com.reva6000mp.menu;

public final class Setting {
    /** Where the value comes from. */
    public enum Source {
        /** {@code CameraEx.ParametersModifier} (Sony). */
        MODIFIER,
        /** {@code android.hardware.Camera.Parameters}. */
        PARAMS,
        /** Supplied by the app (network address, PIN, versions…): never written to the camera. */
        APP,
        /** Not available yet: shown with a note, nothing is read or written. */
        PLANNED
    }

    /** How the value list is built. */
    public enum Kind {
        /** {@code getSupported…()} gives the list. */
        LIST,
        /** Every integer from {@code getMin…()} to {@code getMax…()}. */
        RANGE,
        /** false / true. */
        BOOL,
        /** Shown only. */
        INFO
    }

    /** Value type passed to the setter. */
    public enum Type { STRING, INT, BOOL }

    public final String id;
    public final Source source;
    public final Kind kind;
    public final Type type;
    /** Read method, e.g. "getISOSensitivity" (null for APP / PLANNED). */
    public final String getter;
    /** LIST: "getSupported…"; RANGE: "getMin…" (null otherwise). */
    public final String listOrMin;
    /** RANGE: "getMax…" (null otherwise). */
    public final String max;
    /** Write method, e.g. "setISOSensitivity"; null = read-only. */
    public final String setter;
    /** Values never offered, even if the camera lists them (e.g. "raw": see CameraExCapture.checkQuality). */
    public final String[] excluded;

    private Setting(String id, Source source, Kind kind, Type type, String getter, String listOrMin, String max,
                    String setter, String[] excluded) {
        this.id = id;
        this.source = source;
        this.kind = kind;
        this.type = type;
        this.getter = getter;
        this.listOrMin = listOrMin;
        this.max = max;
        this.setter = setter;
        this.excluded = excluded == null ? new String[0] : excluded;
    }

    public boolean writable() { return setter != null; }

    /** A setting whose values come from a {@code getSupported…()} list. */
    public static Setting list(String id, Source src, Type type, String name, String supported, boolean writable) {
        return new Setting(id, src, Kind.LIST, type, "get" + name, supported, null,
                writable ? "set" + name : null, null);
    }

    /** A setting from min to max, step 1. */
    public static Setting range(String id, Source src, String name, String min, String max, boolean writable) {
        return new Setting(id, src, Kind.RANGE, Type.INT, "get" + name, min, max,
                writable ? "set" + name : null, null);
    }

    /** An on/off setting. */
    public static Setting bool(String id, Source src, String name, boolean writable) {
        return new Setting(id, src, Kind.BOOL, Type.BOOL, "get" + name, null, null,
                writable ? "set" + name : null, null);
    }

    /** A read-only camera value (shown as text). */
    public static Setting read(String id, Source src, String getter) {
        return new Setting(id, src, Kind.INFO, Type.STRING, getter, null, null, null, null);
    }

    /** A value supplied by the app (address, PIN, version). */
    public static Setting app(String id) {
        return new Setting(id, Source.APP, Kind.INFO, Type.STRING, null, null, null, null, null);
    }

    /** A line announced but not built yet. */
    public static Setting planned(String id) {
        return new Setting(id, Source.PLANNED, Kind.INFO, Type.STRING, null, null, null, null, null);
    }

    /** Same setting, with values never offered. */
    public Setting without(String... values) {
        return new Setting(id, source, kind, type, getter, listOrMin, max, setter, values);
    }
}
