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
     * {@return cette demande, qui ne tient pas compte des conditions du type} La limite
     * {@code events.maxActive} s'applique quand même.
     */
    EventRequest ignoreConditions();

    /**
     * {@return l'événement, en cours ou programmé}
     *
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException pour un départ immédiat, si un mod l'annule, si une
     *         condition du type est fausse ({@code CONDITION}) ou si trop d'événements sont en cours
     *         ({@code LIMIT_REACHED}). Un départ programmé qui n'est pas possible à son heure est abandonné.
     */
    SpaceEvent start();
}
