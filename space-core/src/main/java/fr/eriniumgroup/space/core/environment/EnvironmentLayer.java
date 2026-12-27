package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;

/** One step of an {@link EnvironmentChain}. */
public interface EnvironmentLayer {

    /** {@return its priority: the higher, the later it applies, and the more it has the last word} */
    int priority();

    /** {@return its identifier, which also orders layers of equal priority} */
    Id id();

    /**
     * Changes what this layer has something to say about. {@code out} holds what the previous layers said; what is left
     * alone stays. If this throws, or writes a value that cannot be, the previous value is kept.
     *
     * @param query the place
     * @param out   the values so far, to change
     */
    void apply(EnvironmentQuery query, EnvironmentField out);
}
