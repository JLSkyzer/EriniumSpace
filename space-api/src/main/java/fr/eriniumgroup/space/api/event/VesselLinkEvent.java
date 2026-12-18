package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.Vessel;
import java.util.Objects;

/**
 * Ce qui arrive à un amarrage sans qu'on l'ait demandé. Publié une fois par véhicule concerné, au tick du serveur qui suit,
 * jamais pour ce qu'un appel de {@code VesselService.dock} ou {@code undock} a fait lui-même. Pas annulable.
 */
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

    /** L'amarrage a cédé : choc, traction, corps retiré, geste d'un joueur. */
    public static class Broken extends VesselLinkEvent {
        private final String cause;

        /**
         * Construit par le moteur.
         *
         * @param vessel le véhicule
         * @param link   ce qui tenait, vu de lui
         * @param cause  ce qu'AxionEngine en dit : {@code detached} (un geste ou un autre mod), {@code broken} (au-delà de
         *               sa force), {@code misaligned}, {@code magnet_off}, {@code removed} (l'autre extrémité a disparu)
         */
        public Broken(Vessel vessel, BodyLink link, String cause) {
            super(vessel, link);
            this.cause = Objects.requireNonNull(cause, "cause");
        }

        /** {@return pourquoi l'amarrage a cédé, tel qu'AxionEngine le dit} */
        public String cause() {
            return cause;
        }
    }

    /**
     * Un amarrage d'avant est rétabli : corps rechargés, redémarrage. Dit au plus tard {@code vessels.linkWatchTicks}
     * ticks après que le corps est là.
     */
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
