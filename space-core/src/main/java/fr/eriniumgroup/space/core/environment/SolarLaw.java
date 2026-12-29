package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;

/**
 * How active a star is at a moment: 0 is quiet, 1 the strongest storm. A mod registers its own with
 * {@code RegisterSpaceEvent.solarLaw}; the server chooses one per star in its settings ({@code weather.solar}).
 *
 * <p>A law should be a function of its arguments: the same star, time and seed then give the same activity, after a
 * restart as before, and nothing has to be saved. The engine asks at most once per second of universe time for one star.
 * A law that throws, or gives no finite number, is logged once and replaced by {@code eriniumspace:fixed}; a value below 0
 * counts as 0.
 */
@FunctionalInterface
public interface SolarLaw {

    /**
     * {@return the activity of the star at that moment, 0 or more; 1 is the strongest storm of the built-in laws, a mod's
     * law may go past it}
     *
     * @param star            the body that shines
     * @param universeSeconds the time of the universe, in whole seconds
     * @param seed            the seed of the universe
     */
    double activity(Id star, long universeSeconds, long seed);
}
