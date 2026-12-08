/*
 * RevA6000mp — user interface languages. GPLv3. See LICENSE.
 *
 * English is the default language; French is available as an option. Only the texts a user reads in the
 * interface are translated (web pages, camera screen). Logs, API error details and code stay in English.
 * Pure Java, no android.*: tested off-camera.
 */
package com.reva6000mp.web;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

public final class I18n {
    private I18n() {}

    /** Supported languages. EN is the default. */
    public enum Lang {
        EN("en"), FR("fr");

        public final String code;

        Lang(String code) { this.code = code; }

        /** "fr", "fr-CA", "FR_ca"… -> FR ; anything else (including null) -> EN. */
        public static Lang fromCode(String code) {
            if (code == null) return EN;
            String c = code.trim().toLowerCase(Locale.ROOT);
            return c.equals("fr") || c.startsWith("fr-") || c.startsWith("fr_") ? FR : EN;
        }

        /** Camera screen: follows the system language (camera menu language), English otherwise. */
        public static Lang fromLocale(Locale l) {
            return l == null ? EN : fromCode(l.getLanguage());
        }
    }

    /** Name of the cookie that remembers the language chosen in the web interface. */
    public static final String COOKIE = "reva_lang";

    /**
     * Web language: the cookie set by the EN/FR switch wins; otherwise the browser's preferred language
     * (first entry of Accept-Language); otherwise English.
     */
    public static Lang fromRequest(String cookieHeader, String acceptLanguage) {
        String c = AccessControl.cookieValue(cookieHeader, COOKIE);
        if (c != null && (c.equals("en") || c.equals("fr"))) return Lang.fromCode(c);
        if (acceptLanguage == null || acceptLanguage.trim().isEmpty()) return Lang.EN;
        String first = acceptLanguage.split(",")[0].split(";")[0];
        return Lang.fromCode(first);
    }

    private static final Map<String, String[]> M = new HashMap<String, String[]>();

    private static void m(String key, String en, String fr) {
        if (M.put(key, new String[] {en, fr}) != null) throw new IllegalStateException("duplicate key " + key);
    }

    static {
        // --- Shared -----------------------------------------------------------------------------
        m("nav.gallery", "Gallery", "Galerie");
        m("nav.remote", "Remote", "Télécommande");
        m("nav.log", "Log", "Journal");
        m("nav.supported", "Supported settings (read-only)", "Réglages acceptés (lecture)");
        m("nav.logout", "Log out", "Déconnexion");
        // --- Login ------------------------------------------------------------------------------
        m("login.title", "sign in", "connexion");
        m("login.prompt", "Enter the PIN shown on the camera screen.", "Saisis le PIN affiché sur l'écran du boîtier.");
        m("login.open", "Open", "Ouvrir");
        m("login.wrong", "Wrong PIN.", "PIN incorrect.");
        m("login.locked", "Too many attempts. Try again in %s s.", "Trop d'essais. Réessaie dans %s s.");
        // --- Gallery ----------------------------------------------------------------------------
        m("gal.summary", "%s file(s) · RAW + JPEG · newest first", "%s fichier(s) · RAW + JPEG · plus récents d'abord");
        m("gal.shutter", "Shutter count", "Déclenchements");
        m("gal.shutter.from", "from %s", "d'après %s");
        m("gal.filter", "Filter by name…", "Filtrer par nom…");
        m("gal.all", "All", "Tout");
        m("gal.originals", "Originals (ARW/JPEG)", "Originaux (ARW/JPEG)");
        m("gal.previews", "JPEG previews (RAW → 1616 px)", "Aperçus JPEG (RAW → 1616 px)");
        m("gal.download", "Download (ZIP)", "Télécharger (ZIP)");
        m("gal.sel.one", " selected", " sélectionnée");
        m("gal.sel.many", " selected", " sélectionnées");
        m("gal.empty", "No photos found on the card.", "Aucune photo trouvée sur la carte.");
        // --- Remote -----------------------------------------------------------------------------
        m("rem.title", "remote", "télécommande");
        m("rem.unavail.title", "Remote unavailable", "Télécommande indisponible");
        m("rem.unavail.text", "The app does not control the camera on this body (camera not opened).",
                "L'app ne pilote pas l'appareil photo sur ce boîtier (caméra non ouverte).");
        m("rem.state", "State", "État");
        m("rem.stop", "Stop the series", "Arrêter la série");
        m("rem.shoot", "Shoot", "Déclencher");
        m("rem.photo", "Photo", "Photo");
        m("rem.shoot.hint", "With the camera's settings. About 3 s per photo.",
                "Avec les réglages du boîtier. Environ 3 s par photo.");
        m("rem.interval", "Intervalometer", "Intervallomètre");
        m("rem.frames", "Frames", "Images");
        m("rem.interval.s", "Interval (s)", "Intervalle (s)");
        m("rem.delay.s", "Start in (s)", "Départ dans (s)");
        m("rem.interval.go", "Start the intervalometer", "Lancer l'intervallomètre");
        m("rem.interval.hint", "At the shutter speed set on the camera (30 s max).",
                "À la vitesse réglée sur le boîtier (30 s max).");
        m("rem.focus", "Focus stacking", "Focus stacking");
        m("rem.focus.step", "Focus step", "Pas de mise au point");
        m("rem.focus.dir", "Direction", "Sens");
        m("rem.focus.far", "towards infinity", "vers l'infini");
        m("rem.focus.near", "towards close", "vers le proche");
        m("rem.focus.go", "Start focus stacking", "Lancer le focus stacking");
        m("rem.focus.hint", "Focus on the starting plane first, in MF.", "Faire la MAP sur le plan de départ, en MF.");
        m("rem.bracket", "Extended bracketing (HDR)", "Bracketing étendu (HDR)");
        m("rem.bracket.step", "Step", "Écart");
        m("rem.bracket.order", "Order", "Ordre");
        m("rem.bracket.center", "centre first", "centre d'abord");
        m("rem.bracket.dark", "dark → bright", "sombre → clair");
        m("rem.bracket.bright", "bright → dark", "clair → sombre");
        m("rem.bracket.go", "Start bracketing", "Lancer le bracketing");
        m("rem.bracket.hint", "M mode: only the shutter speed varies, around the one set. It is restored at the end.",
                "Mode M : seule la vitesse varie, autour de celle réglée. Elle est remise à sa valeur d'origine à la fin.");
        // Texts used by the page script (status line).
        m("js.k.SHOT", "Photo", "Photo");
        m("js.k.INTERVAL", "Intervalometer", "Intervallomètre");
        m("js.k.FOCUS_STACK", "Focus stacking", "Focus stacking");
        m("js.k.BRACKET", "Bracketing", "Bracketing");
        m("js.s.IDLE", "ready", "prêt");
        m("js.s.RUNNING", "running", "en cours");
        m("js.s.DONE", "done", "terminé");
        m("js.s.CANCELLED", "stopped", "arrêté");
        m("js.s.FAILED", "failed", "échec");
        m("js.frame", "frame", "image");
        m("js.taken", "taken", "prise(s)");
        m("js.unavailable", "Camera unavailable", "Appareil photo indisponible");
        m("js.error", "error", "erreur");
        // --- Camera screen ----------------------------------------------------------------------
        m("cam.running", "RevA6000mp — web server running", "RevA6000mp — serveur web actif");
        m("cam.wifi.wait", "Wi-Fi: connecting…\n(if nothing happens: register your access point\nin MENU -> Wireless -> Access Point Set.)",
                "Wi-Fi : connexion en cours…\n(si rien ne vient : enregistre ton point d'accès\ndans MENU -> Sans fil -> Réglage point d'accès)");
        m("cam.open", "Open in a browser:", "Ouvre dans un navigateur :");
        m("cam.remote", "Remote", "Télécommande");
        m("cam.pin", "Access PIN", "PIN d'accès");
        m("cam.dir", "Served folder", "Dossier servi");
        m("cam.keys", "[◀▶▲] menu   [▼/Fn] quick Fn   [OK/shutter] one photo   [MENU] to quit", "[◀▶▲] menu   [▼/Fn] Fn rapide   [OK/déclencheur] une photo   [MENU] pour quitter");
        m("cam.ok.requested", "Photo requested…", "Photo demandée…");
        m("cam.ok.refused", "Photo refused: %s", "Photo refusée : %s");
        m("cam.ok.taken", "Photo taken.", "Photo prise.");
        m("cam.ok.raw", "quality is RAW only (a photo from the app would reboot the camera): choose RAW & JPEG or JPEG.",
                "qualité en RAW seul (une photo depuis l'app ferait redémarrer la caméra) : choisis RAW & JPEG ou JPEG.");
        m("cam.ok.drive", "set the drive mode to Single shooting.", "règle l'entraînement sur Vue par vue.");
        m("cam.port.busy", "Port %s is already in use:\nanother RevA6000mp instance is probably running.\n"
                + "Turn the camera off and on, then start the app again from the menu.\n\n[MENU] to quit",
                "Le port %s est déjà utilisé :\nune autre instance de RevA6000mp tourne sans doute.\n"
                + "Éteins puis rallume le boîtier, et relance l'app depuis le menu.\n\n[MENU] pour quitter");
        m("cam.server.error", "Web server failed to start:\n%s", "Erreur au démarrage du serveur :\n%s");
        m("cam.sync.manual", "Sync configured (auto=false): manual transfer not wired yet.",
                "Sync configurée (auto=false) : transfert manuel non encore câblé.");
        m("cam.ntp.offset", "NTP: clock offset %s ms (setting the camera clock: see docs, needs root/Scalar)",
                "NTP : décalage horloge %s ms (réglage de l'heure boîtier : voir docs, nécessite root/Scalar)");
        m("cam.ntp.fail", "NTP unavailable (%s).", "NTP indisponible (%s).");
        m("cam.ftp.start", "FTP sync to %s…", "Sync FTP vers %s…");
        m("cam.ftp.done", "Sync finished: %s", "Sync terminée : %s");
        m("cam.ftp.fail", "FTP sync failed: %s", "Sync FTP échouée : %s");
    }

    /** Label separator: "Label: value" in English, "Libellé : valeur" in French. */
    public static String colon(Lang lang) {
        return lang == Lang.FR ? " : " : ": ";
    }

    /** Text for {@code key} in {@code lang}; {@code %s} placeholders are filled with {@code args}. */
    public static String t(Lang lang, String key, Object... args) {
        String[] v = M.get(key);
        if (v == null) throw new IllegalArgumentException("unknown message key " + key);
        String s = v[(lang == null ? Lang.EN : lang).ordinal()];
        return args.length == 0 ? s : String.format(Locale.ROOT, s, args);
    }

    /** All keys (tests: each one exists in every language with the same placeholders). */
    public static Map<String, String[]> all() {
        return java.util.Collections.unmodifiableMap(M);
    }
}
