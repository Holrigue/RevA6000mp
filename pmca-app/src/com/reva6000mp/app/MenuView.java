/*
 * RevA6000mp — app menu (path 1), Android glue. GPLv3. See LICENSE.
 *
 * Draws com.reva6000mp.menu.MenuRenderer on the camera screen. The menu is laid out in a 16:9 logical
 * space (854 × 480); the A6000 shows the 640 × 480 app surface stretched to its 16:9 screen, so x is squeezed
 * by 0.75 here and stretched back by the screen. Coordinates are converted to device pixels one by one (no
 * canvas scale): text is drawn at its real pixel size with textScaleX, which keeps it sharp. Depends on
 * android.*: checked in a6000-qemu (screendump), then on the camera.
 */
package com.reva6000mp.app;

import java.util.Map;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import com.reva6000mp.menu.FnRenderer;
import com.reva6000mp.menu.FnState;
import com.reva6000mp.menu.Gfx;
import com.reva6000mp.menu.MenuRenderer;
import com.reva6000mp.menu.MenuState;
import com.reva6000mp.monitor.PreviewHistogram;
import com.reva6000mp.web.I18n;

public final class MenuView extends View {
    private final MenuState state;
    private final I18n.Lang lang;
    private volatile Map<String, String> appInfo;
    private volatile String topRight;
    private volatile boolean loading;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private Canvas canvas;

    /** Logical (854 × 480) → device pixels; set in onDraw. */
    private float sx = 1, sy = 1;

    private final Gfx gfx = new Gfx() {
        public void fillRect(float x, float y, float w, float h, int c) {
            fill.setColor(c);
            canvas.drawRect(x * sx, y * sy, (x + w) * sx, (y + h) * sy, fill);
        }
        public void fillRound(float x, float y, float w, float h, float r, int c) {
            fill.setColor(c);
            rect.set(x * sx, y * sy, (x + w) * sx, (y + h) * sy);
            canvas.drawRoundRect(rect, r * sx, r * sy, fill);
        }
        public void strokeRound(float x, float y, float w, float h, float r, float sw, int c) {
            stroke.setColor(c);
            stroke.setStrokeWidth(Math.max(1f, sw * sy));
            rect.set(x * sx, y * sy, (x + w) * sx, (y + h) * sy);
            canvas.drawRoundRect(rect, r * sx, r * sy, stroke);
        }
        public void text(String s, float x, float y, float size, boolean bold, int c) {
            setText(size, bold);
            text.setColor(c);
            canvas.drawText(s, x * sx, y * sy, text);
        }
        public float textWidth(String s, float size, boolean bold) {
            setText(size, bold);
            return text.measureText(s) / sx;
        }
    };

    /** Quick Fn screen (same values as the menu); shown instead of the menu when {@link #fnMode} is set. */
    private final FnState fn;
    private volatile boolean fnMode;

    public void setFnMode(boolean on) {
        fnMode = on;
        postInvalidate();
    }

    public boolean fnMode() { return fnMode; }

    /** True while the camera's live view runs behind this view: quick Fn leaves its live-view area clear. */
    private volatile boolean live;

    public void setLive(boolean on) {
        live = on;
        postInvalidate();
    }

    /** The camera's histogram (preview analysis), drawn in quick Fn over the live view; null = none. */
    private volatile PreviewHistogram hist;

    public void setHistogram(PreviewHistogram h) {
        if (h == null && hist == null) return;
        hist = h;
        if (fnMode) postInvalidate();
    }

    public MenuView(Context ctx, MenuState state, FnState fn, I18n.Lang lang) {
        super(ctx);
        this.state = state;
        this.fn = fn;
        this.lang = lang;
        stroke.setStyle(Paint.Style.STROKE);
        setFocusable(false);
    }

    /** Glyphs at the device's vertical size, squeezed by textScaleX: hinted at the screen's resolution. */
    private void setText(float size, boolean bold) {
        text.setTextSize(size * sy);
        text.setTextScaleX(sx / sy);
        text.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    public void setAppInfo(Map<String, String> info, String topRight) {
        this.appInfo = info;
        this.topRight = topRight;
        postInvalidate();
    }

    public void setLoading(boolean loading) {
        this.loading = loading;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        sx = w / MenuRenderer.W;
        sy = h / MenuRenderer.H;
        canvas = c;
        try {
            synchronized (state) {
                if (fnMode) FnRenderer.draw(gfx, fn, lang, topRight, loading, live, hist);
                else MenuRenderer.draw(gfx, state, lang, appInfo, topRight, loading);
            }
        } finally {
            canvas = null;
        }
    }
}
