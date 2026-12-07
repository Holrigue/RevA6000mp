/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * Reads and writes the catalog settings by reflection on the two runtime-parameter objects
 * ({@code Camera.Parameters} and {@code CameraEx.ParametersModifier}). Pure Java: the camera glue gives the
 * objects, then calls {@code setParameters} itself after a write. Tested with fake classes.
 *
 * Rules: a read only calls the setting's own getters; a write only calls the setting's own setter, with a
 * value taken from the list just read, never an excluded value.
 */
package com.reva6000mp.menu;

import java.lang.reflect.Array;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SettingIO {
    private SettingIO() {}

    /** What a read found for one setting. */
    public static final class Value {
        /** Values offered (empty for INFO, or if the list could not be read). */
        public final List<Object> options;
        /** Index of the current value in options, -1 if absent. */
        public final int index;
        /** Current value as read (may be null). */
        public final Object current;
        /** Read error, null if the read worked. */
        public final String error;

        public Value(List<Object> options, int index, Object current, String error) {
            this.options = options == null ? new ArrayList<Object>() : options;
            this.index = index;
            this.current = current;
            this.error = error;
        }

        public static Value error(String e) { return new Value(null, -1, null, e); }
    }

    /** Reads every camera setting of the list; APP and PLANNED lines are skipped. */
    public static Map<String, Value> readAll(List<Setting> settings, Object params, Object modifier) {
        Map<String, Value> m = new LinkedHashMap<String, Value>();
        for (Setting s : settings) {
            if (s.source == Setting.Source.APP || s.source == Setting.Source.PLANNED) continue;
            m.put(s.id, read(s, params, modifier));
        }
        return m;
    }

    public static Value read(Setting s, Object params, Object modifier) {
        Object o = target(s, params, modifier);
        if (o == null) return Value.error(s.source == Setting.Source.MODIFIER ? "ParametersModifier unavailable" : "no parameters");
        Object cur;
        try {
            cur = call(o, s.getter);
        } catch (Throwable t) {
            return Value.error(cause(t));
        }
        if (s.kind == Setting.Kind.INFO) return new Value(null, -1, cur, null);
        List<Object> opts = new ArrayList<Object>();
        try {
            if (s.kind == Setting.Kind.BOOL) {
                opts.add(Boolean.FALSE);
                opts.add(Boolean.TRUE);
            } else if (s.kind == Setting.Kind.RANGE) {
                int min = ((Number) call(o, s.listOrMin)).intValue();
                int max = ((Number) call(o, s.max)).intValue();
                if (max < min || max - min > 400) throw new IllegalStateException("range " + min + ".." + max);
                for (int i = min; i <= max; i++) opts.add(Integer.valueOf(i));
            } else {
                Object l = call(o, s.listOrMin);
                if (l == null) return new Value(null, -1, cur, "not supported (empty list)");
                for (Object v : asList(l)) if (!excluded(s, v)) opts.add(v);
            }
        } catch (Throwable t) {
            return new Value(null, -1, cur, cause(t));
        }
        return new Value(opts, indexOf(opts, cur), cur, null);
    }

    /**
     * Writes a value on the parameter object. The caller then applies the parameters to the camera
     * ({@code Camera.setParameters}). Refuses read-only settings and excluded values.
     */
    public static void write(Setting s, Object params, Object modifier, Object value) throws Exception {
        if (!s.writable()) throw new IllegalStateException(s.id + " is read-only");
        if (value == null) throw new IllegalArgumentException("no value");
        if (excluded(s, value)) throw new IllegalArgumentException(s.id + ": value " + value + " is excluded");
        Object o = target(s, params, modifier);
        if (o == null) throw new IllegalStateException(s.id + ": parameters unavailable");
        Class<?> argType;
        Object arg;
        switch (s.type) {
            case INT:
                argType = int.class;
                arg = Integer.valueOf(((Number) value).intValue());
                break;
            case BOOL:
                argType = boolean.class;
                arg = (Boolean) value;
                break;
            default:
                argType = String.class;
                arg = String.valueOf(value);
        }
        Method m = o.getClass().getMethod(s.setter, argType);
        try {
            m.invoke(o, arg);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception) throw (Exception) c;
            throw e;
        }
    }

    static boolean excluded(Setting s, Object v) {
        String t = String.valueOf(v);
        for (String x : s.excluded) if (x.equals(t)) return true;
        return false;
    }

    static int indexOf(List<Object> opts, Object cur) {
        if (cur == null) return -1;
        String c = String.valueOf(cur);
        for (int i = 0; i < opts.size(); i++) if (String.valueOf(opts.get(i)).equals(c)) return i;
        return -1;
    }

    private static Object target(Setting s, Object params, Object modifier) {
        return s.source == Setting.Source.MODIFIER ? modifier : params;
    }

    private static Object call(Object o, String name) throws Exception {
        Method m = o.getClass().getMethod(name);
        try {
            return m.invoke(o);
        } catch (InvocationTargetException e) {
            Throwable c = e.getCause();
            if (c instanceof Exception) throw (Exception) c;
            throw e;
        }
    }

    @SuppressWarnings("unchecked")
    static List<Object> asList(Object l) {
        if (l instanceof List) return new ArrayList<Object>((List<Object>) l);
        if (l instanceof Object[]) return new ArrayList<Object>(Arrays.asList((Object[]) l));
        if (l.getClass().isArray()) {
            List<Object> r = new ArrayList<Object>();
            for (int i = 0; i < Array.getLength(l); i++) r.add(Array.get(l, i));
            return r;
        }
        throw new IllegalStateException("not a list: " + l.getClass().getName());
    }

    static String cause(Throwable t) {
        while (t.getCause() != null && (t instanceof InvocationTargetException || t.getMessage() == null)) t = t.getCause();
        return t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
    }
}
