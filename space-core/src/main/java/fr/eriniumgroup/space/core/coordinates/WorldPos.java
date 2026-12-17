package fr.eriniumgroup.space.core.coordinates;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/**
 * Une place dans un monde de Minecraft : ce qu'un {@code SpacePos} ne dit pas, pour ce qui est posé sur un astre ou
 * vole dans son ciel.
 *
 * @param dimension   la dimension, au sens de Minecraft
 * @param position    la position en blocs, fractions comprises
 * @param orientation du repère de la chose vers celui du monde, avec les conventions de {@link Pose}
 */
public record WorldPos(Id dimension, Vec3d position, Quat orientation) {

    /**
     * Refuse les valeurs nulles et une position qui n'est pas finie.
     *
     * @param dimension   la dimension, au sens de Minecraft
     * @param position    la position en blocs, fractions comprises
     * @param orientation du repère de la chose vers celui du monde, avec les conventions de {@link Pose}
     * @throws IllegalArgumentException si la position n'est pas finie
     */
    public WorldPos {
        Objects.requireNonNull(dimension, "dimension");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(orientation, "orientation");
        if (!position.isFinite()) {
            throw new IllegalArgumentException("a world position must be finite: " + position);
        }
    }
}
