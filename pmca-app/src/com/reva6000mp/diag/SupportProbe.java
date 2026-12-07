package com.reva6000mp.diag;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Inventaire en LECTURE SEULE de ce qu'un objet de paramètres accepte (menu de l'app, voie 1 ;
 * docs/menu-app-reglages.md).
 *
 * Le code appelle par réflexion les méthodes publiques SANS argument dont le nom est une lecture :
 * {@code getSupported…}, {@code isSupported…}, {@code is…Supported}, {@code getMax…}, {@code getMin…},
 * ainsi que les lectures de valeur courante {@code get…}/{@code is…}. Aucune méthode {@code set…}
 * n'est jamais appelée. L'appelant ne doit lui passer que des objets de PARAMÈTRES (copies de
 * valeurs, comme {@code Camera.Parameters} ou {@code CameraEx.ParametersModifier}), jamais l'objet
 * caméra lui-même.
 *
 * Java pur, sans android.* : testé hors boîtier avec de fausses classes.
 */
public final class SupportProbe {
    private SupportProbe() {}

    /** Profondeur maximale de rendu des valeurs (objets imbriqués). */
    static final int MAX_DEPTH = 4;
    /** Nombre maximal d'éléments rendus par liste ou tableau. */
    static final int MAX_ITEMS = 256;

    /** Les méthodes jamais appelées, même si leur nom ressemble à une lecture (effets de bord possibles). */
    private static final String[] DENY = {"getClass", "hashCode", "toString", "notify", "notifyAll", "wait"};

    /** Vrai si le nom est celui d'une lecture que l'on accepte d'appeler. */
    static boolean isReadName(String n) {
        if (n.startsWith("set") || n.startsWith("try") || n.startsWith("start") || n.startsWith("stop")) return false;
        for (String d : DENY) if (d.equals(n)) return false;
        return (n.startsWith("get") && n.length() > 3) || (n.startsWith("is") && n.length() > 2);
    }

    /** Catégorie de la lecture, pour trier la sortie : supported, limits, current. */
    static String kind(String n) {
        if (n.startsWith("getSupported") || n.startsWith("isSupported") || n.endsWith("Supported")) return "supported";
        if (n.startsWith("getMax") || n.startsWith("getMin")) return "limits";
        return "current";
    }

    /** Résultat d'une lecture : la valeur rendue en JSON, ou l'erreur. */
    public static final class Entry {
        public final String name, kind, json, error;
        Entry(String name, String kind, String json, String error) {
            this.name = name; this.kind = kind; this.json = json; this.error = error;
        }
    }

    /** Appelle toutes les lectures publiques sans argument de {@code target}, triées par catégorie puis nom. */
    public static List<Entry> probe(Object target) {
        List<Entry> out = new ArrayList<Entry>();
        if (target == null) return out;
        List<Method> ms = new ArrayList<Method>();
        for (Method m : target.getClass().getMethods()) {
            if (m.getParameterTypes().length != 0 || Modifier.isStatic(m.getModifiers())) continue;
            if (m.getReturnType() == Void.TYPE || !isReadName(m.getName())) continue;
            ms.add(m);
        }
        Collections.sort(ms, new Comparator<Method>() {
            public int compare(Method a, Method b) {
                int k = kind(a.getName()).compareTo(kind(b.getName()));
                return k != 0 ? k : a.getName().compareTo(b.getName());
            }
        });
        String prev = null;
        for (Method m : ms) {
            if (m.getName().equals(prev)) continue;      // surcharges covariantes : une seule fois
            prev = m.getName();
            try {
                m.setAccessible(true);
                Object v = m.invoke(target);
                StringBuilder sb = new StringBuilder();
                render(sb, v, 0);
                out.add(new Entry(m.getName(), kind(m.getName()), sb.toString(), null));
            } catch (Throwable t) {
                out.add(new Entry(m.getName(), kind(m.getName()), null, cause(t)));
            }
        }
        return out;
    }

    /** Rendu JSON d'une valeur quelconque (null, nombres, chaînes, tableaux, listes, cartes, objets à champs). */
    static void render(StringBuilder sb, Object v, int depth) {
        if (v == null) { sb.append("null"); return; }
        if (v instanceof Boolean || v instanceof Integer || v instanceof Long || v instanceof Short
                || v instanceof Byte) { sb.append(v); return; }
        if (v instanceof Float || v instanceof Double) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) quote(sb, String.valueOf(d)); else sb.append(v);
            return;
        }
        if (v instanceof CharSequence || v instanceof Character || v instanceof Enum) { quote(sb, String.valueOf(v)); return; }
        if (depth >= MAX_DEPTH) { quote(sb, String.valueOf(v)); return; }
        if (v.getClass().isArray()) {
            int n = Array.getLength(v);
            sb.append('[');
            for (int i = 0; i < n && i < MAX_ITEMS; i++) {
                if (i > 0) sb.append(',');
                render(sb, Array.get(v, i), depth + 1);
            }
            sb.append(']');
            return;
        }
        if (v instanceof Iterable) {
            sb.append('[');
            int i = 0;
            for (Object o : (Iterable<?>) v) {
                if (i >= MAX_ITEMS) break;
                if (i++ > 0) sb.append(',');
                render(sb, o, depth + 1);
            }
            sb.append(']');
            return;
        }
        if (v instanceof Map) {
            sb.append('{');
            int i = 0;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                if (i >= MAX_ITEMS) break;
                if (i++ > 0) sb.append(',');
                quote(sb, String.valueOf(e.getKey()));
                sb.append(':');
                render(sb, e.getValue(), depth + 1);
            }
            sb.append('}');
            return;
        }
        // Objet à champs publics (ex. android.util.Pair, CameraEx.ApertureInfo) : on rend ses champs.
        List<Field> fs = new ArrayList<Field>();
        for (Field f : v.getClass().getFields()) if (!Modifier.isStatic(f.getModifiers())) fs.add(f);
        if (fs.isEmpty()) { quote(sb, String.valueOf(v)); return; }
        Collections.sort(fs, new Comparator<Field>() {
            public int compare(Field a, Field b) { return a.getName().compareTo(b.getName()); }
        });
        sb.append('{');
        for (int i = 0; i < fs.size(); i++) {
            if (i > 0) sb.append(',');
            quote(sb, fs.get(i).getName());
            sb.append(':');
            try {
                render(sb, fs.get(i).get(v), depth + 1);
            } catch (Throwable t) {
                quote(sb, "!" + cause(t));
            }
        }
        sb.append('}');
    }

    /**
     * Rapport JSON complet : {@code sections} = (libellé, objet de paramètres) dans l'ordre ; {@code raw} =
     * chaînes brutes à joindre (ex. {@code Camera.Parameters.flatten()}), libellé → texte.
     */
    public static String report(String model, String firmware, long whenMillis,
                                List<String[]> notes, List<Object[]> sections, List<String[]> raw) {
        StringBuilder sb = new StringBuilder("{\"format\":\"reva-supported-1\",\"model\":");
        quote(sb, model == null ? "?" : model);
        sb.append(",\"firmware\":");
        quote(sb, firmware == null ? "?" : firmware);
        sb.append(",\"time\":").append(whenMillis);
        sb.append(",\"notes\":{");
        for (int i = 0; notes != null && i < notes.size(); i++) {
            if (i > 0) sb.append(',');
            quote(sb, notes.get(i)[0]);
            sb.append(':');
            quote(sb, notes.get(i)[1]);
        }
        sb.append("},\"sections\":{");
        for (int i = 0; sections != null && i < sections.size(); i++) {
            if (i > 0) sb.append(',');
            quote(sb, (String) sections.get(i)[0]);
            sb.append(':');
            Object target = sections.get(i)[1];
            if (target == null) { sb.append("null"); continue; }
            List<Entry> es = probe(target);
            sb.append("{\"class\":");
            quote(sb, target.getClass().getName());
            int ok = 0, err = 0;
            for (Entry e : es) if (e.error == null) ok++; else err++;
            sb.append(",\"read\":").append(ok).append(",\"errors\":").append(err);
            for (String k : new String[] {"supported", "limits", "current"}) {
                sb.append(",\"").append(k).append("\":{");
                boolean first = true;
                for (Entry e : es) {
                    if (!e.kind.equals(k)) continue;
                    if (!first) sb.append(',');
                    first = false;
                    quote(sb, e.name);
                    sb.append(':');
                    if (e.error == null) sb.append(e.json);
                    else { sb.append("{\"error\":"); quote(sb, e.error); sb.append('}'); }
                }
                sb.append('}');
            }
            sb.append('}');
        }
        sb.append("},\"raw\":{");
        for (int i = 0; raw != null && i < raw.size(); i++) {
            if (i > 0) sb.append(',');
            quote(sb, raw.get(i)[0]);
            sb.append(':');
            quote(sb, raw.get(i)[1] == null ? "" : raw.get(i)[1]);
        }
        sb.append("}}");
        return sb.toString();
    }

    /**
     * Nom de la copie sur la carte : {@code SUPnnnnn.JSN}, au format 8.3. La carte de l'A6000 passe par le FUSE
     * Sony « FuFsys », qui n'accepte que des noms 8.3 (mesuré dans l'émulateur le 2026-12-07 : « supported-1.json »
     * et « sup1.json » échouent en ENOENT, « SUP00001.JSN » réussit ; casse convertie en majuscules). {@code existing}
     * = noms déjà présents dans le dossier (casse quelconque) ; on prend le numéro suivant le plus grand, de 1 à
     * 99999, puis on revient à 1.
     */
    public static String copyName(String[] existing) {
        int max = 0;
        if (existing != null) {
            for (String n : existing) {
                if (n == null || n.length() != 12) continue;
                String u = n.toUpperCase(java.util.Locale.ROOT);
                if (!u.startsWith("SUP") || !u.endsWith(".JSN")) continue;
                try {
                    max = Math.max(max, Integer.parseInt(u.substring(3, 8)));
                } catch (NumberFormatException e) {
                    // pas une copie de l'inventaire
                }
            }
        }
        int next = max >= 99999 ? 1 : max + 1;
        return String.format(java.util.Locale.ROOT, "SUP%05d.JSN", next);
    }

    static String cause(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        String m = t.getMessage();
        return t.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        sb.append('"');
    }
}
