package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.Optional;

/**
 * Où une droite rencontre un corps : voir {@link PilotableBody#raycast}.
 *
 * @param point       le point touché, en blocs, dans le monde du corps
 * @param normal      la direction de la surface touchée, de longueur un, vers dehors
 * @param distance    du départ de la droite à ce point, en blocs
 * @param part        la pièce touchée ; vide si le corps n'a pas de pièces
 * @param node        l'élément du modèle touché, plus fin que la pièce ; vide s'il n'est pas connu
 * @param approximate {@code true} si la forme vraie n'a pas pu être lue : le reste n'est alors qu'une approximation, à
 *                    prendre comme « inconnu »
 */
public record BodyHit(Vec3d point, Vec3d normal, double distance, Optional<String> part, Optional<String> node,
        boolean approximate) {

    /**
     * Refuse un champ absent.
     *
     * @param point       le point touché
     * @param normal      la direction de la surface touchée
     * @param distance    du départ de la droite à ce point
     * @param part        la pièce touchée
     * @param node        l'élément du modèle touché
     * @param approximate {@code true} si la forme vraie n'a pas pu être lue
     */
    public BodyHit {
        Objects.requireNonNull(point, "point");
        Objects.requireNonNull(normal, "normal");
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(node, "node");
    }
}
