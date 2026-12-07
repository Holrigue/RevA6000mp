/*
 * RevA6000mp — embedded web server: PIN access control. GPLv3. See LICENSE.
 *
 * A 6-digit PIN is drawn at start-up and shown on the camera screen: only someone who
 * sees the screen can open a session. A successful sign-in issues a random session token
 * (128 bits) set as an HttpOnly cookie; every route requires it afterwards.
 *
 * Anti brute force: after MAX_FAILURES consecutive failures, attempts are refused for
 * LOCK_BASE_MS, doubled at each further failure (capped at LOCK_MAX_MS). Constant-time
 * comparisons. Plain Java (no android.* dependency): testable.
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

    /** Injectable clock (ms) to test the lock-out. */
    public interface Clock {
        long now();
    }

    public static final Clock SYSTEM_CLOCK = new Clock() {
        public long now() { return System.currentTimeMillis(); }
    };

    /** Result of a sign-in attempt. */
    public static final class Login {
        /** Session token on success, otherwise null. */
        public final String token;
        /** True if the attempt was refused because access is locked. */
        public final boolean locked;
        /** Milliseconds before unlocking (0 if not locked). */
        public final long retryAfterMs;

        Login(String token, boolean locked, long retryAfterMs) {
            this.token = token;
            this.locked = locked;
            this.retryAfterMs = retryAfterMs;
        }
    }

    private final String pin;            // null = open access (explicitly requested)
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final Set<String> sessions = new LinkedHashSet<String>();
    private int failures;
    private long lockedUntil;

    private AccessControl(String pin, Clock clock) {
        this.pin = pin;
        this.clock = clock == null ? SYSTEM_CLOCK : clock;
    }

    /** Random 6-digit PIN (normal case: shown on the camera screen). */
    public static AccessControl withRandomPin() {
        SecureRandom r = new SecureRandom();
        return new AccessControl(String.format("%06d", r.nextInt(1000000)), SYSTEM_CLOCK);
    }

    /** Given PIN (tests, or a fixed PIN chosen by the user). At least 4 digits. */
    public static AccessControl withPin(String pin, Clock clock) {
        if (pin == null || pin.length() < 4) throw new IllegalArgumentException("PIN of at least 4 digits");
        for (int i = 0; i < pin.length(); i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') throw new IllegalArgumentException("numeric PIN only");
        }
        return new AccessControl(pin, clock);
    }

    /** No access control. Only use it knowingly (isolated network, tests). */
    public static AccessControl open() {
        return new AccessControl(null, SYSTEM_CLOCK);
    }

    public boolean enabled() {
        return pin != null;
    }

    /** The PIN to show on the camera screen (null if access is open). */
    public String pin() {
        return pin;
    }

    /** Tries to sign in with {@code candidate}. */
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

    /** True if the request carries a valid session cookie (or if access is open). */
    public synchronized boolean isAuthorized(HttpRequest req) {
        if (pin == null) return true;
        String token = cookieValue(req.header("Cookie"), COOKIE);
        if (token == null) return false;
        for (Iterator<String> it = sessions.iterator(); it.hasNext(); ) {
            if (constantTimeEquals(it.next(), token)) return true;
        }
        return false;
    }

    /** Closes the session carried by the request. */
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
        if (sessions.size() >= MAX_SESSIONS) {            // evict the oldest one
            Iterator<String> it = sessions.iterator();
            it.next();
            it.remove();
        }
        sessions.add(t);
        return t;
    }

    /** Value of cookie {@code name} in a Cookie header, or null. */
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

    /** Constant-time equality (does not stop at the first differing character). */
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
