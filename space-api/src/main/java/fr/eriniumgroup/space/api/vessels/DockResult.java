package fr.eriniumgroup.space.api.vessels;

/** Ce qu'a donné une demande d'amarrage. */
public enum DockResult {
    /** Les deux véhicules sont amarrés. */
    DOCKED,
    /** L'une des prises n'existe pas. */
    UNKNOWN_SOCKET,
    /** Les deux prises ne vont pas ensemble. */
    INCOMPATIBLE,
    /** L'une des prises tient déjà quelque chose. */
    SOCKET_BUSY,
    /** Trop loin, ou dans un autre monde. */
    UNREACHABLE,
    /** Un mod ou le moteur physique refuse. */
    REFUSED,
    /** L'un des véhicules n'a pas de corps en ce moment. */
    NO_BODY
}
