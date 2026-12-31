package fr.eriniumgroup.space.core.regions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RegionRegistryTest {
    private static final Id WORLD = Id.parse("t:world");
    private static final Id OTHER = Id.parse("t:other");
    private static final Id SPACE = Id.parse("t:docks");

    @TempDir
    Path dir;

    private RegionRegistry open(RecordStore store) {
        return new RegionRegistry(store, law -> 0);
    }

    private static RegionImpl region(Id dimension, Box... boxes) {
        return new RegionImpl(UUID.randomUUID(), Id.parse("t:base"), dimension, List.of(boxes), Owner.team("red"),
                Label.literal("base"), null, Blob.EMPTY, Double.POSITIVE_INFINITY, null);
    }

    @Test
    void aSpaceFileIsReadAndAVanillaWorldIsRefused() {
        assertEquals(new CellSpace(Id.parse("t:void"), 4096, 512, 96), CellSpace.parse(
                "{\"format\":1,\"dimension\":\"t:void\",\"cell_spacing\":4096,\"cell_size\":512,\"floor_y\":96}"));
        for (String bad : new String[] {"[]", "{\"format\":2}",
                "{\"format\":1,\"dimension\":\"minecraft:overworld\",\"cell_spacing\":4096,\"cell_size\":512,"
                        + "\"floor_y\":96}",
                "{\"format\":1,\"dimension\":\"t:void\",\"cell_spacing\":100,\"cell_size\":512,\"floor_y\":96}"}) {
            assertThrows(IllegalArgumentException.class, () -> CellSpace.parse(bad), bad);
        }
    }

    @Test
    void theInnermostRegionComesFirst() throws IOException {
        RegionRegistry registry = open(RecordStore.open(dir));
        RegionImpl large = registry.add(region(WORLD, Box.between(-1000, 0, -1000, 1000, 100, 1000)), -1);
        RegionImpl small = registry.add(region(WORLD, Box.between(10, 0, 10, 20, 10, 20)), -1);
        registry.add(region(OTHER, Box.between(10, 0, 10, 20, 10, 20)), -1);
        assertEquals(List.of(small, large), registry.at(WORLD, 15, 5, 15));
        assertEquals(List.of(large), registry.at(WORLD, -500, 5, 700));
        assertTrue(registry.at(WORLD, 15, 101, 15).isEmpty());
    }

    @Test
    void boxesAsWideAsAWorldAreFound() throws IOException {
        RegionRegistry registry = open(RecordStore.open(dir));
        RegionImpl everything = registry.add(region(WORLD, Box.WORLD), -1);
        assertEquals(List.of(everything), registry.at(WORLD, 1_000_000, 0, -1_000_000));
        assertEquals(List.of(everything), registry.overlapping(WORLD, List.of(Box.between(0, 0, 0, 1, 1, 1))));
    }

    @Test
    void overlapsAreSeenAndFollowChanges() throws IOException {
        RegionRegistry registry = open(RecordStore.open(dir));
        RegionImpl one = registry.add(region(WORLD, Box.between(0, 0, 0, 100, 100, 100)), -1);
        assertEquals(List.of(one), registry.overlapping(WORLD, List.of(Box.between(100, 100, 100, 200, 200, 200))));
        assertTrue(registry.overlapping(WORLD, List.of(Box.between(101, 0, 0, 200, 100, 100))).isEmpty());
        assertTrue(registry.overlapping(OTHER, one.boxes()).isEmpty());
        long before = registry.revision();
        registry.update(one.withBoxes(List.of(Box.between(5000, 0, 0, 5100, 100, 100))));
        assertTrue(registry.revision() > before);
        assertTrue(registry.at(WORLD, 50, 50, 50).isEmpty());
        assertEquals(1, registry.at(WORLD, 5050, 50, 50).size());
        registry.remove(one.id());
        assertTrue(registry.at(WORLD, 5050, 50, 50).isEmpty());
    }

    @Test
    void anOwnerIsLimitedAndEverythingSurvivesAReopen() throws IOException {
        RecordStore store = RecordStore.open(dir);
        RegionRegistry registry = open(store);
        RegionImpl kept = registry.add(new RegionImpl(UUID.randomUUID(), Id.parse("gone:type"), WORLD,
                List.of(Box.between(0, 0, 0, 1, 1, 1), Box.between(5, 0, 5, 6, 1, 6)), Owner.team("red"),
                Label.literal("x"), new Anchor(Ref.body(Id.parse("t:moon")), Motion.still()),
                new Blob(3, new byte[] {1}), 50, new Cells(SPACE, 1, -2, 2, 3)), 1);
        assertEquals(Refused.Reason.LIMIT_REACHED, assertThrows(Refused.class,
                () -> registry.add(region(WORLD, Box.between(90, 0, 0, 91, 1, 1)), 1)).reason());
        RegionImpl back = open(RecordStore.open(dir)).get(kept.id()).orElseThrow();
        assertEquals(kept.withAnchor(new Anchor(kept.anchor().around(),
                new Motion(Motion.FIXED, "{}", 0))), back);
        assertEquals(1, open(RecordStore.open(dir)).due(50).size());
        RecordStore.open(dir).commit(new Transaction().put(new Key("regions", "0", new UUID(0, 1).toString()),
                new byte[] {0, 0, 0, 99}));
        RegionRegistry partly = open(RecordStore.open(dir));
        assertEquals(1, partly.unreadable());
        assertEquals(1, partly.all().size());
    }

    @Test
    void cellsDoNotOverlapAndFreedOnesWaitForTheirErasure() throws IOException {
        RecordStore store = RecordStore.open(dir);
        CellAllocator cells = new CellAllocator(store);
        // Une parcelle rendue est vidée : un espace fait par le code non plus n'est pas dans un monde de Minecraft.
        assertThrows(IllegalArgumentException.class,
                () -> new CellSpace(Id.parse("minecraft:overworld"), 4096, 512, 96));
        CellSpace space = cells.freeze(SPACE, new CellSpace(WORLD, 4096, 512, 96));
        RegionRegistry registry = open(store);
        Cells first = cells.find(SPACE, 2, 1, taken -> false);
        RegionImpl one = registry.add(region(space.dimension(), space.box(first.x(), first.z(), 2, 1, 0, 255)), -1);
        Cells second = cells.find(SPACE, 3, 3, c -> !registry.overlapping(space.dimension(),
                List.of(space.box(c.x(), c.z(), c.width(), c.depth(), 0, 255))).isEmpty());
        assertTrue(registry.overlapping(space.dimension(),
                List.of(space.box(second.x(), second.z(), 3, 3, 0, 255))).isEmpty());
        assertEquals(4096 + 512, one.boxes().get(0).maxX() - one.boxes().get(0).minX() + 1);

        cells.release(one.id(), first);
        registry.remove(one.id());
        assertTrue(cells.pending(first));
        Cells third = cells.find(SPACE, 2, 1, taken -> false);
        assertTrue(!third.equals(first));
        // La géométrie reste celle du premier usage, et l'effacement attend toujours.
        CellAllocator again = new CellAllocator(RecordStore.open(dir));
        assertEquals(space, again.freeze(SPACE, new CellSpace(OTHER, 1000, 100, 0)));
        assertEquals(first, again.toErase().get(one.id()));
        again.erased(one.id());
        assertEquals(first, again.find(SPACE, 2, 1, taken -> false));
    }

    private fr.eriniumgroup.space.core.storage.CachedStore cached() throws IOException {
        return new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
    }

    @Test
    void anAbandonedBatchLeavesTheRegionsAsTheyWere() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = cached();
        RegionRegistry registry = new RegionRegistry(store, law -> 0);
        RegionImpl removed = registry.add(region(WORLD, Box.between(0, 0, 0, 10, 10, 10)), -1);
        RegionImpl moved = registry.add(region(WORLD, Box.between(100, 0, 0, 110, 10, 10)), -1);
        RegionImpl made = region(WORLD, Box.between(200, 0, 0, 210, 10, 10));

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.add(made, -1);
            registry.remove(removed.id());
            registry.update(moved.withBoxes(List.of(Box.between(9000, 0, 0, 9010, 10, 10))));
            throw new IllegalStateException("not paid");
        }));

        assertEquals(List.of(removed), registry.at(WORLD, 5, 5, 5));
        assertEquals(List.of(moved), registry.at(WORLD, 105, 5, 5));
        assertTrue(registry.at(WORLD, 205, 5, 5).isEmpty(), "the region created in the batch is still there");
        assertTrue(registry.at(WORLD, 9005, 5, 5).isEmpty());
        assertEquals(2, registry.all().size());
    }

    @Test
    void anAbandonedBatchQueuesNoErasureAndFreezesNoSpace() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = cached();
        CellAllocator cells = new CellAllocator(store);
        UUID waiting = UUID.randomUUID();
        cells.release(waiting, new Cells(SPACE, 3, 0, 1, 1));
        UUID gone = UUID.randomUUID();

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            cells.freeze(SPACE, new CellSpace(Id.parse("t:void"), 4096, 512, 96));
            cells.release(gone, new Cells(SPACE, 0, 0, 1, 1));
            cells.erased(waiting);
            throw new IllegalStateException("not paid");
        }));

        assertEquals(java.util.Set.of(waiting), cells.toErase().keySet(), "the parcel is queued for erasure");
        assertTrue(cells.frozen(SPACE).isEmpty());
    }
}
