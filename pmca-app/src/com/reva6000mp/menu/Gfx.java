/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * The few drawing calls the menu needs. Two implementations: Android Canvas on the camera
 * (app/CanvasGfx) and Java2D on the PC for previews (tools/MenuDemo). Coordinates are in the menu's
 * logical 16:9 space (854 × 480); each implementation maps them to its surface.
 */
package com.reva6000mp.menu;

public interface Gfx {
    void fillRect(float x, float y, float w, float h, int argb);
    void fillRound(float x, float y, float w, float h, float r, int argb);
    void strokeRound(float x, float y, float w, float h, float r, float width, int argb);
    /** Text drawn from its baseline at (x, y). */
    void text(String s, float x, float y, float size, boolean bold, int argb);
    float textWidth(String s, float size, boolean bold);
}
