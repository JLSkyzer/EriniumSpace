package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.AsteroidShape;
import fr.eriniumgroup.space.example.common.SiteKey;
import java.util.List;
import org.junit.jupiter.api.Test;

class AsteroidsTest {
    private static final Id SUN = Id.parse("test:sun");
    private static final Id ROCK = Id.parse("minecraft:tuff");
    private static final Id ORE = Id.parse("minecraft:iron_ore");

    private static AsteroidField field() {
        return new AsteroidField("Belt", 1_000_000, 100_000, 20_000, 40_000, 500, 4, 10, ROCK,
                List.of(new AsteroidField.Ore(ORE, 0.1)));
    }

    @Test
    void anAsteroidIsAlwaysTheSame() {
        assertEquals(field().asteroid(SUN, 17), field().asteroid(SUN, 17));
        assertNotEquals(field().asteroid(SUN, 17).orbit(), field().asteroid(SUN, 18).orbit());
        assertEquals("asteroid:test:sun#17", SiteKey.asteroid(SUN, 17));
        assertThrows(IllegalArgumentException.class, () -> field().asteroid(SUN, 500));
    }

    @Test
    void asteroidsStayInTheirRing() {
        for (int i = 0; i < 500; i++) {
            AsteroidField.Asteroid asteroid = field().asteroid(SUN, i);
            double radius = asteroid.orbit().semiMajorAxis();
            assertTrue(radius >= 950_000 && radius <= 1_050_000, "radius " + radius);
            assertTrue(Math.abs(asteroid.orbit().inclination()) < 0.02);
            assertTrue(asteroid.size() >= 4 && asteroid.size() <= 10);
        }
    }

    @Test
    void theShapeIsDeterministicSolidAtTheCentreAndBounded() {
        List<AsteroidShape.Block> blocks = AsteroidShape.of(42, 8, ROCK, field().ores());
        assertEquals(blocks, AsteroidShape.of(42, 8, ROCK, field().ores()));
        for (int y = 0; y <= 4; y++) {
            int height = y;
            assertTrue(blocks.stream().anyMatch(b -> b.x() == 0 && b.y() == height && b.z() == 0),
                    "hole above the centre at " + y);
        }
        assertTrue(blocks.stream().allMatch(b -> Math.abs(b.x()) <= 11 && Math.abs(b.y()) <= 11
                && Math.abs(b.z()) <= 11));
        double ores = blocks.stream().filter(b -> b.id().equals(ORE)).count() / (double) blocks.size();
        assertTrue(ores > 0.07 && ores < 0.13, "ore share " + ores);
    }

    @Test
    void impossibleFieldsAreRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> new AsteroidField("Belt", 1000, 4000, 0, 100, 10, 4, 10, ROCK, List.of()));
    }
}
