/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * Draws the validated mockup: top bar, vertical rail of 7 categories, list of settings, value panel,
 * key hints. Palette chosen by the user: graphite, brick orange, concrete, taupe. Logical space 854 × 480
 * (16:9): the A6000 shows the 640 × 480 app surface stretched to its 16:9 screen, so the Android side
 * squeezes x by 0.75 and the menu looks right on the camera. Pure Java (through {@link Gfx}).
 */
package com.reva6000mp.menu;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.reva6000mp.web.I18n;

public final class MenuRenderer {
    public static final float W = 854, H = 480;

    // Palette (mockup of 2026-12-07). Backgrounds pure black (owner's choice, 2026-12-08: easier to read);
    // graphite is kept for what stands out: the selected row, tiles, pills, value box and dividers.
    static final int BLACK = 0xFF000000;
    static final int GRAPHITE = 0xFF2C2C2C;
    static final int GRAPHITE_LIGHT = 0xFF3A3836;
    static final int ORANGE = 0xFFEE7828;
    static final int CONCRETE = 0xFFC5BAAA;
    static final int TAUPE = 0xFF806D61;
    static final int TEXT = 0xFFF2EEE8;
    static final int RED = 0xFFE0533D;

    private static final float TOP = 44, BOTTOM = 448;
    private static final float RAIL_W = 168;
    private static final float LIST_X = 176, LIST_W = 342;
    private static final float PANEL_X = 526, PANEL_W = 320;
    private static final float ROW_H = 42;

    private MenuRenderer() {}

    /**
     * @param appInfo values of the APP lines (url, pin, wifi, model, firmware, appversion, language)
     * @param topRight short text on the right of the top bar (e.g. "ILCE-6000 · 3.21")
     * @param loading true while the camera values are being read
     */
    public static void draw(Gfx g, MenuState st, I18n.Lang lang, Map<String, String> appInfo, String topRight,
                            boolean loading) {
        g = Legible.of(g);
        g.fillRect(0, 0, W, H, BLACK);
        topBar(g, st, lang, topRight);
        rail(g, st, lang);
        list(g, st, lang, appInfo, loading);
        panel(g, st, lang, appInfo, loading);
        hints(g, st, lang);
    }

    private static void topBar(Gfx g, MenuState st, I18n.Lang lang, String topRight) {
        g.fillRect(0, 0, W, TOP, BLACK);
        g.fillRound(14, 9, 26, 26, 5, ORANGE);
        g.text("M", 19.5f, 29, 18, true, BLACK);
        String name = MenuText.category(lang, st.catalog().category(st.category()).id);
        g.text(name.toUpperCase(), 52, 30, 19, true, TEXT);
        if (topRight != null) {
            float w = g.textWidth(topRight, 14, false);
            g.text(topRight, W - 16 - w, 28, 14, false, CONCRETE);
        }
        g.fillRect(0, TOP - 2, W, 2, ORANGE);
    }

    private static void rail(Gfx g, MenuState st, I18n.Lang lang) {
        g.fillRect(0, TOP, RAIL_W, BOTTOM - TOP, BLACK);
        g.fillRect(RAIL_W - 1, TOP + 8, 1, BOTTOM - TOP - 16, GRAPHITE);
        Catalog c = st.catalog();
        float h = (BOTTOM - TOP - 16) / c.size();
        for (int i = 0; i < c.size(); i++) {
            float y = TOP + 8 + i * h;
            boolean on = i == st.category();
            if (on) {
                g.fillRound(8, y + 3, RAIL_W - 16, h - 6, 6, st.focus() == MenuState.Focus.RAIL ? GRAPHITE_LIGHT : GRAPHITE);
                g.fillRect(8, y + 9, 4, h - 18, ORANGE);
                if (st.focus() == MenuState.Focus.RAIL) g.strokeRound(8, y + 3, RAIL_W - 16, h - 6, 6, 2, ORANGE);
            }
            String label = MenuText.category(lang, c.category(i).id);
            g.text(label, 22, y + h / 2 + 6, 16, on, on ? TEXT : CONCRETE);
        }
    }

    private static void list(Gfx g, MenuState st, I18n.Lang lang, Map<String, String> appInfo, boolean loading) {
        List<Setting> items = st.items();
        if (items.isEmpty()) {
            wrap(g, MenuText.t(lang, "ui.empty.mine"), LIST_X + 12, TOP + 40, LIST_W - 24, 15, false, CONCRETE, 21);
            return;
        }
        int visible = (int) ((BOTTOM - TOP - 12) / ROW_H);
        int sel = st.selected();
        int first = Math.max(0, Math.min(sel - visible / 2, items.size() - visible));
        boolean listFocus = st.focus() != MenuState.Focus.RAIL;
        for (int r = 0; r < visible && first + r < items.size(); r++) {
            int i = first + r;
            Setting s = items.get(i);
            float y = TOP + 8 + r * ROW_H;
            boolean on = i == sel;
            if (on) {
                g.fillRound(LIST_X, y + 2, LIST_W, ROW_H - 4, 6, listFocus ? GRAPHITE_LIGHT : 0xFF333130);
                if (listFocus) g.fillRect(LIST_X, y + 8, 4, ROW_H - 16, ORANGE);
            }
            float tx = LIST_X + 14;
            if (st.favourites().contains(s.id)) {
                g.text("★", tx, y + 27, 13, false, ORANGE);
                tx += 16;
            }
            String label = MenuText.setting(lang, s);
            g.text(label, tx, y + 27, 16, on, s.source == Setting.Source.PLANNED ? TAUPE : TEXT);
            String val = shortValue(st, lang, s, appInfo, loading);
            float vw = g.textWidth(val, 15, false);
            float max = LIST_W - 28 - g.textWidth(label, 16, on) - (tx - LIST_X);
            if (vw > max) { val = fit(g, val, 15, max); vw = g.textWidth(val, 15, false); }
            g.text(val, LIST_X + LIST_W - 12 - vw, y + 27, 15, false, valueColor(st, s));
        }
        if (first > 0) g.text("▲", LIST_X + LIST_W / 2 - 6, TOP + 10, 11, false, TAUPE);
        if (first + visible < items.size()) g.text("▼", LIST_X + LIST_W / 2 - 6, BOTTOM - 2, 11, false, TAUPE);
    }

    private static int valueColor(MenuState st, Setting s) {
        if (s.source == Setting.Source.PLANNED) return TAUPE;
        SettingIO.Value v = st.value(s.id);
        if (v != null && v.error != null && v.current == null) return RED;
        return s.writable() ? CONCRETE : TAUPE;
    }

    private static String shortValue(MenuState st, I18n.Lang lang, Setting s, Map<String, String> appInfo, boolean loading) {
        switch (s.source) {
            case PLANNED: return MenuText.t(lang, "ui.planned");
            case APP: {
                String v = appInfo == null ? null : appInfo.get(s.id);
                return v == null ? "—" : v.replace('\n', ' ').replace("  ", " ").trim();
            }
            default: {
                SettingIO.Value v = st.value(s.id);
                if (v == null) return loading ? "…" : "—";
                if (v.current == null && v.error != null) return MenuText.t(lang, "ui.unavailable");
                return MenuText.value(lang, s, v.current);
            }
        }
    }

    private static void panel(Gfx g, MenuState st, I18n.Lang lang, Map<String, String> appInfo, boolean loading) {
        g.fillRound(PANEL_X, TOP + 8, PANEL_W, BOTTOM - TOP - 16, 10, BLACK);
        g.strokeRound(PANEL_X, TOP + 8, PANEL_W, BOTTOM - TOP - 16, 10, 1, GRAPHITE_LIGHT);
        Setting s = st.focus() == MenuState.Focus.RAIL ? null : st.current();
        float x = PANEL_X + 18, w = PANEL_W - 36;
        if (s == null) {
            Catalog.Category c = st.catalog().category(st.category());
            g.text(MenuText.category(lang, c.id), x, TOP + 46, 20, true, TEXT);
            g.text(st.items().size() + " " + MenuText.t(lang, st.items().size() == 1 || (lang == I18n.Lang.FR && st.items().isEmpty()) ? "ui.count.one" : "ui.count.many"), x, TOP + 74, 14, false, TAUPE);
            if (loading) g.text(MenuText.t(lang, "ui.loading"), x, BOTTOM - 26, 14, false, CONCRETE);
            return;
        }
        g.text(fit(g, MenuText.setting(lang, s), 20, w), x, TOP + 46, 20, true, TEXT);
        float y = TOP + 70;
        String note = note(lang, s);
        if (note != null) {
            y = wrap(g, note, x, y, w, 13, false, s.writable() ? TAUPE : CONCRETE, 18) + 4;
        }
        SettingIO.Value v = st.value(s.id);
        if (s.source == Setting.Source.APP || s.source == Setting.Source.PLANNED || !st.editable(s)) {
            String big = shortValue(st, lang, s, appInfo, loading);
            y = wrap(g, big, x, y + 26, w, 22, true, s.source == Setting.Source.PLANNED ? TAUPE : ORANGE, 28);
            if (v != null && v.error != null) y = wrap(g, v.error, x, y + 8, w, 12, false, RED, 16);
        } else {
            y = values(g, st, lang, s, v, x, y + 8, w);
        }
        favButton(g, st, lang, s, x, w);
        String status = st.status();
        if (status != null) {
            int col = MenuState.isError(status) ? RED : "ui.applied".equals(status) ? ORANGE : CONCRETE;
            String t = MenuText.t(lang, status) + (st.statusDetail() == null ? "" : " : " + st.statusDetail());
            wrap(g, t, x, BOTTOM - 96, w, 13, false, col, 17);
        }
    }

    /** Values: pills when they fit on 3 rows, else a carousel (◀ value ▶) with its position. */
    private static float values(Gfx g, MenuState st, I18n.Lang lang, Setting s, SettingIO.Value v,
                                float x, float y, float w) {
        boolean editing = st.focus() == MenuState.Focus.EDIT;
        int pend = editing ? st.pending() : -1;
        List<String> labels = new ArrayList<String>();
        for (Object o : v.options) labels.add(MenuText.value(lang, s, o));
        // Try pills
        float px = x, py = y + 4, ph = 30, gap = 8;
        int rows = 1;
        for (String l : labels) {
            float pw = g.textWidth(l, 14, true) + 22;
            if (px + pw > x + w) { rows++; px = x; }
            px += pw + gap;
        }
        if (rows <= 3) {
            px = x;
            for (int i = 0; i < labels.size(); i++) {
                String l = labels.get(i);
                float pw = g.textWidth(l, 14, true) + 22;
                if (px + pw > x + w) { px = x; py += ph + gap; }
                boolean cur = i == v.index, sel = i == pend;
                if (sel) g.fillRound(px, py, pw, ph, ph / 2, ORANGE);
                else g.fillRound(px, py, pw, ph, ph / 2, GRAPHITE_LIGHT);
                if (cur && !sel) g.strokeRound(px, py, pw, ph, ph / 2, 2, ORANGE);
                g.text(l, px + 11, py + 20, 14, sel || cur, sel ? BLACK : cur ? TEXT : CONCRETE);
                px += pw + gap;
            }
            return py + ph;
        }
        int i = pend >= 0 ? pend : Math.max(0, v.index);
        String big = labels.get(i);
        float bw = g.textWidth(big, 30, true);
        float cy = y + 48;
        g.fillRound(x, y + 6, w, 62, 10, editing ? GRAPHITE_LIGHT : GRAPHITE);
        if (editing) g.strokeRound(x, y + 6, w, 62, 10, 2, ORANGE);
        g.text(big, x + (w - bw) / 2, cy, 30, true, editing ? ORANGE : TEXT);
        g.text("◀", x + 12, cy - 4, 18, false, i > 0 ? CONCRETE : GRAPHITE_LIGHT);
        g.text("▶", x + w - 26, cy - 4, 18, false, i < labels.size() - 1 ? CONCRETE : GRAPHITE_LIGHT);
        String pos = (i + 1) + " / " + labels.size()
                + (v.index >= 0 && i != v.index ? "   (" + labels.get(v.index) + ")" : "");
        g.text(pos, x + 4, y + 92, 13, false, TAUPE);
        return y + 96;
    }

    private static void favButton(Gfx g, MenuState st, I18n.Lang lang, Setting s, float x, float w) {
        boolean on = st.focus() == MenuState.Focus.FAV;
        String t = MenuText.t(lang, st.favourites().contains(s.id) ? "ui.fav.remove" : "ui.fav.add");
        float y = BOTTOM - 62;
        g.fillRound(x, y, w, 34, 8, on ? ORANGE : GRAPHITE);
        if (!on) g.strokeRound(x, y, w, 34, 8, 1, TAUPE);
        g.text(fit(g, t, 14, w - 24), x + 12, y + 23, 14, on, on ? BLACK : CONCRETE);
    }

    static String note(I18n.Lang lang, Setting s) {
        if (s.source == Setting.Source.PLANNED) return MenuText.t(lang, "ui.planned." + s.id);
        if (s.source == Setting.Source.APP) return "language".equals(s.id) ? MenuText.t(lang, "ui.app.language") : null;
        if (!s.writable()) {
            String k = "ui.readonly." + s.id;
            return MenuText.has(k) ? MenuText.t(lang, k) : MenuText.t(lang, "ui.readonly");
        }
        return MenuText.t(lang, "ui.session");
    }

    private static void hints(Gfx g, MenuState st, I18n.Lang lang) {
        g.fillRect(0, BOTTOM, W, H - BOTTOM, BLACK);
        g.fillRect(0, BOTTOM, W, 1, GRAPHITE);
        String k;
        switch (st.focus()) {
            case RAIL: k = "hint.rail"; break;
            case LIST: k = "hint.list"; break;
            case EDIT: k = "hint.edit"; break;
            default: k = "hint.fav";
        }
        g.text(fit(g, MenuText.t(lang, k), 14, W - 32), 16, H - 10, 14, false, CONCRETE);
    }

    // ------------------------------------------------------------------ text helpers

    /** Word wrap; returns the y of the last baseline. */
    static float wrap(Gfx g, String s, float x, float y, float w, float size, boolean bold, int col, float lh) {
        String[] words = s.split(" ");
        StringBuilder line = new StringBuilder();
        float yy = y;
        boolean any = false;
        for (String word : words) {
            String t = line.length() == 0 ? word : line + " " + word;
            if (g.textWidth(t, size, bold) > w && line.length() > 0) {
                g.text(line.toString(), x, yy, size, bold, col);
                yy += lh;
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(t);
            }
            any = true;
        }
        if (any) g.text(fit(g, line.toString(), size, w), x, yy, size, bold, col);
        return yy;
    }

    static String fit(Gfx g, String s, float size, float w) {
        if (g.textWidth(s, size, false) <= w) return s;
        String t = s;
        while (t.length() > 1 && g.textWidth(t + "…", size, false) > w) t = t.substring(0, t.length() - 1);
        return t + "…";
    }
}
