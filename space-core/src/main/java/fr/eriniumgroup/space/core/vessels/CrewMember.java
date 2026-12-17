package fr.eriniumgroup.space.core.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;
import java.util.UUID;

/**
 * Qui est à bord, joueur ou autre entité, et à quel poste. Les rôles sont libres.
 *
 * @param entity l'UUID de l'entité
 * @param role   son poste
 */
public record CrewMember(UUID entity, Id role) {
    /** Rôle de qui commande. */
    public static final Id PILOT = new Id("eriniumspace", "pilot");
    /** Rôle de qui est transporté. */
    public static final Id PASSENGER = new Id("eriniumspace", "passenger");

    /**
     * Refuse les valeurs nulles.
     *
     * @param entity l'UUID de l'entité
     * @param role   son poste
     */
    public CrewMember {
        Objects.requireNonNull(entity, "entity");
        Objects.requireNonNull(role, "role");
    }
}
