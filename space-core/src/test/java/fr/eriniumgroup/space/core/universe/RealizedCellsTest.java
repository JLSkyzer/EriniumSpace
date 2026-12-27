package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RealizedCellsTest {
    private static final Id GENERATOR = Id.parse("t:stars");
    private static final GalaxyCell A = new GalaxyCell(0, 0, 0);
    private static final GalaxyCell B = new GalaxyCell(-3, 4, 7);

    @TempDir
    Path dir;

    private static RealizedCells.Entry entry(GalaxyCell cell, int version) {
        return new RealizedCells.Entry(cell, GENERATOR, version);
    }

    @Test
    void everyCellComesBackAfterARestartWithItsGeneratorAndItsVersion() throws IOException {
        RealizedCells cells = new RealizedCells(RecordStore.open(dir));
        cells.add(entry(B, 3), 0);
        cells.add(new RealizedCells.Entry(A, Id.parse("other:gen"), 0), 0);

        RealizedCells reopened = new RealizedCells(RecordStore.open(dir));
        assertEquals(List.of(), reopened.problems());
        assertEquals(2, reopened.size());
        assertEquals(List.of(B, A), reopened.all().stream().map(RealizedCells.Entry::cell).toList());
        assertEquals(entry(B, 3), reopened.get(B).orElseThrow());
        assertEquals(Id.parse("other:gen"), reopened.get(A).orElseThrow().generator());
        assertTrue(reopened.contains(B));
        assertFalse(reopened.contains(new GalaxyCell(9, 9, 9)));
        assertTrue(reopened.get(new GalaxyCell(9, 9, 9)).isEmpty());
    }

    @Test
    void aCellRealizedAgainIsReplacedNotCounted() throws IOException {
        RealizedCells cells = new RealizedCells(RecordStore.open(dir));
        cells.add(entry(A, 1), 0);
        cells.add(entry(A, 2), 0);
        assertEquals(1, cells.size());
        assertEquals(2, cells.get(A).orElseThrow().version());
        assertEquals(2, new RealizedCells(RecordStore.open(dir)).get(A).orElseThrow().version());
    }

    @Test
    void theLimitCountsCellsAndStopsTheNewOnesOnly() throws IOException {
        RealizedCells cells = new RealizedCells(RecordStore.open(dir));
        cells.add(entry(A, 0), 2);
        cells.add(entry(B, 0), 2);
        Refused refused = assertThrows(Refused.class, () -> cells.add(entry(new GalaxyCell(1, 1, 1), 0), 2));
        assertEquals(Refused.Reason.LIMIT_REACHED, refused.reason());
        assertTrue(refused.getMessage().contains("procedural.maxCells"), refused.getMessage());
        assertEquals(2, cells.size());
        assertFalse(cells.contains(new GalaxyCell(1, 1, 1)));
        // Une cellule déjà là se remplace même au plafond ; 0 ou moins : aucune limite.
        cells.add(entry(A, 5), 2);
        cells.add(entry(new GalaxyCell(1, 1, 1), 0), 0);
        cells.add(entry(new GalaxyCell(2, 2, 2), 0), -1);
        assertEquals(4, cells.size());
        assertEquals(4, new RealizedCells(RecordStore.open(dir)).size(), "the refused cell never reached the disk");
    }

    @Test
    void anAbandonedBatchGivesTheMemoryBack() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        RealizedCells cells = new RealizedCells(store);
        cells.add(entry(A, 1), 0);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            cells.add(entry(B, 1), 0);
            cells.add(entry(A, 9), 0);
            throw new IllegalStateException("not paid");
        }));

        assertEquals(List.of(A), cells.all().stream().map(RealizedCells.Entry::cell).toList());
        assertEquals(1, cells.get(A).orElseThrow().version());
        store.flush();
        assertEquals(1, new RealizedCells(new CachedStore(RecordBackend.open(dir), Runnable::run)).size());
    }

    @Test
    void aFormatFromALaterEngineIsReportedIgnoredAndLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new RealizedCells(store).add(entry(A, 1), 0);
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key futureKey = new Key("procedural", "cells", "5_5_5");
        store.commit(new Transaction().put(futureKey, future));
        store.commit(new Transaction().put(new Key("procedural", "cells", "not a cell"), new byte[] {1}));
        store.commit(new Transaction().put(new Key("procedural", "cells", "6_6_6"), new byte[] {0, 0, 0, 1}));

        RecordStore again = RecordStore.open(dir);
        RealizedCells reopened = new RealizedCells(again);
        assertEquals(3, reopened.problems().size(), reopened.problems().toString());
        assertTrue(reopened.problems().stream().anyMatch(text -> text.contains("5_5_5")), reopened.problems().toString());
        assertEquals(List.of(A), reopened.all().stream().map(RealizedCells.Entry::cell).toList());
        assertArrayEquals(future, again.get(futureKey).orElseThrow(), "the record was touched");
    }
}
