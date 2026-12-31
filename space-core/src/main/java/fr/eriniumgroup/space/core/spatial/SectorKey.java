package fr.eriniumgroup.space.core.spatial;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Objects;

/**
 * One cube of the grid that a body or a system carries with it. The grid follows its frame when it moves and turns, so a
 * thing that stays still around a body stays in the same sector.
 *
 * <p>The edge of the cubes is not in the key: it is the same for a whole world ({@code objects.sectorSize}).
 *
 * @param frame what carries the grid
 * @param x     which cube along x: 0 goes from the centre of the frame to one edge further
 * @param y     which cube along y
 * @param z     which cube along z
 */
public record SectorKey(Ref frame, long x, long y, long z) {

    /**
     * Refuses a missing frame.
     *
     * @param frame what carries the grid
     * @param x     which cube along x
     * @param y     which cube along y
     * @param z     which cube along z
     */
    public SectorKey {
        Objects.requireNonNull(frame, "frame");
    }

    /**
     * {@return the sector of a place}
     *
     * @param frame what carries the grid
     * @param local the place seen from this frame, in metres and in its own axes
     * @param size  the edge of a cube, in metres
     * @throws IllegalArgumentException if the place is not finite or if the size is not positive
     */
    public static SectorKey of(Ref frame, Vec3d local, int size) {
        if (size <= 0) {
            throw new IllegalArgumentException("a sector needs a positive size, not " + size);
        }
        if (!Double.isFinite(local.x()) || !Double.isFinite(local.y()) || !Double.isFinite(local.z())) {
            throw new IllegalArgumentException("not a place: " + local);
        }
        return new SectorKey(frame, (long) Math.floor(local.x() / size), (long) Math.floor(local.y() / size),
                (long) Math.floor(local.z() / size));
    }

    /**
     * {@return the middle of this sector, seen from its frame, in metres and in its own axes}
     *
     * @param size the edge of a cube, in metres
     */
    public Vec3d centre(int size) {
        return new Vec3d((x + 0.5) * size, (y + 0.5) * size, (z + 0.5) * size);
    }
}
