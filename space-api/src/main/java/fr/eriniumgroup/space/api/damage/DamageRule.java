package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.Id;

/**
 * Changes the hits things receive, those of other mods included: an armour that takes some of it, a weakness, a hit turned
 * towards another component. Declared with {@code RegisterSpaceEvent.damageRule}.
 *
 * <pre>{@code
 * public DamageContext adjust(DamageContext hit) {
 *     return hit.kind().equals(MY_LASER) ? hit.scaled(0.5) : hit;
 * }
 * }</pre>
 *
 * <p>Rules apply from the smallest {@link #priority} to the greatest, and by identifier at the same one: each receives the
 * answer of the previous ones, the last has the last word. Then comes the setting {@code damage.multiplier}, then
 * {@link SpaceDamageEvent}. A rule that throws, or asks for a number that is not finite, changes nothing and is logged once
 * a minute.
 *
 * <p>A rule may act by itself, on the thing that is hit too: hurt it, repair it, remove it, hurt what hits it. A hit it asks
 * for is done at once, inside this one, which goes on with what is left. Two rules that answer each other without end are
 * stopped by {@code damage.maxDepth}. To spread a hit to many things, or along a chain of any length, listen to
 * {@link SpaceDestroyedEvent} instead: what it sets off is not inside anything.
 */
public interface DamageRule {

    /**
     * {@return the identifier of the rule} Asked when it is declared, then once when a server starts: a rule that throws
     * there is left aside.
     */
    Id id();

    /**
     * {@return its place: the greatest has the last word} Asked once when a server starts: a rule that throws there is left
     * aside.
     */
    default int priority() {
        return 0;
    }

    /**
     * {@return the hit as it should go on}
     *
     * @param hit the hit so far; return it as it is to change nothing
     */
    DamageContext adjust(DamageContext hit);
}
