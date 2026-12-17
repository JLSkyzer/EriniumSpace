package fr.eriniumgroup.space.core.asteroids;

import fr.eriniumgroup.space.core.Id;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Les blocs d'un astéroïde : une sphère bosselée, semée de minerais, toujours la même pour une graine. */
public final class AsteroidShape {
    private static final int BUMPS = 7;

    private AsteroidShape() {
    }

    /** Un bloc, en coordonnées relatives au centre de l'astéroïde. */
    public record Block(int x, int y, int z, Id id) {
    }

    public static List<Block> of(long seed, int size, Id rock, List<AsteroidField.Ore> ores) {
        Random random = new Random(seed ^ 0x5DEECE66DL);
        double[][] bumps = new double[BUMPS][4];
        for (double[] bump : bumps) {
            double z = random.nextDouble() * 2 - 1;
            double angle = random.nextDouble() * 2 * Math.PI;
            double flat = Math.sqrt(1 - z * z);
            bump[0] = flat * Math.cos(angle);
            bump[1] = flat * Math.sin(angle);
            bump[2] = z;
            bump[3] = random.nextDouble() * 0.3 - 0.12;
        }
        List<Block> blocks = new ArrayList<>();
        int reach = (int) Math.ceil(size * 1.3);
        for (int x = -reach; x <= reach; x++) {
            for (int y = -reach; y <= reach; y++) {
                for (int z = -reach; z <= reach; z++) {
                    if (inside(bumps, size, x, y, z)) {
                        blocks.add(new Block(x, y, z, material(random, rock, ores)));
                    }
                }
            }
        }
        return blocks;
    }

    private static boolean inside(double[][] bumps, int size, int x, int y, int z) {
        double length = Math.sqrt((double) x * x + (double) y * y + (double) z * z);
        if (length == 0) {
            return true;
        }
        double radius = 0.9;
        for (double[] bump : bumps) {
            double facing = (x * bump[0] + y * bump[1] + z * bump[2]) / length;
            if (facing > 0) {
                radius += bump[3] * facing * facing;
            }
        }
        return length <= size * Math.max(0.6, Math.min(1.3, radius));
    }

    private static Id material(Random random, Id rock, List<AsteroidField.Ore> ores) {
        double roll = random.nextDouble();
        for (AsteroidField.Ore ore : ores) {
            roll -= ore.chance();
            if (roll < 0) {
                return ore.block();
            }
        }
        return rock;
    }
}
