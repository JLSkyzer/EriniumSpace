package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un véhicule va être créé. */
@Cancelable
public class VesselCreateEvent extends VesselEvent {

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule à créer
     */
    public VesselCreateEvent(Vessel vessel) {
        super(vessel);
    }
}
