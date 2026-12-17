package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;

/** Le corps d'un véhicule vient d'être détruit : le véhicule reste, épave. */
public class VesselBodyLostEvent extends VesselEvent {

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule, épave
     */
    public VesselBodyLostEvent(Vessel vessel) {
        super(vessel);
    }
}
