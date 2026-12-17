package fr.eriniumgroup.space.core.stations;

import java.util.Map;
import java.util.TreeSet;

/**
 * La forme grossière d'une station, pour la dessiner de loin. Le premier octet donne le côté d'un cube en blocs,
 * puis viennent trois octets signés par cube occupé : sa position, en cubes, depuis le quai.
 */
public final class Silhouette {
    private Silhouette() {
    }

    /** La maille la plus fine (à partir de 4 blocs) qui tient dans {@code limit} cubes. */
    public static byte[] of(Map<StationMirror.CellPos, MirrorCell> cells, int dockX, int dockY, int dockZ,
            int limit) {
        for (int size = 4; ; size *= 2) {
            TreeSet<Integer> cubes = new TreeSet<>();
            for (Map.Entry<StationMirror.CellPos, MirrorCell> entry : cells.entrySet()) {
                StationMirror.CellPos cell = entry.getKey();
                for (int at = 0; at < MirrorCell.VOLUME; at++) {
                    if (entry.getValue().stateAt(at).equals(MirrorCell.AIR)) {
                        continue;
                    }
                    int x = Math.floorDiv((cell.x() << 4) + (at & 15) - dockX, size);
                    int y = Math.floorDiv((cell.y() << 4) + (at >> 8) - dockY, size);
                    int z = Math.floorDiv((cell.z() << 4) + (at >> 4 & 15) - dockZ, size);
                    if (x >= -128 && x < 128 && y >= -128 && y < 128 && z >= -128 && z < 128) {
                        cubes.add((x & 255) << 16 | (y & 255) << 8 | z & 255);
                    }
                }
            }
            if (cubes.size() <= limit || size >= 64) {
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
