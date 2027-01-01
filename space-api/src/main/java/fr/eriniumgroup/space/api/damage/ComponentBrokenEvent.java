package fr.eriniumgroup.space.api.damage;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/**
 * A hit has just taken the last points of a component. Sent before the destruction is decided: what a listener repairs then
 * counts. {@link SpaceDestroyedEvent} and this one are told one after the other, never one inside the other.
 *
 * <p>Except for three hits. One given by a listener of this event or of {@link SpaceDestroyedEvent}: what it breaks is told once
 * all the listeners have heard the current event. One given in the middle of another, by a rule or by a listener of an event that
 * is not told this way ({@link SpaceDamageEvent}, {@link SpaceDestructionEvent}, {@code ObjectRemoveEvent},
 * {@code VesselBodyLostEvent}...): it is told once the first hit is over. And one given inside a batch of writes, as those of a
 * meeting always are: this then comes once the batch is done, and never if it is given up. In the three cases it comes after the
 * destruction: the thing may be gone already, and repairing it is too late. To keep a thing from being destroyed, declare a
 * {@link DestructionRule}: it is always asked in time.
 *
 * <p>It is not sent for a component a mod sets to zero itself ({@link IntegrityService#set}).
 */
public class ComponentBrokenEvent extends Event {
    private final DamageRequest request;
    private final String component;
    private final double time;

    /**
     * Made by the engine.
     *
     * @param request   the hit
     * @param component the name of the component
     * @param time      when, in seconds of universe time
     */
    public ComponentBrokenEvent(DamageRequest request, String component, double time) {
        this.request = Objects.requireNonNull(request, "request");
        this.component = Objects.requireNonNull(component, "component");
        this.time = time;
    }

    /** {@return the thing it is a part of} */
    public Ref target() {
        return request.target();
    }

    /** {@return the hit that broke it} */
    public DamageRequest request() {
        return request;
    }

    /** {@return the name of the component} */
    public String component() {
        return component;
    }

    /** {@return when it broke, in seconds of universe time} */
    public double time() {
        return time;
    }
}
