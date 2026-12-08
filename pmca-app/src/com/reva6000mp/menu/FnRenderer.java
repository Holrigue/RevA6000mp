/*
 * RevA6000mp — quick Fn screen renderer. GPLv3. See LICENSE.
 *
 * Mockup "Fn rapide (par-dessus la visée)": live-view area with a thirds grid, top bar (title, live ISO),
 * value bar (selected tile, ◀ value ▶ or pills), 6 × 2 tiles with an orange dot on the RevA6000mp tiles.
 * The app does not show the sensor image yet: the live-view area is a dark placeholder. Same logical
 * 854 × 480 space and palette as MenuRenderer. Pure Java.
 */
package com.reva6000mp.menu;

import java.util.ArrayList;
import java.util.List;

import com.reva6000mp.monitor.PreviewHistogram;
import com.reva6000mp.web.I18n;

import static com.reva6000mp.menu.MenuRenderer.BLACK;
import static com.reva6000mp.menu.MenuRenderer.CONCRETE;
import static com.reva6000mp.menu.MenuRenderer.GRAPHITE;
import static com.reva6000mp.menu.MenuRenderer.GRAPHITE_LIGHT;
import static com.reva6000mp.menu.MenuRenderer.H;
import static com.reva6000mp.menu.MenuRenderer.ORANGE;
import static com.reva6000mp.menu.MenuRenderer.RED;
import static com.reva6000mp.menu.MenuRenderer.TAUPE;
import static com.reva6000mp.menu.MenuRenderer.TEXT;
import static com.reva6000mp.menu.MenuRenderer.W;

public final class FnRenderer {
    private static final float TOP = 40;
    private static final float BAR_Y = 250, BAR_H = 56;
    private static final float GRID_Y = 312, TILE_H = 66, GAP = 6, SIDE = 12;
    private static final float HINT_Y = 456;

    private FnRenderer() {}

    public static void draw(Gfx g, FnState st, I18n.Lang lang, String topRight, boolean loading) {
        draw(g, st, lang, topRight, loading, false);
    }

    public static void draw(Gfx g, FnState st, I18n.Lang lang, String topRight, boolean loading, boolean live) {
        draw(g, st, lang, topRight, loading, live, null);
    }

    /**
     * @param live the camera's live view runs behind: its area is left clear (only the thirds grid).
     * @param hist the camera's own histogram (preview analysis), drawn in the live-view area's corner; null = none.
     */
    public static void draw(Gfx g, FnState st, I18n.Lang lang, String topRight, boolean loading, boolean live,
            PreviewHistogram hist) {
        g = Legible.of(g);
        MenuState m = st.menu();
        // Live-view area with a thirds grid: the camera image behind it, or a placeholder
        if (live) g.fillRect(0, BAR_Y, W, H - BAR_Y, BLACK);
        else g.fillRect(0, 0, W, H, BLACK);
        for (int i = 1; i <= 2; i++) {
            g.fillRect(W * i / 3, TOP, 1, BAR_Y - TOP, live ? 0x80F2EEE8 : 0x40C5BAAA);
            g.fillRect(0, TOP + (BAR_Y - TOP) * i / 3, W, 1, live ? 0x80F2EEE8 : 0x40C5BAAA);
        }
        if (!live || loading) {
            String lv = MenuText.t(lang, loading ? "ui.loading" : "fn.liveview");
            g.text(lv, (W - g.textWidth(lv, 14, false)) / 2, TOP + (BAR_Y - TOP) / 2 + 5, 14, false, TAUPE);
        }

        if (live && !loading && hist != null) histogram(g, hist);

        // Top bar
        g.fillRect(0, 0, W, TOP, 0xCC000000);
        g.fillRound(14, 8, 34, 24, 5, ORANGE);
        g.text("Fn", 19, 26, 16, true, BLACK);
        g.text(MenuText.t(lang, "fn.title"), 58, 27, 17, true, TEXT);
        String iso = isoText(m, lang);
        String right = (topRight == null ? "" : topRight + "   ") + iso;
        g.text(right, W - 16 - g.textWidth(right, 15, true), 27, 15, true, CONCRETE);

        bar(g, st, lang);
        tiles(g, st, lang, loading);

        g.fillRect(0, HINT_Y - 4, W, H - HINT_Y + 4, BLACK);
        g.text(MenuRenderer.fit(g, MenuText.t(lang, st.editing() ? "hint.fn.edit" : "hint.fn.grid"), 13, W - 32), 16, H - 8, 13, false, CONCRETE);
    }

    static final float HIST_W = 176, HIST_H = 84;
    private static final int HIST_COLS = 64;

    /**
     * Camera histogram in the live-view area's top-right corner: luminance filled, R, G and B as thin lines, a red
     * edge and percentage where highlights clip (last bin) or shadows are crushed (first bin), past CLIP_WARN.
     */
    static void histogram(Gfx g, PreviewHistogram h) {
        float x = W - SIDE - HIST_W, y = TOP + 10, pad = 6;
        float iw = HIST_W - 2 * pad, ih = HIST_H - 2 * pad - 14;
        g.fillRound(x, y, HIST_W, HIST_H, 6, 0xB0000000);
        int cols = Math.min(HIST_COLS, h.bins);
        float cw = iw / cols, base = y + pad + ih;
        float[] lum = h.columns(h.y, cols);
        for (int i = 0; i < cols; i++) {
            float bh = lum[i] * ih;
            if (bh > 0) g.fillRect(x + pad + i * cw, base - bh, cw, bh, 0xB0F2EEE8);
        }
        int[][] ch = {h.r, h.g, h.b};
        int[] col = {0xE0FF5A4E, 0xE05EDB6A, 0xE05A9CFF};
        for (int k = 0; k < 3; k++) {
            float[] c = h.columns(ch[k], cols);
            if (c == null) continue;
            for (int i = 0; i < cols; i++) g.fillRect(x + pad + i * cw, base - c[i] * ih - 1, cw, 1.5f, col[k]);
        }
        g.fillRect(x + pad, base, iw, 1, 0x80C5BAAA);
        boolean hi = h.highlights() >= PreviewHistogram.CLIP_WARN, lo = h.shadows() >= PreviewHistogram.CLIP_WARN;
        if (hi || h.channelClips()) g.fillRect(x + pad + iw - 3, y + pad, 3, ih, RED);
        if (lo) g.fillRect(x + pad, y + pad, 3, ih, RED);
        float ty = y + HIST_H - pad;
        if (lo) g.text("\u25BC " + pct(h.shadows()), x + pad, ty, 11, true, RED);
        if (hi) {
            String t = "\u25B2 " + pct(h.highlights());
            g.text(t, x + pad + iw - g.textWidth(t, 11, true), ty, 11, true, RED);
        } else if (h.channelClips()) {
            String t = "RGB \u25B2";
            g.text(t, x + pad + iw - g.textWidth(t, 11, true), ty, 11, true, RED);
        }
    }

    /** Percentage for the clipping warning: one decimal under 10 % (0.034 gives "3.4 %"), none above. */
    public static String pct(double f) {
        double p = f * 100;
        if (p >= 10) return Math.round(p) + " %";
        long t = Math.round(p * 10);
        return (t / 10) + (t % 10 == 0 ? "" : "." + (t % 10)) + " %";
    }

    private static String isoText(MenuState m, I18n.Lang lang) {
        SettingIO.Value v = m.value("iso");
        Setting s = m.catalog().find("iso");
        return "ISO " + (v == null || v.current == null ? "—" : MenuText.value(lang, s, v.current));
    }

    /** Value bar: name of the selected tile, then its value (◀ ▶ while editing) or the status. */
    private static void bar(Gfx g, FnState st, I18n.Lang lang) {
        MenuState m = st.menu();
        Setting s = st.current();
        g.fillRect(0, BAR_Y, W, BAR_H, 0xE6000000);
        g.fillRect(0, BAR_Y, W, 2, ORANGE);
        float x = SIDE + 6;
        g.text(MenuText.setting(lang, s), x, BAR_Y + 34, 17, true, TEXT);
        SettingIO.Value v = m.value(s.id);
        float vx = 300, vw = W - vx - SIDE - 6;
        if (s.source == Setting.Source.PLANNED) {
            g.text(MenuRenderer.fit(g, MenuText.t(lang, "ui.planned." + s.id), 14, vw), vx, BAR_Y + 34, 14, false, TAUPE);
            return;
        }
        if (v == null) return;
        if (st.editing()) {
            List<String> labels = new ArrayList<String>();
            for (Object o : v.options) labels.add(MenuText.value(lang, s, o));
            int p = st.pending();
            String big = labels.get(p);
            g.fillRound(vx, BAR_Y + 8, vw, BAR_H - 16, 8, GRAPHITE_LIGHT);
            g.strokeRound(vx, BAR_Y + 8, vw, BAR_H - 16, 8, 2, ORANGE);
            g.text("◀", vx + 10, BAR_Y + 35, 16, false, p > 0 ? CONCRETE : GRAPHITE);
            g.text("▶", vx + vw - 24, BAR_Y + 35, 16, false, p < labels.size() - 1 ? CONCRETE : GRAPHITE);
            g.text(big, vx + (vw - g.textWidth(big, 20, true)) / 2, BAR_Y + 36, 20, true, ORANGE);
            String pos = (p + 1) + "/" + labels.size();
            g.text(pos, vx + vw - 34 - g.textWidth(pos, 12, false), BAR_Y + 34, 12, false, TAUPE);
            return;
        }
        String status = st.status();
        if (status != null) {
            int col = MenuState.isError(status) ? RED : "ui.applied".equals(status) ? ORANGE : CONCRETE;
            String t = MenuText.t(lang, status) + (st.statusDetail() == null ? "" : " : " + st.statusDetail());
            g.text(MenuRenderer.fit(g, t, 15, vw), vx, BAR_Y + 34, 15, false, col);
            return;
        }
        String cur = v.current == null ? MenuText.t(lang, "ui.unavailable") : MenuText.value(lang, s, v.current);
        String note = m.editable(s) ? "" : "   · " + MenuText.t(lang, "ui.readonly");
        g.text(MenuRenderer.fit(g, cur + note, 17, vw), vx, BAR_Y + 34, 17, false, m.editable(s) ? CONCRETE : TAUPE);
    }

    private static void tiles(Gfx g, FnState st, I18n.Lang lang, boolean loading) {
        MenuState m = st.menu();
        g.fillRect(0, GRID_Y - GAP, W, HINT_Y - GRID_Y + GAP, BLACK);
        float tw = (W - 2 * SIDE - (FnState.COLS - 1) * GAP) / FnState.COLS;
        for (int i = 0; i < FnState.TILES.length; i++) {
            int col = i % FnState.COLS, row = i / FnState.COLS;
            float x = SIDE + col * (tw + GAP), y = GRID_Y + row * (TILE_H + GAP);
            boolean on = i == st.selected();
            Setting s = st.tile(i);
            g.fillRound(x, y, tw, TILE_H, 8, on ? GRAPHITE_LIGHT : GRAPHITE);
            if (on) g.strokeRound(x, y, tw, TILE_H, 8, 2, ORANGE);
            if (FnState.reva(s.id)) g.fillRound(x + tw - 14, y + 8, 7, 7, 3.5f, ORANGE);
            g.text(MenuRenderer.fit(g, MenuText.t(lang, "fn." + s.id), 12, tw - 22), x + 9, y + 21, 12, false, on ? TEXT : CONCRETE);
            String val;
            int c;
            if (s.source == Setting.Source.PLANNED) {
                val = MenuText.t(lang, "ui.planned");
                c = TAUPE;
            } else {
                SettingIO.Value v = m.value(s.id);
                if (v == null) { val = loading ? "…" : "—"; c = TAUPE; }
                else if (v.current == null) { val = "!"; c = RED; }
                else { val = MenuText.value(lang, s, v.current); c = on ? ORANGE : TEXT; }
            }
            g.text(MenuRenderer.fit(g, val, 16, tw - 18), x + 9, y + 50, 16, true, c);
        }
    }
}
