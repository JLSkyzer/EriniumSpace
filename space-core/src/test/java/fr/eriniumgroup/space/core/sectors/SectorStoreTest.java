package fr.eriniumgroup.space.core.sectors;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SectorStoreTest {
    @TempDir
    Path dir;

    private static final Id FRAME = Id.parse("t:moon");
    private static final Id TYPE = Id.parse("t:debris");

    private SectorStore open(Path root) throws IOException {
        return new SectorStore(RecordStore.open(root), 256, 100);
    }

    private static StaticObject object(double x, double expiresAt) {
        return new StaticObject(UUID.randomUUID(), TYPE, new Vec3d(x, 0, 0), expiresAt, new byte[] {1, 2, 3});
    }

    @Test
    void sectorCoordinatesFloorNegatives() {
        assertEquals(new SectorPos(FRAME, -1, 0, 1), SectorPos.of(FRAME, new Vec3d(-1, 255.9, 256), 256));
        assertThrows(IllegalArgumentException.class,
                () -> SectorPos.of(FRAME, new Vec3d(1e18, 0, 0), 256));
        assertThrows(IllegalArgumentException.class,
                () -> SectorPos.of(FRAME, new Vec3d(Double.NaN, 0, 0), 256));
    }

    @Test
    void objectsSurviveReopening() throws IOException {
        StaticObject o = object(10, Double.NaN);
        open(dir).put(FRAME, o);
        StaticObject back = open(dir).find(SectorPos.of(FRAME, o.position(), 256), o.id()).orElseThrow();
        assertEquals(o.position(), back.position());
        assertArrayEquals(o.data(), back.data());
        assertTrue(Double.isNaN(back.expiresAt()));
    }

    @Test
    void puttingTheSameIdReplaces() throws IOException {
        SectorStore store = open(dir);
        StaticObject o = object(10, Double.NaN);
        store.put(FRAME, o);
        store.put(FRAME, new StaticObject(o.id(), TYPE, new Vec3d(20, 0, 0), Double.NaN, new byte[0]));
        assertEquals(1, store.objects(SectorPos.of(FRAME, o.position(), 256)).size());
    }

    @Test
    void moveIsAllOrNothingWhateverTheCrashStep() throws IOException {
        for (String step : List.of("journal", "shard:0", "shard:1", "cleanup")) {
            Path root = dir.resolve(step.replace(':', '_'));
            StaticObject o = object(10, Double.NaN);
            SectorPos from = SectorPos.of(FRAME, o.position(), 256);
            Vec3d target = new Vec3d(100_000, 0, 0);
            open(root).put(FRAME, o);
            SectorStore crashing = new SectorStore(RecordStore.open(root, at -> {
                if (at.equals(step)) {
                    throw new IOException("cut");
                }
            }), 256, 100);
            assertThrows(UncheckedIOException.class, () -> crashing.move(from, o.id(), FRAME, target));
            SectorStore after = open(root);
            int copies = after.objects(from).size() + after.objects(SectorPos.of(FRAME, target, 256)).size();
            assertEquals(1, copies, step);
        }
    }

    @Test
    void moveRelocates() throws IOException {
        SectorStore store = open(dir);
        StaticObject o = object(10, Double.NaN);
        store.put(FRAME, o);
        SectorPos from = SectorPos.of(FRAME, o.position(), 256);
        store.move(from, o.id(), FRAME, new Vec3d(20, 0, 0));
        assertEquals(new Vec3d(20, 0, 0), store.find(from, o.id()).orElseThrow().position());
        store.move(from, o.id(), Id.parse("t:other"), new Vec3d(1000, 0, 0));
        assertTrue(store.find(from, o.id()).isEmpty());
        assertEquals(1, store.near(Id.parse("t:other"), new Vec3d(1000, 0, 0), 5).size());
        assertThrows(IllegalArgumentException.class, () -> store.move(from, o.id(), FRAME, Vec3d.ZERO));
    }

    @Test
    void aWorldKeepsItsSectorSize() throws IOException {
        open(dir).put(FRAME, object(1, Double.NaN));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new SectorStore(RecordStore.open(dir), 512, 100));
        assertTrue(e.getMessage().contains("256") && e.getMessage().contains("512"), e.getMessage());
    }

    @Test
    void sweepRemovesExpiredObjectsThenEmptySectorsAfterTheGracePeriod() throws IOException {
        SectorStore store = open(dir);
        StaticObject temporary = object(10, 50);
        StaticObject forever = object(1000, Double.NaN);
        store.put(FRAME, temporary);
        store.put(FRAME, forever);
        SectorPos emptied = SectorPos.of(FRAME, temporary.position(), 256);

        assertEquals(0, store.sweep(49));
        assertEquals(1, store.sweep(50));
        assertTrue(store.known().contains(emptied), "never deleted immediately");
        store.sweep(149);
        assertTrue(store.known().contains(emptied));
        store.sweep(150);
        assertEquals(1, store.known().size());
        assertEquals(SectorState.ABSENT, store.state(emptied));
        assertEquals(1, store.near(FRAME, forever.position(), 1).size());
    }

    @Test
    void heldSectorsAreNotDeleted() throws IOException {
        SectorStore store = open(dir);
        SectorPos pos = new SectorPos(FRAME, 3, 0, 0);
        store.hold(pos, "scheduled event");
        assertEquals(SectorState.ACTIVE, store.state(pos));
        store.sweep(1_000_000);
        assertTrue(store.known().contains(pos));
        store.release(pos, "scheduled event", 1_000_000);
        store.sweep(1_000_099);
        assertTrue(store.known().contains(pos));
        store.sweep(1_000_100);
        assertTrue(store.known().isEmpty());
        try (var walk = Files.walk(dir)) {
            assertEquals(1, walk.filter(Files::isRegularFile).count(), "only the sector size remains");
        }
    }

    @Test
    void statesFollowLoading() throws IOException {
        StaticObject o = object(10, Double.NaN);
        SectorPos pos = SectorPos.of(FRAME, o.position(), 256);
        open(dir).put(FRAME, o);
        SectorStore store = open(dir);
        assertEquals(SectorState.STORED, store.state(pos));
        store.objects(pos);
        assertEquals(SectorState.LOADED, store.state(pos));
        store.unload(pos);
        assertEquals(SectorState.STORED, store.state(pos));
    }

    @Test
    void thousandsOfSectors() throws IOException {
        SectorStore store = open(dir);
        for (int i = 0; i < 2000; i++) {
            store.put(FRAME, new StaticObject(new UUID(0, i), TYPE, new Vec3d(i * 256.0, 0, 0), Double.NaN,
                    new byte[0]));
        }
        SectorStore again = open(dir);
        assertEquals(2000, again.known().size());
        assertEquals(3, again.near(FRAME, new Vec3d(256, 0, 0), 256).size());
        assertEquals(2000, again.near(FRAME, Vec3d.ZERO, 1e12).size());
    }

    @Test
    void aLostSectorSizeIsNotReplacedSilently() throws IOException {
        open(dir).put(FRAME, object(1, Double.NaN));
        RecordStore.open(dir).commit(new fr.eriniumgroup.space.core.storage.Transaction()
                .remove(new fr.eriniumgroup.space.core.storage.Key("meta", "world", "sector_size")));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> new SectorStore(RecordStore.open(dir), 512, 100));
        assertTrue(e.getMessage().contains("sector size"), e.getMessage());
    }
}
