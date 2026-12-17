package fr.eriniumgroup.space.api.bodies;

/** Que faire de ce qui dépend d'un astre qu'on retire. */
public enum RemovalPolicy {
    /** Ne rien retirer tant que quelque chose en dépend : satellites, véhicules, objets, régions. */
    REFUSE,
    /** Rattacher ce qui en dépend à son parent, ou à l'origine du système, à sa place actuelle. */
    REATTACH_TO_PARENT
}
