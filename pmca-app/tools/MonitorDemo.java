/*
 * RevA6000mp — démo visuelle du monitoring (host-side). GPLv3. Voir LICENSE.
 *
 * Outil de BUREAU (pas embarqué) : applique les VRAIS cœurs com.reva6000mp.monitor
 * (FalseColor, Zebra, FocusPeaking, Histogram, Waveform, Parade) sur une image test
 * synthétique et écrit des PNG. But : voir que les algos fonctionnent, sans boîtier.
 * Utilise javax.imageio (JDK) uniquement pour écrire les PNG — rien de tout ceci ne
 * tourne sur le boîtier, où le rendu passe par MonitorOverlayView (Canvas Android).
 *
 *   javac -d out <cœurs monitor> tools/MonitorDemo.java
 *   java  -cp out MonitorDemo <dossier-sortie>
 */
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

import com.reva6000mp.monitor.FalseColor;
import com.reva6000mp.monitor.FocusPeaking;
import com.reva6000mp.monitor.Histogram;
import com.reva6000mp.monitor.LogDisplayAssist;
import com.reva6000mp.monitor.LumaFrame;
import com.reva6000mp.monitor.Parade;
import com.reva6000mp.monitor.RgbFrame;
import com.reva6000mp.monitor.RgbHistogram;
import com.reva6000mp.monitor.Waveform;
import com.reva6000mp.monitor.Zebra;

public final class MonitorDemo {
    static final int W = 480, H = 270;

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : ".");
        dir.mkdirs();

        RgbFrame scene = buildScene();
        LumaFrame luma = scene.toLuma();

        BufferedImage sceneImg = toImage(scene.pixels, W, H);
        write(dir, "01-scene.png", sceneImg);

        write(dir, "02-falsecolor.png", toImage(new FalseColor().render(luma), W, H));
        write(dir, "03-zebra.png", zebraImage(scene, luma));
        write(dir, "04-peaking.png", peakingImage(scene, luma));
        write(dir, "05-scopes.png", scopesImage(scene, luma));

        // Aide à la visée log : la scène encodée en S-Log2 (image plate vue au boîtier),
        // puis la vue Rec.709 reconstruite par LogDisplayAssist.
        RgbFrame slog = encodeSlog2(scene);
        write(dir, "06-slog2.png", toImage(slog.pixels, W, H));
        write(dir, "07-log-assist.png", toImage(LogDisplayAssist.of(LogDisplayAssist.Curve.SLOG2).apply(slog).pixels, W, H));

        write(dir, "00-montage.png", montage(sceneImg, dir));
        System.out.println("PNG écrits dans " + dir.getAbsolutePath());
    }

    // ---------------------------------------------------- image test synthétique

    /** Dégradé luma + barres couleur + patchs clip + arêtes (peaking) + zone peau ~70%. */
    static RgbFrame buildScene() {
        int[] px = new int[W * H];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int v = x * 255 / (W - 1);                 // dégradé horizontal
                px[y * W + x] = gray(v);
            }
        }
        // barres couleur SMPTE-ish dans le tiers supérieur
        int[] bars = { 0xFFFFFF, 0xFFFF00, 0x00FFFF, 0x00FF00, 0xFF00FF, 0xFF0000, 0x0000FF };
        int bandTop = 10, bandBot = 80, bw = W / bars.length;
        for (int i = 0; i < bars.length; i++)
            fill(px, i * bw, bandTop, (i + 1) * bw, bandBot, bars[i]);
        // zone « tons chair » ~70 % (luma ~179) au centre
        fill(px, 180, 110, 300, 170, 0xC8A090);
        // patch clip blanc (255) et noir (0)
        fill(px, W - 70, 95, W - 10, 150, 0xFFFFFF);
        fill(px, 10, H - 60, 70, H - 10, 0x000000);
        // arêtes nettes pour le focus peaking : rectangles contrastés
        for (int i = 0; i < 4; i++) {
            int x0 = 120 + i * 60;
            rect(px, x0, 190, x0 + 40, 250, 0xFFFFFF, 0x202020);
        }
        return new RgbFrame(W, H, px);
    }

    /** Scène (display-referred) -> réflectance (gamma 2.2) -> code S-Log2 (formule recipe-lab) -> 8 bits. */
    static RgbFrame encodeSlog2(RgbFrame scene) {
        int[] out = new int[scene.pixels.length];
        int[] lut = new int[256];
        for (int v = 0; v < 256; v++) {
            double r = Math.pow(v / 255.0, 2.2);
            double code = LogDisplayAssist.toCode10(LogDisplayAssist.Curve.SLOG2, r);
            int o = (int) Math.round(code * 255.0 / 1023.0);
            lut[v] = Math.max(0, Math.min(255, o));
        }
        for (int i = 0; i < out.length; i++) {
            int p = scene.pixels[i];
            out[i] = (lut[(p >> 16) & 0xff] << 16) | (lut[(p >> 8) & 0xff] << 8) | lut[p & 0xff];
        }
        return new RgbFrame(W, H, out);
    }

    // ------------------------------------------------------------- overlays

    static BufferedImage zebraImage(RgbFrame scene, LumaFrame luma) {
        int[] out = scene.pixels.clone();
        boolean[] hi = Zebra.threshold(95.0).mask(luma, 8, 0);     // écrêtage proche du blanc
        boolean[] skin = Zebra.band(70.0, 4.0).mask(luma, 8, 4);   // tons chair
        for (int i = 0; i < out.length; i++) {
            if (hi[i]) out[i] = 0xFF2020;        // rayures rouges = écrêtage
            else if (skin[i]) out[i] = 0x20FF20; // rayures vertes = peau 70%
        }
        return toImage(out, W, H);
    }

    static BufferedImage peakingImage(RgbFrame scene, LumaFrame luma) {
        // image désaturée + arêtes nettes en rouge (comme un peaking réel)
        int[] out = new int[scene.pixels.length];
        for (int i = 0; i < out.length; i++) {
            int l = RgbFrame.luma601(scene.pixels[i]);
            out[i] = gray(l * 2 / 3);            // assombri/désaturé
        }
        boolean[] mask = new FocusPeaking(90).mask(luma);
        for (int i = 0; i < mask.length; i++) if (mask[i]) out[i] = 0xFF3030;
        return toImage(out, W, H);
    }

    // ------------------------------------------------------------- scopes

    static BufferedImage scopesImage(RgbFrame scene, LumaFrame luma) {
        int panelW = W, panelH = 120, gap = 10;
        BufferedImage img = new BufferedImage(panelW, panelH * 3 + gap * 2, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(18, 18, 18));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());

        drawHistogram(g, scene, luma, 0, 0, panelW, panelH);
        drawWaveform(g, luma, 0, panelH + gap, panelW, panelH);
        drawParade(g, scene, 0, (panelH + gap) * 2, panelW, panelH);
        g.dispose();
        return img;
    }

    static void drawHistogram(Graphics2D g, RgbFrame scene, LumaFrame luma, int ox, int oy, int w, int h) {
        label(g, "Histogramme (R/G/B + luma)", ox, oy);
        RgbHistogram rh = RgbHistogram.of(scene);
        Histogram lh = Histogram.ofLuma(luma);
        int peak = Math.max(1, Math.max(rh.peakBinValue(), lh.peakBinValue()));
        int base = oy + h;
        for (int i = 0; i < 256; i++) {
            int x = ox + i * w / 256;
            bar(g, x, base, rh.red[i] * (h - 14) / peak, new Color(255, 70, 70, 160));
            bar(g, x, base, rh.green[i] * (h - 14) / peak, new Color(70, 255, 70, 160));
            bar(g, x, base, rh.blue[i] * (h - 14) / peak, new Color(90, 90, 255, 160));
            bar(g, x, base, lh.bins[i] * (h - 14) / peak, new Color(230, 230, 230, 120));
        }
    }

    static void drawWaveform(Graphics2D g, LumaFrame luma, int ox, int oy, int w, int h) {
        label(g, "Waveform (luma)", ox, oy);
        int gw = w, gh = h - 14, top = oy + 14;
        Waveform wf = Waveform.ofLuma(luma, gw, gh, 1);
        for (int x = 0; x < gw; x++) {
            for (int l = 0; l < gh; l++) {
                double in = wf.intensity(x, l);
                if (in <= 0) continue;
                int a = (int) Math.min(255, 30 + in * 225);
                g.setColor(new Color(120, 255, 120, a));
                g.fillRect(ox + x, top + (gh - 1 - l), 1, 1);
            }
        }
    }

    static void drawParade(Graphics2D g, RgbFrame scene, int ox, int oy, int w, int h) {
        label(g, "Parade RGB", ox, oy);
        int gh = h - 14, top = oy + 14;
        int seg = w / 3;
        Parade p = Parade.of(scene, seg, gh, 1);
        Color[] cols = { new Color(255, 80, 80), new Color(80, 255, 80), new Color(100, 100, 255) };
        for (int ch = 0; ch < 3; ch++) {
            int base = ox + ch * seg;
            for (int x = 0; x < seg; x++) {
                for (int l = 0; l < gh; l++) {
                    double in = p.intensity(ch, x, l);
                    if (in <= 0) continue;
                    int a = (int) Math.min(255, 30 + in * 225);
                    Color c = cols[ch];
                    g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), a));
                    g.fillRect(base + x, top + (gh - 1 - l), 1, 1);
                }
            }
        }
    }

    // ------------------------------------------------------------- montage

    static BufferedImage montage(BufferedImage sceneImg, File dir) throws Exception {
        BufferedImage fc = ImageIO.read(new File(dir, "02-falsecolor.png"));
        BufferedImage zb = ImageIO.read(new File(dir, "03-zebra.png"));
        BufferedImage pk = ImageIO.read(new File(dir, "04-peaking.png"));
        BufferedImage sc = ImageIO.read(new File(dir, "05-scopes.png"));
        BufferedImage sl = ImageIO.read(new File(dir, "06-slog2.png"));
        BufferedImage la = ImageIO.read(new File(dir, "07-log-assist.png"));
        int pad = 8, cols = 2;
        int cellW = W, cellH = H + 18;
        int gridW = cellW * cols + pad * 3;
        int gridH = cellH * 2 + pad * 3;
        int totalH = gridH + sc.getHeight() + pad;
        BufferedImage img = new BufferedImage(gridW, totalH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(12, 12, 12));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        panel(g, sceneImg, "1. Image test", pad, pad, cellW);
        panel(g, fc, "2. False Color", pad * 2 + cellW, pad, cellW);
        panel(g, zb, "3. Zébras (rouge=clip, vert=peau 70%)", pad, pad * 2 + cellH, cellW);
        panel(g, pk, "4. Focus peaking", pad * 2 + cellW, pad * 2 + cellH, cellW);
        g.drawImage(sc, pad, gridH, null);
        // colonne droite sous la grille : S-Log2 plat puis aide à la visée (réduits)
        int rx = pad * 2 + cellW, sw = 300, sh = sw * H / W;
        label(g, "6. S-Log2 (vue plate au boîtier)", rx, gridH);
        g.drawImage(sl, rx, gridH + 16, sw, sh, null);
        int y2 = gridH + 16 + sh + 6;
        label(g, "7. Aide à la visée log -> Rec.709", rx, y2);
        g.drawImage(la, rx, y2 + 16, sw, sh, null);
        g.dispose();
        return img;
    }

    static void panel(Graphics2D g, BufferedImage im, String title, int x, int y, int w) {
        label(g, title, x, y);
        g.drawImage(im, x, y + 16, null);
    }

    // ------------------------------------------------------------- utils

    static BufferedImage toImage(int[] argb, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                img.setRGB(x, y, argb[y * w + x] & 0xFFFFFF);
        return img;
    }

    static void write(File dir, String name, BufferedImage img) throws Exception {
        ImageIO.write(img, "png", new File(dir, name));
    }

    static void label(Graphics2D g, String s, int x, int y) {
        g.setColor(new Color(220, 220, 220));
        g.drawString(s, x + 2, y + 12);
    }

    static void bar(Graphics2D g, int x, int base, int hgt, Color c) {
        if (hgt <= 0) return;
        g.setColor(c);
        g.fillRect(x, base - hgt, 1, hgt);
    }

    static int gray(int v) { v &= 0xff; return (v << 16) | (v << 8) | v; }

    static void fill(int[] px, int x0, int y0, int x1, int y1, int rgb) {
        for (int y = Math.max(0, y0); y < Math.min(H, y1); y++)
            for (int x = Math.max(0, x0); x < Math.min(W, x1); x++)
                px[y * W + x] = rgb;
    }

    static void rect(int[] px, int x0, int y0, int x1, int y1, int fill, int border) {
        fill(px, x0, y0, x1, y1, fill);
        for (int x = x0; x < x1; x++) { set(px, x, y0, border); set(px, x, y1 - 1, border); }
        for (int y = y0; y < y1; y++) { set(px, x0, y, border); set(px, x1 - 1, y, border); }
    }

    static void set(int[] px, int x, int y, int rgb) {
        if (x >= 0 && x < W && y >= 0 && y < H) px[y * W + x] = rgb;
    }
}
