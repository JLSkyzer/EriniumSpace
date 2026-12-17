package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.Temporary;
import java.util.Objects;

/** Ce qui arrive à un amarrage sans qu'on l'ait demandé. Pas encore publié : l'amarrage du moteur vient plus tard. */
@Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking is not written yet: these are never published")
public abstract class VesselLinkEvent extends VesselEvent {

    private final BodyLink link;

    private VesselLinkEvent(Vessel vessel, BodyLink link) {
        super(vessel);
        this.link = Objects.requireNonNull(link, "link");
    }

    /** {@return l'amarrage, vu de {@link #vessel()}} */
    public BodyLink link() {
        return link;
    }

    /** L'amarrage a cédé : choc, traction, corps détruit. */
    public static class Broken extends VesselLinkEvent {

        /**
         * Construit par le moteur.
         *
         * @param vessel le véhicule
         * @param link   ce qui tenait
         */
        public Broken(Vessel vessel, BodyLink link) {
            super(vessel, link);
        }
    }

    /** Un amarrage d'avant est rétabli : corps rechargés, redémarrage. */
    public static class Restored extends VesselLinkEvent {

        /**
         * Construit par le moteur.
         *
         * @param vessel le véhicule
         * @param link   ce qui tient
         */
        public Restored(Vessel vessel, BodyLink link) {
            super(vessel, link);
        }
    }
}
