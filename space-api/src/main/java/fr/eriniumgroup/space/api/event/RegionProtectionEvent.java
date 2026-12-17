package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

/**
 * La protection d'une région vient de décider d'une action sur un bloc ; ce dernier mot peut la renverser.
 */
public class RegionProtectionEvent extends RegionEvent {

    private final Id action;
    private final BlockPos pos;
    private final Entity actor;
    private boolean allowed;

    /**
     * Construit par le moteur.
     *
     * @param region  la région
     * @param action  un droit ({@code Actions}) ou une cause ({@code RegionType})
     * @param pos     le bloc
     * @param actor   qui agit, {@code null} si personne
     * @param allowed la réponse du type de région
     */
    public RegionProtectionEvent(Region region, Id action, BlockPos pos, @Nullable Entity actor, boolean allowed) {
        super(region);
        this.action = Objects.requireNonNull(action, "action");
        this.pos = Objects.requireNonNull(pos, "pos");
        this.actor = actor;
        this.allowed = allowed;
    }

    /** {@return le droit demandé ou la cause} */
    public Id action() {
        return action;
    }

    /** {@return le bloc} */
    public BlockPos pos() {
        return pos;
    }

    /** {@return qui agit, vide si personne} */
    public Optional<Entity> actor() {
        return Optional.ofNullable(actor);
    }

    /** {@return si l'action aura lieu} */
    public boolean allowed() {
        return allowed;
    }

    /**
     * Change la réponse.
     *
     * @param value vrai pour laisser faire
     */
    public void setAllowed(boolean value) {
        allowed = value;
    }
}
