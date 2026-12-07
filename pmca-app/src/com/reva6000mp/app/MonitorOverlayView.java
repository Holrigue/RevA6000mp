/*
 * RevA6000mp — monitoring overlay (Phase 2.2), glue Android. GPLv3. See LICENSE.
 *
 * Transparent view that draws, over the live view, the aids computed by the
 * com.reva6000mp.monitor cores. The cores are tested; THIS drawing depends on android.*
 * and is not compiled/tested here — TO VALIDATE in a6000-qemu, then on the camera (the
 * live-view hook and the composition with the real image can only be checked there).
 *
 * Feeding: the activity calls setLumaFrame(...) for each live-view frame (Y plane),
 * setGravity(...) from the sensor, then invalidate().
 */
package com.reva6000mp.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.view.View;

import com.reva6000mp.monitor.FalseColor;
import com.reva6000mp.monitor.FocusPeaking;
import com.reva6000mp.monitor.FramingGuides;
import com.reva6000mp.monitor.Histogram;
import com.reva6000mp.monitor.Level;
import com.reva6000mp.monitor.LogDisplayAssist;
import com.reva6000mp.monitor.LumaFrame;
import com.reva6000mp.monitor.RgbFrame;
import com.reva6000mp.monitor.Waveform;
import com.reva6000mp.monitor.Zebra;

public final class MonitorOverlayView extends View {

    /** Display options, toggled from the app menu. */
    public static final class Options {
        public boolean histogram = true;
        public boolean waveform = false;
        public boolean level = true;
        public boolean guides = false;
        public double guidesAspect = FramingGuides.R_239;
        public boolean zebraHigh = false;     // clipping (>= zebraHighPct)
        public double zebraHighPct = 100.0;
        public boolean zebraSkin = false;     // skin-tone band
        public boolean falseColor = false;
        public boolean peaking = false;
        public int peakingThreshold = 60;
        /**
         * Log viewing assist: null = off; SLOG2/SLOG3 = show a Rec.709 view of the log image
         * (profile applied by recipe-lab). The recording stays in log.
         */
        public LogDisplayAssist.Curve logAssist = null;
        public double logAssistStops = 0.0;
    }

    private final Options opt = new Options();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private LumaFrame luma;
    private RgbFrame rgb;                 // optional: colour preview for the log assist
    private LogDisplayAssist assist;      // cached LUT (rebuilt when the option changes)
    private double gx, gy = -1, gz; // default gravity: level

    public MonitorOverlayView(Context c) {
        super(c);
    }

    public Options options() {
        return opt;
    }

    public void setLumaFrame(LumaFrame f) {
        this.luma = f;
    }

    /** Colour live-view image if the source can provide it (otherwise the log assist is monochrome). */
    public void setRgbFrame(RgbFrame f) {
        this.rgb = f;
    }

    public void setGravity(double x, double y, double z) {
        this.gx = x; this.gy = y; this.gz = z;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;

        // 0) Log viewing assist: Rec.709 view as the background (before the other overlays).
        if (opt.logAssist != null && (rgb != null || luma != null)) drawLogAssist(canvas, vw, vh);
        // 1) Pixel overlays (zebra / false color / peaking) composed in a bitmap.
        if (luma != null && (opt.zebraHigh || opt.zebraSkin || opt.falseColor || opt.peaking)) {
            drawPixelOverlay(canvas, vw, vh);
        }
        // 2) Vector overlays.
        if (opt.guides) drawGuides(canvas, vw, vh);
        if (opt.level) drawLevel(canvas, vw, vh);
        if (luma != null && opt.histogram) drawHistogram(canvas, vw, vh);
        if (luma != null && opt.waveform) drawWaveform(canvas, vw, vh);
    }

    private void drawPixelOverlay(Canvas canvas, int vw, int vh) {
        int w = luma.width, h = luma.height;
        int[] argb = new int[w * h];               // transparent by default
        if (opt.falseColor) {
            int[] lut = new FalseColor().lut();
            for (int i = 0; i < argb.length; i++) argb[i] = lut[luma.luma[i] & 0xff];
        }
        if (opt.peaking) {
            FocusPeaking fp = new FocusPeaking(opt.peakingThreshold);
            boolean[] m = fp.mask(luma);
            for (int i = 0; i < m.length; i++) if (m[i]) argb[i] = 0xFFFF0000; // red
        }
        if (opt.zebraHigh) stripe(argb, Zebra.threshold(opt.zebraHighPct), 0xA0FFFFFF);
        if (opt.zebraSkin) stripe(argb, Zebra.band(70.0, 5.0), 0xA000FF00);
        Bitmap bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        // scaled to the whole view
        android.graphics.Rect src = new android.graphics.Rect(0, 0, w, h);
        android.graphics.Rect dst = new android.graphics.Rect(0, 0, vw, vh);
        canvas.drawBitmap(bmp, src, dst, null);
        bmp.recycle();
    }

    private void drawLogAssist(Canvas canvas, int vw, int vh) {
        if (assist == null || assist.curve != opt.logAssist || cachedStops != opt.logAssistStops) {
            assist = new LogDisplayAssist(opt.logAssist, LogDisplayAssist.InputRange.FULL, opt.logAssistStops, true);
            cachedStops = opt.logAssistStops;
        }
        int w, h;
        int[] argb;
        if (rgb != null) {
            RgbFrame o = assist.apply(rgb);
            w = o.width; h = o.height;
            argb = new int[w * h];
            for (int i = 0; i < argb.length; i++) argb[i] = 0xFF000000 | o.pixels[i];
        } else {
            LumaFrame o = assist.apply(luma);
            w = o.width; h = o.height;
            argb = new int[w * h];
            for (int i = 0; i < argb.length; i++) {
                int v = o.luma[i] & 0xff;
                argb[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888);
        canvas.drawBitmap(bmp, new android.graphics.Rect(0, 0, w, h), new android.graphics.Rect(0, 0, vw, vh), null);
        bmp.recycle();
    }

    private double cachedStops = Double.NaN;

    private void stripe(int[] argb, Zebra z, int color) {
        int w = luma.width;
        for (int y = 0; y < luma.height; y++) {
            for (int x = 0; x < w; x++) {
                int idx = y * w + x;
                if (z.matches(luma.luma[idx] & 0xff) && ((x + y) % 8) < 4) argb[idx] = color;
            }
        }
    }

    private void drawGuides(Canvas canvas, int vw, int vh) {
        FramingGuides.Rect r = FramingGuides.fit(vw, vh, opt.guidesAspect);
        paint.setColor(0xA0000000);
        paint.setStyle(Paint.Style.FILL);
        // bars
        if (r.y > 0) {
            canvas.drawRect(0, 0, vw, r.y, paint);
            canvas.drawRect(0, r.y + r.h, vw, vh, paint);
        }
        if (r.x > 0) {
            canvas.drawRect(0, 0, r.x, vh, paint);
            canvas.drawRect(r.x + r.w, 0, vw, vh, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setColor(Color.WHITE);
        canvas.drawRect(r.x, r.y, r.x + r.w, r.y + r.h, paint);
    }

    private void drawLevel(Canvas canvas, int vw, int vh) {
        Level lv = Level.fromGravity(gx, gy, gz);
        double rollRad = Math.toRadians(lv.rollDeg);
        int cx = vw / 2, cy = vh / 2, len = vw / 4;
        int dx = (int) (Math.cos(rollRad) * len), dy = (int) (Math.sin(rollRad) * len);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        paint.setColor(lv.isLevel(1.0) ? Color.GREEN : Color.YELLOW);
        canvas.drawLine(cx - dx, cy - dy, cx + dx, cy + dy, paint);
        paint.setStrokeWidth(1);
    }

    private void drawHistogram(Canvas canvas, int vw, int vh) {
        Histogram h = Histogram.ofLuma(luma);
        int bw = vw / 4, bh = vh / 6, bx = vw - bw - 8, by = 8;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x80000000);
        canvas.drawRect(bx, by, bx + bw, by + bh, paint);
        int peak = Math.max(1, h.peakBinValue());
        paint.setColor(Color.WHITE);
        for (int i = 0; i < 256; i++) {
            int x = bx + i * bw / 256;
            int barH = h.bins[i] * bh / peak;
            canvas.drawLine(x, by + bh, x, by + bh - barH, paint);
        }
    }

    private void drawWaveform(Canvas canvas, int vw, int vh) {
        int ww = vw / 3, wh = vh / 5, wx = 8, wy = vh - wh - 8;
        Waveform wf = Waveform.ofLuma(luma, ww, wh, 2);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x80000000);
        canvas.drawRect(wx, wy, wx + ww, wy + wh, paint);
        for (int x = 0; x < ww; x++) {
            for (int l = 0; l < wh; l++) {
                double in = wf.intensity(x, l);
                if (in <= 0) continue;
                int a = (int) Math.min(255, 40 + in * 215);
                paint.setColor(Color.argb(a, 120, 255, 120));
                int py = wy + (wh - 1 - l);
                canvas.drawPoint(wx + x, py, paint);
            }
        }
    }
}
