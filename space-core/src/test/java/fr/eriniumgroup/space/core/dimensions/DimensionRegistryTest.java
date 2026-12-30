package fr.eriniumgroup.space.core.dimensions;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DimensionRegistryTest {
    private static final Id MADE = Id.parse("t:made");
    private static final Id PACK = Id.parse("t:pack");
    private static final Id GONE = Id.parse("t:gone");

    @TempDir
    Path dir;

    private static DimensionRecord made() {
        return new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, -9_000_000_000L, new byte[] {1, 2, 3, 4},
                new Law(Id.parse("t:clock"), 3, new byte[] {9, 8}), new Law(Id.parse("t:rain"), 1, new byte[0]),
                new byte[] {7, 7, 7}, "", 1234.5);
    }

    private static DimensionRecord pack() {
        return new DimensionRecord(PACK, Origin.DATAPACK, Phase.LOADED, 42, new byte[0], null, null, new byte[0], "",
                0);
    }

    private static Set<Id> keys(DimensionRegistry registry) {
        return registry.all().stream().map(DimensionRecord::key).collect(Collectors.toSet());
    }

    @Test
    void everyFieldComesBackAfterARestart() throws IOException {
        DimensionRegistry registry = new DimensionRegistry(RecordStore.open(dir));
        registry.put(made());
        registry.put(pack());

        DimensionRegistry reopened = new DimensionRegistry(RecordStore.open(dir));
        assertEquals(made(), reopened.get(MADE).orElseThrow());
        assertEquals(pack(), reopened.get(PACK).orElseThrow());
        assertEquals(Set.of(MADE, PACK), keys(reopened));
        assertEquals(List.of(), reopened.problems());

        DimensionRecord back = reopened.get(MADE).orElseThrow();
        assertEquals(Origin.CREATED, back.origin());
        assertEquals(Phase.LOADED, back.phase());
        assertEquals(-9_000_000_000L, back.seed());
        assertArrayEquals(new byte[] {1, 2, 3, 4}, back.stem());
        assertEquals(Id.parse("t:clock"), back.clock().id());
        assertEquals(3, back.clock().version());
        assertArrayEquals(new byte[] {9, 8}, back.clock().params());
        assertEquals(Id.parse("t:rain"), back.weather().id());
        assertArrayEquals(new byte[] {7, 7, 7}, back.levelData());
        assertEquals("", back.aside());
        assertEquals(1234.5, back.createdAt());
        assertNull(reopened.get(PACK).orElseThrow().clock());
        assertNull(reopened.get(PACK).orElseThrow().weather());
    }

    @Test
    void aRemovedWorldKeepsTheFolderSetAside() throws IOException {
        DimensionRegistry registry = new DimensionRegistry(RecordStore.open(dir));
        registry.put(made().withPhase(Phase.REMOVED).withAside("t_made.removed.20261224-101500"));

        DimensionRecord back = new DimensionRegistry(RecordStore.open(dir)).get(MADE).orElseThrow();
        assertEquals(Phase.REMOVED, back.phase());
        assertEquals("t_made.removed.20261224-101500", back.aside());
    }

    @Test
    void aLaterRecordOverwritesAndARemovalRemoves() throws IOException {
        DimensionRegistry registry = new DimensionRegistry(RecordStore.open(dir));
        registry.put(made());
        registry.put(made().withPhase(Phase.UNLOADED));
        registry.put(pack());
        registry.remove(PACK);
        registry.remove(GONE);

        DimensionRegistry reopened = new DimensionRegistry(RecordStore.open(dir));
        assertEquals(Set.of(MADE), keys(reopened));
        assertEquals(Phase.UNLOADED, reopened.get(MADE).orElseThrow().phase());
    }

    @Test
    void aFormatFromALaterEngineIsReportedIgnoredAndLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new DimensionRegistry(store).put(made());
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key future_key = new Key("dimensions", "all", "t:future");
        store.commit(new Transaction().put(future_key, future));

        RecordStore again = RecordStore.open(dir);
        DimensionRegistry reopened = new DimensionRegistry(again);
        assertEquals(1, reopened.problems().size());
        assertTrue(reopened.problems().get(0).text().contains("t:future"), reopened.problems().toString());
        assertTrue(reopened.get(Id.parse("t:future")).isEmpty());
        assertEquals(Set.of(MADE), keys(reopened));
        assertArrayEquals(future, again.get(future_key).orElseThrow(), "the record was touched");
    }

    @Test
    void aTruncatedOrNamelessRecordIsReportedNotFatal() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new DimensionRegistry(store).put(made());
        store.commit(new Transaction().put(new Key("dimensions", "all", "t:cut"), new byte[] {0, 0, 0, 1, 0}));
        store.commit(new Transaction().put(new Key("dimensions", "all", "not an id"), made().stem()));

        DimensionRegistry reopened = new DimensionRegistry(RecordStore.open(dir));
        assertEquals(2, reopened.problems().size(), reopened.problems().toString());
        assertEquals(Set.of(MADE), keys(reopened));
    }

    @Test
    void anAbandonedBatchGivesTheMemoryBack() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        DimensionRegistry registry = new DimensionRegistry(store);
        registry.put(made());
        registry.put(pack());

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.put(new DimensionRecord(GONE, Origin.CREATED, Phase.CREATING, 1, new byte[] {1}, null, null,
                    new byte[0], "", 5));
            registry.remove(PACK);
            registry.put(made().withPhase(Phase.UNLOADED));
            registry.put(made().withPhase(Phase.REMOVING).withClock(null));
            throw new IllegalStateException("not paid");
        }));

        assertEquals(Set.of(MADE, PACK), keys(registry));
        assertTrue(registry.get(GONE).isEmpty(), "the world created in the batch is still there");
        assertEquals(made(), registry.get(MADE).orElseThrow(), "twice changed in the batch, not back to its start");
        assertEquals(pack(), registry.get(PACK).orElseThrow());
        // Et la mémoire dit ce que le disque dit.
        store.flush();
        DimensionRegistry reopened = new DimensionRegistry(new CachedStore(RecordBackend.open(dir), Runnable::run));
        assertEquals(Set.of(MADE, PACK), keys(reopened));
        assertEquals(made(), reopened.get(MADE).orElseThrow());
    }

    @Test
    void aCommittedBatchKeepsItsChanges() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        DimensionRegistry registry = new DimensionRegistry(store);
        store.batch(false, () -> {
            registry.put(made());
            registry.put(made().withPhase(Phase.UNLOADED));
        });
        assertEquals(Phase.UNLOADED, registry.get(MADE).orElseThrow().phase());
    }

    @Test
    void aDatapackWorldHasNoStem() {
        assertThrows(IllegalArgumentException.class, () -> new DimensionRecord(PACK, Origin.DATAPACK, Phase.LOADED, 1,
                new byte[] {1}, null, null, new byte[0], "", 0));
    }

    @Test
    void theArraysAreCopiedInAndOut() {
        byte[] stem = {1, 2, 3};
        DimensionRecord record = new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, 1, stem, null, null,
                new byte[0], "", 0);
        stem[0] = 99;
        assertEquals(1, record.stem()[0]);
        record.stem()[1] = 99;
        assertEquals(2, record.stem()[1]);
        Law law = new Law(Id.parse("t:l"), 1, stem);
        stem[2] = 55;
        assertEquals(3, law.params()[2]);
        assertEquals(new Law(Id.parse("t:l"), 1, new byte[] {99, 2, 3}), law);
        assertNotEquals(new Law(Id.parse("t:l"), 2, new byte[] {99, 2, 3}), law);
        assertEquals(record, new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, 1, new byte[] {1, 2, 3}, null,
                null, new byte[0], "", 0));
        assertEquals(record.hashCode(), new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, 1,
                new byte[] {1, 2, 3}, null, null, new byte[0], "", 0).hashCode());
        assertFalse(record.equals(record.withAside("x")));
    }

    @Test
    void eachWitherChangesItsFieldAndNothingElse() {
        DimensionRecord base = made();
        Law other = new Law(Id.parse("t:other"), 2, new byte[] {5});

        DimensionRecord seeded = base.withSeed(77);
        assertEquals(77, seeded.seed());
        assertEquals(base.withSeed(base.seed()), base);

        assertEquals(Phase.UNLOADED, base.withPhase(Phase.UNLOADED).phase());
        assertEquals(other, base.withClock(other).clock());
        assertEquals(base.weather(), base.withClock(other).weather());
        assertEquals(other, base.withWeather(other).weather());
        assertEquals(base.clock(), base.withWeather(other).clock());
        assertArrayEquals(new byte[] {4, 4}, base.withLevelData(new byte[] {4, 4}).levelData());
        assertEquals("dir", base.withAside("dir").aside());

        DimensionRecord all = base.withSeed(1).withPhase(Phase.REMOVED).withClock(null).withWeather(null)
                .withLevelData(new byte[0]).withAside("x");
        assertEquals(new DimensionRecord(MADE, Origin.CREATED, Phase.REMOVED, 1, base.stem(), null, null, new byte[0],
                "x", 1234.5), all);
    }

    @Test
    void absurdRecordsAreRefused() {
        assertThrows(NullPointerException.class, () -> new DimensionRecord(null, Origin.CREATED, Phase.LOADED, 1,
                new byte[0], null, null, new byte[0], "", 0));
        assertThrows(NullPointerException.class, () -> new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, 1,
                new byte[0], null, null, new byte[0], null, 0));
        assertThrows(IllegalArgumentException.class, () -> new DimensionRecord(MADE, Origin.CREATED, Phase.LOADED, 1,
                new byte[0], null, null, new byte[0], "", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new Law(MADE, -1, new byte[0]));
    }
}
