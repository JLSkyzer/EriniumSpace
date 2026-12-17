package fr.eriniumgroup.space.core.legacy.bodies;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.orbits.Orbits;

/** Un lieu en orbite autour d'un astre : point de vue, station, navette à l'arrêt. */
public record Anchor(Id body, OrbitElements orbit) {
    private static final double PERIOD = 600;

    /** Une orbite basse, à deux rayons et demi du centre ; {@code phase} répartit les lieux le long de celle-ci. */
    public static Anchor lowOrbit(Body body, double phase) {
        return new Anchor(body.id(), new OrbitElements(body.radius() * 2.5, 0, 0.35, 0, 0, phase, PERIOD));
    }

    public SpacePos position(Universe universe, double time) {
        return universe.positionOf(body, time).plus(Orbits.positionAt(orbit, time));
    }
}
