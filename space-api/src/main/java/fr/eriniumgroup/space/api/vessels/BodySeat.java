package fr.eriniumgroup.space.api.vessels;

import java.util.Objects;

/** Un siège d'un corps. Des informations pourront s'y ajouter, toujours avec une valeur par défaut. */
public interface BodySeat {

    /** {@return son nom dans le corps} */
    String name();

    /**
     * {@return {@code true} si c'est un siège de conduite : qui s'y assied mène le corps} Il vaut par défaut le poste
     * {@code CrewMember.PILOT} et demande le droit de commander : voir {@link VesselType#role}. {@code false} par défaut.
     */
    default boolean driver() {
        return false;
    }

    /**
     * {@return un siège, pour un corps fourni par un mod}
     *
     * @param name   son nom
     * @param driver si c'est un siège de conduite
     */
    static BodySeat of(String name, boolean driver) {
        Objects.requireNonNull(name, "name");
        record Plain(String name, boolean driver) implements BodySeat {
        }
        return new Plain(name, driver);
    }
}
