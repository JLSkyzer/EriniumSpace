package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Set;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les astres ou les systèmes que connaît ce client ont changé : changement sur le serveur, ou de ce que le joueur a le
 * droit d'en voir. Publié sur {@code MinecraftForge.EVENT_BUS}, fil du client. Le serveur a son propre événement,
 * {@code api.event.UniverseChangedEvent}.
 */
public class UniverseChangedEvent extends Event {

    private final Universe universe;
    private final Set<Ref> added;
    private final Set<Ref> removed;
    private final Set<Ref> changed;

    /**
     * Construit par le moteur.
     *
     * @param universe ce que le client connaît maintenant
     * @param added    ce qui est apparu pour lui
     * @param removed  ce qui a disparu pour lui
     * @param changed  ce qui a changé
     */
    public UniverseChangedEvent(Universe universe, Set<Ref> added, Set<Ref> removed, Set<Ref> changed) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.added = Set.copyOf(added);
        this.removed = Set.copyOf(removed);
        this.changed = Set.copyOf(changed);
    }

    /** {@return ce que le client connaît maintenant} */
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
