package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * La réponse du serveur à une demande de destinations. Une liste vide sans refus veut dire qu'il n'y a nulle part où
 * aller ; un refus, que la question n'a pas eu de réponse.
 *
 * @param entries les destinations, vide en cas de refus
 * @param refusal la raison du refus, vide si la liste a été donnée
 */
public record DestinationsReply(List<MapEntry> entries, Optional<Id> refusal) {

    /**
     * Copie la liste.
     *
     * @param entries les destinations, vide en cas de refus
     * @param refusal la raison du refus, vide si la liste a été donnée
     */
    public DestinationsReply {
        entries = List.copyOf(entries);
        Objects.requireNonNull(refusal, "refusal");
    }

    /** {@return si le serveur a donné la liste} */
    public boolean accepted() {
        return refusal.isEmpty();
    }
}
