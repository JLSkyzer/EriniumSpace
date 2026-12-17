package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Une entité va descendre. Quand la descente est {@link #forced() forcée} (véhicule retiré, entité disparue), l'annuler
 * est sans effet.
 */
@Cancelable
public class VesselLeaveEvent extends VesselEvent {

    private final UUID member;
    private final Entity entity;
    private final boolean forced;

    /**
     * Construit par le moteur.
     *
     * @param vessel le véhicule
     * @param member l'UUID de qui descend
     * @param entity l'entité, {@code null} si elle n'est pas présente
     * @param forced si la descente aura lieu de toute façon
     */
    public VesselLeaveEvent(Vessel vessel, UUID member, @Nullable Entity entity, boolean forced) {
        super(vessel);
        this.member = Objects.requireNonNull(member, "member");
        this.entity = entity;
        this.forced = forced;
    }

    /** {@return l'UUID de qui descend} */
    public UUID member() {
        return member;
    }

    /** {@return l'entité, vide si elle n'est pas présente} */
    public Optional<Entity> entity() {
        return Optional.ofNullable(entity);
    }

    /** {@return si la descente aura lieu de toute façon} */
    public boolean forced() {
        return forced;
    }
}
