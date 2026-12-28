package fr.eriniumgroup.space.api.spaceevents;

/** Pourquoi un événement en cours s'est terminé. */
public enum EndReason {
    /** Sa durée est écoulée. */
    EXPIRED,
    /** Un mod ou une commande l'a arrêté. */
    STOPPED,
    /** Une de ses conditions de durée ({@link SpaceEventType#whileConditions}) est devenue fausse. */
    CONDITION,
    /** Son {@link SpaceEventType#onTick} a levé. */
    ERROR
}
