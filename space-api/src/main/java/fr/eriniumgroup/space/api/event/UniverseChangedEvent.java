package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;
import java.util.Set;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les astres ou les systèmes ont changé, par {@code /reload} ou par le code. Publié sur le serveur, et sur le client
 * quand il reçoit le changement : {@link #clientSide()} dit lequel.
 */
public class UniverseChangedEvent extends Event {

    private final Universe universe;
    private final Set<Ref> added;
    private final Set<Ref> removed;
    private final Set<Ref> changed;
    private final boolean clientSide;

    /**
     * Construit par le moteur.
     *
     * @param universe   le nouvel instantané
     * @param added      ce qui est apparu
     * @param removed    ce qui a disparu
     * @param changed    ce qui a changé
     * @param clientSide si c'est le client qui l'apprend
     */
    public UniverseChangedEvent(Universe universe, Set<Ref> added, Set<Ref> removed, Set<Ref> changed,
            boolean clientSide) {
        this.universe = Objects.requireNonNull(universe, "universe");
        this.added = Set.copyOf(added);
        this.removed = Set.copyOf(removed);
        this.changed = Set.copyOf(changed);
        this.clientSide = clientSide;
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

    /** {@return si c'est le client qui l'apprend} */
    public boolean clientSide() {
        return clientSide;
    }
}
