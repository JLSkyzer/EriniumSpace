package fr.eriniumgroup.space.core.weather;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import java.util.function.ToDoubleFunction;

/** The solar laws the engine provides: mechanisms, the server gives their numbers. */
public final class BuiltinSolarLaws {
    /** The same activity at every moment, the one the server gives (0 unless said otherwise). */
    public static final Id FIXED = new Id("eriniumspace", "fixed");
    /**
     * An activity drawn anew at each period from the seed of the universe and the star, going smoothly from one draw to
     * the next: the same seed gives the same storms.
     */
    public static final Id SEEDED_CYCLE = new Id("eriniumspace", "seeded_cycle");

    private BuiltinSolarLaws() {
    }

    /**
     * {@return the law {@link #FIXED}}
     *
     * @param activity the activity of each star, brought back into [0 ; 1]
     */
    public static SolarLaw fixed(ToDoubleFunction<Id> activity) {
        return (star, universeSeconds, seed) -> unit(activity.applyAsDouble(star));
    }

    /**
     * {@return the law {@link #SEEDED_CYCLE}}
     *
     * @param periodSeconds the seconds between two draws for each star
     */
    public static SolarLaw seededCycle(ToDoubleFunction<Id> periodSeconds) {
        return (star, universeSeconds, seed) -> cycle(Seeds.derive(seed, star), universeSeconds,
                periodSeconds.applyAsDouble(star));
    }

    /** Un tirage à chaque période, rejoint en douceur par le suivant ; une période impossible : rien. */
    private static double cycle(long seed, long universeSeconds, double periodSeconds) {
        if (!(periodSeconds >= 1) || periodSeconds == Double.POSITIVE_INFINITY) {
            return 0;
        }
        double position = universeSeconds / periodSeconds;
        double index = Math.floor(position);
        double part = position - index;
        double from = Seeds.draw(seed, (long) index);
        double to = Seeds.draw(seed, (long) index + 1);
        return unit(from + (to - from) * part * part * (3 - 2 * part));
    }

    /**
     * {@return a value brought back into [0 ; 1], 0 for {@code NaN}}
     *
     * @param value any number
     */
    public static double unit(double value) {
        return value > 0 ? Math.min(value, 1) : 0;
    }
}
