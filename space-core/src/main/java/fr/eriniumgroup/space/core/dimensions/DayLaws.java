package fr.eriniumgroup.space.core.dimensions;

/** Les lois qui donnent l'heure du jour d'un monde d'après l'heure de l'univers. Sans état. */
public final class DayLaws {
    private DayLaws() {
    }

    /**
     * L'heure du jour d'un astre qui tourne sur lui-même d'un mouvement régulier, en ticks de Minecraft. Les tours
     * entiers sont comptés (la phase de la lune de Minecraft suit les jours), le résultat n'est jamais négatif.
     *
     * <p>Une période négative tourne à rebours ; si le compte passe sous zéro, seule l'heure du jour est gardée (elle reste
     * continue). Une période nulle fige le jour à la phase.
     *
     * @param universeSeconds l'heure de l'univers, en secondes
     * @param periodSeconds   la durée d'un tour, en secondes ; négative : rétrograde ; zéro : jour figé
     * @param phase           la part du tour à l'heure zéro, en tours ; ramenée dans [0 ; 1[
     * @param ticksPerDay     le nombre de ticks d'un jour, positif
     * @return l'heure du jour, en ticks, au moins zéro
     * @throws IllegalArgumentException si une valeur n'est pas un nombre fini ou si {@code ticksPerDay} n'est pas positif
     */
    public static long rotation(double universeSeconds, double periodSeconds, double phase, long ticksPerDay) {
        if (!Double.isFinite(universeSeconds) || !Double.isFinite(periodSeconds) || !Double.isFinite(phase)) {
            throw new IllegalArgumentException("time, period and phase must be finite numbers");
        }
        if (ticksPerDay <= 0) {
            throw new IllegalArgumentException("a day needs at least one tick: " + ticksPerDay);
        }
        double start = phase - Math.floor(phase);
        if (periodSeconds == 0) {
            return (long) Math.floor(start * ticksPerDay);
        }
        long ticks = (long) Math.floor((start + universeSeconds / periodSeconds) * ticksPerDay);
        return ticks >= 0 ? ticks : Math.floorMod(ticks, ticksPerDay);
    }
}
