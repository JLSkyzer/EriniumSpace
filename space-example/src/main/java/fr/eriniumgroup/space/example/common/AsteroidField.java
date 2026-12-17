package fr.eriniumgroup.space.example.common;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import java.util.List;
import java.util.Random;

/**
 * Un anneau d'astéroïdes autour de l'astre qui le porte en composant. Chaque astéroïde se recalcule de la même façon
 * à partir de l'astre et de son rang : rien n'est stocké tant que personne n'y est allé.
 */
public record AsteroidField(String name, double radius, double width, double height, double period, int count,
        int minSize, int maxSize, Id rock, List<Ore> ores) {

    private static final Codec<Id> ID = Codec.STRING.xmap(Id::parse, Id::toString);

    /** Un bloc de minerai et la part des blocs de roche qu'il remplace. */
    public record Ore(Id block, double chance) {
        private static final Codec<Ore> CODEC = RecordCodecBuilder.create(it -> it.group(
                ID.fieldOf("block").forGetter(Ore::block),
                Codec.DOUBLE.fieldOf("chance").forGetter(Ore::chance)
        ).apply(it, Ore::new));
    }

    public static final ComponentKey<AsteroidField> KEY = new ComponentKey<>(new Id(EriniumSpaceExample.ID, "asteroid_field"),
            RecordCodecBuilder.create(it -> it.group(
                    Codec.STRING.fieldOf("name").forGetter(AsteroidField::name),
                    Codec.DOUBLE.fieldOf("radius").forGetter(AsteroidField::radius),
                    Codec.DOUBLE.fieldOf("width").forGetter(AsteroidField::width),
                    Codec.DOUBLE.fieldOf("height").forGetter(AsteroidField::height),
                    Codec.DOUBLE.fieldOf("period").forGetter(AsteroidField::period),
                    Codec.INT.fieldOf("count").forGetter(AsteroidField::count),
                    Codec.INT.fieldOf("min_size").forGetter(AsteroidField::minSize),
                    Codec.INT.fieldOf("max_size").forGetter(AsteroidField::maxSize),
                    ID.fieldOf("rock").forGetter(AsteroidField::rock),
                    Ore.CODEC.listOf().optionalFieldOf("ores", List.of()).forGetter(AsteroidField::ores)
            ).apply(it, AsteroidField::new)));

    public AsteroidField {
        require(radius > 0 && radius <= OrbitElements.MAX / 2, "radius must be between 0 and 5e14");
        require(width >= 0 && width < radius * 2, "width must be between 0 and twice the radius");
        require(height >= 0 && height <= radius, "height must be between 0 and the radius");
        require(period >= 1 && period <= OrbitElements.MAX / 8, "period out of range");
        require(count >= 1 && count <= 100_000, "count must be between 1 and 100000");
        require(minSize >= 2 && maxSize >= minSize && maxSize <= 24, "sizes must be between 2 and 24");
        ores = List.copyOf(ores);
    }

    /** Les caractéristiques d'un astéroïde, en orbite autour de l'astre du champ. */
    public record Asteroid(int index, OrbitElements orbit, int size, long seed) {
    }

    /** @param around l'astre qui porte ce champ */
    public Asteroid asteroid(Id around, int index) {
        if (index < 0 || index >= count) {
            throw new IllegalArgumentException("no asteroid " + index + " around " + around);
        }
        // java.util.Random a un algorithme spécifié : mêmes astéroïdes sur toute machine et après tout redémarrage.
        long seed = around.toString().hashCode() * 0x9E3779B97F4A7C15L + index;
        Random random = new Random(seed);
        double r = radius + (random.nextDouble() - 0.5) * width;
        double inclination = Math.atan((random.nextDouble() - 0.5) * height / r);
        double node = random.nextDouble() * 2 * Math.PI;
        double phase = random.nextDouble() * 2 * Math.PI;
        int size = minSize + random.nextInt(maxSize - minSize + 1);
        return new Asteroid(index, new OrbitElements(r, 0, inclination, node, 0, phase,
                Math.max(1, period * Math.pow(r / radius, 1.5))), size, seed);
    }

    /** Le champ que porte cet astre, s'il en a un. */
    public static java.util.Optional<AsteroidField> of(Body body) {
        return KEY.read(body);
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new IllegalArgumentException(message);
        }
    }
}
