package fr.eriniumgroup.space.config;

/** Pour quels engins en vol le moteur demande que leur course soit chargée devant eux. */
public enum TrajectoryLoading {
    /** Aucun. */
    OFF,
    /** Ceux dont rien ne charge la course : sans joueur au volant, ou qui ne sont pas des véhicules pour AxionEngine. */
    UNDRIVEN,
    /** Tous, conduits compris. */
    ALL
}
