/*
 * RevA6000mp — quick Fn screen (path 1, second screen of the validated mockup). GPLv3. See LICENSE.
 *
 * 12 tiles in a 6 × 2 grid over the live view, sharing the menu's settings and values (a value changed here
 * is the same as in the menu). Pure Java, tested off-camera.
 *
 * Keys: grid: ◀▶▲▼ move, OK opens the value bar, ▲ on the top row closes the screen;
 *       value bar: ◀▶ value, OK apply, ▲ or ▼ cancel.
 *       control wheel: walks the tiles in order (grid), or the values (value bar).
 */
package com.reva6000mp.menu;

public final class FnState {
    public static final int COLS = 6, ROWS = 2;
    /** Tile order of the mockup. */
    public static final String[] TILES = {
        "drive", "afmode", "afarea", "iso", "ev", "metering",
        "wb", "style", "zebra", "peaking", "bracket", "bitrate"
    };
    /** Tiles that RevA6000mp adds to Sony's Fn (orange dot). */
    private static final String[] REVA = {"zebra", "peaking", "bitrate"};

    private final MenuState menu;
    private int sel = 3;            // opens on ISO
    private boolean editing;
    private int pending = -1;
    private String status, statusDetail;

    public FnState(MenuState menu) {
        this.menu = menu;
    }

    public MenuState menu() { return menu; }
    public int selected() { return sel; }
    public boolean editing() { return editing; }
    public int pending() { return pending; }
    public String status() { return status; }
    public String statusDetail() { return statusDetail; }

    public Setting tile(int i) { return menu.catalog().find(TILES[i]); }
    public Setting current() { return tile(sel); }

    public static boolean reva(String id) {
        for (String r : REVA) if (r.equals(id)) return true;
        return false;
    }

    public void setStatus(String status, String detail) {
        this.status = status;
        this.statusDetail = detail;
    }

    /** Back to the grid (each time the screen opens); the last tile stays selected, like Sony's Fn. */
    public void reset() {
        editing = false;
        pending = -1;
        status = null;
    }

    public MenuState.Action key(MenuState.Key k) {
        if (k == MenuState.Key.NEXT || k == MenuState.Key.PREV) {    // control wheel
            boolean next = k == MenuState.Key.NEXT;
            if (editing) return edit(next ? MenuState.Key.RIGHT : MenuState.Key.LEFT);
            int to = sel + (next ? 1 : -1);
            if (to < 0 || to >= TILES.length) return MenuState.Action.NONE;
            sel = to; status = null;
            return MenuState.Action.REDRAW;
        }
        return editing ? edit(k) : grid(k);
    }

    private MenuState.Action grid(MenuState.Key k) {
        int col = sel % COLS, row = sel / COLS;
        switch (k) {
            case LEFT:
                if (col == 0) return MenuState.Action.NONE;
                sel--; status = null;
                return MenuState.Action.REDRAW;
            case RIGHT:
                if (col == COLS - 1) return MenuState.Action.NONE;
                sel++; status = null;
                return MenuState.Action.REDRAW;
            case UP:
                if (row == 0) return MenuState.Action.CLOSE;
                sel -= COLS; status = null;
                return MenuState.Action.REDRAW;
            case DOWN:
                if (row == ROWS - 1) return MenuState.Action.NONE;
                sel += COLS; status = null;
                return MenuState.Action.REDRAW;
            default:
                Setting s = current();
                if (!menu.editable(s)) return MenuState.Action.NONE;
                SettingIO.Value v = menu.value(s.id);
                pending = v.index >= 0 ? v.index : 0;
                editing = true;
                status = null;
                return MenuState.Action.REDRAW;
        }
    }

    private MenuState.Action edit(MenuState.Key k) {
        Setting s = current();
        SettingIO.Value v = menu.value(s.id);
        if (v == null || !menu.editable(s)) { editing = false; return MenuState.Action.REDRAW; }
        switch (k) {
            case LEFT:
                if (pending <= 0) return MenuState.Action.NONE;
                pending--;
                return MenuState.Action.REDRAW;
            case RIGHT:
                if (pending >= v.options.size() - 1) return MenuState.Action.NONE;
                pending++;
                return MenuState.Action.REDRAW;
            case OK: {
                int chosen = pending;
                editing = false;
                pending = -1;
                if (chosen < 0 || chosen == v.index) return MenuState.Action.REDRAW;
                status = "ui.applying";
                statusDetail = null;
                return new MenuState.Action(MenuState.Action.Type.APPLY, s, v.options.get(chosen));
            }
            default:
                editing = false;
                pending = -1;
                return MenuState.Action.REDRAW;
        }
    }
}
