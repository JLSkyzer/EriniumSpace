package fr.eriniumgroup.space.core.sectors;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;

/** Un cube de l'espace, dans le repère d'un astre. */
public record SectorPos(Id frame, int x, int y, int z) {

    public static SectorPos of(Id frame, Vec3d local, int size) {
        return new SectorPos(frame, index(local.x(), size), index(local.y(), size), index(local.z(), size));
    }

    private static int index(double value, int size) {
        double index = Math.floor(value / size);
        if (!(index >= Integer.MIN_VALUE && index <= Integer.MAX_VALUE)) {
            throw new IllegalArgumentException("position outside the sector grid: " + value);
        }
        return (int) index;
    }
}
