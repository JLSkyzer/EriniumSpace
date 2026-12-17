package fr.eriniumgroup.space.core.zones;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;

/** Une sphère nommée autour d'un astre : elle figure sur la carte et avertit qui y entre. */
public record Zone(Id id, String name, Id around, double radius, String warning) {

    public Zone {
        if (!(radius > 0) || !Double.isFinite(radius)) {
            throw new IllegalArgumentException("radius must be positive");
        }
    }

    public boolean contains(Universe universe, double time, SpacePos position) {
        return universe.body(around).isPresent()
                && universe.positionOf(around, time).distanceTo(position) <= radius;
    }
}
