/*
 * RevA6000mp — app menu (path 1). GPLv3. See LICENSE.
 *
 * Menu texts, English by default and French as an option (same rule as web/I18n). Camera values
 * ("af-s", "center-weighted"…) are turned into the words of the camera's own menu; an unknown value is
 * shown as read. Pure Java.
 */
package com.reva6000mp.menu;

import java.util.HashMap;
import java.util.Map;

import com.reva6000mp.web.I18n;

public final class MenuText {
    private MenuText() {}

    private static final Map<String, String[]> M = new HashMap<String, String[]>();

    private static void m(String key, String en, String fr) {
        if (M.put(key, new String[] {en, fr}) != null) throw new IllegalStateException("duplicate key " + key);
    }

    static {
        // Categories (rail)
        m("cat.mine", "My menu", "Mon menu");
        m("cat.shoot", "Shooting", "Prise de vue");
        m("cat.expo", "Exposure", "Exposition");
        m("cat.focus", "Focus", "Mise au point");
        m("cat.movie", "Movie", "Vidéo");
        m("cat.network", "Network", "Réseau");
        m("cat.setup", "Setup", "Configuration");
        // Lines
        m("set.drive", "Drive mode", "Mode d'entraînement");
        m("set.burst", "Burst speed", "Vitesse de rafale");
        m("set.timer", "Self-timer", "Retardateur");
        m("set.style", "Creative style", "Style créatif");
        m("set.contrast", "Contrast", "Contraste");
        m("set.saturation", "Saturation", "Saturation");
        m("set.sharpness", "Sharpness", "Netteté");
        m("set.aspect", "Aspect ratio", "Format d'image");
        m("set.longnr", "Long exposure NR", "RB pose longue");
        m("set.steady", "SteadyShot", "SteadyShot");
        m("set.format", "File format", "Qualité (format)");
        m("set.size", "Image size", "Taille d'image");
        m("set.iso", "ISO", "ISO");
        m("set.ev", "Exposure comp.", "Correction d'expo.");
        m("set.metering", "Metering mode", "Mode de mesure");
        m("set.wb", "White balance", "Balance des blancs");
        m("set.dro", "DRO", "DRO");
        m("set.hdr", "Auto HDR", "HDR auto");
        m("set.shutter", "Shutter speed", "Vitesse d'obturation");
        m("set.afmode", "Focus mode", "Mode mise au point");
        m("set.afarea", "Focus area", "Zone de mise au point");
        m("set.face", "Face detection", "Détection des visages");
        m("set.mfassist", "MF assist", "Assistance MF");
        m("set.bracket", "Bracket type", "Type de bracketing");
        m("set.peaking", "Peaking", "Peaking");
        m("set.bitrate", "Movie bitrate", "Débit vidéo");
        m("set.audiolevel", "Audio level", "Niveau audio");
        m("set.zebra", "Zebras", "Zébras");
        m("set.url", "Web address", "Adresse web");
        m("set.pin", "Access PIN", "PIN d'accès");
        m("set.wifi", "Wi-Fi", "Wi-Fi");
        m("set.model", "Model", "Modèle");
        m("set.firmware", "Firmware", "Firmware");
        m("set.appversion", "App version", "Version de l'app");
        m("set.language", "Language", "Langue");
        // Panel and hints
        m("ui.readonly", "Read only", "Lecture seule");
        m("ui.readonly.format", "Read only: RAW only + a shot from an app reboots the A6000.",
                "Lecture seule : RAW seul + une photo depuis une app fait redémarrer l'A6000.");
        m("ui.readonly.size", "Read only until measured on the camera.", "Lecture seule tant que ce n'est pas mesuré sur la caméra.");
        m("ui.readonly.shutter", "Change it with the web remote or the dial.", "À changer avec la télécommande web ou la molette.");
        m("ui.planned", "Coming next", "À venir");
        m("ui.planned.bitrate", "Priority no. 1: through the firmware (RAM lead).", "Priorité n° 1 : par le firmware (piste RAM).");
        m("ui.planned.audiolevel", "Needs an open recorder: later.", "Demande un enregistreur ouvert : plus tard.");
        m("ui.planned.zebra", "With the live view overlay: later.", "Avec la surimpression de la visée : plus tard.");
        m("ui.planned.peaking", "With the live view overlay: later.", "Avec la surimpression de la visée : plus tard.");
        // Quick Fn screen (short tile labels)
        m("fn.title", "QUICK FN", "FN RAPIDE");
        m("fn.drive", "Drive", "Entraîn.");
        m("fn.afmode", "AF mode", "Mode AF");
        m("fn.afarea", "AF area", "Zone AF");
        m("fn.iso", "ISO", "ISO");
        m("fn.ev", "Exp. comp.", "Correction");
        m("fn.metering", "Metering", "Mesure");
        m("fn.wb", "WB", "Bal. blancs");
        m("fn.style", "Style", "Style");
        m("fn.zebra", "Zebras", "Zébras");
        m("fn.peaking", "Peaking", "Peaking");
        m("fn.bracket", "Bracket", "Bracketing");
        m("fn.bitrate", "Bitrate", "Débit vidéo");
        m("fn.liveview", "Live view: not shown by the app yet", "Visée : pas encore affichée par l'app");
        m("hint.fn.grid", "◀▶▲▼/wheel Tile   OK Change   Fn Close   MENU Quit",
                "◀▶▲▼/molette Tuile   OK Modifier   Fn Fermer   MENU Quitter");
        m("hint.fn.edit", "◀▶/wheel Value   OK Apply   ▲▼ Cancel", "◀▶/molette Valeur   OK Appliquer   ▲▼ Annuler");
        m("ui.app.language", "Follows the camera language.", "Suit la langue de la caméra.");
        m("ui.session", "Active while the app is open.", "Actif tant que l'app est ouverte.");
        m("ui.empty.mine", "Empty. Open a setting, go down to ★ and press OK.",
                "Vide. Ouvre un réglage, descends sur ★ et appuie sur OK.");
        m("ui.fav.add", "★ Add to My menu", "★ Ajouter à Mon menu");
        m("ui.fav.remove", "★ Remove from My menu", "★ Retirer de Mon menu");
        m("ui.count.one", "setting", "réglage");
        m("ui.count.many", "settings", "réglages");
        m("ui.loading", "Reading the camera…", "Lecture de la caméra…");
        m("ui.applying", "Applying…", "Application…");
        m("ui.applied", "Applied", "Appliqué");
        m("ui.failed", "Refused", "Refusé");
        // The camera kept its own value: on the A6000 this happens when the mode dial is on Auto, which locks
        // ISO, WB, style, EV, metering, bracketing, HDR and long-exposure NR (measured 2026-12-07).
        m("ui.wrongmode", "Wrong photo mode", "Mauvais mode photo");
        m("ui.needbracket", "Set Drive mode to Bracketing first", "Mode d'entraînement : choisir Bracketing");
        m("ui.unavailable", "Unavailable", "Indisponible");
        m("ui.on", "On", "Oui");
        m("ui.off", "Off", "Non");
        m("ui.auto", "AUTO", "AUTO");
        m("hint.rail", "▲▼/wheel Category   ▶ Open   ◀ Back   MENU Quit",
                "▲▼/molette Catégorie   ▶ Ouvrir   ◀ Retour   MENU Quitter");
        m("hint.list", "▲▼/wheel Setting   ▶/OK Change   ◀ Categories   MENU Quit",
                "▲▼/molette Réglage   ▶/OK Modifier   ◀ Catégories   MENU Quitter");
        m("hint.edit", "◀▶/wheel Value   OK Apply   ▲ Cancel   ▼ ★", "◀▶/molette Valeur   OK Appliquer   ▲ Annuler   ▼ ★");
        m("hint.fav", "OK Toggle ★   ▲/◀ Back", "OK Basculer ★   ▲/◀ Retour");
        m("hint.info", "◀ Back   MENU Quit", "◀ Retour   MENU Quitter");
        // Camera values
        v("single", "Single", "Vue par vue");
        v("burst", "Continuous", "Rafale");
        v("bracket", "Bracketing", "Bracketing");
        v("low", "Low", "Lente");
        v("middle", "Mid", "Moyenne");
        v("high", "High", "Rapide");
        v("standard", "Standard", "Standard");
        v("vivid", "Vivid", "Vivid");
        v("neutral", "Neutral", "Neutre");
        v("portrait", "Portrait", "Portrait");
        v("landscape", "Landscape", "Paysage");
        v("mono", "B/W", "N/B");
        v("clear", "Clear", "Clair");
        v("deep", "Deep", "Profond");
        v("light", "Light", "Lumineux");
        v("sunset", "Sunset", "Crépuscule");
        v("night", "Night", "Nuit");
        v("red-leaves", "Autumn leaves", "Feuilles d'automne");
        v("sepia", "Sepia", "Sépia");
        v("off", "Off", "Non");
        v("on", "On", "Oui");
        v("auto", "Auto", "Auto");
        v("onetime", "On", "Oui");
        v("jpeg", "JPEG", "JPEG");
        v("raw", "RAW", "RAW");
        v("rawjpeg", "RAW & JPEG", "RAW et JPEG");
        v("small", "S", "S");
        v("midium", "M", "M");
        v("large", "L", "L");
        v("multi", "Multi", "Multi");
        v("center-weighted", "Center", "Centrale");
        v("center-spot", "Spot", "Spot");
        v("daylight", "Daylight", "Lumière du jour");
        v("shade", "Shade", "Ombre");
        v("cloudy-daylight", "Cloudy", "Nuageux");
        v("fluorescent-coolwhite", "Fluor.: cool white", "Fluor. : blanc froid");
        v("fluorescent-daywhite", "Fluor.: day white", "Fluor. : blanc jour");
        v("fluorescent-daylight", "Fluor.: daylight", "Fluor. : lumière jour");
        v("warm-fluorescent", "Fluor.: warm white", "Fluor. : blanc chaud");
        v("incandescent", "Incandescent", "Incandescent");
        v("flash", "Flash", "Flash");
        v("custom", "Custom", "Personnalisée");
        v("color-temp", "Color temp.", "Temp. couleur");
        v("underwater-auto", "Underwater", "Sous-marin");
        v("af-a", "AF-A", "AF-A");
        v("af-s", "AF-S", "AF-S");
        v("af-c", "AF-C", "AF-C");
        v("center", "Center", "Centre");
        v("flex-spot", "Flexible spot", "Spot flexible");
        v("local", "Zone", "Zone");
        v("spot", "Spot", "Spot");
        v("wide", "Wide", "Large");
        v("exposure", "Exposure", "Exposition");
        v("white-balance", "White bal.", "Bal. blancs");
        v("dro", "DRO", "DRO");
    }

    private static void v(String value, String en, String fr) { m("val." + value, en, fr); }

    public static String t(I18n.Lang lang, String key) {
        String[] s = M.get(key);
        if (s == null) return key;
        return s[lang == I18n.Lang.FR ? 1 : 0];
    }

    public static boolean has(String key) { return M.containsKey(key); }

    public static String category(I18n.Lang lang, String id) { return t(lang, "cat." + id); }

    public static String setting(I18n.Lang lang, Setting s) { return t(lang, "set." + s.id); }

    /** A camera value as the menu shows it. */
    public static String value(I18n.Lang lang, Setting s, Object v) {
        if (v == null) return "—";
        if (v instanceof Boolean) return t(lang, ((Boolean) v).booleanValue() ? "ui.on" : "ui.off");
        if ("iso".equals(s.id) && v instanceof Number && ((Number) v).intValue() == 0) return t(lang, "ui.auto");
        if ("timer".equals(s.id) && v instanceof Number) {
            int n = ((Number) v).intValue();
            return n == 0 ? t(lang, "ui.off") : n + " s";
        }
        if ("ev".equals(s.id) && v instanceof Number) return ev(lang, ((Number) v).intValue());
        if (s.kind == Setting.Kind.RANGE && v instanceof Number) {
            int n = ((Number) v).intValue();
            return n > 0 ? "+" + n : String.valueOf(n);
        }
        if ("shutter".equals(s.id)) return shutter(v);
        String k = "val." + v;
        return M.containsKey(k) ? t(lang, k) : String.valueOf(v);
    }

    /** Exposure compensation in thirds of a stop: 4 -> "+1.3" (EN) / "+1,3" (FR). */
    public static String ev(I18n.Lang lang, int thirds) {
        if (thirds == 0) return "±0.0".replace('.', lang == I18n.Lang.FR ? ',' : '.');
        int a = Math.abs(thirds);
        int whole = a / 3;
        int dec = (a % 3) * 10 / 3;          // 1/3 -> 3, 2/3 -> 6 (shown like the camera: 0.3, 0.7)
        if (a % 3 == 2) dec = 7;
        String s = (thirds > 0 ? "+" : "-") + whole + "." + dec;
        return lang == I18n.Lang.FR ? s.replace('.', ',') : s;
    }

    /** Sony shutter pair (numerator, denominator): (1, 250) -> "1/250", (30, 1) -> "30\"". */
    static String shutter(Object v) {
        String t = String.valueOf(v);
        try {
            java.lang.reflect.Field f = v.getClass().getField("first");
            java.lang.reflect.Field g = v.getClass().getField("second");
            int n = ((Number) f.get(v)).intValue();
            int d = ((Number) g.get(v)).intValue();
            if (d == 1) return n + "\"";
            if (n == 1) return "1/" + d;
            return n + "/" + d;
        } catch (Throwable e) {
            return t;
        }
    }
}
