package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/** D'où vient le corps qu'un véhicule reçoit. Ce n'est pas une énumération : des causes pourront s'ajouter. */
public final class BodyCause {
    /** Un corps neuf, fait pour ce véhicule. */
    public static final BodyCause CREATED = engine("created");
    /** Son corps qui dure, retrouvé : chunk rechargé, redémarrage, corps reparu, épave réparée qui reprend le sien. */
    public static final BodyCause LOADED = engine("loaded");
    /** Un corps neuf, à la place d'un corps détruit, effacé ou introuvable : {@code VesselService.repair}. */
    public static final BodyCause REPLACED = engine("replaced");

    private final Id id;

    private BodyCause(Id id) {
        this.id = id;
    }

    private static BodyCause engine(String path) {
        return new BodyCause(new Id("eriniumspace", path));
    }

    /**
     * {@return la cause de cet identifiant}
     *
     * @param id son identifiant
     */
    public static BodyCause of(Id id) {
        return new BodyCause(Objects.requireNonNull(id, "id"));
    }

    /** {@return son identifiant} */
    public Id id() {
        return id;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof BodyCause cause && cause.id.equals(id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id.toString();
    }
}
