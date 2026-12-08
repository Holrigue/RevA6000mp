/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * Navigation of the menu with the camera keys (no touch screen): rail of categories, list of settings,
 * value panel. Holds no camera object: a key gives back an {@link Action} that the activity carries out
 * (write a value, close the menu). Pure Java, tested off-camera.
 *
 * Keys: ▲▼◀▶ and OK, plus the control wheel (NEXT clockwise, PREV counter-clockwise). MENU stays with
 * the activity (it quits the app, as before).
 *  - wheel: walks the rail and the list like ▼▲, and the values like ▶◀; does nothing on the ★ button;
 *  - rail : ▲▼ category, ▶ or OK open the list, ◀ closes the menu;
 *  - list : ▲▼ setting, ▶ or OK open the panel, ◀ back to the rail;
 *  - panel: ◀▶ value, OK apply, ▲ cancel, ▼ go to the ★ button (favourite);
 *  - ★    : OK add/remove from "My menu", ▲ back to the values.
 */
package com.reva6000mp.menu;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashMap;

public final class MenuState {
    public enum Focus { RAIL, LIST, EDIT, FAV }
    public enum Key { UP, DOWN, LEFT, RIGHT, OK, NEXT, PREV }

    /** What the activity has to do after a key. */
    public static final class Action {
        public enum Type { NONE, REDRAW, CLOSE, APPLY, FAVS_CHANGED }
        public final Type type;
        public final Setting setting;
        public final Object value;
        Action(Type type, Setting setting, Object value) {
            this.type = type;
            this.setting = setting;
            this.value = value;
        }
        static final Action NONE = new Action(Type.NONE, null, null);
        static final Action REDRAW = new Action(Type.REDRAW, null, null);
        static final Action CLOSE = new Action(Type.CLOSE, null, null);
    }

    private final Catalog catalog;
    private final Set<String> favs = new LinkedHashSet<String>();
    private Map<String, SettingIO.Value> values = new HashMap<String, SettingIO.Value>();

    private Focus focus = Focus.RAIL;
    private int cat = 1;            // opens on "Shooting"; "My menu" is above
    private int sel = 0;
    private int pending = -1;       // value index chosen in the panel, not yet applied
    /**
     * Status of the last write, shown in the panel: null, or "ui.applying"/"ui.applied"/"ui.failed"/"ui.wrongmode"/
     * "ui.needbracket".
     */
    private String status;
    private String statusDetail;

    public MenuState(Catalog catalog) {
        this.catalog = catalog;
    }

    // ------------------------------------------------------------------ reading

    public Focus focus() { return focus; }

    /**
     * Why the camera kept its own value after a write. The bracket type is only taken while the drive mode is
     * "bracket": otherwise the camera reads back "exposure" (A6000 in M, 2026-12-07; a6000-qemu, 2026-12-08). Any
     * other setting: the mode dial (Auto) locks it.
     */
    public String keptStatus(Setting s) {
        if (s != null && "bracket".equals(s.id)) {
            SettingIO.Value d = values.get("drive");
            if (d == null || !"bracket".equals(String.valueOf(d.current))) return "ui.needbracket";
        }
        return "ui.wrongmode";
    }

    /** A status shown in red: the write failed or the camera kept its own value. */
    public static boolean isError(String status) {
        return "ui.failed".equals(status) || "ui.wrongmode".equals(status) || "ui.needbracket".equals(status);
    }
    public int category() { return cat; }
    public int selected() { return sel; }
    public int pending() { return pending; }
    public String status() { return status; }
    public String statusDetail() { return statusDetail; }
    public Catalog catalog() { return catalog; }
    public Set<String> favourites() { return favs; }

    /** Lines of the current category ("My menu" = favourites in the order they were added). */
    public List<Setting> items() { return items(cat); }

    public List<Setting> items(int c) {
        Catalog.Category k = catalog.category(c);
        if (!Catalog.MINE.equals(k.id)) return k.items;
        List<Setting> l = new ArrayList<Setting>();
        for (String id : favs) {
            Setting s = catalog.find(id);
            if (s != null) l.add(s);
        }
        return l;
    }

    public Setting current() {
        List<Setting> l = items();
        return sel >= 0 && sel < l.size() ? l.get(sel) : null;
    }

    public SettingIO.Value value(String id) { return values.get(id); }

    /** True if the panel can change the value: writable, read without error, with a choice. */
    public boolean editable(Setting s) {
        if (s == null || !s.writable()) return false;
        SettingIO.Value v = values.get(s.id);
        return v != null && v.error == null && v.options.size() > 1;
    }

    // ------------------------------------------------------------------ updates

    public void setValues(Map<String, SettingIO.Value> v) {
        values = new HashMap<String, SettingIO.Value>(v);
        if (focus == Focus.EDIT) {
            Setting s = current();
            if (!editable(s)) { focus = Focus.LIST; pending = -1; }
        }
    }

    public void setValue(String id, SettingIO.Value v) { values.put(id, v); }

    public void setStatus(String status, String detail) {
        this.status = status;
        this.statusDetail = detail;
    }

    public void setFavourites(List<String> ids) {
        favs.clear();
        for (String id : ids) if (catalog.find(id) != null) favs.add(id);
        clampSel();
    }

    // ------------------------------------------------------------------ keys

    public Action key(Key k) {
        if (k == Key.NEXT || k == Key.PREV) {           // control wheel
            boolean next = k == Key.NEXT;
            if (focus == Focus.FAV) return Action.NONE;
            if (focus == Focus.EDIT) k = next ? Key.RIGHT : Key.LEFT;
            else k = next ? Key.DOWN : Key.UP;
        }
        switch (focus) {
            case RAIL: return rail(k);
            case LIST: return list(k);
            case EDIT: return edit(k);
            default: return fav(k);
        }
    }

    private Action rail(Key k) {
        switch (k) {
            case UP:
                if (cat == 0) return Action.NONE;
                cat--; sel = 0; status = null;
                return Action.REDRAW;
            case DOWN:
                if (cat >= catalog.size() - 1) return Action.NONE;
                cat++; sel = 0; status = null;
                return Action.REDRAW;
            case RIGHT:
            case OK:
                if (items().isEmpty()) return Action.NONE;
                focus = Focus.LIST;
                clampSel();
                return Action.REDRAW;
            default:
                return Action.CLOSE;
        }
    }

    private Action list(Key k) {
        int n = items().size();
        switch (k) {
            case UP:
                if (sel <= 0) return Action.NONE;
                sel--; status = null;
                return Action.REDRAW;
            case DOWN:
                if (sel >= n - 1) return Action.NONE;
                sel++; status = null;
                return Action.REDRAW;
            case LEFT:
                focus = Focus.RAIL;
                status = null;
                return Action.REDRAW;
            default:
                Setting s = current();
                if (s == null) return Action.NONE;
                status = null;
                if (editable(s)) {
                    SettingIO.Value v = values.get(s.id);
                    pending = v.index >= 0 ? v.index : 0;
                    focus = Focus.EDIT;
                } else {
                    focus = Focus.FAV;          // read-only line: only the ★ button
                }
                return Action.REDRAW;
        }
    }

    private Action edit(Key k) {
        Setting s = current();
        SettingIO.Value v = s == null ? null : values.get(s.id);
        if (v == null) { focus = Focus.LIST; return Action.REDRAW; }
        int n = v.options.size();
        switch (k) {
            case LEFT:
                if (pending <= 0) return Action.NONE;
                pending--;
                return Action.REDRAW;
            case RIGHT:
                if (pending >= n - 1) return Action.NONE;
                pending++;
                return Action.REDRAW;
            case UP:
                pending = -1;
                focus = Focus.LIST;
                return Action.REDRAW;
            case DOWN:
                focus = Focus.FAV;
                return Action.REDRAW;
            default:
                if (pending < 0 || pending >= n) return Action.NONE;
                Object val = v.options.get(pending);
                focus = Focus.LIST;
                int chosen = pending;
                pending = -1;
                if (chosen == v.index) return Action.REDRAW;      // unchanged: nothing to write
                status = "ui.applying";
                statusDetail = null;
                return new Action(Action.Type.APPLY, s, val);
        }
    }

    private Action fav(Key k) {
        Setting s = current();
        switch (k) {
            case UP:
                if (editable(s)) {
                    SettingIO.Value v = values.get(s.id);
                    if (pending < 0) pending = v.index >= 0 ? v.index : 0;
                    focus = Focus.EDIT;
                } else {
                    focus = Focus.LIST;
                }
                return Action.REDRAW;
            case LEFT:
                pending = -1;
                focus = Focus.LIST;
                return Action.REDRAW;
            case OK:
                if (s == null) return Action.NONE;
                if (!favs.remove(s.id)) favs.add(s.id);
                pending = -1;
                focus = Focus.LIST;
                clampSel();
                if (items().isEmpty()) focus = Focus.RAIL;
                return new Action(Action.Type.FAVS_CHANGED, s, null);
            default:
                return Action.NONE;
        }
    }

    private void clampSel() {
        int n = items().size();
        if (sel >= n) sel = Math.max(0, n - 1);
    }

    // ------------------------------------------------------------------ favourites file

    /** "REVA/FAVS.CFG" content: one id per line (8.3 name: the card refuses long names). */
    public String favouritesText() {
        StringBuilder sb = new StringBuilder();
        for (String id : favs) sb.append(id).append('\n');
        return sb.toString();
    }

    public static List<String> parseFavourites(String text) {
        List<String> l = new ArrayList<String>();
        if (text == null) return l;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.length() > 0 && t.length() < 32 && !l.contains(t)) l.add(t);
        }
        return l;
    }
}
