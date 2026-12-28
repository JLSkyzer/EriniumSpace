package fr.eriniumgroup.space.core.environment;

import fr.eriniumgroup.space.core.Id;

/**
 * A kind of altitude law a body can name, with its own numbers: the engine provides
 * {@link BuiltinAltitudeLaws#EXPONENTIAL_FADE}, a mod may add others.
 */
public interface AltitudeLawType {

    /** {@return the identifier a body names it by} */
    Id id();

    /**
     * {@return the law these numbers make} Called again when needed, on the server and on the client: the same numbers
     * must give the same law.
     *
     * @param paramsJson the parameters the body carries, as a JSON object
     */
    AltitudeLaw create(String paramsJson);
}
