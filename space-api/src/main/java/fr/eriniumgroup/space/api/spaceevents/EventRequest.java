package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.motion.Anchor;
import net.minecraft.nbt.CompoundTag;

/**
 * Un événement à déclencher ou à programmer. Ce qu'on ne précise pas vient du type. Ne sert qu'une fois.
 */
public interface EventRequest {

    /**
     * {@return cette demande}
     *
     * @param anchor la place
     */
    EventRequest anchor(Anchor anchor);

    /**
     * {@return cette demande}
     *
     * @param data les données, copiées
     */
    EventRequest data(CompoundTag data);

    /**
     * {@return cette demande}
     *
     * @param seconds la durée en secondes d'univers
     */
    EventRequest duration(double seconds);

    /**
     * {@return cette demande}
     *
     * @param time l'heure d'univers du début ; maintenant par défaut
     */
    EventRequest startAt(double time);

    /**
     * {@return l'événement, en cours ou programmé}
     *
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException si un mod annule un départ immédiat
     */
    SpaceEvent start();
}
