package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Optional;
import net.minecraftforge.eventbus.api.Event;

/**
 * Something comes near a thing, or leaves. Sent for the things whose {@code PhysicalProfile} asks for it
 * ({@code proximity}) and for each {@link ProximityWatch}: the distance is that of the surfaces.
 *
 * <p>What is already near when the engine starts looking comes in at once. It leaves when it is further than the distance
 * asked and a margin ({@code proximity.exitMargin}, one centimetre at least), so that it does not come and go at the edge;
 * when it no longer exists; or when it is no longer of a kind asked for. When the thing that watches is gone, nothing more
 * is sent.
 */
public class ProximityEvent extends Event {
    private final Ref first;
    private final Ref second;
    private final double time;
    private final double distance;
    private final double radius;
    private final boolean entering;
    private final ProximityWatch watch;

    /**
     * Made by the engine.
     *
     * @param first    the thing that watches
     * @param second   the thing that comes or leaves
     * @param time     when, in seconds of universe time
     * @param distance how far their surfaces are, infinite when the second is gone, in another system, or no longer looked for
     * @param radius   the distance that was asked for
     * @param entering true when it comes, false when it leaves
     * @param watch    who asked, {@code null} for the profile of the first
     */
    public ProximityEvent(Ref first, Ref second, double time, double distance, double radius, boolean entering,
            ProximityWatch watch) {
        this.first = Objects.requireNonNull(first, "first");
        this.second = Objects.requireNonNull(second, "second");
        this.time = time;
        this.distance = distance;
        this.radius = radius;
        this.entering = entering;
        this.watch = watch;
    }

    /** {@return the thing that watches} */
    public Ref first() {
        return first;
    }

    /** {@return the thing that comes or leaves} */
    public Ref second() {
        return second;
    }

    /** {@return when, in seconds of universe time} */
    public double time() {
        return time;
    }

    /** {@return how far their surfaces were, in metres; infinite when the second is gone, in another
     * system, or no longer of a kind asked for} */
    public double distance() {
        return distance;
    }

    /** {@return the distance that was asked for, in metres} */
    public double radius() {
        return radius;
    }

    /** {@return true when it comes, false when it leaves} */
    public boolean entering() {
        return entering;
    }

    /** {@return the watch that asked for it, empty when it is the profile of the first} */
    public Optional<ProximityWatch> watch() {
        return Optional.ofNullable(watch);
    }
}
