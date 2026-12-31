package fr.eriniumgroup.space.api.spatial;

/**
 * How a thing got to the place a mod gives it: only the mod knows. It matters to what looks at the whole way of a thing,
 * the {@code CollisionEvent}s and the {@code ProximityEvent}s, and to nothing else.
 *
 * <p>Said to {@code VesselService.drive} and {@code ObjectService.move}. Without it an object has jumped, and for a vessel
 * the engine guesses, from the speed the mod gives (see {@code collisions.pathTolerance}).
 */
public enum Displacement {
    /**
     * It went there, in a straight line from where it was: it meets what is on its way, at the next tick. How fast it
     * meets it is the velocity of its pose; when that is zero, the distance divided by the time since its place was last
     * given, which a thing that has a law of motion adds to the velocity of its law.
     *
     * <p>Between two systems, or while the time of the universe is stopped, there is no way: this is a {@link #JUMP}.
     */
    WAY,
    /** It was put there: it met nothing in between, however fast it says it goes. */
    JUMP
}
