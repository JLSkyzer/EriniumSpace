package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;

/**
 * Un ensemble va changer de monde, et ce véhicule ({@link #vessel}) y traîne une charge qui n'est pas un véhicule
 * ({@link #link} : treuil, caisse). Publié avant que rien ne bouge, sur le fil du serveur.
 *
 * <ul>
 * <li>Si elle suit ({@link #follows}), elle change de monde avec lui et reste accrochée.</li>
 * <li>Sinon son lien est défait (un {@link VesselUndockEvent} annulé refuse alors tout le passage) et elle reste.</li>
 * <li>Annuler cet événement refuse tout le passage.</li>
 * </ul>
 */
@Cancelable
public class VesselTowLoadEvent extends VesselEvent {

    private final BodyLink link;
    private boolean follows;

    /**
     * Construit par le moteur.
     *
     * @param vessel  le véhicule qui tient la charge ; celui qui mène quand une autre charge la tient
     * @param link    le lien par lequel elle est tenue
     * @param follows ce que dit le réglage {@code vessels.dockedMoveTogether}
     */
    public VesselTowLoadEvent(Vessel vessel, BodyLink link, boolean follows) {
        super(vessel);
        this.link = Objects.requireNonNull(link, "link");
        this.follows = follows;
    }

    /** {@return le lien qui tient la charge} */
    public BodyLink link() {
        return link;
    }

    /** {@return vrai si la charge suit} */
    public boolean follows() {
        return follows;
    }

    /**
     * Décide si elle suit.
     *
     * @param follows vrai pour qu'elle suive
     */
    public void setFollows(boolean follows) {
        this.follows = follows;
    }
}
