package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.bodies.Body;
import java.util.Objects;

/** Un véhicule s'est posé. Publié à partir du lot du pilotage. */
public class LandingEvent extends VesselEvent {

    private final Body body;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     * @param body   l'astre
     */
    public LandingEvent(Vessel vessel, Body body) {
        super(vessel);
        this.body = Objects.requireNonNull(body, "body");
    }

    /** {@return l'astre} */
    public Body body() {
        return body;
    }
}
