package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Set;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les astres ou les systèmes ont changé sur le serveur, par {@code /reload} ou par le code. Le client a son propre
 * événement, {@code api.client.UniverseChangedEvent}, qui ne porte que ce que le joueur voit.
 */
public class UniverseChangedEvent extends Event {

    private final Universe universe;
    private final Set<Ref> added;
    private final Set<Ref> removed;
    private final Set<Ref> changed;

    /**
     * Construit par le moteur.
     *
     * @param universe   le nouvel instantané
     * @param added      ce qui est apparu
     * @param removed    ce qui a disparu
     * @param changed    ce qui a changé
     */
    public UniverseChangedEvent(Universe universe, Set<Ref> added, Set<Ref> removed, Set<Ref> changed) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.added = Set.copyOf(added);
        this.removed = Set.copyOf(removed);
        this.changed = Set.copyOf(changed);
    }

    /** {@return le nouvel instantané} */
    public Universe universe() {
        return universe;
    }

    /** {@return les astres et systèmes apparus} */
    public Set<Ref> added() {
        return added;
    }

    /** {@return les astres et systèmes disparus} */
    public Set<Ref> removed() {
        return removed;
    }

    /** {@return les astres et systèmes modifiés} */
    public Set<Ref> changed() {
        return changed;
    }
}
