package fr.eriniumgroup.space.core.asteroids;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.List;
import java.util.Random;

/**
 * Un anneau d'astéroïdes autour d'un astre. Chaque astéroïde se recalcule de la même façon à partir du champ et de
 * son rang : rien n'est stocké tant que personne n'y est allé.
 */
public record AsteroidField(Id id, String name, Id around, double radius, double width, double height, double period,
        int count, int minSize, int maxSize, Id rock, List<Ore> ores) {

    /** Un bloc de minerai et la part des blocs de roche qu'il remplace. */
    public record Ore(Id block, double chance) {
    }

    public AsteroidField {
        require(radius > 0 && radius <= OrbitElements.MAX / 2, "radius must be between 0 and 5e14");
        require(width >= 0 && width < radius * 2, "width must be between 0 and twice the radius");
        require(height >= 0 && height <= radius, "height must be between 0 and the radius");
        require(period >= 1 && period <= OrbitElements.MAX / 8, "period out of range");
        require(count >= 1 && count <= 100_000, "count must be between 1 and 100000");
        require(minSize >= 2 && maxSize >= minSize && maxSize <= 24, "sizes must be between 2 and 24");
        ores = List.copyOf(ores);
    }

    /** Les caractéristiques d'un astéroïde. */
    public record Asteroid(int index, Anchor anchor, int size, long seed) {
    }

    public Asteroid asteroid(int index) {
        if (index < 0 || index >= count) {
            throw new IllegalArgumentException("no asteroid " + index + " in " + id);
        }
        // java.util.Random a un algorithme spécifié : mêmes astéroïdes sur toute machine et après tout redémarrage.
        long seed = id.toString().hashCode() * 0x9E3779B97F4A7C15L + index;
        Random random = new Random(seed);
        double r = radius + (random.nextDouble() - 0.5) * width;
        double inclination = Math.atan((random.nextDouble() - 0.5) * height / r);
        double node = random.nextDouble() * 2 * Math.PI;
        double phase = random.nextDouble() * 2 * Math.PI;
        int size = minSize + random.nextInt(maxSize - minSize + 1);
        OrbitElements orbit = new OrbitElements(r, 0, inclination, node, 0, phase,
                Math.max(1, period * Math.pow(r / radius, 1.5)));
        return new Asteroid(index, new Anchor(around, orbit), size, seed);
    }

    /** La clé de lieu d'un astéroïde, stable d'une partie à l'autre. */
    public String key(int index) {
        return "asteroid:" + id + "#" + index;
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
