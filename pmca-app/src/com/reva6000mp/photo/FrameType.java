/*
 * RevA6000mp — photo tools (Phase 1.2). GPLv3. See LICENSE.
 */
package com.reva6000mp.photo;

/**
 * Kind of frame in a series, mainly for astrophotography:
 * LIGHT (subject), DARK (shutter closed, same exposure/temperature, removes thermal
 * noise), BIAS (shortest possible exposure, read noise), FLAT (uniform field,
 * corrects vignetting/dust).
 */
public enum FrameType {
    LIGHT, DARK, BIAS, FLAT
}
