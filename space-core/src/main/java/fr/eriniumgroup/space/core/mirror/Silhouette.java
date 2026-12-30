package fr.eriniumgroup.space.core.mirror;

import java.util.Map;
import java.util.TreeSet;

/**
 * La forme grossière d'une région, pour la dessiner de loin. Le premier octet donne le côté d'un cube en blocs,
 * puis viennent trois octets signés par cube occupé : sa position, en cubes, depuis le point donné.
 */
public final class Silhouette {
    private Silhouette() {
    }

    /**
     * La maille la plus fine (à partir de 4 blocs) qui tient dans {@code limit} cubes et où chaque bloc se place : la
     * maille grandit tant qu'il en reste hors de portée, jusqu'à 64 blocs de côté (8192 blocs de part et d'autre).
     */
    public static byte[] of(Map<BlockMirror.CellPos, MirrorCell> cells, int fromX, int fromY, int fromZ,
            int limit) {
        for (int size = 4; ; size *= 2) {
            TreeSet<Integer> cubes = new TreeSet<>();
            boolean outside = false;
            for (Map.Entry<BlockMirror.CellPos, MirrorCell> entry : cells.entrySet()) {
                BlockMirror.CellPos cell = entry.getKey();
                for (int at = 0; at < MirrorCell.VOLUME; at++) {
                    if (entry.getValue().stateAt(at).equals(MirrorCell.AIR)) {
                        continue;
                    }
                    int x = Math.floorDiv((cell.x() << 4) + (at & 15) - fromX, size);
                    int y = Math.floorDiv((cell.y() << 4) + (at >> 8) - fromY, size);
                    int z = Math.floorDiv((cell.z() << 4) + (at >> 4 & 15) - fromZ, size);
                    if (x >= -128 && x < 128 && y >= -128 && y < 128 && z >= -128 && z < 128) {
                        cubes.add((x & 255) << 16 | (y & 255) << 8 | z & 255);
                    } else {
                        outside = true;
                    }
                }
            }
            if (cubes.size() <= limit && !outside || size >= 64) {
                byte[] result = new byte[1 + Math.min(cubes.size(), limit) * 3];
                result[0] = (byte) size;
                int i = 1;
                for (int cube : cubes) {
                    if (i >= result.length) {
                        break;
                    }
                    result[i++] = (byte) (cube >> 16);
                    result[i++] = (byte) (cube >> 8);
                    result[i++] = (byte) cube;
                }
                return result;
            }
        }
    }
}
