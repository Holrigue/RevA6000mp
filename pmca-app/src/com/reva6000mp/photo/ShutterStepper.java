/*
 * RevA6000mp — bracketing étendu (backlog #6). GPLv3. Voir LICENSE.
 *
 * Amène la vitesse d'obturation sur une position de {@link ShutterScale} avec
 * adjustShutterSpeed(±1), en relisant la vitesse après chaque cran (même méthode que
 * RemoteShutter d'a6000-fw-decomp, testée sur A6000). Le sens d'un cran est appris au premier
 * mouvement puis mémorisé. Si la vitesse ne bouge pas (pas en mode M, molette verrouillée…),
 * on s'arrête avec une erreur claire au lieu de boucler.
 */
package com.reva6000mp.photo;

public final class ShutterStepper {
    /** Attente après un cran avant de relire (le boîtier met à jour la valeur en différé). */
    public static final long STEP_SETTLE_MS = 120;
    /** Garde-fou : bien plus que la course complète de l'échelle. */
    private static final int MAX_CLICKS = 2 * 52;
    /** Crans consécutifs sans effet tolérés avant d'abandonner. */
    private static final int MAX_STUCK = 3;

    private final ExposureControl exposure;
    private final Sequencer.Sleeper sleeper;
    /** Effet d'un adjust(+1) sur l'index : +1, −1, ou 0 tant qu'inconnu. */
    private int plusEffect;

    public ShutterStepper(ExposureControl exposure, Sequencer.Sleeper sleeper) {
        if (exposure == null || sleeper == null) throw new IllegalArgumentException("null");
        this.exposure = exposure;
        this.sleeper = sleeper;
    }

    /** Position actuelle sur l'échelle, ou exception si hors échelle (BULB, valeur inconnue). */
    public int current() throws Exception {
        int[] f = exposure.getShutterSpeed();
        int idx = f == null || f.length < 2 ? -1 : ShutterScale.indexOf(f[0], f[1]);
        if (idx < 0) {
            throw new IllegalStateException("vitesse illisible ou hors 1/4000…30 s"
                    + (f != null && f.length >= 2 ? " (" + f[0] + "/" + f[1] + ")" : "")
                    + " : passer en mode M");
        }
        return idx;
    }

    /** Amène la vitesse sur {@code target}. Renvoie le nombre de crans envoyés. */
    public int moveTo(int target) throws Exception {
        if (target < ShutterScale.fastest() || target > ShutterScale.slowest()) {
            throw new IllegalArgumentException("cible hors échelle : " + target);
        }
        int cur = current();
        int clicks = 0, stuck = 0;
        while (cur != target) {
            if (clicks >= MAX_CLICKS) {
                throw new IllegalStateException("vitesse non atteinte après " + clicks + " crans ("
                        + ShutterScale.label(cur) + " au lieu de " + ShutterScale.label(target) + ")");
            }
            int want = target > cur ? 1 : -1;               // sens voulu sur l'index
            int dir = plusEffect == 0 ? want : want * plusEffect;
            exposure.adjustShutterSpeed(dir);
            clicks++;
            sleeper.sleep(STEP_SETTLE_MS);
            int next = current();
            int moved = next - cur;
            if (moved == 0) {
                if (++stuck >= MAX_STUCK) {
                    throw new IllegalStateException("la vitesse ne change pas (" + ShutterScale.label(cur)
                            + ") : mode M requis, molette non verrouillée");
                }
                continue;
            }
            stuck = 0;
            if (plusEffect == 0) {
                // Apprend le sens : un adjust(dir) a déplacé l'index de 'moved'.
                plusEffect = Integer.signum(moved) * dir;
            }
            cur = next;
        }
        return clicks;
    }

    /** Sens appris d'un adjust(+1) sur l'index (+1 = plus lent), 0 si pas encore appris. */
    public int learnedPlusEffect() {
        return plusEffect;
    }
}
