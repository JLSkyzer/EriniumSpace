package fr.eriniumgroup.space.core.zones;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Records;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ZoneRegistryTest {
    private static final Id BELT = Id.parse("t:belt");
    private static final Id SPHERE = Id.parse("eriniumspace:sphere");
    private static final Ref HOME = Ref.body(Id.parse("t:home"));

    @TempDir
    Path dir;

    private static ZoneRegistry open(Records store) {
        return new ZoneRegistry(store, law -> 0, BELT::equals);
    }

    private static ZoneRecord zone(Id type, Owner owner) {
        return new ZoneRecord(UUID.randomUUID(), type, new Anchor(HOME, new Motion(Motion.FIXED, "{}", 0)), SPHERE,
                "{\"radius\":5.0}", 0, new Blob(3, new byte[] {1, 2}), owner);
    }

    @Test
    void aZoneRoundTripsThroughItsBlob() throws IOException {
        RecordStore store = RecordStore.open(dir);
        ZoneRegistry registry = open(store);
        ZoneRecord owned = registry.add(zone(BELT, Owner.team("red")), -1, -1);
        ZoneRecord free = registry.add(zone(BELT, null), -1, -1);
        ZoneRegistry back = open(RecordStore.open(dir));
        assertEquals(Optional.of(owned), back.get(owned.id()));
        assertEquals(Optional.of(free), back.get(free.id()));
        assertEquals(2, back.all().size());
        assertTrue(back.problems().isEmpty(), back.problems().toString());
        registry.remove(free.id());
        assertEquals(1, open(RecordStore.open(dir)).all().size());
    }

    @Test
    void aMovedZoneKeepsItsId() throws IOException {
        RecordStore store = RecordStore.open(dir);
        ZoneRegistry registry = open(store);
        ZoneRecord made = registry.add(zone(BELT, null), -1, -1);
        long before = registry.revision();
        ZoneRecord moved = made.withAnchor(new Anchor(Ref.level(Id.parse("minecraft:overworld")),
                new Motion(Motion.FIXED, "{\"x\":1.0,\"y\":2.0,\"z\":3.0}", 0)));
        registry.update(moved);
        assertTrue(registry.revision() > before);
        assertEquals(made.id(), moved.id());
        assertEquals(Optional.of(moved), open(RecordStore.open(dir)).get(made.id()));
    }

    @Test
    void anUnknownTypeIsKeptAndFlagged() throws IOException {
        RecordStore store = RecordStore.open(dir);
        ZoneRecord gone = open(store).add(zone(Id.parse("gone:type"), null), -1, -1);
        ZoneRegistry back = open(RecordStore.open(dir));
        assertEquals(Optional.of(gone), back.get(gone.id()));
        assertEquals(1, back.problems().size(), back.problems().toString());
        assertEquals(0, back.unreadable(), "its type is unknown, not its record");
        assertTrue(back.problems().get(0).text().contains("gone:type"), back.problems().get(0).text());
    }

    @Test
    void aNewerFormatIsKeptAndFlagged() throws IOException {
        UUID id = UUID.randomUUID();
        Key key = new Key("zones", id.toString().substring(0, 1), id.toString());
        byte[] newer = Wire.bytes(out -> out.writeInt(99));
        RecordStore.open(dir).commit(new Transaction().put(key, newer));
        RecordStore store = RecordStore.open(dir);
        ZoneRegistry registry = open(store);
        assertEquals(1, registry.problems().size(), registry.problems().toString());
        assertEquals(1, registry.unreadable());
        assertTrue(registry.all().isEmpty());
        registry.add(zone(BELT, null), -1, -1);
        assertArrayEquals(newer, RecordStore.open(dir).get(key).orElseThrow(), "what a newer engine wrote was touched");
    }

    @Test
    void theLimitsCountOwnedZonesAndAllOfThem() throws IOException {
        ZoneRegistry registry = open(RecordStore.open(dir));
        Owner red = Owner.team("red");
        registry.add(zone(BELT, red), 1, -1);
        assertEquals(Refused.Reason.LIMIT_REACHED,
                assertThrows(Refused.class, () -> registry.add(zone(BELT, red), 1, -1)).reason());
        registry.add(zone(BELT, Owner.team("blue")), 1, 3);
        registry.add(zone(BELT, null), 1, 3);
        assertEquals(Refused.Reason.LIMIT_REACHED,
                assertThrows(Refused.class, () -> registry.add(zone(BELT, null), -1, 3)).reason());
        assertEquals(3, registry.all().size());
    }

    @Test
    void aRolledBackBatchRestoresTheRegistry() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        ZoneRegistry registry = open(store);
        ZoneRecord removed = registry.add(zone(BELT, null), -1, -1);
        ZoneRecord moved = registry.add(zone(BELT, null), -1, -1);
        ZoneRecord made = zone(BELT, null);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.add(made, -1, -1);
            registry.remove(removed.id());
            registry.update(moved.withData(new Blob(1, new byte[] {9})));
            throw new IllegalStateException("not paid");
        }));

        assertEquals(Optional.of(removed), registry.get(removed.id()));
        assertEquals(Optional.of(moved), registry.get(moved.id()));
        assertEquals(Optional.empty(), registry.get(made.id()), "the zone created in the batch is still there");
        assertEquals(2, registry.all().size());
    }
}
