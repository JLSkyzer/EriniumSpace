package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;

/**
 * Ce qu'une loi de vol répond.
 *
 * @param position où la météorite est à la fin du pas, en blocs
 * @param velocity sa vitesse, en m/s ; au-delà de {@code meteors.maxSpeed}, elle est ramenée à cette valeur
 * @param mass     ce qu'il en reste, en kg
 */
public record MeteorStep(Vec3d position, Vec3d velocity, double mass) {

    /**
     * Vérifie.
     *
     * @param position la position
     * @param velocity la vitesse
     * @param mass     la masse
     */
    public MeteorStep {
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(velocity, "velocity");
    }
}
