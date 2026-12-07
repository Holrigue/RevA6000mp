/*
 * RevA6000mp — extended bracketing (backlog #6). GPLv3. See LICENSE.
 *
 * Plan de bracketing d'exposition (HDR) au-delà du bracketing natif de l'A6000 (3 images,
 * 3 EV au plus) : un nombre impair d'images, de 3 à 15, centrées sur la vitesse actuelle, avec
 * un écart libre en tiers d'EV (1/3 à 3 EV). On ne joue que sur la vitesse (mode M : diaphragme
 * et ISO fixes, profondeur de champ et bruit constants d'une image à l'autre).
 *
 * Limites volontaires : les vitesses restent dans 1/4000 … 30 s. Au-delà de 30 s il faudrait le
 * BULB (pas encore validé pour cet usage) : le plan est refusé avec un message clair plutôt que
 * tronqué en silence. Pur Java ; l'exécution passe par {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class BracketPlan {

    /** Ordre de prise des images. */
    public enum Order {
        /** 0, −1, +1, −2, +2… (comme le boîtier) : l'image de référence d'abord. */
        CENTER_FIRST,
        /** De la plus sombre à la plus claire. */
        DARK_TO_BRIGHT,
        /** De la plus claire à la plus sombre. */
        BRIGHT_TO_DARK
    }

    public static final int MIN_FRAMES = 3;
    public static final int MAX_FRAMES = 15;
    public static final int MAX_STEP_THIRDS = 9;   // 3 EV

    /** Une image du plan : décalage en tiers d'EV par rapport au centre, et vitesse visée. */
    public static final class Shot {
        public final int offsetThirds;
        public final int speedIndex;

        Shot(int offsetThirds, int speedIndex) {
            this.offsetThirds = offsetThirds;
            this.speedIndex = speedIndex;
        }

        public String label() {
            return ShutterScale.label(speedIndex);
        }

        /** Décalage lisible : « 0 », « +1 2/3 EV », « −2 EV ». */
        public String evLabel() {
            return BracketPlan.evLabel(offsetThirds);
        }
    }

    public final int frames;
    public final int stepThirds;
    public final Order order;
    /** Attente minimale après chaque image avant de changer la vitesse (écriture carte). */
    public final long settleMs;

    public BracketPlan(int frames, int stepThirds, Order order, long settleMs) {
        if (frames < MIN_FRAMES || frames > MAX_FRAMES || frames % 2 == 0) {
            throw new IllegalArgumentException("nombre d'images impair entre " + MIN_FRAMES + " et " + MAX_FRAMES);
        }
        if (stepThirds < 1 || stepThirds > MAX_STEP_THIRDS) {
            throw new IllegalArgumentException("écart entre 1/3 et 3 EV (1 à " + MAX_STEP_THIRDS + " tiers)");
        }
        if (order == null) throw new IllegalArgumentException("ordre requis");
        if (settleMs < 0) throw new IllegalArgumentException("settleMs >= 0");
        this.frames = frames;
        this.stepThirds = stepThirds;
        this.order = order;
        this.settleMs = settleMs;
    }

    /** Écart total entre l'image la plus sombre et la plus claire, en tiers d'EV. */
    public int spanThirds() {
        return (frames - 1) * stepThirds;
    }

    /**
     * Images à prendre, dans l'ordre, autour de la vitesse {@code centerIndex} lue sur le boîtier.
     * @throws IllegalArgumentException si une image sort de 1/4000 … 30 s (message explicite).
     */
    public List<Shot> shots(int centerIndex) {
        if (centerIndex < ShutterScale.fastest() || centerIndex > ShutterScale.slowest()) {
            throw new IllegalArgumentException("vitesse actuelle hors échelle (BULB ?) : passer en mode M avec une vitesse");
        }
        int half = (frames - 1) / 2;
        int lo = centerIndex - half * stepThirds;
        int hi = centerIndex + half * stepThirds;
        if (lo < ShutterScale.fastest()) {
            throw new IllegalArgumentException("trop clair : l'image la plus sombre demanderait plus rapide que 1/4000 ("
                    + evLabel(lo - ShutterScale.fastest()) + "). Fermer le diaphragme, baisser l'ISO ou réduire l'écart.");
        }
        if (hi > ShutterScale.slowest()) {
            throw new IllegalArgumentException("trop sombre : l'image la plus claire dépasserait 30 s ("
                    + evLabel(hi - ShutterScale.slowest()) + " de plus). Ouvrir, monter l'ISO ou réduire l'écart.");
        }
        List<Integer> offsets = new ArrayList<Integer>();
        switch (order) {
            case CENTER_FIRST:
                offsets.add(0);
                for (int k = 1; k <= half; k++) {
                    offsets.add(-k);
                    offsets.add(k);
                }
                break;
            case DARK_TO_BRIGHT:
                for (int k = -half; k <= half; k++) offsets.add(k);
                break;
            default:
                for (int k = half; k >= -half; k--) offsets.add(k);
                break;
        }
        List<Shot> out = new ArrayList<Shot>();
        for (int i = 0; i < offsets.size(); i++) {
            int off = offsets.get(i) * stepThirds;
            out.add(new Shot(off, centerIndex + off));
        }
        return out;
    }

    /** Durée cumulée des poses (ms), hors temps de traitement. */
    public long totalExposureMs(int centerIndex) {
        long sum = 0;
        for (Shot s : shots(centerIndex)) sum += ShutterScale.millis(s.speedIndex);
        return sum;
    }

    /** « 0 », « +1/3 EV », « −1 2/3 EV », « +3 EV ». */
    public static String evLabel(int thirds) {
        if (thirds == 0) return "0";
        String sign = thirds > 0 ? "+" : "−";
        int a = Math.abs(thirds), whole = a / 3, rest = a % 3;
        StringBuilder sb = new StringBuilder(sign);
        if (whole > 0) sb.append(whole);
        if (rest > 0) {
            if (whole > 0) sb.append(' ');
            sb.append(rest).append("/3");
        }
        return sb.append(" EV").toString();
    }
}
