package fr.eriniumgroup.space.core.generation;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.SplittableRandom;

/**
 * Ce qu'un générateur sait d'une cellule, et tout ce dont il a besoin pour en engendrer le contenu : <strong>les mêmes
 * valeurs donnent les mêmes systèmes</strong>, quelle que soit la machine, l'ordre des cellules ou le moment. Un
 * générateur ne lit ni l'heure, ni le monde, ni un hasard qui n'est pas {@link #random()}.
 */
public interface GenerationContext {

    /** {@return la cellule à engendrer} */
    GalaxyCell cell();

    /** {@return la graine de la cellule, {@link CellSeed#of} de celle de l'univers} */
    long seed();

    /** {@return le côté d'une cellule en années-lumière} */
    double cellLightYears();

    /** {@return le coin d'indices les plus petits de la cellule : les systèmes se placent entre lui et lui plus un côté} */
    GalacticPos origin();

    /**
     * {@return la source de nombres au hasard de cette cellule, partie de sa graine ; la même instance à chaque appel, de
     * sorte que le résultat dépend de l'ordre des tirages}
     */
    SplittableRandom random();

    /**
     * {@return l'identifiant {@code <espace du générateur>:<racine>/<cellule>/<local>}, la racine valant {@code gen} si
     * le générateur n'en dit pas d'autre : unique pour la cellule, stable d'une fois à l'autre}
     *
     * @param local un nom propre à la cellule, par exemple {@code star} ou {@code planet_2} ({@code a-z 0-9 _ . / -})
     * @throws IllegalArgumentException si le nom contient un caractère interdit
     */
    Id id(String local);

    /**
     * Un contexte, par exemple pour essayer un générateur sans serveur.
     *
     * @param namespace    l'espace de noms des identifiants engendrés, d'ordinaire celui du mod du générateur
     * @param universeSeed la graine de l'univers
     * @param grid         la grille
     * @param cell         la cellule
     * @return le contexte
     */
    static GenerationContext of(String namespace, long universeSeed, GalaxyGrid grid, GalaxyCell cell) {
        return new CellContext(namespace, "gen", universeSeed, grid, cell);
    }

    /**
     * Le même avec une autre racine que {@code gen} : {@link #id} donne {@code <namespace>:<root>/<cellule>/<local>}.
     * Deux générateurs d'un même mod qui servent ensemble ne se marchent ainsi pas dessus.
     *
     * @param namespace    l'espace de noms des identifiants engendrés
     * @param root         le début de leur chemin ({@code a-z 0-9 _ . / -})
     * @param universeSeed la graine de l'univers
     * @param grid         la grille
     * @param cell         la cellule
     * @return le contexte
     */
    static GenerationContext of(String namespace, String root, long universeSeed, GalaxyGrid grid, GalaxyCell cell) {
        return new CellContext(namespace, root, universeSeed, grid, cell);
    }
}
