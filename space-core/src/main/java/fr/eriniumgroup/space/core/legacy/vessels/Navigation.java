package fr.eriniumgroup.space.core.legacy.vessels;

import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.stations.Station;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Où est quoi, et combien de temps il faut pour s'y rendre. */
public final class Navigation {
    private final Universe universe;
    private final Function<UUID, Optional<Station>> stations;
    private final double speed;
    private final double minimumSeconds;
    private final Function<String, Optional<Anchor>> sites;

    public Navigation(Universe universe, Function<UUID, Optional<Station>> stations, double speed,
            double minimumSeconds) {
        this(universe, stations, key -> Optional.empty(), speed, minimumSeconds);
    }

    /**
     * @param sites          l'orbite d'un astéroïde ou d'une épave d'après sa clé
     * @param speed          blocs par seconde d'univers
     * @param minimumSeconds durée du plus court trajet
     */
    public Navigation(Universe universe, Function<UUID, Optional<Station>> stations,
            Function<String, Optional<Anchor>> sites, double speed, double minimumSeconds) {
        this.sites = sites;
        this.universe = universe;
        this.stations = stations;
        this.speed = speed;
        this.minimumSeconds = minimumSeconds;
    }

    /** L'orbite où se tient qui est à {@code destination} ; vide si ce lieu n'existe plus. */
    public Optional<Anchor> anchor(Destination destination) {
        if (destination instanceof Destination.Orbit orbit) {
            return universe.body(orbit.body()).map(body -> Anchor.lowOrbit(body, 0.7));
        }
        Optional<Anchor> found = destination instanceof Destination.Dock dock
                ? stations.apply(dock.station()).map(Station::anchor)
                : sites.apply(((Destination.Site) destination).key());
        return found.filter(anchor -> universe.body(anchor.body()).isPresent());
    }

    /** La position du vaisseau à {@code time} : sur son trajet, ou à son lieu d'arrêt. */
    public Optional<SpacePos> position(Vessel vessel, double time) {
        if (vessel.travelling()) {
            return Optional.of(vessel.voyage().position(time));
        }
        return anchor(vessel.at()).map(a -> a.position(universe, time));
    }

    /** Le trajet qui part de {@code from} maintenant et arrive là où la cible sera alors. */
    public Vessel.Voyage plan(SpacePos from, Destination to, double time) {
        Anchor target = anchor(to)
                .orElseThrow(() -> new IllegalArgumentException("this destination no longer exists"));
        double duration = minimumSeconds;
        SpacePos end = target.position(universe, time + duration);
        // La cible bouge : la durée dépend du point de rencontre, qui dépend de la durée.
        for (int i = 0; i < 8; i++) {
            duration = Math.max(minimumSeconds, from.distanceTo(end) / speed);
            end = target.position(universe, time + duration);
        }
        return new Vessel.Voyage(to, time, time + duration, from, end);
    }

    public Optional<Body> bodyOf(Destination destination) {
        return anchor(destination).flatMap(a -> universe.body(a.body()));
    }
}
