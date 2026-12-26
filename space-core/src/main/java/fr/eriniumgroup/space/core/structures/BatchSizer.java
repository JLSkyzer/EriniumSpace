package fr.eriniumgroup.space.core.structures;

/**
 * La taille de la prochaine tranche d'un travail : assez de places pour remplir le temps que le tick lui laisse, d'après ce
 * que coûtait une place aux tranches précédentes (moyenne mobile). Sans mesure encore, une tranche prudente.
 */
public final class BatchSizer {
    private static final double WEIGHT = 0.25;

    private final int min;
    private final int initial;
    private final int max;
    private double nanosPerPlace = -1;

    /**
     * @param min     le moins de places d'une tranche (au moins 1)
     * @param initial la première tranche, avant toute mesure
     * @param max     le plus de places d'une tranche
     * @throws IllegalArgumentException si {@code 1 <= min <= initial <= max} n'est pas vrai
     */
    public BatchSizer(int min, int initial, int max) {
        if (min < 1 || initial < min || initial > max) {
            throw new IllegalArgumentException("1 <= min <= initial <= max is not true: " + min + ", " + initial + ", " + max);
        }
        this.min = min;
        this.initial = initial;
        this.max = max;
    }

    /**
     * @param budgetNanos le temps que la tranche peut prendre
     * @return le nombre de places de la prochaine tranche, entre le minimum et le maximum
     */
    public int next(long budgetNanos) {
        if (nanosPerPlace < 0) {
            return initial;
        }
        if (budgetNanos <= 0) {
            return min;
        }
        double places = budgetNanos / nanosPerPlace;
        return (int) Math.max(min, Math.min(max, Math.min(places, Integer.MAX_VALUE)));
    }

    /**
     * Note ce qu'une tranche a coûté. Une tranche sans place ou sans durée mesurable est ignorée.
     *
     * @param positions les places faites
     * @param nanos     le temps pris
     */
    public void observe(int positions, long nanos) {
        if (positions <= 0 || nanos <= 0) {
            return;
        }
        double each = (double) nanos / positions;
        nanosPerPlace = nanosPerPlace < 0 ? each : nanosPerPlace + WEIGHT * (each - nanosPerPlace);
    }
}
