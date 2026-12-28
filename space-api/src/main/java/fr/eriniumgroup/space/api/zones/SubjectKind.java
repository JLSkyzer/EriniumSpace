package fr.eriniumgroup.space.api.zones;

/** Qui est dans une zone. */
public enum SubjectKind {
    /** Un joueur ; son identifiant est son UUID. */
    PLAYER,
    /** Un véhicule ; son identifiant est celui du véhicule. */
    VESSEL
}
