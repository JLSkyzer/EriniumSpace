package fr.eriniumgroup.space.api.event;

import net.minecraftforge.eventbus.api.Event;

/**
 * L'heure de l'univers vient d'être posée par {@code SpaceService.setTime} (ou la commande {@code /space time set} et
 * {@code add}), en avant ou en arrière. Publié sur le fil du serveur, après le changement : un mod qui retient des dates
 * les recale ici.
 */
public class UniverseTimeSetEvent extends Event {

    private final double before;
    private final double after;

    /**
     * Construit par le moteur.
     *
     * @param before l'heure d'avant, en secondes d'univers
     * @param after  la nouvelle
     */
    public UniverseTimeSetEvent(double before, double after) {
        this.before = before;
        this.after = after;
    }

    /** {@return l'heure d'avant} */
    public double before() {
        return before;
    }

    /** {@return la nouvelle heure} */
    public double after() {
        return after;
    }
}
