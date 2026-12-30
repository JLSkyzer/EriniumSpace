package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un véhicule va se déplacer, se poser ou changer de monde ({@link #leader}), et celui-ci ({@link #vessel}) lui est
 * amarré, directement ou de proche en proche. Publié avant que rien ne bouge, sur le fil du serveur.
 *
 * <ul>
 * <li>S'il suit ({@link #follows}), l'ensemble se déplace d'un bloc et reste amarré.</li>
 * <li>S'il ne suit pas, son amarrage est défait (un {@link VesselUndockEvent} annulé refuse alors tout le
 * déplacement) et il reste où il est, avec ce qui ne tient qu'à lui.</li>
 * <li>Annuler cet événement refuse tout le déplacement.</li>
 * </ul>
 */
@Cancelable
public class VesselTowEvent extends VesselEvent {

    private final Vessel leader;
    private boolean follows;

    /**
     * Construit par le moteur.
     *
     * @param vessel  celui qui est amarré
     * @param leader  celui qu'on déplace
     * @param follows ce que dit le réglage {@code vessels.dockedMoveTogether}
     */
    public VesselTowEvent(Vessel vessel, Vessel leader, boolean follows) {
        super(vessel);
        this.leader = Objects.requireNonNull(leader, "leader");
        this.follows = follows;
    }

    /** {@return le véhicule qu'on déplace} */
    public Vessel leader() {
        return leader;
    }

    /** {@return vrai si ce véhicule suit} */
    public boolean follows() {
        return follows;
    }

    /**
     * Décide s'il suit.
     *
     * @param follows vrai pour qu'il suive
     */
    public void setFollows(boolean follows) {
        this.follows = follows;
    }
}
