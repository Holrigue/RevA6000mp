/*
 * RevA6000mp — app menu tests (off-camera). GPLv3. See LICENSE.
 * Run by tests/run-tests.sh after Tests. Non-zero exit if a test fails.
 */
package com.reva6000mp.test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import com.reva6000mp.menu.Catalog;
import com.reva6000mp.menu.FnRenderer;
import com.reva6000mp.menu.FnState;
import com.reva6000mp.menu.Gfx;
import com.reva6000mp.menu.MenuRenderer;
import com.reva6000mp.menu.MenuState;
import com.reva6000mp.menu.MenuState.Key;
import com.reva6000mp.menu.MenuText;
import com.reva6000mp.menu.Setting;
import com.reva6000mp.menu.SettingIO;
import com.reva6000mp.web.I18n;

public final class MenuTests {
    private static int failures = 0, passed = 0;

    // ---------------------------------------------------------------- fakes (same shapes as the Sony classes)

    /** Stands in for CameraEx.ParametersModifier; records every call. */
    public static final class FakeModifier {
        public final List<String> calls = new ArrayList<String>();
        public String drive = "single";
        public int iso = 0;
        public boolean longNr = false;
        public String format = "rawjpeg";
        public String getDriveMode() { calls.add("getDriveMode"); return drive; }
        public List<String> getSupportedDriveModes() { calls.add("getSupportedDriveModes"); return Arrays.asList("single", "burst", "bracket"); }
        public void setDriveMode(String v) { calls.add("setDriveMode " + v); drive = v; }
        public int getISOSensitivity() { calls.add("getISOSensitivity"); return iso; }
        public List<Integer> getSupportedISOSensitivities() { return Arrays.asList(0, 100, 200, 400); }
        public void setISOSensitivity(int v) { calls.add("setISOSensitivity " + v); iso = v; }
        public boolean getLongExposureNR() { return longNr; }
        public void setLongExposureNR(boolean v) { calls.add("setLongExposureNR " + v); longNr = v; }
        public String getPictureStorageFormat() { return format; }
        public List<String> getSupportedPictureStorageFormats() { return Arrays.asList("jpeg", "raw", "rawjpeg"); }
        public void setPictureStorageFormat(String v) { calls.add("setPictureStorageFormat " + v); format = v; }
        public int getMinContrast() { return -3; }
        public int getMaxContrast() { return 3; }
        public int getContrast() { return 1; }
        public void setContrast(int v) { calls.add("setContrast " + v); }
        public String getAutoFocusMode() { throw new NumberFormatException("unable to parse 'null' as integer"); }
        public List<String> getSupportedAutoFocusModes() { return null; }
        public String getMeteringMode() { return "multi"; }
        public List<String> getSupportedMeteringModes() { return null; }
    }

    /** Stands in for Camera.Parameters. */
    public static final class FakeParams {
        public int ev = 0;
        public int getExposureCompensation() { return ev; }
        public int getMinExposureCompensation() { return -15; }
        public int getMaxExposureCompensation() { return 15; }
        public void setExposureCompensation(int v) { ev = v; }
    }

    public static void main(String[] args) {
        run("SettingIO: list, range, bool, errors", new T() { public void go() throws Exception { testRead(); } });
        run("SettingIO: write only through the setter, never read-only or excluded", new T() { public void go() throws Exception { testWrite(); } });
        run("Catalog: getters/setters exist in the emulator inventory", new T() { public void go() { testCatalog(); } });
        run("MenuState: rail, list, panel, apply", new T() { public void go() { testNavigation(); } });
        run("MenuState: favourites (My menu) and FAVS.CFG", new T() { public void go() { testFavourites(); } });
        run("MenuText: values, EV, shutter", new T() { public void go() { testText(); } });
        run("MenuRenderer: draws every category without error, both languages", new T() { public void go() { testRender(); } });
        run("FnState: 6 × 2 grid, edit, apply, close", new T() { public void go() { testFn(); } });
        run("Control wheel: walks the menu, the values and the Fn tiles", new T() { public void go() { testWheel(); } });
        run("Kept value: bracket type needs drive mode Bracket", new T() { public void go() { testKept(); } });
        run("PreviewHistogram: camera histogram, clipping, Fn drawing", new T() { public void go() { testPreviewHistogram(); } });
        System.out.println(passed + " passed, " + failures + " failed");
        if (failures > 0) System.exit(1);
    }

    static void testRead() {
        FakeModifier pm = new FakeModifier();
        FakeParams p = new FakeParams();
        Setting drive = Setting.list("drive", Setting.Source.MODIFIER, Setting.Type.STRING, "DriveMode", "getSupportedDriveModes", true);
        SettingIO.Value v = SettingIO.read(drive, p, pm);
        check(v.error == null && v.options.size() == 3 && v.index == 0, "drive read " + v.error);
        Setting c = Setting.range("contrast", Setting.Source.MODIFIER, "Contrast", "getMinContrast", "getMaxContrast", true);
        v = SettingIO.read(c, p, pm);
        check(v.options.size() == 7 && v.index == 4, "range -3..3, current 1 -> index 4");
        Setting nr = Setting.bool("longnr", Setting.Source.MODIFIER, "LongExposureNR", true);
        v = SettingIO.read(nr, p, pm);
        check(v.options.size() == 2 && v.index == 0, "bool");
        Setting af = Setting.list("afmode", Setting.Source.MODIFIER, Setting.Type.STRING, "AutoFocusMode", "getSupportedAutoFocusModes", true);
        v = SettingIO.read(af, p, pm);
        check(v.error != null && v.error.contains("NumberFormatException") && v.current == null, "getter error kept: " + v.error);
        Setting met = Setting.list("metering", Setting.Source.MODIFIER, Setting.Type.STRING, "MeteringMode", "getSupportedMeteringModes", true);
        v = SettingIO.read(met, p, pm);
        check("multi".equals(v.current) && v.error != null && v.options.isEmpty(), "null list: current kept, not editable");
        Setting ev = Setting.range("ev", Setting.Source.PARAMS, "ExposureCompensation", "getMinExposureCompensation", "getMaxExposureCompensation", true);
        v = SettingIO.read(ev, p, pm);
        check(v.options.size() == 31 && v.index == 15, "EV from Camera.Parameters");
        v = SettingIO.read(drive, p, null);
        check(v.error != null, "no modifier -> error, no crash");
        // Reads never write
        for (String call : pm.calls) check(!call.startsWith("set"), "read called " + call);
        // APP / PLANNED lines are skipped by readAll
        Map<String, SettingIO.Value> all = SettingIO.readAll(Arrays.asList(drive, Setting.app("pin"), Setting.planned("bitrate")), p, pm);
        check(all.size() == 1 && all.containsKey("drive"), "readAll skips app lines");
    }

    static void testWrite() throws Exception {
        FakeModifier pm = new FakeModifier();
        FakeParams p = new FakeParams();
        Catalog cat = new Catalog();
        SettingIO.write(cat.find("drive"), p, pm, "burst");
        check("burst".equals(pm.drive), "drive written");
        SettingIO.write(cat.find("iso"), p, pm, Integer.valueOf(400));
        check(pm.iso == 400, "ISO written as int");
        SettingIO.write(cat.find("longnr"), p, pm, Boolean.TRUE);
        check(pm.longNr, "bool written");
        SettingIO.write(cat.find("ev"), p, pm, Integer.valueOf(-4));
        check(p.ev == -4, "EV written on Camera.Parameters");
        boolean refused = false;
        try { SettingIO.write(cat.find("format"), p, pm, "raw"); } catch (IllegalStateException e) { refused = true; }
        check(refused && "rawjpeg".equals(pm.format), "file format is read-only");
        Setting rawOff = Setting.list("f2", Setting.Source.MODIFIER, Setting.Type.STRING, "PictureStorageFormat",
                "getSupportedPictureStorageFormats", true).without("raw");
        refused = false;
        try { SettingIO.write(rawOff, p, pm, "raw"); } catch (IllegalArgumentException e) { refused = true; }
        check(refused && "rawjpeg".equals(pm.format), "excluded value refused");
        SettingIO.Value v = SettingIO.read(rawOff, p, pm);
        check(!v.options.contains("raw") && v.options.size() == 2, "excluded value not offered");
    }

    static void testCatalog() {
        // Method names seen in the emulator inventory (menu-diag3, 2026-12-07): a typo would silently show an error.
        List<String> known = Arrays.asList("getDriveMode", "getBurstDriveSpeed", "getBracketMode", "getSelfTimer", "getColorMode", "getContrast",
                "getSaturation", "getSharpness", "getImageAspectRatio", "getLongExposureNR", "getAntiHandBlurMode",
                "getPictureStorageFormat", "getImageSize", "getISOSensitivity", "getExposureCompensation", "getMeteringMode",
                "getWhiteBalance", "getDROMode", "getHDRMode", "getShutterSpeed", "getAutoFocusMode", "getFocusAreaMode",
                "getFaceDetectionMode", "getPreviewMagnificationOnManualFocus");
        Catalog c = new Catalog();
        check(c.size() == 7, "7 categories");
        for (Setting s : c.all()) {
            if (s.getter != null) check(known.contains(s.getter), "unknown getter " + s.getter);
            check(MenuText.has("set." + s.id), "label missing for " + s.id);
        }
        for (int i = 0; i < c.size(); i++) check(MenuText.has("cat." + c.category(i).id), "category label " + i);
        check(!c.find("format").writable() && !c.find("size").writable() && !c.find("shutter").writable(), "read-only lines");
    }

    static Map<String, SettingIO.Value> values() {
        FakeModifier pm = new FakeModifier();
        pm.drive = "single";
        Catalog c = new Catalog();
        return SettingIO.readAll(c.all(), new FakeParams(), pm);
    }

    static void testNavigation() {
        MenuState st = new MenuState(new Catalog());
        st.setValues(values());
        check(st.focus() == MenuState.Focus.RAIL && st.category() == 1, "opens on the rail, Shooting");
        check(st.key(Key.RIGHT).type == MenuState.Action.Type.REDRAW && st.focus() == MenuState.Focus.LIST, "rail -> list");
        check("drive".equals(st.current().id), "first line");
        st.key(Key.OK);
        check(st.focus() == MenuState.Focus.EDIT && st.pending() == 0, "panel on the current value");
        check(st.key(Key.LEFT).type == MenuState.Action.Type.NONE, "no value before the first");
        st.key(Key.RIGHT);
        MenuState.Action a = st.key(Key.OK);
        check(a.type == MenuState.Action.Type.APPLY && "burst".equals(a.value) && "drive".equals(a.setting.id), "apply burst");
        check(st.focus() == MenuState.Focus.LIST && "ui.applying".equals(st.status()), "back to the list, applying");
        // Same value: nothing to write
        st.key(Key.OK);
        check(st.key(Key.OK).type == MenuState.Action.Type.REDRAW, "unchanged value is not written");
        // Cancel
        st.key(Key.OK); st.key(Key.RIGHT); st.key(Key.UP);
        check(st.focus() == MenuState.Focus.LIST && st.pending() == -1, "▲ cancels");
        // Read-only line opens only the ★ button
        while (!"format".equals(st.current().id)) st.key(Key.DOWN);
        st.key(Key.OK);
        check(st.focus() == MenuState.Focus.FAV, "read-only -> ★ only");
        st.key(Key.LEFT);
        // Unreadable line (AF mode error) is not editable
        st.key(Key.LEFT);
        st.key(Key.DOWN); st.key(Key.DOWN);
        check(st.category() == 3, "Focus category");
        st.key(Key.RIGHT); st.key(Key.OK);
        check(st.focus() == MenuState.Focus.FAV, "unreadable setting not editable");
        // Close from the rail
        st.key(Key.LEFT); st.key(Key.LEFT);
        check(st.key(Key.LEFT).type == MenuState.Action.Type.CLOSE, "◀ on the rail closes");
        // Bounds
        for (int i = 0; i < 20; i++) st.key(Key.DOWN);
        check(st.category() == 6, "last category");
        for (int i = 0; i < 20; i++) st.key(Key.UP);
        check(st.category() == 0, "My menu");
        check(st.key(Key.RIGHT).type == MenuState.Action.Type.NONE, "empty My menu does not open");
    }

    static void testFavourites() {
        MenuState st = new MenuState(new Catalog());
        st.setValues(values());
        st.key(Key.DOWN); st.key(Key.RIGHT);           // Exposure, ISO
        check("iso".equals(st.current().id), "ISO");
        st.key(Key.OK); st.key(Key.DOWN);
        check(st.focus() == MenuState.Focus.FAV, "▼ to ★");
        MenuState.Action a = st.key(Key.OK);
        check(a.type == MenuState.Action.Type.FAVS_CHANGED && st.favourites().contains("iso"), "ISO added");
        st.key(Key.LEFT);
        for (int i = 0; i < 5; i++) st.key(Key.UP);
        check(st.category() == 0 && st.items().size() == 1, "My menu has ISO");
        st.key(Key.RIGHT); st.key(Key.OK); st.key(Key.DOWN); st.key(Key.OK);
        check(st.favourites().isEmpty() && st.focus() == MenuState.Focus.RAIL, "removed; empty list -> rail");
        List<String> parsed = MenuState.parseFavourites("iso\nbogus\n\niso\nwb\n");
        st.setFavourites(parsed);
        check(st.favourites().size() == 2 && "iso\nwb\n".equals(st.favouritesText()), "FAVS.CFG round trip, unknown ids dropped");
    }

    static void testText() {
        I18n.Lang fr = I18n.Lang.FR, en = I18n.Lang.EN;
        Catalog c = new Catalog();
        check("AUTO".equals(MenuText.value(fr, c.find("iso"), 0)), "ISO 0 = AUTO");
        check("400".equals(MenuText.value(fr, c.find("iso"), 400)), "ISO 400");
        check("+1,3".equals(MenuText.ev(fr, 4)) && "-0.7".equals(MenuText.ev(en, -2)) && "±0,0".equals(MenuText.ev(fr, 0)), "EV thirds");
        check("+2".equals(MenuText.value(en, c.find("contrast"), 2)), "range sign");
        check("AF-C".equals(MenuText.value(fr, c.find("afmode"), "af-c")), "AF-C");
        check("Rafale".equals(MenuText.value(fr, c.find("drive"), "burst")), "FR value");
        check("weird".equals(MenuText.value(fr, c.find("drive"), "weird")), "unknown value shown as read");
        check("Non".equals(MenuText.value(fr, c.find("timer"), 0)) && "10 s".equals(MenuText.value(fr, c.find("timer"), 10)), "timer");
        check("Oui".equals(MenuText.value(fr, c.find("longnr"), Boolean.TRUE)), "bool");
    }

    /** Counts drawing calls; checks everything stays inside the 854 × 480 space. */
    static final class CountGfx implements Gfx {
        int calls;
        void in(float x, float y) {
            calls++;
            if (x < -1 || y < -1 || x > MenuRenderer.W + 1 || y > MenuRenderer.H + 1) throw new IllegalStateException("out of bounds " + x + "," + y);
        }
        public void fillRect(float x, float y, float w, float h, int c) { in(x, y); in(x + w, y + h); }
        public void fillRound(float x, float y, float w, float h, float r, int c) { in(x, y); in(x + w, y + h); }
        public void strokeRound(float x, float y, float w, float h, float r, float sw, int c) { in(x, y); in(x + w, y + h); }
        public void text(String s, float x, float y, float size, boolean b, int c) {
            if (s == null) throw new IllegalStateException("null text");
            in(x, y); in(x + textWidth(s, size, b), y);
        }
        public float textWidth(String s, float size, boolean b) { return s.length() * size * 0.55f; }
    }

    static void testRender() {
        for (I18n.Lang lang : I18n.Lang.values()) {
            MenuState st = new MenuState(new Catalog());
            st.setValues(values());
            CountGfx g = new CountGfx();
            for (int c = 0; c < 7; c++) {
                MenuRenderer.draw(g, st, lang, null, "ILCE-6000", c == 0);
                st.key(Key.RIGHT);
                for (int i = 0; i < 14; i++) {
                    st.key(Key.OK);
                    MenuRenderer.draw(g, st, lang, null, null, false);
                    st.key(Key.RIGHT);
                    MenuRenderer.draw(g, st, lang, null, null, false);
                    st.key(Key.LEFT);
                    st.key(Key.UP);
                    st.key(Key.LEFT);
                    st.key(Key.DOWN);
                    MenuRenderer.draw(g, st, lang, null, null, false);
                }
                st.key(Key.LEFT);
                st.key(Key.LEFT);
                st.key(Key.DOWN);
            }
            check(g.calls > 1000, "drawn");
        }
    }

    /** Simulated AnalizedData.hist (short[] R, G, B, Y): the real bin count comes from the A6000. */
    static void testPreviewHistogram() {
        check(com.reva6000mp.monitor.PreviewHistogram.of(null, null, null, null) == null, "no Y: none");
        check(com.reva6000mp.monitor.PreviewHistogram.of(null, null, null, new short[64]) == null, "empty Y: none");
        short[] y = new short[256], r = new short[256];
        for (int i = 0; i < 256; i++) { y[i] = 100; r[i] = 100; }
        y[255] = (short) 40000;                            // over 32767: counts are unsigned
        r[255] = 0;
        com.reva6000mp.monitor.PreviewHistogram h = com.reva6000mp.monitor.PreviewHistogram.of(r, new short[10], null, y);
        check(h != null && h.bins == 256 && h.total == 255 * 100 + 40000, "unsigned total");
        check(h.g == null && h.b == null && h.r != null, "channels of another length left out");
        check(Math.abs(h.highlights() - 40000.0 / h.total) < 1e-9 && h.shadows() < 0.01, "highlights in the last bin");
        check(!h.channelClips(), "red does not clip");
        float[] c = h.columns(h.y, 64);
        check(c.length == 64 && c[63] == 1f && c[0] > 0 && c[0] < 1, "columns against the fullest");
        short[] small = {500, 0, 0, 10};                   // a short histogram also works
        com.reva6000mp.monitor.PreviewHistogram s = com.reva6000mp.monitor.PreviewHistogram.of(small, small, small, small);
        check(s != null && s.shadows() > 0.9 && s.channelClips(), "4 bins, shadows crushed, RGB clips");
        check("3.4 %".equals(FnRenderer.pct(0.034)) && "61 %".equals(FnRenderer.pct(0.61)) && "1 %".equals(FnRenderer.pct(0.01)), "percentages");
        MenuState st = new MenuState(new Catalog());
        st.setValues(values());
        FnState fn = new FnState(st);
        CountGfx g0 = new CountGfx(), g1 = new CountGfx(), g2 = new CountGfx();
        FnRenderer.draw(g0, fn, I18n.Lang.FR, null, false, true, null);
        FnRenderer.draw(g1, fn, I18n.Lang.FR, null, false, true, h);
        FnRenderer.draw(g2, fn, I18n.Lang.FR, null, false, false, h);
        check(g1.calls > g0.calls + 64, "drawn over the live view");
        CountGfx g3 = new CountGfx();
        FnRenderer.draw(g3, fn, I18n.Lang.FR, null, false, false, null);
        check(g2.calls == g3.calls, "not drawn without live view");
    }

    static void testKept() {
        MenuState st = new MenuState(new Catalog());
        Map<String, SettingIO.Value> v = values();
        st.setValues(v);
        Catalog c = new Catalog();
        check("ui.needbracket".equals(st.keptStatus(c.find("bracket"))), "bracket type with drive single: set Bracket first");
        check("ui.wrongmode".equals(st.keptStatus(c.find("iso"))), "other settings: wrong photo mode");
        SettingIO.Value d = v.get("drive");
        st.setValue("drive", new SettingIO.Value(d.options, d.options.indexOf("bracket"), "bracket", null));
        check("ui.wrongmode".equals(st.keptStatus(c.find("bracket"))), "bracket type with drive Bracket: wrong photo mode");
        check(MenuState.isError("ui.needbracket") && !MenuState.isError("ui.applied"), "shown in red");
        String en = MenuText.t(com.reva6000mp.web.I18n.Lang.EN, "ui.needbracket");
        String fr = MenuText.t(com.reva6000mp.web.I18n.Lang.FR, "ui.needbracket");
        check(!"ui.needbracket".equals(en) && !en.equals(fr), "text EN and FR");
    }

    static void testWheel() {
        MenuState st = new MenuState(new Catalog());
        st.setValues(values());
        st.key(Key.NEXT);
        check(st.focus() == MenuState.Focus.RAIL && st.category() == 2, "wheel walks the rail");
        st.key(Key.PREV);
        check(st.category() == 1, "and back");
        st.key(Key.RIGHT);
        st.key(Key.NEXT);
        check(st.focus() == MenuState.Focus.LIST && st.selected() == 1, "wheel walks the list");
        st.key(Key.PREV);
        st.key(Key.OK);
        st.key(Key.NEXT);
        check(st.focus() == MenuState.Focus.EDIT && st.pending() == 1, "wheel walks the values");
        MenuState.Action a = st.key(Key.OK);
        check(a.type == MenuState.Action.Type.APPLY && "burst".equals(a.value), "and OK applies");
        st.key(Key.OK); st.key(Key.DOWN);
        check(st.focus() == MenuState.Focus.FAV && st.key(Key.NEXT).type == MenuState.Action.Type.NONE
                && st.focus() == MenuState.Focus.FAV, "no effect on the ★ button");
        com.reva6000mp.menu.FnState fn = new com.reva6000mp.menu.FnState(st);
        fn.key(Key.NEXT);
        check("ev".equals(fn.current().id), "Fn: next tile");
        fn.key(Key.NEXT); fn.key(Key.NEXT);
        check("wb".equals(fn.current().id), "Fn: on to the second row");
        for (int i = 0; i < 20; i++) fn.key(Key.NEXT);
        check("bitrate".equals(fn.current().id) && fn.key(Key.NEXT).type == MenuState.Action.Type.NONE, "Fn: stops at the last tile");
        for (int i = 0; i < 20; i++) fn.key(Key.PREV);
        check("drive".equals(fn.current().id), "Fn: back to the first tile");
        fn.key(Key.OK);
        fn.key(Key.NEXT);
        check(fn.editing() && fn.pending() == 1, "Fn: wheel walks the values");
    }

    static void testFn() {
        Catalog c = new Catalog();
        for (String id : com.reva6000mp.menu.FnState.TILES) {
            check(c.find(id) != null, "tile in the catalog: " + id);
            check(MenuText.has("fn." + id), "tile label: " + id);
        }
        MenuState st = new MenuState(c);
        st.setValues(values());
        com.reva6000mp.menu.FnState fn = new com.reva6000mp.menu.FnState(st);
        check("iso".equals(fn.current().id), "opens on ISO");
        fn.key(Key.OK);
        check(fn.editing() && fn.pending() == 0, "ISO edit on AUTO");
        fn.key(Key.RIGHT); fn.key(Key.RIGHT);
        MenuState.Action a = fn.key(Key.OK);
        check(a.type == MenuState.Action.Type.APPLY && Integer.valueOf(200).equals(a.value), "apply ISO 200: " + a.value);
        check(!fn.editing() && "ui.applying".equals(fn.status()), "back to the grid");
        fn.key(Key.OK); fn.key(Key.RIGHT); fn.key(Key.DOWN);
        check(!fn.editing() && fn.pending() == -1, "▼ cancels");
        fn.key(Key.DOWN);
        check("peaking".equals(fn.current().id), "second row");
        check(fn.key(Key.OK).type == MenuState.Action.Type.NONE && !fn.editing(), "planned tile not editable");
        check(fn.key(Key.DOWN).type == MenuState.Action.Type.NONE, "bottom edge");
        for (int i = 0; i < 8; i++) fn.key(Key.RIGHT);
        check("bitrate".equals(fn.current().id), "right edge");
        fn.key(Key.UP);
        check(fn.key(Key.UP).type == MenuState.Action.Type.CLOSE, "▲ on the top row closes");
        CountGfx g = new CountGfx();
        for (I18n.Lang lang : I18n.Lang.values()) {
            for (int i = 0; i < 12; i++) {
                com.reva6000mp.menu.FnState f = new com.reva6000mp.menu.FnState(st);
                for (int k = 0; k < i % 6; k++) f.key(Key.RIGHT);
                if (i >= 6) f.key(Key.DOWN);
                com.reva6000mp.menu.FnRenderer.draw(g, f, lang, "ILCE-6000", false);
                f.key(Key.OK);
                com.reva6000mp.menu.FnRenderer.draw(g, f, lang, null, true);
            }
        }
        check(g.calls > 500, "Fn drawn");
    }

    // ---------------------------------------------------------------- harness

    interface T { void go() throws Exception; }

    static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError(msg);
    }

    static void run(String name, T t) {
        try {
            t.go();
            passed++;
            System.out.println("ok   " + name);
        } catch (Throwable e) {
            failures++;
            System.out.println("FAIL " + name + ": " + e);
            e.printStackTrace(System.out);
        }
    }
}
