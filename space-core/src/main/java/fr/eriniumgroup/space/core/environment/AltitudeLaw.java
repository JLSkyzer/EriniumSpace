package fr.eriniumgroup.space.core.environment;

/**
 * How the height in a world turns into an altitude: near the ground a block is a metre, higher up a block may be worth
 * much more, so that space is reached in a few hundred blocks. The height is {@code y − zeroY}, in blocks; the altitude
 * is in metres. Everything that speaks of altitude (gravity, pressure, sky) goes through the law of the body, never
 * through the Y of the world.
 *
 * <p>An implementation is stateless, grows strictly, and {@link #height} is the inverse of {@link #altitude}. A body
 * that declares no law has the identity, {@link BuiltinAltitudeLaws#identity()}.
 */
public interface AltitudeLaw {

    /**
     * {@return the altitude in metres of this height}
     *
     * @param height the height in blocks above the zero of the body, negative below
     */
    double altitude(double height);

    /**
     * {@return the height in blocks of this altitude: the inverse of {@link #altitude}}
     *
     * @param altitude the altitude in metres
     */
    double height(double altitude);

    /**
     * {@return how many metres of altitude one block is worth at this height: the slope of {@link #altitude}}
     *
     * @param height the height in blocks
     */
    double metresPerBlock(double height);
}
