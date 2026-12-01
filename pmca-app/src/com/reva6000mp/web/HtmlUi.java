/*
 * RevA6000mp — serveur web embarqué (Phase 1.3). GPLv3. Voir LICENSE.
 *
 * La page navigateur : liste les photos de la carte, newest-first, avec aperçu
 * inline pour les JPEG et lien de téléchargement pour les .ARW. C'est l'apport
 * propre de RevA6000mp au-dessus de l'API JSON (recipe-lab n'exposait qu'une API
 * pour son app « Studio »). Page autonome, aucune dépendance externe.
 */
package com.reva6000mp.web;

import java.util.List;

public final class HtmlUi {
    private HtmlUi() {}

    /** Page HTML complète : galerie des entrées fournies. */
    public static String page(String cameraName, List<MediaIndex.Entry> entries) {
        return page(cameraName, entries, null, null);
    }

    /**
     * Galerie avec, si connu, le compteur de déclenchements lu dans {@code shutterFile}
     * (la photo la plus récente qui en porte un).
     */
    public static String page(String cameraName, List<MediaIndex.Entry> entries,
                              ShutterCount.Result shutter, String shutterFile) {
        StringBuilder sb = new StringBuilder(2048 + entries.size() * 200);
        sb.append("<!doctype html>\n<html lang=\"fr\"><head><meta charset=\"utf-8\">");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
        sb.append("<title>RevA6000mp — ").append(esc(cameraName)).append("</title>");
        sb.append("<style>");
        sb.append("body{font:15px/1.4 system-ui,Arial,sans-serif;margin:0;background:#111;color:#eee}");
        sb.append("header{padding:12px 16px;background:#1b1b1b;position:sticky;top:0;border-bottom:1px solid #333}");
        sb.append("h1{font-size:16px;margin:0}small{color:#9aa}");
        sb.append(".bar{padding:8px 16px;background:#161616;border-bottom:1px solid #2a2a2a}");
        sb.append("#q{background:#222;border:1px solid #444;color:#eee;padding:6px 8px;border-radius:6px;flex:1 1 160px;min-width:120px}");
        sb.append(".grid{display:grid;grid-template-columns:repeat(auto-fill,minmax(150px,1fr));gap:10px;padding:16px}");
        sb.append(".card{background:#1c1c1c;border:1px solid #2c2c2c;border-radius:8px;overflow:hidden;display:flex;flex-direction:column}");
        sb.append(".card img{width:100%;height:120px;object-fit:cover;background:#000;display:block}");
        sb.append(".raw{height:120px;display:flex;align-items:center;justify-content:center;background:#202833;color:#79b;font-weight:bold}");
        sb.append(".meta{padding:8px;font-size:12px}");
        sb.append(".meta a{color:#8cf;text-decoration:none;word-break:break-all}");
        sb.append(".sz{color:#889;display:block;margin-top:3px}");
        sb.append(".empty{padding:40px 16px;text-align:center;color:#889}");
        sb.append(".sc{margin-top:6px;font-size:14px}.sc b{color:#e6781e}");
        sb.append(".bar{display:flex;flex-wrap:wrap;gap:8px;align-items:center}.bar label{font-size:13px}");
        sb.append(".bar select,.bar button{background:#222;border:1px solid #444;color:#eee;padding:6px 8px;border-radius:6px}");
        sb.append(".bar button:not([disabled]){background:#e6781e;color:#111;font-weight:bold;border-color:#e6781e}");
        sb.append(".card{position:relative}.pick{position:absolute;top:6px;left:6px;background:rgba(0,0,0,.6);");
        sb.append("border-radius:4px;padding:2px 3px;line-height:0}.pick input{width:18px;height:18px;margin:0}");
        sb.append("</style></head><body>");
        sb.append("<header><h1>RevA6000mp — ").append(esc(cameraName)).append("</h1>");
        sb.append("<small>").append(entries.size()).append(" fichier(s) · RAW + JPEG · plus récents d'abord");
        sb.append(" · <a href=\"/logout\" style=\"color:#8cf\">Déconnexion</a></small>");
        if (shutter != null && shutter.found()) {
            sb.append("<div class=\"sc\">Déclenchements : <b>").append(groupDigits(shutter.count)).append("</b>");
            sb.append(" <small>(").append(esc(shutter.model == null ? "?" : shutter.model));
            sb.append(", d'après ").append(esc(leaf(shutterFile))).append(")</small></div>");
        }
        sb.append("</header>");
        if (!entries.isEmpty()) {
            // Formulaire englobant barre + grille : les cases cochées partent en POST /zip.
            sb.append("<form id=\"zf\" method=\"post\" action=\"/zip\" onsubmit=\"return cnt()>0\">");
        }
        sb.append("<div class=\"bar\"><input id=\"q\" placeholder=\"Filtrer par nom…\" oninput=\"filt()\">");
        if (!entries.isEmpty()) {
            sb.append("<label><input type=\"checkbox\" id=\"all\" onchange=\"all_(this.checked)\"> Tout</label>");
            sb.append("<select name=\"mode\"><option value=\"originals\">Originaux (ARW/JPEG)</option>");
            sb.append("<option value=\"previews\">Aperçus JPEG (RAW → 1616 px)</option></select>");
            sb.append("<button id=\"dl\" type=\"submit\" disabled>Télécharger (ZIP)</button>");
            sb.append("<span id=\"n\" class=\"sz\">0 sélectionnée</span>");
        }
        sb.append("</div>");

        if (entries.isEmpty()) {
            sb.append("<div class=\"empty\">Aucune photo trouvée sur la carte.</div>");
        } else {
            sb.append("<div class=\"grid\" id=\"g\">");
            for (int i = 0; i < entries.size(); i++) {
                MediaIndex.Entry e = entries.get(i);
                String enc = urlPath(e.path);
                String leaf = leaf(e.path);
                boolean jpg = MediaIndex.TYPE_JPG.equals(e.type);
                sb.append("<div class=\"card\" data-n=\"").append(esc(leaf.toLowerCase(java.util.Locale.US))).append("\">");
                sb.append("<label class=\"pick\"><input type=\"checkbox\" name=\"f\" value=\"")
                  .append(esc(e.path)).append("\" onchange=\"cnt()\"></label>");
                if (jpg) {
                    // Aperçu = le JPEG lui-même (le navigateur le redimensionne). Chargement différé.
                    sb.append("<a href=\"/files/").append(enc).append("\"><img loading=\"lazy\" src=\"/files/")
                      .append(enc).append("\" alt=\"").append(esc(leaf)).append("\"></a>");
                } else {
                    // ARW : vignette = JPEG embarqué via /thumb ; repli « RAW » si absent.
                    String q = urlEncode(e.path);
                    sb.append("<a href=\"/files/").append(enc).append("\"><img loading=\"lazy\" src=\"/thumb?path=")
                      .append(q).append("&amp;size=large\" alt=\"").append(esc(leaf))
                      .append("\" onerror=\"raw(this)\"></a>");
                }
                sb.append("<div class=\"meta\"><a href=\"/files/").append(enc).append("\" download>").append(esc(leaf)).append("</a>");
                sb.append("<span class=\"sz\">").append(humanSize(e.size));
                if (!jpg) {
                    // Aperçu JPEG du RAW (JPEG embarqué 1616 px), à télécharger directement.
                    sb.append(" · <a href=\"/thumb?path=").append(urlEncode(e.path))
                      .append("&amp;size=large&amp;dl=1\">JPEG</a>");
                }
                sb.append("</span></div></div>");
            }
            sb.append("</div></form>");
        }
        sb.append("<script>function raw(e){e.outerHTML='<div class=\\'raw\\'>RAW</div>';}");
        sb.append("function filt(){var q=document.getElementById('q').value.toLowerCase();");
        sb.append("var c=document.querySelectorAll('.card');for(var i=0;i<c.length;i++){");
        sb.append("c[i].style.display=c[i].getAttribute('data-n').indexOf(q)<0?'none':'';}}");
        // Sélection : « Tout » ne coche que les vignettes visibles (filtre respecté).
        sb.append("function all_(on){var c=document.querySelectorAll('.card');for(var i=0;i<c.length;i++){");
        sb.append("if(c[i].style.display!=='none'){c[i].querySelector('input[name=f]').checked=on;}}cnt();}");
        sb.append("function cnt(){var n=document.querySelectorAll('input[name=f]:checked').length;");
        sb.append("var s=document.getElementById('n');if(s)s.textContent=n+(n>1?' sélectionnées':' sélectionnée');");
        sb.append("var b=document.getElementById('dl');if(b)b.disabled=n===0;return n;}</script>");
        sb.append("</body></html>");
        return sb.toString();
    }

    /** Page de connexion : saisie du PIN affiché sur l'écran du boîtier (envoyé en POST). */
    public static String loginPage(String cameraName, String error) {
        StringBuilder sb = new StringBuilder(1500);
        sb.append("<!doctype html>\n<html lang=\"fr\"><head><meta charset=\"utf-8\">");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
        sb.append("<title>RevA6000mp — connexion</title><style>");
        sb.append("body{font:16px/1.4 system-ui,Arial,sans-serif;margin:0;background:#111;color:#eee;");
        sb.append("display:flex;min-height:100vh;align-items:center;justify-content:center}");
        sb.append("form{background:#1c1c1c;border:1px solid #333;border-radius:10px;padding:24px;width:min(320px,90vw)}");
        sb.append("h1{font-size:18px;margin:0 0 4px}p{color:#9aa;margin:0 0 16px;font-size:14px}");
        sb.append("input{box-sizing:border-box;width:100%;font-size:24px;letter-spacing:6px;text-align:center;");
        sb.append("background:#222;border:1px solid #444;color:#eee;padding:10px;border-radius:8px}");
        sb.append("button{margin-top:14px;width:100%;padding:10px;font-size:16px;border:0;border-radius:8px;");
        sb.append("background:#e6781e;color:#111;font-weight:bold}.err{color:#ff7070;margin-top:10px}");
        sb.append("</style></head><body><form method=\"post\" action=\"/login\">");
        sb.append("<h1>RevA6000mp — ").append(esc(cameraName)).append("</h1>");
        sb.append("<p>Saisis le PIN affiché sur l'écran du boîtier.</p>");
        sb.append("<input name=\"pin\" type=\"password\" inputmode=\"numeric\" autocomplete=\"off\" ");
        sb.append("maxlength=\"12\" autofocus required>");
        sb.append("<button type=\"submit\">Ouvrir</button>");
        if (error != null) sb.append("<div class=\"err\">").append(esc(error)).append("</div>");
        sb.append("</form></body></html>");
        return sb.toString();
    }

    private static String leaf(String path) {
        int s = path.lastIndexOf('/');
        return s < 0 ? path : path.substring(s + 1);
    }

    /** Encode chaque segment d'un chemin pour une URL, en gardant les '/'. */
    static String urlPath(String rel) {
        String[] seg = rel.split("/", -1);
        StringBuilder sb = new StringBuilder(rel.length() + 8);
        for (int i = 0; i < seg.length; i++) {
            if (i > 0) sb.append('/');
            sb.append(urlEncode(seg[i]));
        }
        return sb.toString();
    }

    /** Percent-encoding d'un segment (RFC 3986, non-réservés conservés). */
    static String urlEncode(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        byte[] bytes = Utf8.bytes(s);
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xff;
            boolean unreserved = (b >= 'A' && b <= 'Z') || (b >= 'a' && b <= 'z') || (b >= '0' && b <= '9')
                    || b == '-' || b == '_' || b == '.' || b == '~';
            if (unreserved) sb.append((char) b);
            else sb.append('%').append(hex(b >> 4)).append(hex(b & 0xf));
        }
        return sb.toString();
    }

    private static char hex(int n) {
        return (char) (n < 10 ? '0' + n : 'A' + (n - 10));
    }

    /** Échappement HTML d'un texte affiché. */
    static String esc(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    /** 12345 -> « 12 345 » (séparateur de milliers lisible). */
    static String groupDigits(long n) {
        String s = Long.toString(n);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) sb.append('\u202f');
            sb.append(s.charAt(i));
        }
        return sb.toString();
    }

    static String humanSize(long n) {
        if (n < 1024) return n + " o";
        double k = n / 1024.0;
        if (k < 1024) return round1(k) + " Ko";
        double m = k / 1024.0;
        if (m < 1024) return round1(m) + " Mo";
        return round1(m / 1024.0) + " Go";
    }

    private static String round1(double v) {
        long r = Math.round(v * 10);
        return (r / 10) + "." + (r % 10);
    }
}
