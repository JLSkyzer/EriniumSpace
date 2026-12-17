package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Les événements spatiaux du serveur. */
public interface EventService {

    /**
     * {@return une demande d'événement, à compléter}
     *
     * @param type le type
     * @throws IllegalArgumentException si le type est inconnu
     */
    EventRequest request(Id type);

    /**
     * {@return l'événement déclenché maintenant, avec la place et les données du type}
     *
     * @param type le type
     */
    default SpaceEvent start(Id type) {
        return request(type).start();
    }

    /**
     * {@return {@code true} si un événement en cours ou programmé a été arrêté}
     *
     * @param id l'événement
     */
    boolean end(UUID id);

    /**
     * {@return l'événement de cet identifiant, en cours, programmé ou dans l'historique}
     *
     * @param id l'identifiant
     */
    Optional<SpaceEvent> get(UUID id);

    /** {@return les événements en cours} */
    Collection<SpaceEvent> active();

    /** {@return les événements programmés} */
    Collection<SpaceEvent> scheduled();

    /** {@return les derniers événements terminés, autant que la configuration en garde} */
    Collection<SpaceEvent> history();

    /**
     * {@return l'événement avec ces données}
     *
     * @param id   l'événement, en cours ou programmé
     * @param data les données, copiées
     * @throws IllegalArgumentException s'il n'est ni l'un ni l'autre
     */
    SpaceEvent setData(UUID id, CompoundTag data);
}
