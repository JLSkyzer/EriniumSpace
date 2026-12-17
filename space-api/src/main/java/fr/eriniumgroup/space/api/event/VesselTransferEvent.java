package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Owner;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un véhicule va changer de propriétaire. */
@Cancelable
public class VesselTransferEvent extends VesselEvent {

    private final Owner to;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule, encore à l'ancien propriétaire
     * @param to     le nouveau, {@code null} pour aucun
     */
    public VesselTransferEvent(Vessel vessel, @Nullable Owner to) {
        super(vessel);
        this.to = to;
    }

    /** {@return le nouveau propriétaire, vide pour aucun} */
    public Optional<Owner> to() {
        return Optional.ofNullable(to);
    }
}
