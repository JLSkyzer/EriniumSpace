package fr.eriniumgroup.space.core.zones;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Range des zones par monde et par colonne de 16 × 16 blocs : une recherche en un point ne regarde que celles qui
 * peuvent le contenir. Une zone étendue sur trop de colonnes, ou dont la place change, est regardée pour tout son monde.
 *
 * @param <T> ce qu'on range
 */
public final class ZoneGrid<T> {
    /** Au-delà de ce nombre de colonnes, une zone n'est pas rangée colonne par colonne. */
    private static final int MOST_COLUMNS = 64;
    /** La tolérance de l'appartenance, largement comptée. */
    private static final double MARGIN = 1e-3;

    private record World<T>(Map<Long, List<T>> columns, List<T> everywhere) {
    }

    private final Map<Id, World<T>> worlds = new HashMap<>();

    /**
     * Range une zone qui ne bouge pas.
     *
     * @param world  son monde
     * @param x      la place de son centre, en blocs
     * @param z      de même
     * @param radius le rayon d'une sphère qui la contient entière
     * @param item   la zone
     */
    public void add(Id world, double x, double z, double radius, T item) {
        double reach = radius + MARGIN;
        double west = Math.floor((x - reach) / 16);
        double east = Math.floor((x + reach) / 16);
        double north = Math.floor((z - reach) / 16);
        double south = Math.floor((z + reach) / 16);
        // Une étendue infinie ou indéfinie échoue à la comparaison : regardée partout.
        if (!((east - west + 1) * (south - north + 1) <= MOST_COLUMNS)) {
            everywhere(world, item);
            return;
        }
        Map<Long, List<T>> columns = world(world).columns();
        for (long cx = (long) west; cx <= (long) east; cx++) {
            for (long cz = (long) north; cz <= (long) south; cz++) {
                columns.computeIfAbsent(column(cx, cz), key -> new ArrayList<>(1)).add(item);
            }
        }
    }

    /**
     * Range une zone regardée pour tout son monde.
     *
     * @param world son monde
     * @param item  la zone
     */
    public void everywhere(Id world, T item) {
        world(world).everywhere().add(item);
    }

    /**
     * {@return les zones qui peuvent contenir ce point de ce monde, chacune une fois}
     *
     * @param world le monde
     * @param x     le point, en blocs
     * @param z     de même
     */
    public List<T> near(Id world, double x, double z) {
        World<T> here = worlds.get(world);
        if (here == null) {
            return List.of();
        }
        List<T> column = here.columns().getOrDefault(column((long) Math.floor(x / 16), (long) Math.floor(z / 16)),
                List.of());
        if (here.everywhere().isEmpty()) {
            return column;
        }
        List<T> near = new ArrayList<>(column);
        near.addAll(here.everywhere());
        return near;
    }

    private World<T> world(Id id) {
        return worlds.computeIfAbsent(id, key -> new World<>(new HashMap<>(), new ArrayList<>()));
    }

    private static long column(long x, long z) {
        return x << 32 ^ z & 0xffffffffL;
    }
}
