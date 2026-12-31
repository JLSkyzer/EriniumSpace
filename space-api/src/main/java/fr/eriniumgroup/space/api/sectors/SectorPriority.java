package fr.eriniumgroup.space.api.sectors;

/**
 * What goes first when a tick is too short for everything, from the most to the least pressing. What waits climbs one
 * rank every {@code sectors.climbAfterTicks} ticks, so nothing waits for ever.
 */
public enum SectorPriority {
    /** What players see: the sectors around them, and around the craft they are aboard. */
    PLAYERS,
    /** What someone is doing. */
    INTERACTIONS,
    /** What space events need. */
    EVENTS,
    /** What moves by itself. */
    PHYSICS,
    /** What nobody waits for. */
    BACKGROUND
}
