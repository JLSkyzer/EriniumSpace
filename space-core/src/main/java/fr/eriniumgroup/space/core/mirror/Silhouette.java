package fr.eriniumgroup.space.core.mirror;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.TreeSet;

/**
 * La forme grossière d'une région, pour la dessiner de loin. Le premier octet donne la puissance de deux qu'est le côté
 * d'un cube en blocs (2 pour 4 blocs), puis viennent, pour chaque cube occupé, trois entiers de deux octets (poids fort
 * d'abord) : sa position, en cubes, depuis le point donné.
 */
public final class Silhouette {
    /** La plus grosse maille : au-delà, une région ne se coarsit plus. */
    private static final int LARGEST_POWER = 30;

    private Silhouette() {
    }

    /**
     * La maille la plus fine, à partir de {@code finest} blocs de côté, qui tient dans {@code limit} cubes et où chaque
     * bloc se place : la maille double tant qu'il y a trop de cubes ou qu'il en reste hors de portée. Seule une limite
     * trop petite pour toute maille (moins de huit cubes) fait laisser des cubes.
     */
    public static byte[] of(Map<BlockMirror.CellPos, MirrorCell> cells, int fromX, int fromY, int fromZ, int limit,
            int finest) {
        for (int power = 31 - Integer.numberOfLeadingZeros(Math.max(1, finest)); ; power++) {
            TreeSet<Long> cubes = new TreeSet<>();
            boolean outside = false;
            for (Map.Entry<BlockMirror.CellPos, MirrorCell> entry : cells.entrySet()) {
                BlockMirror.CellPos cell = entry.getKey();
                for (int at = 0; at < MirrorCell.VOLUME; at++) {
                    if (entry.getValue().stateAt(at).equals(MirrorCell.AIR)) {
                        continue;
                    }
                    int x = (cell.x() << 4) + (at & 15) - fromX >> power;
                    int y = (cell.y() << 4) + (at >> 8) - fromY >> power;
                    int z = (cell.z() << 4) + (at >> 4 & 15) - fromZ >> power;
                    if (x == (short) x && y == (short) y && z == (short) z) {
                        cubes.add((x & 0xFFFFL) << 32 | (y & 0xFFFFL) << 16 | z & 0xFFFFL);
                    } else {
                        outside = true;
                    }
                }
            }
            if (cubes.size() <= limit && !outside || power >= LARGEST_POWER) {
                int count = Math.min(cubes.size(), limit);
                ByteBuffer result = ByteBuffer.allocate(1 + count * 6).put((byte) power);
                for (long cube : cubes) {
                    if (!result.hasRemaining()) {
                        break;
                    }
                    result.putShort((short) (cube >>> 32)).putShort((short) (cube >>> 16)).putShort((short) cube);
                }
                return result.array();
            }
        }
    }
}
