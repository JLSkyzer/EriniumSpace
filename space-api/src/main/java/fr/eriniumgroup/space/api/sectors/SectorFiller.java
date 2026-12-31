package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import net.minecraft.server.MinecraftServer;

/**
 * What a mod puts in space where someone comes for the first time: asteroids, wrecks, anything made of free objects.
 * Declared with {@code RegisterSpaceEvent.sectorFiller}.
 *
 * <p>Each filler fills a sector once. The mark is kept with the world, for each filler on its own: a mod added later fills
 * in its turn the sectors that others filled before it. The nearest sectors go first, {@code sectors.fillPerTick} per tick
 * at most and within {@code sectors.nanosPerTick}; one that nobody is near any more is left for the next time. Even with
 * both at 0, no more than about 65,536 sectors are asked about in one tick: the rest goes on at the next.
 *
 * <p><b>All or nothing.</b> If {@link #fill} throws, everything it wrote through the engine is undone, the sector stays
 * {@link SectorState#KNOWN} for this filler, and it is called again the next time someone comes. The error is logged once
 * a minute at most.
 */
public interface SectorFiller {

    /** {@return its identifier; it marks the sectors in the save, so it must not change} */
    Id id();

    /**
     * {@return whether it wants this sector} Asked often, for every sector around everyone who moves: answer quickly,
     * without changing anything. A {@code false} is not kept. Two frames may cover the same place, where the reach of a body
     * ends: choose by the frame, or by {@link SectorService#dominates}, so as not to fill it twice.
     *
     * @param sector the sector; most often its frame says enough
     * @param server the server
     */
    boolean fills(SectorKey sector, MinecraftServer server);

    /**
     * Fills a sector.
     *
     * <p>Only what is made by {@link SectorContext#spawn} belongs to the sector. Anything else made here (a vessel, a zone)
     * stays when the sector is taken back, and is made a second time when someone returns: look for the first one before, or
     * refuse in {@link #mayReclaim}.
     *
     * @param context the sector, and how to put things in it
     */
    void fill(SectorContext context);

    /**
     * {@return whether what it put there may be taken back} Asked when {@code sectors.reclaimUntouchedHours} have passed
     * since the last activity, only if nobody touched anything and nothing holds on to it; asked again at the next search,
     * every {@code sectors.reclaimCheckSeconds}, if the sector stays. Every mod is then asked once for the whole sector
     * ({@link SectorReclaimEvent}). The next time someone comes, {@link #fill} is called again.
     *
     * @param sector the sector
     */
    default boolean mayReclaim(SectorView sector) {
        return true;
    }
}
