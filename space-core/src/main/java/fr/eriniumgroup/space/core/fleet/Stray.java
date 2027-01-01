package fr.eriniumgroup.space.core.fleet;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Objects;

/**
 * Un corps qui dure, encore dans un monde, et que plus aucun véhicule n'a : celui qu'a laissé une épave dont la fiche est
 * retirée, celui qu'un véhicule ne retrouvait pas et qu'on a remplacé, un engin dont on ne sait pas à qui il est, ou le second
 * exemplaire d'un engin qu'on connaît ailleurs ({@link Fleet#copies}). Le moteur ne l'efface jamais ; il retient où il est, pour
 * n'y mettre personne d'autre.
 *
 * @param at     sa dernière place connue
 * @param heldBy la cause pour laquelle le moteur l'immobilise, {@code null} s'il est libre
 */
public record Stray(WorldPos at, Id heldBy) {
    public Stray {
        Objects.requireNonNull(at, "at");
    }

    public Stray moved(WorldPos to) {
        return new Stray(to, heldBy);
    }
}
