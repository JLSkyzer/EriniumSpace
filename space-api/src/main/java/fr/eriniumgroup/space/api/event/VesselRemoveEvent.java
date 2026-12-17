package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un véhicule va être retiré. */
@Cancelable
public class VesselRemoveEvent extends VesselEvent {

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     */
    public VesselRemoveEvent(Vessel vessel) {
        super(vessel);
    }
}
