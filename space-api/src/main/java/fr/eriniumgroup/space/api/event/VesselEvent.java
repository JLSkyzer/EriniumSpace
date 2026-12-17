package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/** Ce qui arrive à un véhicule. */
public abstract class VesselEvent extends Event {

    private final Vessel vessel;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     */
    protected VesselEvent(Vessel vessel) {
        this.vessel = Objects.requireNonNull(vessel, "vessel");
    }

    /** {@return le véhicule, tel qu'il est au moment de l'événement} */
    public Vessel vessel() {
        return vessel;
    }
}
