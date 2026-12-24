package fr.eriniumgroup.space.core.dimensions;

/** Les lois qui donnent le temps qu'il fait dans un monde d'après l'heure de l'univers. Sans état. */
public final class WeatherLaws {
    private WeatherLaws() {
    }

    /**
     * Un temps qui ne change qu'à chaque période : pour chacune, la graine tire s'il pleut, puis, s'il pleut, s'il
     * y a de l'orage. Rien n'est à sauvegarder : mêmes arguments, même temps. Le résultat vaut 0 ou 1.
     *
     * @param seed            la graine du monde
     * @param universeSeconds l'heure de l'univers, en secondes
     * @param periodSeconds   la durée d'une période, en secondes, positive
     * @param rainChance      la chance qu'il pleuve pendant une période, de 0 (jamais) à 1 (toujours)
     * @param thunderChance   la chance, quand il pleut, qu'il y ait de l'orage, de 0 à 1
     * @return la pluie et l'orage de la période ; l'orage n'est jamais sans pluie
     * @throws IllegalArgumentException si le temps n'est pas fini, si la période n'est pas positive ou si une chance
     *                                  n'est pas dans [0 ; 1]
     */
    public static WeatherState seededCycle(long seed, double universeSeconds, double periodSeconds,
            double rainChance, double thunderChance) {
        if (!Double.isFinite(universeSeconds)) {
            throw new IllegalArgumentException("time must be finite");
        }
        if (!(periodSeconds > 0) || !Double.isFinite(periodSeconds)) {
            throw new IllegalArgumentException("a period must be positive: " + periodSeconds);
        }
        if (!(rainChance >= 0 && rainChance <= 1) || !(thunderChance >= 0 && thunderChance <= 1)) {
            throw new IllegalArgumentException("a chance goes from 0 to 1: " + rainChance + ", " + thunderChance);
        }
        long period = (long) Math.floor(universeSeconds / periodSeconds);
        long base = Seeds.mix(seed ^ Seeds.mix(period));
        boolean rains = Seeds.unit(Seeds.mix(base ^ 1)) < rainChance;
        boolean thunders = rains && Seeds.unit(Seeds.mix(base ^ 2)) < thunderChance;
        return new WeatherState(rains ? 1f : 0f, thunders ? 1f : 0f);
    }
}
