/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * The 7 categories of the validated mockup (vertical rail) and their lines. Method names were checked
 * against the emulator inventory (GET /api/diag/supported, 2026-12-07); the values the real A6000 accepts
 * are still to measure (docs/app-menu-settings.md §4).
 *
 * Written settings are runtime parameters (layer A): they last while the app holds the camera.
 * Kept READ-ONLY on purpose:
 *  - file format (RAW only + a shot from the app = A6000 reboot, see CameraExCapture.checkQuality);
 *  - JPEG quality and image size (tied to the format; nothing to gain before measuring on the camera);
 *  - shutter speed (already driven step by step by the web remote).
 */
package com.reva6000mp.menu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.reva6000mp.menu.Setting.Source;
import com.reva6000mp.menu.Setting.Type;

public final class Catalog {
    /** Category ids, in rail order. "mine" is filled from the favourites. */
    public static final String MINE = "mine";

    public static final class Category {
        public final String id;
        public final List<Setting> items;
        Category(String id, List<Setting> items) {
            this.id = id;
            this.items = Collections.unmodifiableList(items);
        }
    }

    private final List<Category> cats = new ArrayList<Category>();

    public Catalog() {
        cats.add(new Category(MINE, new ArrayList<Setting>()));
        cats.add(new Category("shoot", items(
                Setting.list("drive", Source.MODIFIER, Type.STRING, "DriveMode", "getSupportedDriveModes", true),
                Setting.list("burst", Source.MODIFIER, Type.STRING, "BurstDriveSpeed", "getSupportedBurstDriveSpeeds", true),
                Setting.list("timer", Source.MODIFIER, Type.INT, "SelfTimer", "getSupportedSelfTimers", true),
                Setting.list("bracket", Source.MODIFIER, Type.STRING, "BracketMode", "getSupportedBracketModes", true),
                Setting.list("style", Source.MODIFIER, Type.STRING, "ColorMode", "getSupportedColorModes", true),
                Setting.range("contrast", Source.MODIFIER, "Contrast", "getMinContrast", "getMaxContrast", true),
                Setting.range("saturation", Source.MODIFIER, "Saturation", "getMinSaturation", "getMaxSaturation", true),
                Setting.range("sharpness", Source.MODIFIER, "Sharpness", "getMinSharpness", "getMaxSharpness", true),
                Setting.list("aspect", Source.MODIFIER, Type.STRING, "ImageAspectRatio", "getSupportedImageAspectRatios", true),
                Setting.bool("longnr", Source.MODIFIER, "LongExposureNR", true),
                Setting.list("steady", Source.MODIFIER, Type.STRING, "AntiHandBlurMode", "getSupportedAntiHandBlurModes", true),
                Setting.list("format", Source.MODIFIER, Type.STRING, "PictureStorageFormat", "getSupportedPictureStorageFormats", false),
                Setting.list("size", Source.MODIFIER, Type.STRING, "ImageSize", "getSupportedImageSizes", false))));
        cats.add(new Category("expo", items(
                Setting.list("iso", Source.MODIFIER, Type.INT, "ISOSensitivity", "getSupportedISOSensitivities", true),
                Setting.range("ev", Source.PARAMS, "ExposureCompensation", "getMinExposureCompensation", "getMaxExposureCompensation", true),
                Setting.list("metering", Source.MODIFIER, Type.STRING, "MeteringMode", "getSupportedMeteringModes", true),
                Setting.list("wb", Source.PARAMS, Type.STRING, "WhiteBalance", "getSupportedWhiteBalance", true),
                Setting.list("dro", Source.MODIFIER, Type.STRING, "DROMode", "getSupportedDROModes", true),
                Setting.list("hdr", Source.MODIFIER, Type.STRING, "HDRMode", "getSupportedHDRModes", true),
                Setting.read("shutter", Source.MODIFIER, "getShutterSpeed"))));
        cats.add(new Category("focus", items(
                Setting.list("afmode", Source.MODIFIER, Type.STRING, "AutoFocusMode", "getSupportedAutoFocusModes", true),
                Setting.list("afarea", Source.MODIFIER, Type.STRING, "FocusAreaMode", "getSupportedFocusAreaModes", true),
                Setting.list("face", Source.MODIFIER, Type.STRING, "FaceDetectionMode", "getSupportedFaceDetectionModes", true),
                Setting.bool("mfassist", Source.MODIFIER, "PreviewMagnificationOnManualFocus", true),
                Setting.planned("peaking"))));
        cats.add(new Category("movie", items(
                Setting.planned("bitrate"),
                Setting.planned("audiolevel"),
                Setting.planned("zebra"))));
        cats.add(new Category("network", items(
                Setting.app("url"),
                Setting.app("pin"),
                Setting.app("wifi"))));
        cats.add(new Category("setup", items(
                Setting.app("model"),
                Setting.app("firmware"),
                Setting.app("appversion"),
                Setting.app("language"))));
    }

    private static List<Setting> items(Setting... s) {
        List<Setting> l = new ArrayList<Setting>();
        Collections.addAll(l, s);
        return l;
    }

    public int size() { return cats.size(); }

    public Category category(int i) { return cats.get(i); }

    /** Every setting, favourites category excluded (each id once). */
    public List<Setting> all() {
        List<Setting> l = new ArrayList<Setting>();
        for (Category c : cats) l.addAll(c.items);
        return l;
    }

    public Setting find(String id) {
        for (Setting s : all()) if (s.id.equals(id)) return s;
        return null;
    }
}
