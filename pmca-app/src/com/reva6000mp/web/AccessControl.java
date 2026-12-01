/*
 * RevA6000mp — serveur web embarqué : contrôle d'accès par PIN. GPLv3. Voir LICENSE.
 *
 * Un PIN à 6 chiffres est tiré au démarrage et affiché sur l'écran du boîtier : seul
 * quelqu'un qui voit l'écran peut ouvrir une session. Une connexion réussie délivre un
 * jeton de session aléatoire (128 bits) posé en cookie HttpOnly ; toutes les routes
 * l'exigent ensuite.
 *
 * Anti force brute : après MAX_FAILURES échecs consécutifs, les tentatives sont refusées
 * pendant LOCK_BASE_MS, durée doublée à chaque échec supplémentaire (plafond LOCK_MAX_MS).
 * Comparaisons en temps constant. Java pur (aucune dépendance android.*) : testable.
 */
package com.reva6000mp.web;

import java.security.SecureRandom;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;

public final class AccessControl {
    public static final String COOKIE = "reva_session";
    public static final int MAX_FAILURES = 5;
    public static final long LOCK_BASE_MS = 30000L;
    public static final long LOCK_MAX_MS = 15 * 60000L;
    private static final int MAX_SESSIONS = 16;

    /** Horloge injectable (ms) pour tester le verrouillage. */
    public interface Clock {
        long now();
    }

    public static final Clock SYSTEM_CLOCK = new Clock() {
        public long now() { return System.currentTimeMillis(); }
    };

    /** Résultat d'une tentative de connexion. */
    public static final class Login {
        /** Jeton de session si succès, sinon null. */
        public final String token;
        /** Vrai si la tentative a été refusée parce que l'accès est verrouillé. */
        public final boolean locked;
        /** Millisecondes avant déverrouillage (0 si non verrouillé). */
        public final long retryAfterMs;

        Login(String token, boolean locked, long retryAfterMs) {
            this.token = token;
            this.locked = locked;
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final String pin;            // null = accès libre (explicitement demandé)
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Set<String> sessions = new LinkedHashSet<String>();
    private int failures;
    private long lockedUntil;

    private AccessControl(String pin, Clock clock) {
        this.pin = pin;
        this.clock = clock == null ? SYSTEM_CLOCK : clock;
    }

    /** PIN aléatoire à 6 chiffres (cas normal : affiché sur l'écran du boîtier). */
    public static AccessControl withRandomPin() {
        SecureRandom r = new SecureRandom();
        return new AccessControl(String.format("%06d", r.nextInt(1000000)), SYSTEM_CLOCK);
    }

    /** PIN imposé (tests, ou PIN fixe choisi par l'utilisateur). Au moins 4 chiffres. */
    public static AccessControl withPin(String pin, Clock clock) {
        if (pin == null || pin.length() < 4) throw new IllegalArgumentException("PIN de 4 chiffres minimum");
        for (int i = 0; i < pin.length(); i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') throw new IllegalArgumentException("PIN numérique uniquement");
        }
        return new AccessControl(pin, clock);
    }

    /** Aucun contrôle d'accès. À n'utiliser qu'en connaissance de cause (réseau isolé, tests). */
    public static AccessControl open() {
        return new AccessControl(null, SYSTEM_CLOCK);
    }

    public boolean enabled() {
        return pin != null;
    }

    /** Le PIN à afficher sur l'écran du boîtier (null si accès libre). */
    public String pin() {
        return pin;
    }

    /** Tente une connexion avec {@code candidate}. */
    public synchronized Login login(String candidate) {
        if (pin == null) return new Login(newToken(), false, 0);
        long now = clock.now();
        if (now < lockedUntil) return new Login(null, true, lockedUntil - now);
        if (candidate != null && constantTimeEquals(pin, candidate.trim())) {
            failures = 0;
            lockedUntil = 0;
            return new Login(newToken(), false, 0);
        }
        failures++;
        if (failures >= MAX_FAILURES) {
            long lock = LOCK_BASE_MS;
            for (int i = MAX_FAILURES; i < failures && lock < LOCK_MAX_MS; i++) lock *= 2;
            if (lock > LOCK_MAX_MS) lock = LOCK_MAX_MS;
            lockedUntil = now + lock;
            return new Login(null, true, lock);
        }
        return new Login(null, false, 0);
    }

    /** Vrai si la requête porte un cookie de session valide (ou si l'accès est libre). */
    public synchronized boolean isAuthorized(HttpRequest req) {
        if (pin == null) return true;
        String token = cookieValue(req.header("Cookie"), COOKIE);
        if (token == null) return false;
        for (Iterator<String> it = sessions.iterator(); it.hasNext(); ) {
            if (constantTimeEquals(it.next(), token)) return true;
        }
        return false;
    }

    /** Ferme la session portée par la requête. */
    public synchronized void logout(HttpRequest req) {
        String token = cookieValue(req.header("Cookie"), COOKIE);
        if (token != null) sessions.remove(token);
    }

    private synchronized String newToken() {
        byte[] b = new byte[16];
        random.nextBytes(b);
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < b.length; i++) {
            sb.append(Character.forDigit((b[i] >> 4) & 0xf, 16)).append(Character.forDigit(b[i] & 0xf, 16));
        }
        String t = sb.toString();
        if (sessions.size() >= MAX_SESSIONS) {            // on évince la plus ancienne
            Iterator<String> it = sessions.iterator();
            it.next();
            it.remove();
        }
        sessions.add(t);
        return t;
    }

    /** Valeur du cookie {@code name} dans un en-tête Cookie, ou null. */
    static String cookieValue(String header, String name) {
        if (header == null) return null;
        String[] parts = header.split(";");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).trim().equals(name)) return p.substring(eq + 1).trim();
        }
        return null;
    }

    /** Égalité en temps constant (ne s'arrête pas au premier caractère différent). */
    static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        int diff = a.length() ^ b.length();
        int n = Math.max(a.length(), b.length());
        for (int i = 0; i < n; i++) {
            char ca = i < a.length() ? a.charAt(i) : 0;
            char cb = i < b.length() ? b.charAt(i) : 0;
            diff |= ca ^ cb;
        }
        return diff == 0;
    }
}
