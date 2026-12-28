package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import java.util.Objects;
import java.util.Optional;

/**
 * The place a sample of the environment is about: a block of a world, or a point of space that belongs to no world.
 *
 * @param dimension       the world; empty for a point of space
 * @param x               the x in the world, zero without one
 * @param y               the y in the world, zero without one
 * @param z               the z in the world, zero without one
 * @param pose            where this is in space: set for a point of space, and for a block that is in space (aboard a
 *                        craft in flight, in an anchored region); empty on the surface of a body and in a world that is
 *                        nowhere in space
 * @param universeSeconds the time of the universe, in seconds
 */
public record EnvironmentQuery(Optional<Id> dimension, double x, double y, double z, Optional<Pose> pose,
        long universeSeconds) {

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
