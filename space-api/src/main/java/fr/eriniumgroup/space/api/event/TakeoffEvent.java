package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.bodies.Body;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un véhicule quitte le sol. Publié à partir du lot du pilotage. */
@Cancelable
public class TakeoffEvent extends VesselEvent {

    private final Body body;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     * @param body   l'astre
     */
    public TakeoffEvent(Vessel vessel, Body body) {
        super(vessel);
        this.body = Objects.requireNonNull(body, "body");
    }

    /** {@return l'astre} */
    public Body body() {
        return body;
    }
}
