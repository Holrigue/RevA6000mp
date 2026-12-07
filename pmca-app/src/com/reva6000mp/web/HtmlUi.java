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

import com.reva6000mp.photo.BracketPlan;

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
        sb.append(" · <a href=\"/remote\" style=\"color:#8cf\">Télécommande</a>");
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

    /**
     * Télécommande : déclenchement, intervallomètre, focus stacking, bracketing étendu.
     * Les commandes partent en POST (fetch) vers /api/remote/* ; l'état est relu chaque seconde.
     * Page autonome, sans dépendance externe ; tous les textes dynamiques passent par textContent.
     */
    public static String remotePage(String cameraName, boolean available) {
        StringBuilder sb = new StringBuilder(6000);
        sb.append("<!doctype html>\n<html lang=\"fr\"><head><meta charset=\"utf-8\">");
        sb.append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
        sb.append("<title>RevA6000mp — télécommande</title><style>");
        sb.append("body{font:15px/1.4 system-ui,Arial,sans-serif;margin:0;background:#111;color:#eee}");
        sb.append("header{padding:12px 16px;background:#1b1b1b;border-bottom:1px solid #333}");
        sb.append("h1{font-size:16px;margin:0}a{color:#8cf}main{padding:12px 16px;max-width:560px;margin:auto}");
        sb.append("section{background:#1c1c1c;border:1px solid #2c2c2c;border-radius:10px;padding:12px;margin:0 0 12px}");
        sb.append("h2{font-size:15px;margin:0 0 8px}label{display:flex;justify-content:space-between;align-items:center;gap:8px;margin:6px 0}");
        sb.append("input,select{background:#222;border:1px solid #444;color:#eee;padding:6px 8px;border-radius:6px;width:7.5em;font-size:15px}");
        sb.append("button{width:100%;padding:12px;font-size:16px;border:0;border-radius:8px;background:#e6781e;color:#111;font-weight:bold;margin-top:8px}");
        sb.append("button.big{font-size:20px;padding:18px}button.stop{background:#c33;color:#fff}");
        sb.append("button:disabled{opacity:.45}#st{position:sticky;top:0;background:#202833;border:1px solid #345;");
        sb.append("border-radius:10px;padding:10px 12px;margin:0 0 12px}.err{color:#ff8080}.hint{color:#9aa;font-size:13px;margin:4px 0 0}");
        sb.append("progress{width:100%;height:10px}</style></head><body>");
        sb.append("<header><h1>RevA6000mp — ").append(esc(cameraName)).append("</h1>");
        sb.append("<small><a href=\"/\">Galerie</a> · <a href=\"/api/log\">Journal</a> · <a href=\"/api/diag/supported\">Réglages acceptés (lecture)</a> · ");
        sb.append("<a href=\"/logout\">Déconnexion</a></small></header><main>");
        if (!available) {
            sb.append("<section><h2>Télécommande indisponible</h2><p class=\"hint\">L'app ne pilote pas ");
            sb.append("l'appareil photo sur ce boîtier (caméra non ouverte).</p></section></main></body></html>");
            return sb.toString();
        }
        sb.append("<div id=\"st\"><div id=\"stt\">État : …</div><progress id=\"pg\" max=\"1\" value=\"0\"></progress>");
        sb.append("<div id=\"msg\" class=\"err\"></div>");
        sb.append("<button class=\"stop\" id=\"stop\" data-cmd=\"stop\" disabled>Arrêter la série</button></div>");

        sb.append("<section><h2>Déclencher</h2><form data-cmd=\"shoot\">");
        sb.append("<button class=\"big\" type=\"submit\">● Photo</button>");
        sb.append("<p class=\"hint\">Avec les réglages du boîtier. Environ 3 s par photo.</p></form></section>");

        sb.append("<section><h2>Intervallomètre</h2><form data-cmd=\"interval\">");
        sb.append("<label>Images <input name=\"frames\" type=\"number\" min=\"1\" max=\"9999\" value=\"100\" required></label>");
        sb.append("<label>Intervalle (s) <input name=\"interval\" type=\"number\" min=\"1\" step=\"0.5\" value=\"5\" required></label>");
        sb.append("<label>Départ dans (s) <input name=\"delay\" type=\"number\" min=\"0\" step=\"1\" value=\"0\"></label>");
        sb.append("<button type=\"submit\">Lancer l'intervallomètre</button>");
        sb.append("<p class=\"hint\">À la vitesse réglée sur le boîtier (30 s max).</p></form></section>");

        sb.append("<section><h2>Focus stacking</h2><form data-cmd=\"focus\">");
        sb.append("<label>Images <input name=\"frames\" type=\"number\" min=\"2\" max=\"300\" value=\"10\" required></label>");
        sb.append("<label>Pas de mise au point <input name=\"step\" type=\"number\" min=\"1\" max=\"100\" value=\"5\" required></label>");
        sb.append("<label>Sens <select name=\"dir\"><option value=\"far\">vers l'infini</option>");
        sb.append("<option value=\"near\">vers le proche</option></select></label>");
        sb.append("<button type=\"submit\">Lancer le focus stacking</button>");
        sb.append("<p class=\"hint\">Faire la MAP sur le plan de départ, en MF.</p></form></section>");

        sb.append("<section><h2>Bracketing étendu (HDR)</h2><form data-cmd=\"bracket\">");
        sb.append("<label>Images <select name=\"frames\">");
        for (int n = BracketPlan.MIN_FRAMES; n <= BracketPlan.MAX_FRAMES; n += 2) {
            sb.append("<option").append(n == 5 ? " selected" : "").append('>').append(n).append("</option>");
        }
        sb.append("</select></label><label>Écart <select name=\"step\">");
        for (int t = 1; t <= BracketPlan.MAX_STEP_THIRDS; t++) {
            sb.append("<option value=\"").append(t).append('"').append(t == 3 ? " selected" : "").append('>');
            sb.append(esc(BracketPlan.evLabel(t).replace("+", ""))).append("</option>");
        }
        sb.append("</select></label><label>Ordre <select name=\"order\"><option value=\"center\">centre d'abord</option>");
        sb.append("<option value=\"dark\">sombre → clair</option><option value=\"bright\">clair → sombre</option></select></label>");
        sb.append("<button type=\"submit\">Lancer le bracketing</button>");
        sb.append("<p class=\"hint\">Mode M : seule la vitesse varie, autour de celle réglée. ");
        sb.append("Elle est remise à sa valeur d'origine à la fin.</p></form></section></main>");

        sb.append("<script>\n");
        sb.append("var K={SHOT:'Photo',INTERVAL:'Intervallomètre',FOCUS_STACK:'Focus stacking',BRACKET:'Bracketing'};\n");
        sb.append("var S={IDLE:'prêt',RUNNING:'en cours',DONE:'terminé',CANCELLED:'arrêté',FAILED:'échec'};\n");
        sb.append("var busy=false;function $(i){return document.getElementById(i)}\n");
        sb.append("function show(s){busy=s.state==='RUNNING';var t='État : '+(S[s.state]||s.state);\n");
        sb.append(" if(s.kind){t+=' — '+(K[s.kind]||s.kind);if(s.total>0)t+=' — image '+Math.max(0,s.index+1)+' / '+s.total;}\n");
        sb.append(" if(!busy&&s.kind)t+=' ('+s.taken+' prise(s))';$('stt').textContent=t;\n");
        sb.append(" $('pg').max=Math.max(1,s.total);$('pg').value=busy?Math.max(0,s.index):s.taken;\n");
        sb.append(" var m=s.message||'';if(s.errors&&s.errors.length)m+=(m?' — ':'')+s.errors.join(' ; ');\n");
        sb.append(" if(s.unavailable&&!busy)m=(m?m+' — ':'')+'Appareil photo indisponible : '+s.unavailable;$('msg').textContent=m;\n");
        sb.append(" $('stop').disabled=!busy;var b=document.querySelectorAll('form button');\n");
        sb.append(" for(var i=0;i<b.length;i++)b[i].disabled=busy;}\n");
        sb.append("function post(cmd,body){return fetch('/api/remote/'+cmd,{method:'POST',credentials:'same-origin',\n");
        sb.append(" headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body||''}).then(function(r){\n");
        sb.append(" return r.json().then(function(j){if(r.status===401){location.href='/login';}\n");
        sb.append("  if(!r.ok){$('msg').textContent=j.error||('erreur '+r.status);return;}show(j);});});}\n");
        sb.append("var F=document.querySelectorAll('form');for(var i=0;i<F.length;i++)F[i].addEventListener('submit',function(e){\n");
        sb.append(" e.preventDefault();$('msg').textContent='';post(this.getAttribute('data-cmd'),new URLSearchParams(new FormData(this)).toString());});\n");
        sb.append("$('stop').addEventListener('click',function(){post('stop');});\n");
        sb.append("function poll(){fetch('/api/remote/status',{credentials:'same-origin'}).then(function(r){\n");
        sb.append(" if(r.status===401){location.href='/login';return;}return r.json().then(show);}).catch(function(){})\n");
        sb.append(" .then(function(){setTimeout(poll,busy?1000:3000);});}poll();\n");
        sb.append("</script></body></html>");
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
