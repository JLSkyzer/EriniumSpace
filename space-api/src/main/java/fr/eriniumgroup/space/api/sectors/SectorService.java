package fr.eriniumgroup.space.api.sectors;

import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.Collection;

/**
 * The sectors of space: cubes of {@code objects.sectorSize} metres, in a grid that every body and every system carries
 * with it, turning with it. Server thread only.
 *
 * <p><b>Who wakes a sector.</b> Each player, and each craft with a player aboard, up to {@code sectors.activeRadius}
 * metres; and the holds of mods ({@link #hold}). Someone stands in one sector, that of {@link #at}: around it, the sectors
 * of the same frame in range are active. Sectors of another frame are too, once known (filled, or held): those of a moon passing
 * by wake up, looked for every 10 ticks, but nothing new is made there before the moon dominates. In range is measured from the
 * centre of one sector to the centre of another.
 *
 * <p><b>What it changes.</b> A sector is filled by the {@link SectorFiller}s of mods the first time it wakes. What is in a
 * sector exists whether it is active or not, and leaving never removes anything. A mod that only wants to work near people
 * asks here, or listens to {@link SectorStateEvent}.
 *
 * <p><b>It costs nothing until it is used.</b> Without any filler, filled sector or hold, nothing is watched or written.
 */
public interface SectorService {

    /**
     * {@return the edge of a sector, in metres} The setting {@code objects.sectorSize}, but a world keeps the size it had when
     * its first sector was filled.
     */
    int size();

    /**
     * {@return the sector of a place now} In the frame of the body that dominates there, or of the system if none does.
     *
     * @param at the place
     */
    SectorKey at(SpacePos at);

    /**
     * {@return whether the frame of this sector dominates at its middle} Where the reach of a body ends, a sector of its grid
     * and one of the system's may cover the same place. A {@link SectorFiller} that only wants those whose frame dominates
     * does not make a place twice, but for the cubes that cross that edge.
     *
     * @param sector the sector; false if its frame has no place now
     */
    boolean dominates(SectorKey sector);

    /**
     * {@return what is known of a sector now}
     *
     * @param sector the sector; any will do, even one where nobody ever went
     */
    SectorView view(SectorKey sector);

    /**
     * {@return the active sectors that were filled, and those where someone or a hold stands} The empty ones around them,
     * of which there may be thousands, are not listed: {@link #view} tells.
     */
    Collection<SectorView> active();

    /**
     * Keeps the sectors around a thing active, and has them filled, as if someone were there. Around a body or a system, they
     * are those of its own grid; around anything else, those of the body that dominates where it is.
     *
     * @param around   what to follow: a body, a system, a vessel, an object, a region or a zone in space
     * @param radius   how far in metres, without any limit; zero for the only sector where it stands
     * @param priority the rank at which these sectors are filled
     * @return what lets go of them
     * @throws IllegalArgumentException if this thing does not exist or is a world, or if the radius is negative or not
     *                                  finite
     */
    SectorHold hold(Ref around, double radius, SectorPriority priority);
}
