package fr.eriniumgroup.space.example;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Looks;
import fr.eriniumgroup.space.example.common.SiteKey;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SiteKeysTest {
    private static final Id SUN = Id.parse("test:sun");

    private static final String BELT = """
            { "name": "Belt", "radius": 100000, "width": 5000, "height": 1000, "period": 9000, "count": 40,
              "min_size": 4, "max_size": 9, "rock": "minecraft:tuff",
              "ores": [ { "block": "minecraft:iron_ore", "chance": 0.05 } ] }""";

    private static Body sun(Id component, String json) {
        return Body.builder(SUN).type(Body.STAR).radius(10).component(component, json).build();
    }

    @Test
    void fieldsAndZonesAreReadAndBadOnesExplained() {
        AsteroidField field = AsteroidField.of(sun(AsteroidField.KEY.id(), BELT)).orElseThrow();
        assertEquals(0.05, field.ores().get(0).chance());
        Body broken = sun(AsteroidField.KEY.id(), BELT.replace("\"count\": 40", "\"count\": 0"));
        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> AsteroidField.of(broken));
        assertTrue(refusal.getMessage().contains("count"), refusal.getMessage());
        assertEquals(10, Looks.RADIATION.read(sun(Looks.RADIATION.id(), "{\"radius\":10}")).orElseThrow().radius());
    }

    @Test
    void anAsteroidKeyLeadsToItsOrbit() {
        AsteroidField field = AsteroidField.of(sun(AsteroidField.KEY.id(), BELT)).orElseThrow();
        SiteKey key = new SiteKey(SiteKey.asteroid(SUN, 3), SUN, field.asteroid(SUN, 3).orbit());
        SiteKey read = SiteKey.read(key.write()).orElseThrow();
        assertEquals(key, read);
        assertEquals(Ref.body(SUN), read.anchor().around());
        assertEquals(3, SiteKey.index(read.name(), SUN).orElseThrow());
        assertTrue(SiteKey.index(read.name(), Id.parse("test:none")).isEmpty());
        assertTrue(SiteKey.read("nonsense").isEmpty());
        assertTrue(SiteKey.read("a|test:sun|1,2,3").isEmpty());
    }

    @Test
    void aWreckKeyKeepsItsOrbit() {
        AsteroidField field = AsteroidField.of(sun(AsteroidField.KEY.id(), BELT)).orElseThrow();
        String name = SiteKey.wreck(UUID.randomUUID());
        assertTrue(SiteKey.isWreck(name));
        SiteKey key = new SiteKey(name, SUN, field.asteroid(SUN, 0).orbit());
        assertEquals(key.anchor(), SiteKey.read(key.write()).orElseThrow().anchor());
    }
}
