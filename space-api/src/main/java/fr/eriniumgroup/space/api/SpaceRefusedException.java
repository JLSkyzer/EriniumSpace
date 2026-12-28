package fr.eriniumgroup.space.api;

import fr.eriniumgroup.space.core.Id;
import java.util.Objects;

/** Une demande valide, mais qu'une règle ou un mod refuse. Rien n'a été modifié. */
public class SpaceRefusedException extends RuntimeException {
    /** Un mod a annulé l'événement. */
    public static final Id CANCELLED = new Id("eriniumspace", "cancelled");
    /** Le demandeur n'a pas le droit. */
    public static final Id NOT_ALLOWED = new Id("eriniumspace", "not_allowed");
    /** Une limite configurée est atteinte. */
    public static final Id LIMIT_REACHED = new Id("eriniumspace", "limit_reached");
    /** La place est déjà prise. */
    public static final Id OVERLAP = new Id("eriniumspace", "overlap");
    /** La destination n'existe pas, ou ne s'atteint pas dans l'état actuel. */
    public static final Id UNREACHABLE = new Id("eriniumspace", "unreachable");
    /** La chose est occupée : en route, ou menée par son corps. */
    public static final Id BUSY = new Id("eriniumspace", "busy");
    /** Quelque chose en dépend encore. */
    public static final Id IN_USE = new Id("eriniumspace", "in_use");
    /** La donnée en place vient d'une version plus récente du mod : elle ne sera pas écrasée. */
    public static final Id NEWER_DATA = new Id("eriniumspace", "newer_data");

    /** La demande dépasse une taille permise : une zone ou un plan trop grand, trop d'entités. */
    public static final Id TOO_LARGE = new Id("eriniumspace", "too_large");
    /** Le fichier ou la donnée est abîmé, ou n'est pas ce qu'il devrait être. */
    public static final Id UNREADABLE = new Id("eriniumspace", "unreadable");

    /** Le véhicule est une épave : il faut la réparer d'abord. */
    public static final Id WRECKED = new Id("eriniumspace", "wrecked");

    /** Une condition du type d'événement est fausse. */
    public static final Id CONDITION = new Id("eriniumspace", "condition");

    private static final long serialVersionUID = 1L;

    private final transient Id reason;

    /**
     * Un refus.
     *
     * @param reason  la raison, une des constantes de cette classe ou celle d'un mod
     * @param message l'explication, pour le journal
     */
    public SpaceRefusedException(Id reason, String message) {
        super(message);
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    /** {@return la raison, pour choisir quoi dire au joueur} */
    public Id reason() {
        return reason;
    }
}
