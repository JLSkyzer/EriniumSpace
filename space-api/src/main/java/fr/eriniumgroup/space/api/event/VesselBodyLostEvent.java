package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;

/** Un véhicule, avec son corps s'il en avait un, vient d'être détruit : il reste, épave. */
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
