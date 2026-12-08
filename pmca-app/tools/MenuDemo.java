/*
 * RevA6000mp — app menu preview (host-side). GPLv3. See LICENSE.
 *
 * DESKTOP tool (not shipped): draws the REAL com.reva6000mp.menu renderer with Java2D, fed with the values
 * the emulator gave (GET /api/diag/supported, 2026-12-07), and writes PNGs in true 16:9. The camera draws
 * the same thing through app/CanvasGfx.
 *
 *   javac -d out <web/I18n> <menu/*> tools/MenuDemo.java
 *   java  -cp out MenuDemo <output-folder>
 */
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;

import com.reva6000mp.menu.Catalog;
import com.reva6000mp.menu.Gfx;
import com.reva6000mp.menu.MenuRenderer;
import com.reva6000mp.menu.MenuState;
import com.reva6000mp.menu.SettingIO;
import com.reva6000mp.web.I18n;

public final class MenuDemo {
    static final float SCALE = 1.5f;

    static final class Awt implements Gfx {
        final Graphics2D g;
        Awt(Graphics2D g) { this.g = g; }
        Font font(float size, boolean bold) { return new Font("SansSerif", bold ? Font.BOLD : Font.PLAIN, 1).deriveFont(size); }
        public void fillRect(float x, float y, float w, float h, int c) { g.setColor(new Color(c, true)); g.fill(new java.awt.geom.Rectangle2D.Float(x, y, w, h)); }
        public void fillRound(float x, float y, float w, float h, float r, int c) { g.setColor(new Color(c, true)); g.fill(new RoundRectangle2D.Float(x, y, w, h, 2 * r, 2 * r)); }
        public void strokeRound(float x, float y, float w, float h, float r, float sw, int c) {
            g.setColor(new Color(c, true)); g.setStroke(new BasicStroke(sw)); g.draw(new RoundRectangle2D.Float(x, y, w, h, 2 * r, 2 * r));
        }
        public void text(String s, float x, float y, float size, boolean bold, int c) { g.setColor(new Color(c, true)); g.setFont(font(size, bold)); g.drawString(s, x, y); }
        public float textWidth(String s, float size, boolean bold) { return (float) g.getFontMetrics(font(size, bold)).getStringBounds(s, g).getWidth(); }
    }

    static Map<String, SettingIO.Value> emulatorValues() {
        Map<String, SettingIO.Value> m = new HashMap<String, SettingIO.Value>();
        put(m, "drive", "single", "single", "burst", "bracket");
        put(m, "burst", "high", "low", "middle", "high");
        put(m, "timer", 0, 10, 2, 0);
        put(m, "bracket", "exposure", "exposure", "white-balance", "dro");
        put(m, "style", "standard", "standard", "vivid", "neutral", "portrait", "landscape", "mono", "clear", "deep",
                "light", "sunset", "night", "red-leaves", "sepia");
        range(m, "contrast", -3, 3, 0);
        range(m, "saturation", -16, 16, 0);
        range(m, "sharpness", -3, 3, 0);
        put(m, "aspect", "3:2", "3:2", "16:9");
        put(m, "longnr", Boolean.FALSE, Boolean.FALSE, Boolean.TRUE);
        put(m, "steady", "onetime", "off", "onetime");
        put(m, "format", "rawjpeg", "jpeg", "raw", "rawjpeg");
        put(m, "size", "large", "small", "midium", "large");
        put(m, "iso", 0, 0, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200,
                4000, 5000, 6400, 8000, 10000, 12800, 16000, 20000, 25600);
        range(m, "ev", -15, 15, 0);
        put(m, "metering", "multi", "multi", "center-weighted", "center-spot");
        put(m, "wb", "auto", "auto", "daylight", "shade", "cloudy-daylight", "fluorescent-coolwhite",
                "fluorescent-daywhite", "fluorescent-daylight", "warm-fluorescent", "incandescent", "flash", "custom",
                "color-temp", "underwater-auto");
        put(m, "dro", "auto", "off", "auto", "on");
        put(m, "hdr", "off", "off", "auto", "on");
        m.put("shutter", new SettingIO.Value(null, -1, "1/250", null));
        put(m, "afmode", "af-s", "af-a", "af-s", "af-c");
        put(m, "afarea", "wide", "multi", "center", "flex-spot", "local", "spot", "wide");
        put(m, "face", "auto", "off", "auto");
        put(m, "mfassist", Boolean.TRUE, Boolean.FALSE, Boolean.TRUE);
        return m;
    }

    static void put(Map<String, SettingIO.Value> m, String id, Object cur, Object... opts) {
        java.util.List<Object> l = Arrays.asList(opts);
        int idx = -1;
        for (int i = 0; i < l.size(); i++) if (String.valueOf(l.get(i)).equals(String.valueOf(cur))) idx = i;
        m.put(id, new SettingIO.Value(new java.util.ArrayList<Object>(l), idx, cur, null));
    }

    static void range(Map<String, SettingIO.Value> m, String id, int min, int max, int cur) {
        java.util.List<Object> l = new java.util.ArrayList<Object>();
        for (int i = min; i <= max; i++) l.add(i);
        m.put(id, new SettingIO.Value(l, cur - min, cur, null));
    }

    static Map<String, String> appInfo() {
        Map<String, String> a = new LinkedHashMap<String, String>();
        a.put("url", "http://192.168.77.15:8080/");
        a.put("pin", "176364");
        a.put("wifi", "TestAP");
        a.put("model", "ILCE-6000");
        a.put("firmware", "3.21");
        a.put("appversion", "0.1.0");
        a.put("language", "Français");
        return a;
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : ".");
        dir.mkdirs();
        I18n.Lang lang = args.length > 1 ? I18n.Lang.fromCode(args[1]) : I18n.Lang.FR;
        MenuState.Key U = MenuState.Key.UP, D = MenuState.Key.DOWN, L = MenuState.Key.LEFT, R = MenuState.Key.RIGHT,
                OK = MenuState.Key.OK;
        shot(dir, "menu-1-rail", lang);
        shot(dir, "menu-2-liste", lang, R);
        shot(dir, "menu-3-style-edit", lang, R, D, D, D, D, OK, R, R);
        shot(dir, "menu-4-iso-carrousel", lang, D, R, OK, R, R, R, R, R, R, R);
        shot(dir, "menu-5-mesure", lang, D, R, D, D, OK, R);
        shot(dir, "menu-6-format-lecture-seule", lang, R, D, D, D, D, D, D, D, D, D, D, D, OK);
        shot(dir, "menu-7-mon-menu", lang, D, R, OK, D, OK, L, D, R, OK, D, OK, L, U, U, U, R);
        shot(dir, "menu-8-video", lang, D, D, D, R, D);
        shot(dir, "menu-9-reseau", lang, D, D, D, D, R);
        fn(dir, "fn-1-grille", lang);
        fn(dir, "fn-2-iso-edition", lang, OK, R, R, R, R);
        fn(dir, "fn-3-zebras", lang, D, L, L, L, L, L, R, R);
        fn(dir, "fn-4-bb-applique", lang, D, L, L, L, OK, R, OK);
        fnHist(dir, "fn-5-histogramme", lang);
    }

    static void fn(File dir, String name, I18n.Lang lang, MenuState.Key... keys) throws Exception {
        MenuState st = new MenuState(new Catalog());
        st.setValues(emulatorValues());
        com.reva6000mp.menu.FnState fn = new com.reva6000mp.menu.FnState(st);
        for (MenuState.Key k : keys) {
            MenuState.Action a = fn.key(k);
            if (a.type == MenuState.Action.Type.APPLY) fn.setStatus("ui.applied", null);
        }
        int w = Math.round(MenuRenderer.W * SCALE), h = Math.round(MenuRenderer.H * SCALE);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        // Stand-in for the camera live view behind quick Fn (the renderer leaves that area clear)
        g.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x6B7F8C), w, h, new java.awt.Color(0xD9CBB0)));
        g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(SCALE, SCALE);
        com.reva6000mp.menu.FnRenderer.draw(new Awt(g), fn, lang, "ILCE-6000", false, true);
        g.dispose();
        File f = new File(dir, name + ".png");
        ImageIO.write(img, "png", f);
        System.out.println(f);
    }

    /**
     * Quick Fn over the live view with the camera's histogram (simulated: a bright scene that clips). The live view
     * is drawn as a grey gradient: the renderer leaves it clear.
     */
    static void fnHist(File dir, String name, I18n.Lang lang) throws Exception {
        MenuState st = new MenuState(new Catalog());
        st.setValues(emulatorValues());
        com.reva6000mp.menu.FnState fn = new com.reva6000mp.menu.FnState(st);
        short[] r = new short[256], g = new short[256], b = new short[256], y = new short[256];
        for (int i = 0; i < 256; i++) {
            double x = i / 255.0;
            y[i] = (short) (2000 * Math.exp(-Math.pow((x - 0.62) / 0.18, 2)) + 150);
            r[i] = (short) (2000 * Math.exp(-Math.pow((x - 0.70) / 0.17, 2)) + 120);
            g[i] = (short) (2000 * Math.exp(-Math.pow((x - 0.60) / 0.18, 2)) + 120);
            b[i] = (short) (2000 * Math.exp(-Math.pow((x - 0.48) / 0.20, 2)) + 120);
        }
        y[255] = 6000;
        r[255] = 9000;
        com.reva6000mp.monitor.PreviewHistogram h = com.reva6000mp.monitor.PreviewHistogram.of(r, g, b, y);
        int w = Math.round(MenuRenderer.W * SCALE), hh = Math.round(MenuRenderer.H * SCALE);
        BufferedImage img = new BufferedImage(w, hh, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img.createGraphics();
        g2.setPaint(new java.awt.GradientPaint(0, 0, new java.awt.Color(0x6B7F8C), w, hh, new java.awt.Color(0xD9CBB0)));
        g2.fillRect(0, 0, w, hh);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.scale(SCALE, SCALE);
        com.reva6000mp.menu.FnRenderer.draw(new Awt(g2), fn, lang, "ILCE-6000", false, true, h);
        g2.dispose();
        File f = new File(dir, name + ".png");
        ImageIO.write(img, "png", f);
        System.out.println(f);
    }

    static void shot(File dir, String name, I18n.Lang lang, MenuState.Key... keys) throws Exception {
        MenuState st = new MenuState(new Catalog());
        st.setValues(emulatorValues());
        for (MenuState.Key k : keys) st.key(k);
        int w = Math.round(MenuRenderer.W * SCALE), h = Math.round(MenuRenderer.H * SCALE);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.scale(SCALE, SCALE);
        MenuRenderer.draw(new Awt(g), st, lang, appInfo(), "ILCE-6000 · 3.21   ISO AUTO", false);
        g.dispose();
        File f = new File(dir, name + ".png");
        ImageIO.write(img, "png", f);
        System.out.println(f);
    }
}
