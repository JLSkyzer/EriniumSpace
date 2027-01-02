package fr.eriniumgroup.space.config;

/** Ce que font les composants d'un véhicule qui nomment une pièce de son corps. */
public enum PartLink {
    /** Ils suivent la santé de cette pièce tant que le véhicule a un corps qui l'a. */
    AUTO,
    /** Ils sont comme les autres : les points du moteur, et eux seuls. */
    OFF
}
