/*
 * RevA6000mp — app menu (path 1), Android glue. GPLv3. See LICENSE.
 *
 * Draws com.reva6000mp.menu.MenuRenderer on the camera screen. The menu is laid out in a 16:9 logical
 * space (854 × 480); the A6000 shows the 640 × 480 app surface stretched to its 16:9 screen, so the canvas
 * is simply scaled to the view: x squeezed by 0.75 here, stretched back by the screen. Depends on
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

    private final Gfx gfx = new Gfx() {
        public void fillRect(float x, float y, float w, float h, int c) {
            fill.setColor(c);
            canvas.drawRect(x, y, x + w, y + h, fill);
        }
        public void fillRound(float x, float y, float w, float h, float r, int c) {
            fill.setColor(c);
            rect.set(x, y, x + w, y + h);
            canvas.drawRoundRect(rect, r, r, fill);
        }
        public void strokeRound(float x, float y, float w, float h, float r, float sw, int c) {
            stroke.setColor(c);
            stroke.setStrokeWidth(sw);
            rect.set(x, y, x + w, y + h);
            canvas.drawRoundRect(rect, r, r, stroke);
        }
        public void text(String s, float x, float y, float size, boolean bold, int c) {
            setText(size, bold);
            text.setColor(c);
            canvas.drawText(s, x, y, text);
        }
        public float textWidth(String s, float size, boolean bold) {
            setText(size, bold);
            return text.measureText(s);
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

    public MenuView(Context ctx, MenuState state, FnState fn, I18n.Lang lang) {
        super(ctx);
        this.state = state;
        this.fn = fn;
        this.lang = lang;
        stroke.setStyle(Paint.Style.STROKE);
        setFocusable(false);
    }

    private void setText(float size, boolean bold) {
        text.setTextSize(size);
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
        c.save();
        c.scale(w / MenuRenderer.W, h / MenuRenderer.H);
        canvas = c;
        try {
            synchronized (state) {
                if (fnMode) FnRenderer.draw(gfx, fn, lang, topRight, loading);
                else MenuRenderer.draw(gfx, state, lang, appInfo, topRight, loading);
            }
        } finally {
            canvas = null;
            c.restore();
        }
    }
}
