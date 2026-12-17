package fr.eriniumgroup.space.core.asteroids;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.List;
import org.junit.jupiter.api.Test;

class AsteroidsTest {
    private static final Id ROCK = Id.parse("minecraft:tuff");
    private static final Id ORE = Id.parse("minecraft:iron_ore");

    private static AsteroidField field() {
        return new AsteroidField(Id.parse("test:belt"), "Belt", Id.parse("test:sun"), 1_000_000, 100_000, 20_000,
                40_000, 500, 4, 10, ROCK, List.of(new AsteroidField.Ore(ORE, 0.1)));
    }

    @Test
    void anAsteroidIsAlwaysTheSame() {
        assertEquals(field().asteroid(17), field().asteroid(17));
        assertNotEquals(field().asteroid(17).anchor(), field().asteroid(18).anchor());
        assertEquals("asteroid:test:belt#17", field().key(17));
        assertThrows(IllegalArgumentException.class, () -> field().asteroid(500));
    }

    @Test
    void asteroidsStayInTheirRing() {
        for (int i = 0; i < 500; i++) {
            AsteroidField.Asteroid asteroid = field().asteroid(i);
            double radius = asteroid.anchor().orbit().semiMajorAxis();
            assertTrue(radius >= 950_000 && radius <= 1_050_000, "radius " + radius);
            assertTrue(Math.abs(asteroid.anchor().orbit().inclination()) < 0.02);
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
        assertThrows(IllegalArgumentException.class, () -> new AsteroidField(Id.parse("test:belt"), "Belt",
                Id.parse("test:sun"), 1000, 4000, 0, 100, 10, 4, 10, ROCK, List.of()));
    }
}
