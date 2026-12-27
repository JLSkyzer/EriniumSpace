package fr.eriniumgroup.space.core.generation;

/**
 * La graine d'une cellule. <strong>La formule ne change jamais</strong> : un astre engendré en dépend, et un monde où
 * quelqu'un a bâti le garde (un essai fixe des valeurs).
 *
 * <p>C'est {@code h₀ = SplitMix64(univers)}, puis pour chaque indice {@code h = SplitMix64(h XOR indice)}, dans l'ordre
 * x, y, z : deux cellules voisines, ou la même dans deux univers, n'ont pas la même graine.
 */
public final class CellSeed {
    private CellSeed() {
    }

    /** SplitMix64, la même fonction que celle des graines des astres ; recopiée ici car ce paquet est public et seul. */
    private static long mix(long x) {
        long z = x + 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /**
     * {@return la graine de cette cellule dans cet univers}
     *
     * @param universeSeed la graine de l'univers
     * @param cell         la cellule
     */
    public static long of(long universeSeed, GalaxyCell cell) {
        long h = mix(universeSeed);
        h = mix(h ^ cell.x());
        h = mix(h ^ cell.y());
        return mix(h ^ cell.z());
    }
}
