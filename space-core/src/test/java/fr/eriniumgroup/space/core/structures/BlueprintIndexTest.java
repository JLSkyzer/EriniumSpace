package fr.eriniumgroup.space.core.structures;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BlueprintIndexTest {
    private static final Id HOUSE = Id.parse("t:house");
    private static final Id TOWER = Id.parse("other:towers/high");

    @TempDir
    Path dir;

    private static BlueprintEntry house() {
        return new BlueprintEntry(HOUSE, 5, 4, 6, 77, 2, 1234, 1_800_000_000.5, Map.of("name", "A house", "by", "me"));
    }

    private static BlueprintEntry tower() {
        return new BlueprintEntry(TOWER, 3, 40, 3, 100, 0, 99, 0, Map.of());
    }

    @Test
    void everyFieldComesBackAfterARestart() throws IOException {
        BlueprintIndex index = new BlueprintIndex(RecordStore.open(dir));
        index.put(house());
        index.put(tower());

        BlueprintIndex reopened = new BlueprintIndex(RecordStore.open(dir));
        assertEquals(List.of(), reopened.problems());
        assertEquals(house(), reopened.get(HOUSE).orElseThrow());
        assertEquals(tower(), reopened.get(TOWER).orElseThrow());
        assertEquals(List.of(TOWER, HOUSE), reopened.all().stream().map(BlueprintEntry::id).toList(), "listed by identifier");
        BlueprintEntry back = reopened.get(HOUSE).orElseThrow();
        assertEquals(1234, back.bytes());
        assertEquals(1_800_000_000.5, back.createdAt());
        assertEquals("A house", back.meta().get("name"));
    }

    @Test
    void anEntryIsReplacedAndRemoved() throws IOException {
        BlueprintIndex index = new BlueprintIndex(RecordStore.open(dir));
        index.put(house());
        long before = index.revision();
        index.put(new BlueprintEntry(HOUSE, 1, 1, 1, 0, 0, 5, 1, Map.of()));
        assertEquals(1, index.get(HOUSE).orElseThrow().sizeX());
        assertTrue(index.revision() > before);
        assertTrue(index.remove(HOUSE));
        assertFalse(index.remove(HOUSE), "removing twice");
        assertTrue(new BlueprintIndex(RecordStore.open(dir)).all().isEmpty());
    }

    @Test
    void anEntryFromALaterEngineIsReportedIgnoredAndLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new BlueprintIndex(store).put(house());
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key futureKey = new Key("blueprints", "t", "t:future");
        store.commit(new Transaction().put(futureKey, future));

        RecordStore again = RecordStore.open(dir);
        BlueprintIndex reopened = new BlueprintIndex(again);
        assertEquals(1, reopened.problems().size(), reopened.problems().toString());
        assertTrue(reopened.problems().get(0).text().contains("t:future"), reopened.problems().toString());
        assertTrue(reopened.get(Id.parse("t:future")).isEmpty());
        assertEquals(List.of(HOUSE), reopened.all().stream().map(BlueprintEntry::id).toList());
        assertArrayEquals(future, again.get(futureKey).orElseThrow(), "the record was touched");
    }

    @Test
    void aTruncatedOrNamelessEntryIsReportedNotFatal() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new BlueprintIndex(store).put(house());
        store.commit(new Transaction().put(new Key("blueprints", "t", "t:short"), new byte[] {0, 0, 0, 1, 0}));
        store.commit(new Transaction().put(new Key("blueprints", "t", "no namespace"), new byte[] {1}));
        // Un nombre d'entrées de meta qui voudrait allouer des gigaoctets.
        store.commit(new Transaction().put(new Key("blueprints", "t", "t:hostile"), Wire.bytes(out -> {
            out.writeInt(1);
            out.writeInt(1);
            out.writeInt(1);
            out.writeInt(1);
            out.writeInt(0);
            out.writeInt(0);
            out.writeLong(1);
            out.writeDouble(1);
            out.writeInt(Integer.MAX_VALUE);
        })));

        BlueprintIndex reopened = new BlueprintIndex(RecordStore.open(dir));
        assertEquals(3, reopened.problems().size(), reopened.problems().toString());
        assertEquals(List.of(HOUSE), reopened.all().stream().map(BlueprintEntry::id).toList());
    }

    @Test
    void aNotionOfAPlanThatCannotBeIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new BlueprintEntry(HOUSE, 0, 1, 1, 0, 0, 0, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new BlueprintEntry(HOUSE, 1, 1, 1, -1, 0, 0, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new BlueprintEntry(HOUSE, 1, 1, 1, 0, 0, -1, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new BlueprintEntry(HOUSE, 1, 1, 1, 0, 0, 0, Double.NaN, Map.of()));
    }

    @Test
    void anEntryDescribesAPlan() {
        Blueprint plan = Blueprint.builder(2, 1, 1).block(0, 0, 0, "minecraft:stone").block(1, 0, 0, "minecraft:air")
                .entity(0.5, 0, 0.5, new byte[0]).meta("name", "x").build();
        BlueprintEntry entry = BlueprintEntry.of(HOUSE, plan, 321, 5);
        assertEquals(new BlueprintEntry(HOUSE, 2, 1, 1, 1, 1, 321, 5, Map.of("name", "x")), entry);
    }

    @Test
    void anAbandonedBatchGivesTheMemoryBack() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        BlueprintIndex index = new BlueprintIndex(store);
        index.put(house());
        index.put(tower());

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            index.put(new BlueprintEntry(Id.parse("t:new"), 1, 1, 1, 0, 0, 1, 1, Map.of()));
            index.remove(TOWER);
            index.put(new BlueprintEntry(HOUSE, 9, 9, 9, 0, 0, 9, 9, Map.of()));
            throw new IllegalStateException("not paid");
        }));

        assertEquals(List.of(TOWER, HOUSE), index.all().stream().map(BlueprintEntry::id).toList());
        assertTrue(index.get(Id.parse("t:new")).isEmpty(), "the plan noted in the batch is still there");
        assertEquals(house(), index.get(HOUSE).orElseThrow());
        assertEquals(tower(), index.get(TOWER).orElseThrow());
        store.flush();
        BlueprintIndex reopened = new BlueprintIndex(new CachedStore(RecordBackend.open(dir), Runnable::run));
        assertEquals(List.of(TOWER, HOUSE), reopened.all().stream().map(BlueprintEntry::id).toList());
    }

    @Test
    void aCommittedBatchKeepsItsChanges() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        BlueprintIndex index = new BlueprintIndex(store);
        store.batch(false, () -> {
            index.put(house());
            index.put(tower());
            index.remove(TOWER);
        });
        store.flush();
        assertEquals(List.of(HOUSE), index.all().stream().map(BlueprintEntry::id).toList());
        BlueprintIndex reopened = new BlueprintIndex(new CachedStore(RecordBackend.open(dir), Runnable::run));
        assertEquals(List.of(HOUSE), reopened.all().stream().map(BlueprintEntry::id).toList());
    }
}
