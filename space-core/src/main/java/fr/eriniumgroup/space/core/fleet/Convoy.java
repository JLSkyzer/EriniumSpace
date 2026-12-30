package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Ce qu'un véhicule emmène avec lui d'un monde à un autre, noté sous lui avant la copie avec les {@link Passage} de
 * chacun : arrêté au milieu, l'ensemble entier arrive ou reste, et ses liens sont refaits.
 *
 * <p>Un membre se désigne par l'identifiant de son véhicule, ou par la clé de son corps quand ce n'en est pas un.
 *
 * @param followers les véhicules emmenés, sans celui qui mène
 * @param towed     les corps emmenés qui ne sont pas des véhicules, et la place d'arrivée de chacun
 * @param ties      les liens entre les membres, à refaire une fois arrivés (ou restés)
 */
public record Convoy(List<UUID> followers, Map<UUID, WorldPos> towed, List<Tie> ties) {

    /**
     * Un lien entre deux membres.
     *
     * @param holder      le membre depuis lequel il se refait
     * @param socket      sa prise
     * @param other       l'autre membre
     * @param otherSocket la prise de l'autre, vide si elle n'en a pas
     */
    public record Tie(UUID holder, String socket, UUID other, String otherSocket) {
        public Tie {
            Objects.requireNonNull(holder, "holder");
            Objects.requireNonNull(socket, "socket");
            Objects.requireNonNull(other, "other");
            Objects.requireNonNull(otherSocket, "otherSocket");
        }
    }

    public Convoy {
        followers = List.copyOf(followers);
        towed = Map.copyOf(towed);
        ties = List.copyOf(ties);
    }

    /** Vrai si ni véhicule, ni corps, ni lien : rien à noter. */
    public boolean empty() {
        return followers.isEmpty() && towed.isEmpty() && ties.isEmpty();
    }
}
