package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * A thing is about to lose points: the {@link DamageRule}s have spoken, nothing is taken yet. Cancelling it changes nothing
 * to the thing. Not sent when the rules left no point.
 */
@Cancelable
public class SpaceDamageEvent extends Event {
    private final DamageContext hit;

    /**
     * Made by the engine.
     *
     * @param hit the hit as it will be applied
     */
    public SpaceDamageEvent(DamageContext hit) {
        this.hit = Objects.requireNonNull(hit, "hit");
    }

    /** {@return what is hit} */
    public Ref target() {
        return hit.target();
    }

    /** {@return the hit as it will be applied} */
    public DamageContext hit() {
        return hit;
    }
}
