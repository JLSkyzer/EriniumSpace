package fr.eriniumgroup.space.core.motion;

import java.util.Objects;

/**
 * Une place qui se calcule : autour de quoi, et selon quel mouvement. Un astéroïde en orbite, un débris accroché à un
 * véhicule, une station au-dessus d'une lune.
 *
 * @param around ce qui porte le repère
 * @param motion le mouvement dans ce repère
 */
public record Anchor(Ref around, Motion motion) {

    /**
     * Refuse les valeurs nulles.
     *
     * @param around ce qui porte le repère
     * @param motion le mouvement dans ce repère
     */
    public Anchor {
        Objects.requireNonNull(around, "around");
        Objects.requireNonNull(motion, "motion");
    }
}
