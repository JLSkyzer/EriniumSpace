package fr.eriniumgroup.space.api.sectors;

/** Where a sector is in its life. Only {@link #ACTIVE} means that someone is near. */
public enum SectorState {
    /** Nobody is near, and nothing was ever put there: the engine keeps nothing about it. */
    ABSENT,
    /** Someone is near and a {@link SectorFiller} wants it, but has not filled it: its turn is to come, or it failed. */
    KNOWN,
    /** It was filled, and nothing of what was put there is left, or nothing was put there. Nobody has come since. */
    GENERATED,
    /** It was filled, and its content is in memory. Nobody has come since the server started. */
    LOADED,
    /** Someone is near, or a {@link SectorHold} keeps it awake; or they left less than {@code sectors.idleSeconds} ago. */
    ACTIVE,
    /** It was active since the server started, and is no longer. Its content stays where it is. */
    IDLE,
    /** Its content was taken back; the files on the disk still hold it until the next write. */
    TO_COMPACT,
    /**
     * Idle and untouched for {@code sectors.reclaimUntouchedHours}: its content will be taken back if nothing holds on to
     * it and if every mod agrees ({@link SectorReclaimEvent}).
     */
    REMOVABLE
}
