package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;

/**
 * Un véhicule vient d'être perdu : il reste, épave. Dit une fois, même s'il est perdu plusieurs fois dans un lot d'écritures, et
 * pas s'il y est réparé ensuite. Réparé par un écouteur, il garde son équipage.
 */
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
