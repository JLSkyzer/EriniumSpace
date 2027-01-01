package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;

/**
 * Says whether a hit destroys a thing, what becomes of it and what it leaves. Declared with
 * {@code RegisterSpaceEvent.destructionRule}.
 *
 * <pre>{@code
 * public Optional<Destruction> decide(DestructionContext hit) {
 *     return hit.usual().map(usual -> usual.leaving(new Debris(MY_SCRAP, new Vec3d(0, 2, 0), new Vec3d(0, 5, 0))));
 * }
 * }</pre>
 *
 * <p>Asked after each hit that had any point left, once they are taken: also when nothing is at zero, for a mod with laws of
 * its own. The rules are asked from the greatest {@link #priority} to the smallest, and the first one that answers is obeyed.
 * Without any answer, a thing whose vital components are all at zero is destroyed: a vessel becomes a wreck, an object
 * disappears, and a region, a zone or a body stays and is only reported.
 *
 * <p>Answering {@link Destruction#KEEP} protects the thing. If nothing was to become of it, nothing is then sent. A wreck
 * cannot become one again: {@code WRECK} is no answer for it, and the next rule is asked.
 *
 * <p>A rule may itself change the world. If it removes the thing, no other is asked. A hit it asks for on the same thing
 * takes its points at once, but asks nothing more: this question is the same. A rule that throws is logged once a minute and
 * gives no answer.
 */
public interface DestructionRule {

    /**
     * {@return the identifier of the rule} Asked when it is declared, then once when a server starts: a rule that throws
     * there is left aside.
     */
    Id id();

    /**
     * {@return its rank: the greatest is asked first} Asked once when a server starts: a rule that throws there is left
     * aside.
     */
    default int priority() {
        return 0;
    }

    /**
     * {@return what becomes of the thing, empty to let the next rule say}
     *
     * @param hit the thing and the hit
     */
    Optional<Destruction> decide(DestructionContext hit);
}
