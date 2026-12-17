package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Objects;

/** Un véhicule est arrivé : il est à l'arrêt à sa destination, ou dans le monde si c'est une surface. */
public class VesselArriveEvent extends VesselEvent {

    private final Destination at;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule, arrivé
     * @param at     le lieu atteint
     */
    public VesselArriveEvent(Vessel vessel, Destination at) {
        super(vessel);
        this.at = Objects.requireNonNull(at, "at");
    }

    /** {@return le lieu atteint} */
    public Destination at() {
        return at;
    }
}
