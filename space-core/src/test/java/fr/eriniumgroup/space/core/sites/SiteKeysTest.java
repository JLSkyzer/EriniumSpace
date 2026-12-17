package fr.eriniumgroup.space.core.sites;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.legacy.bodies.Anchor;
import fr.eriniumgroup.space.core.events.BuiltinEvents;
import fr.eriniumgroup.space.core.events.EventManager;
import fr.eriniumgroup.space.core.events.SpaceEvent;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.legacy.vessels.VesselRegistry;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.util.Optional;
import java.util.HashMap;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SiteKeysTest {
    @TempDir
    Path dir;

    private static final String BELT = """
            { "format": 1, "name": "Belt", "around": "test:sun", "radius": 100000, "width": 5000, "height": 1000,
              "period": 9000, "count": 40, "min_size": 4, "max_size": 9, "rock": "minecraft:tuff",
              "ores": [ { "block": "minecraft:iron_ore", "chance": 0.05 } ] }""";

    private static List<AsteroidField> fields() {
        return DefinitionLoader.loadFields(Map.of(Id.parse("test:belt"), BELT)).items();
    }

    @Test
    void fieldsAndZonesAreReadAndBadOnesExplained() {
        assertEquals(1, fields().size());
        assertEquals(0.05, fields().get(0).ores().get(0).chance());
        DefinitionLoader.Loaded<?> broken = DefinitionLoader.loadFields(
                Map.of(Id.parse("test:belt"), BELT.replace("\"count\": 40", "\"count\": 1.5")));
        assertTrue(broken.items().isEmpty());
        assertTrue(broken.problems().get(0).contains("count"), broken.problems().toString());
        assertEquals(1, DefinitionLoader.loadZones(Map.of(Id.parse("test:z"),
                "{\"format\":1,\"name\":\"Z\",\"around\":\"test:sun\",\"radius\":10,\"warning\":\"!\"}"))
                .items().size());
    }

    @Test
    void anAsteroidKeyLeadsToItsOrbit() throws IOException {
        RecordStore store = RecordStore.open(dir);
        Map<String, Site> sites = new HashMap<>();
        EventManager events = new EventManager(store, 1);
        AsteroidField field = fields().get(0);
        assertEquals(field.asteroid(3).anchor(),
                SiteKeys.anchor(field.key(3), k -> Optional.ofNullable(sites.get(k)), fields(), events, 0).orElseThrow());
        assertTrue(SiteKeys.anchor("asteroid:test:belt#40", k -> Optional.ofNullable(sites.get(k)), fields(), events, 0).isEmpty());
        assertTrue(SiteKeys.anchor("asteroid:test:none#1", k -> Optional.ofNullable(sites.get(k)), fields(), events, 0).isEmpty());
        assertTrue(SiteKeys.anchor("nonsense", k -> Optional.ofNullable(sites.get(k)), fields(), events, 0).isEmpty());
    }

    @Test
    void aWreckExistsWhileItsEventLastsOrOnceVisited() throws IOException {
        RecordStore store = RecordStore.open(dir);
        Map<String, Site> sites = new HashMap<>();
        EventManager events = new EventManager(store, 1);
        Anchor where = fields().get(0).asteroid(0).anchor();
        SpaceEvent wreck = new SpaceEvent(UUID.randomUUID(), BuiltinEvents.WRECK, 10, 20, where);
        events.schedule(wreck);
        String key = SiteKeys.wreck(wreck.id());
        assertTrue(SiteKeys.anchor(key, k -> Optional.ofNullable(sites.get(k)), fields(), events, 5).isEmpty());
        assertEquals(where, SiteKeys.anchor(key, k -> Optional.ofNullable(sites.get(k)), fields(), events, 15).orElseThrow());
        assertTrue(SiteKeys.anchor(key, k -> Optional.ofNullable(sites.get(k)), fields(), events, 25).isEmpty());
        sites.put(key, new Site(key, "Wreck", where, 1, 15, 115, null));
        assertEquals(where, SiteKeys.anchor(key, k -> Optional.ofNullable(sites.get(k)), fields(), events, 25).orElseThrow());
    }

    @Test
    void aShuttleCanStayAtASite() throws IOException {
        RecordStore store = RecordStore.open(dir);
        VesselRegistry vessels = new VesselRegistry(store, new ParcelAllocator(store));
        UUID owner = UUID.randomUUID();
        vessels.obtain(owner, "v", new Destination.Site("asteroid:test:belt#3"));
        RecordStore reopened = RecordStore.open(dir);
        assertEquals(new Destination.Site("asteroid:test:belt#3"),
                new VesselRegistry(reopened, new ParcelAllocator(reopened)).ownedBy(owner).orElseThrow().at());
    }
}
