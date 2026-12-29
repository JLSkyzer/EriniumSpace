package fr.eriniumgroup.space.api.zones;

/** Qui est dans une zone. */
public enum SubjectKind {
    /** Un joueur ; son identifiant est son UUID. */
    PLAYER,
    /** Un véhicule ; son identifiant est celui du véhicule. */
    VESSEL,
    /**
     * Une autre entité, que seul un mod qui le demande fait suivre ({@link ZoneType#tracksEntities}) ou exposer
     * ({@code RegisterSpaceEvent.exposedEntities}) ; son identifiant est son UUID.
     */
    ENTITY
}
