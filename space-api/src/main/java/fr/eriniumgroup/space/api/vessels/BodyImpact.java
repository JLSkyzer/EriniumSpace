package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.world.entity.Entity;

/**
 * Un choc donné à un corps qui s'abîme de lui-même ({@link PilotableBody#impact}) : où, de quel côté, et avec quelle énergie.
 * Ce qu'il en fait est à lui.
 *
 * @param point           le point touché, en blocs, dans le monde du corps
 * @param normal          la direction de la surface touchée, vers dehors ; sa longueur ne compte pas
 * @param joules          l'énergie du choc
 * @param areaSquareMetres l'aire touchée en mètres carrés, {@code 0} si elle n'est pas connue
 * @param massKg          la masse de ce qui frappe en kilogrammes, {@code 0} si elle n'est pas connue
 * @param kinds           la nature du choc ; vide : non dite
 * @param author          le joueur ou la créature qui en répond, s'il y en a un
 */
public record BodyImpact(Vec3d point, Vec3d normal, double joules, double areaSquareMetres, double massKg, Set<Kind> kinds,
        Optional<Entity> author) {

    /** La nature d'un choc. */
    public enum Kind {
        /** Une pointe : profond, sur peu d'aire. */
        SHARP,
        /** Une masse : moins profond, sur plus d'aire. */
        BLUNT,
        /** De la chaleur. */
        THERMAL,
        /** Une charge tenue, plutôt qu'un coup. */
        CONTINUOUS
    }

    /**
     * Vérifie les valeurs.
     *
     * @param point           le point touché
     * @param normal          la direction de la surface touchée
     * @param joules          l'énergie du choc
     * @param areaSquareMetres l'aire touchée, {@code 0} si elle n'est pas connue
     * @param massKg          la masse de ce qui frappe, {@code 0} si elle n'est pas connue
     * @param kinds           la nature du choc
     * @param author          qui en répond
     * @throws IllegalArgumentException si un nombre est négatif ou n'est pas fini, ou si la normale est nulle
     */
    public BodyImpact {
        if (!point.isFinite() || !normal.isFinite() || !(normal.length() > 0)) {
            throw new IllegalArgumentException("an impact needs a finite point and a direction: " + point + ", " + normal);
        }
        for (double value : new double[] {joules, areaSquareMetres, massKg}) {
            if (!(value >= 0) || value == Double.POSITIVE_INFINITY) {
                throw new IllegalArgumentException("the energy, the area and the mass of an impact must be finite, zero or more: "
                        + joules + " J, " + areaSquareMetres + " m2, " + massKg + " kg");
            }
        }
        kinds = Set.copyOf(kinds);
        Objects.requireNonNull(author, "author");
    }
}
