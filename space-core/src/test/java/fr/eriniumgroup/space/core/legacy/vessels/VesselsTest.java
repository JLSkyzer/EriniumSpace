package fr.eriniumgroup.space.core.legacy.vessels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.legacy.bodies.BodyType;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.legacy.coordinates.SpacePos;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.stations.ParcelAllocator;
import fr.eriniumgroup.space.core.stations.StationRegistry;
import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VesselsTest {
    @TempDir
    Path dir;

    private final Body star = new Body(Id.parse("t:star"), "s", BodyType.STAR, null, null, 1000, 1, 1, 1, null, null,
            0, 0);
    private final Body planet = new Body(Id.parse("t:planet"), "p", BodyType.PLANET, star.id(),
            new OrbitElements(1_000_000, 0, 0, 0, 0, 0, 3600), 500, 1, 10, 1, null, null, 0, 0);
    private final Universe universe = Universe.of(List.of(star, planet)).universe();
    private final Navigation navigation = new Navigation(universe, id -> Optional.empty(), 5000, 30);
    private final Destination home = new Destination.Orbit(planet.id());
    private final Destination sun = new Destination.Orbit(star.id());

    private VesselRegistry open(RecordStore store) {
        ParcelAllocator parcels = new ParcelAllocator(store);
        new StationRegistry(store, parcels);
        return new VesselRegistry(store, parcels);
    }

    @Test
    void aVoyageContinuesAcrossARestartAndArrivesOnTheMovingTarget() throws IOException {
        VesselRegistry registry = open(RecordStore.open(dir));
        UUID owner = UUID.randomUUID();
        Vessel vessel = registry.obtain(owner, "Shuttle", sun);
        assertEquals(vessel, registry.obtain(owner, "Other", home));
        Vessel.Voyage voyage = navigation.plan(navigation.position(vessel, 0).orElseThrow(), home, 0);
        registry.depart(vessel.id(), voyage);
        assertThrows(IllegalArgumentException.class, () -> registry.depart(vessel.id(), voyage));

        assertTrue(voyage.arrival() > 100 && voyage.arrival() < 400, "duration " + voyage.arrival());
        SpacePos there = navigation.anchor(home).orElseThrow().position(universe, voyage.arrival());
        assertTrue(voyage.end().distanceTo(there) < 50, "missed by " + voyage.end().distanceTo(there));

        VesselRegistry reopened = open(RecordStore.open(dir));
        assertEquals(voyage, reopened.ownedBy(owner).orElseThrow().voyage());
        assertTrue(reopened.arrive(voyage.arrival() - 1).isEmpty());
        assertEquals(1, reopened.arrive(voyage.arrival() + 1000).size());
        Vessel arrived = open(RecordStore.open(dir)).get(vessel.id()).orElseThrow();
        assertEquals(home, arrived.at());
        assertTrue(!arrived.travelling());
    }

    @Test
    void theReturnPadIsRemembered() throws IOException {
        UUID player = UUID.randomUUID();
        VesselRegistry.Pad pad = new VesselRegistry.Pad(Id.parse("minecraft:overworld"), 1, -60, 3);
        open(RecordStore.open(dir)).setReturnPad(player, pad);
        assertEquals(Optional.of(pad), open(RecordStore.open(dir)).returnPad(player));
        assertEquals(Optional.empty(), open(RecordStore.open(dir)).returnPad(UUID.randomUUID()));
    }

    @Test
    void positionIsContinuousFromStartToEnd() {
        Vessel.Voyage voyage = new Vessel.Voyage(home, 10, 110, new SpacePos(0, 0, 0), new SpacePos(1000, 0, -1000));
        assertEquals(new SpacePos(0, 0, 0), voyage.position(0));
        assertEquals(new SpacePos(500, 0, -500), voyage.position(60));
        assertEquals(new SpacePos(1000, 0, -1000), voyage.position(1e9));
    }

    @Test
    void stationsAndShuttlesNeverShareAParcel() throws IOException {
        RecordStore store = RecordStore.open(dir);
        ParcelAllocator parcels = new ParcelAllocator(store);
        StationRegistry stations = new StationRegistry(store, parcels);
        VesselRegistry vessels = new VesselRegistry(store, parcels);
        int first = vessels.obtain(UUID.randomUUID(), "a", home).parcel();
        int second = stations.create(UUID.randomUUID(), "base",
                navigation.anchor(home).orElseThrow(), 3).parcel();
        int third = vessels.obtain(UUID.randomUUID(), "b", home).parcel();
        assertEquals(List.of(1, 2, 3), List.of(first, second, third));
        RecordStore again = RecordStore.open(dir);
        ParcelAllocator reloaded = new ParcelAllocator(again);
        new StationRegistry(again, reloaded);
        assertEquals(4, new VesselRegistry(again, reloaded).obtain(UUID.randomUUID(), "c", home).parcel());
    }

    @Test
    void aVanishedStationIsNotADestination() {
        Destination gone = new Destination.Dock(UUID.randomUUID());
        assertTrue(navigation.anchor(gone).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> navigation.plan(SpacePos.ORIGIN, gone, 0));
    }
}
