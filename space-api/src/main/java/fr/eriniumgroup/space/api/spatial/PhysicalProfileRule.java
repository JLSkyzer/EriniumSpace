package fr.eriniumgroup.space.api.spatial;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;

/**
 * Changes the body of any thing, those of other mods and the bodies of the universe included: a shape for the craft of a
 * mod that gives none, a hull that a module makes heavier.
 *
 * <p>Declared with {@code RegisterSpaceEvent.physicalProfile}. Rules apply from the smallest {@link #priority} to the
 * greatest, and by identifier at the same one: each receives the answer of the previous ones, the last has the last
 * word. A rule that throws changes nothing, is logged at most once a minute, whatever the number of things, and is asked
 * again about a minute later.
 *
 * <p>The answer is kept until the thing is written or {@link SpatialService#refresh} is called. Called on the server
 * thread; it must not search space ({@link SpatialService}).
 */
public interface PhysicalProfileRule {

    /**
     * {@return the identifier of the rule} Asked when it is declared, then once when a server starts: a rule that throws
     * there is left aside.
     */
    Id id();

    /**
     * {@return its place: the greatest has the last word} Asked once when a server starts: a rule that throws there is
     * left aside.
     */
    default int priority() {
        return 0;
    }

    /**
     * {@return the profile of a thing}
     *
     * @param ref     the thing
     * @param current the profile so far; return it as it is to change nothing, or change it with
     *                {@link PhysicalProfile#toBuilder}. For a body, any shape other than a ball around its centre is
     *                ignored, and logged
     */
    PhysicalProfile profile(Ref ref, PhysicalProfile current);
}
