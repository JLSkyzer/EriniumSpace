package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;

/**
 * Le corps qui dure d'un véhicule ne se retrouve pas à sa place, sans avoir été dit détruit. Rien n'est perdu : le
 * véhicule le reprend s'il reparaît ({@link VesselBodyAttachedEvent}), et {@code VesselService.repair} en redemande un.
 */
public class VesselBodyMissingEvent extends VesselEvent {

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule, sans son corps
     */
    public VesselBodyMissingEvent(Vessel vessel) {
        super(vessel);
    }
}
