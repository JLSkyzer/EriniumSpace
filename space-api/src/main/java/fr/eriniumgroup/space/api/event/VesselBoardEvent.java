package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Cancelable;

/** Une entité va monter à bord, ou changer de poste. */
@Cancelable
public class VesselBoardEvent extends VesselEvent {

    private final Entity entity;
    private final Id role;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     * @param entity l'entité
     * @param role   le poste demandé
     */
    public VesselBoardEvent(Vessel vessel, Entity entity, Id role) {
        super(vessel);
        this.entity = Objects.requireNonNull(entity, "entity");
        this.role = Objects.requireNonNull(role, "role");
    }

    /** {@return l'entité} */
    public Entity entity() {
        return entity;
    }

    /** {@return le poste demandé} */
    public Id role() {
        return role;
    }
}
