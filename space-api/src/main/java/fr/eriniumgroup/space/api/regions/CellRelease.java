package fr.eriniumgroup.space.api.regions;

/** Ce que deviennent les parcelles d'une région qui disparaît. */
public enum CellRelease {
    /** Vidées, quelques chunks par tick, puis redonnées à qui les demande. Le comportement par défaut. */
    ERASE,
    /** Rendues telles quelles : leurs blocs restent, la prochaine région qui les prend les trouve. */
    KEEP,
    /**
     * Gardées : ni vidées ni redonnées, jusqu'à ce qu'un mod les reprenne ({@code RegionRequest.inReserved}) ou les
     * libère ({@code RegionService.freeReserved}).
     */
    RESERVE
}
