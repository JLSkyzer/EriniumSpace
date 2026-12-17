package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.Optional;

/**
 * La réponse du serveur à une demande de départ.
 *
 * @param refusal la raison du refus (une constante de {@code SpaceRefusedException} ou celle d'un mod), vide si le
 *                véhicule est parti
 */
public record TravelReply(Optional<Id> refusal) {

    /**
     * Refuse une valeur nulle.
     *
     * @param refusal la raison du refus, vide si le véhicule est parti
     */
    public TravelReply {
        Objects.requireNonNull(refusal, "refusal");
    }

    /** {@return si le véhicule est parti} */
    public boolean accepted() {
        return refusal.isEmpty();
    }
}
