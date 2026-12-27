package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import java.util.Objects;
import java.util.Optional;

/**
 * The place a sample of the environment is about.
 *
 * @param dimension       the world
 * @param x               the x in the world
 * @param y               the y in the world
 * @param z               the z in the world
 * @param pose            where this is in space, empty when the world is nowhere in space
 * @param universeSeconds the time of the universe, in seconds
 */
public record EnvironmentQuery(Id dimension, double x, double y, double z, Optional<Pose> pose, long universeSeconds) {

    /**
     * Checks the place.
     *
     * @param dimension       the world
     * @param x               the x in the world
     * @param y               the y in the world
     * @param z               the z in the world
     * @param pose            where this is in space
     * @param universeSeconds the time of the universe
     * @throws NullPointerException     if the world or the pose is missing
     * @throws IllegalArgumentException if a coordinate is not a finite number
     */
    public EnvironmentQuery {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(pose, "pose");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("not a place: " + x + " " + y + " " + z);
        }
    }
}
