/*
 * RevA6000mp — outils photo (Phase 1.2). GPLv3. Voir LICENSE.
 *
 * Plan de focus stacking : N images, en décalant la mise au point d'un pas
 * relatif entre chaque prise (via CameraEx.shiftFocusPosition sur le boîtier).
 * Purement calculatoire ; l'exécution passe par {@link Sequencer}.
 */
package com.reva6000mp.photo;

import java.util.ArrayList;
import java.util.List;

public final class FocusStackPlan {

    /** Une étape : prendre une image, puis (sauf la dernière) décaler la MAP de {@code focusDeltaAfter}. */
    public static final class Step {
        public final int index;             // 0-based
        public final int focusDeltaAfter;   // pas relatif appliqué APRÈS cette image (0 pour la dernière)

        Step(int index, int focusDeltaAfter) {
            this.index = index;
            this.focusDeltaAfter = focusDeltaAfter;
        }
    }

    public final int frames;
    /** Amplitude du pas de MAP (unités CameraEx), toujours > 0. */
    public final int stepSize;
    /** Sens de progression : +1 (vers l'infini) ou -1 (vers le proche). */
    public final int direction;
    public final long settleMs;

    public FocusStackPlan(int frames, int stepSize, int direction, long settleMs) {
        if (frames < 1) throw new IllegalArgumentException("frames >= 1");
        if (stepSize <= 0) throw new IllegalArgumentException("stepSize > 0");
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction = +1 ou -1");
        if (settleMs < 0) throw new IllegalArgumentException("settleMs >= 0");
        this.frames = frames;
        this.stepSize = stepSize;
        this.direction = direction;
        this.settleMs = settleMs;
    }

    /** Décalage de MAP appliqué entre deux images (signé). */
    public int signedStep() {
        return stepSize * direction;
    }

    /** Étapes : une par image ; {@code focusDeltaAfter} = 0 sur la dernière. */
    public List<Step> steps() {
        List<Step> out = new ArrayList<Step>();
        for (int i = 0; i < frames; i++) {
            int delta = (i < frames - 1) ? signedStep() : 0;
            out.add(new Step(i, delta));
        }
        return out;
    }

    /** Course totale de MAP parcourue (somme des pas entre images). */
    public int totalFocusTravel() {
        return (frames - 1) * stepSize;
    }
}
