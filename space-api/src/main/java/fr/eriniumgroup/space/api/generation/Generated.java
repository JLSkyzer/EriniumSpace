package fr.eriniumgroup.space.api.generation;

import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import java.util.List;
import java.util.Objects;

/**
 * Un système engendré et ses astres. Les astres se placent dans ce système ({@code Body.system()}), ou dans un autre que
 * l'univers connaît.
 *
 * @param system le système
 * @param bodies ses astres, parents avant satellites ou non : l'ordre ne compte pas ; copiés
 */
public record Generated(StarSystem system, List<Body> bodies) {

    /**
     * Refuse l'absence de système ou d'astres.
     *
     * @param system le système
     * @param bodies ses astres
     * @throws NullPointerException si l'un des deux manque, ou si un astre est absent de la liste
     */
    public Generated {
        Objects.requireNonNull(system, "system");
        bodies = List.copyOf(Objects.requireNonNull(bodies, "bodies"));
    }
}
