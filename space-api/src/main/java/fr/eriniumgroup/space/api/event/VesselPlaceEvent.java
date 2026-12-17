package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un véhicule va changer d'état sans trajet, à la demande d'un mod : {@code VesselService.park}, {@code abort},
 * {@code release} ou {@code land}. Non publié quand le moteur le fait de lui-même (arrivée, destination disparue).
 */
@Cancelable
public class VesselPlaceEvent extends VesselEvent {

    private final VesselState next;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule, encore dans son état précédent
     * @param next   l'état qu'il va prendre
     */
    public VesselPlaceEvent(Vessel vessel, VesselState next) {
        super(vessel);
        this.next = Objects.requireNonNull(next, "next");
    }

    /** {@return l'état que le véhicule va prendre} */
    public VesselState next() {
        return next;
    }
}
