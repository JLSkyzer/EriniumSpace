package fr.eriniumgroup.space.core.generation;

import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * La grille de cellules cubiques de la galaxie, de côté fixe en années-lumière. Une position est dans une seule cellule :
 * celle dont elle est au plus le coin d'indices les plus petits (une position exactement sur une face appartient à la
 * cellule qui commence là).
 */
public final class GalaxyGrid {
    /** Le plus grand rayon que {@link #around} accepte : au-delà, ses cellules ne tiennent plus dans une liste. */
    public static final int MAX_RADIUS = 644;
    /** Au-delà, un indice ne se représente plus exactement dans un réel. */
    private static final double LIMIT = 9.0e15;

    private final double size;

    /**
     * @param cellLightYears le côté d'une cellule en années-lumière
     * @throws IllegalArgumentException s'il n'est pas un nombre fini strictement positif
     */
    public GalaxyGrid(double cellLightYears) {
        if (!(cellLightYears > 0) || !Double.isFinite(cellLightYears)) {
            throw new IllegalArgumentException("a cell must have a positive size, not " + cellLightYears);
        }
        this.size = cellLightYears;
    }

    /** {@return le côté d'une cellule en années-lumière} */
    public double cellLightYears() {
        return size;
    }

    /**
     * {@return la cellule qui contient cette position}
     *
     * @param position la position
     * @throws IllegalArgumentException si la position est si loin que ses indices ne se représentent plus
     */
    public GalaxyCell cellAt(GalacticPos position) {
        return new GalaxyCell(index(position.x()), index(position.y()), index(position.z()));
    }

    private long index(double coordinate) {
        double guess = Math.floor(coordinate / size);
        if (Math.abs(guess) > LIMIT) {
            throw new IllegalArgumentException("the position " + coordinate + " is too far for the grid");
        }
        long index = (long) guess;
        // La division arrondit : on s'en tient à la définition, origin(i) <= coordonnée < origin(i + 1).
        while (edge(index) > coordinate) {
            index--;
        }
        while (edge(index + 1) <= coordinate) {
            index++;
        }
        return index;
    }

    private double edge(long index) {
        return index * size;
    }

    /**
     * {@return le coin d'indices les plus petits de la cellule, qui en est aussi le point de départ pour y placer des
     * systèmes}
     *
     * @param cell la cellule
     * @throws IllegalArgumentException si la cellule est si loin que sa position n'est plus finie
     */
    public GalacticPos origin(GalaxyCell cell) {
        return new GalacticPos(edge(cell.x()), edge(cell.y()), edge(cell.z()));
    }

    /**
     * {@return la cellule de la position et les cellules autour, {@code (2 × rayon + 1)³} en tout, la plus proche
     * d'abord (à égale distance, par indices croissants)}
     *
     * @param position le centre
     * @param radius   le rayon en cellules, de 0 à {@value #MAX_RADIUS}
     * @throws IllegalArgumentException si le rayon n'est pas dans cet intervalle
     */
    public List<GalaxyCell> around(GalacticPos position, int radius) {
        return around(cellAt(position), radius);
    }

    /**
     * {@return la cellule et les cellules autour, comme {@link #around(GalacticPos, int)}}
     *
     * @param centre le centre
     * @param radius le rayon en cellules, de 0 à {@value #MAX_RADIUS}
     * @throws IllegalArgumentException si le rayon n'est pas dans cet intervalle
     */
    public List<GalaxyCell> around(GalaxyCell centre, int radius) {
        if (radius < 0 || radius > MAX_RADIUS) {
            throw new IllegalArgumentException("the radius is 0 to " + MAX_RADIUS + " cells, not " + radius);
        }
        List<GalaxyCell> cells = new ArrayList<>((int) Math.pow(2 * radius + 1, 3));
        for (long dx = -radius; dx <= radius; dx++) {
            for (long dy = -radius; dy <= radius; dy++) {
                for (long dz = -radius; dz <= radius; dz++) {
                    cells.add(new GalaxyCell(centre.x() + dx, centre.y() + dy, centre.z() + dz));
                }
            }
        }
        cells.sort(Comparator.comparingLong((GalaxyCell cell) -> square(cell.x() - centre.x())
                + square(cell.y() - centre.y()) + square(cell.z() - centre.z())).thenComparing(Comparator.naturalOrder()));
        return cells;
    }

    private static long square(long value) {
        return value * value;
    }
}
