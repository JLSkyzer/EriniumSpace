package fr.eriniumgroup.space.core.holds;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class HoldLedgerTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID OWNER_1 = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final UUID OWNER_2 = UUID.fromString("00000000-0000-0000-0000-0000000000a2");
    private static final Id MOON = Id.parse("t:moon");
    private static final Id MARS = Id.parse("t:mars");

    @TempDir
    Path dir;

    private static HoldRecord hold(UUID id, UUID owner, Id world, int size) {
        return new HoldRecord(id, owner, world, 0, 0, size - 1, 0, false, Double.POSITIVE_INFINITY, "");
    }

    private static UUID id(int n) {
        return new UUID(0, n);
    }

    private static HoldRecord full() {
        return new HoldRecord(A, OWNER_1, MOON, -3, 4, 9, 12, true, 1234.5, "a factory that runs alone");
    }

    private static Refused.Reason refusal(Runnable action) {
        return assertThrows(Refused.class, action::run).reason();
    }

    @Test
    void everyFieldComesBackAfterARestart() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(full(), 0, 0);
        ledger.add(hold(B, OWNER_2, MARS, 2), 0, 0);

        HoldLedger reopened = new HoldLedger(RecordStore.open(dir));
        assertEquals(List.of(), reopened.problems());
        assertEquals(full(), reopened.get(A).orElseThrow());
        assertEquals(hold(B, OWNER_2, MARS, 2), reopened.get(B).orElseThrow());
        assertEquals(2, reopened.all().size());
        HoldRecord back = reopened.get(A).orElseThrow();
        assertEquals(OWNER_1, back.owner());
        assertEquals(MOON, back.dimension());
        assertEquals(-3, back.minX());
        assertEquals(4, back.minZ());
        assertEquals(9, back.maxX());
        assertEquals(12, back.maxZ());
        assertTrue(back.ticking());
        assertEquals(1234.5, back.expiresAt());
        assertEquals("a factory that runs alone", back.reason());
        assertEquals(Double.POSITIVE_INFINITY, reopened.get(B).orElseThrow().expiresAt());
        assertFalse(reopened.get(B).orElseThrow().ticking());
    }

    @Test
    void aRemovedHoldStaysRemovedAndRemovingTwiceIsHarmless() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(full(), 0, 0);
        ledger.add(hold(B, OWNER_1, MOON, 1), 0, 0);
        assertTrue(ledger.remove(A));
        assertFalse(ledger.remove(A));
        assertFalse(ledger.remove(id(99)));

        HoldLedger reopened = new HoldLedger(RecordStore.open(dir));
        assertTrue(reopened.get(A).isEmpty());
        assertEquals(List.of(B), reopened.all().stream().map(HoldRecord::id).toList());
    }

    @Test
    void anOwnerCannotHoldMoreChunksThanTheLimit() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 3), 5, 0);
        assertEquals(3, ledger.chunksOf(OWNER_1));
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(hold(id(2), OWNER_1, MOON, 3), 5, 0)));
        // Une prise qui tient pile dans ce qui reste passe : le plafond compte des chunks, pas des prises.
        ledger.add(hold(id(3), OWNER_1, MOON, 2), 5, 0);
        assertEquals(5, ledger.chunksOf(OWNER_1));
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(hold(id(4), OWNER_1, MOON, 1), 5, 0)));
        // Un autre propriétaire n'est pas gêné.
        ledger.add(hold(id(5), OWNER_2, MOON, 5), 5, 0);
        assertEquals(5, ledger.chunksOf(OWNER_2));
    }

    @Test
    void theTotalCannotBePassedWhoeverAsks() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 4), 0, 6);
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(hold(id(2), OWNER_2, MARS, 3), 0, 6)));
        ledger.add(hold(id(3), OWNER_2, MARS, 2), 0, 6);
        assertEquals(6, ledger.chunksTotal());
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(hold(id(4), OWNER_1, MOON, 1), 0, 6)));
    }

    @Test
    void zeroMeansNoLimit() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 5000), 0, 0);
        ledger.add(hold(id(2), OWNER_1, MOON, 5000), 0, 0);
        assertEquals(10_000, ledger.chunksTotal());
    }

    @Test
    void aHoldBiggerThanTheWorldDoesNotOverflowTheLimit() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        HoldRecord everything = new HoldRecord(id(1), OWNER_1, MOON, -HoldRecord.MAX_COORD, -HoldRecord.MAX_COORD,
                HoldRecord.MAX_COORD, HoldRecord.MAX_COORD, false, Double.POSITIVE_INFINITY, "");
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(everything, 256, 1024)));
        assertEquals(Refused.Reason.LIMIT_REACHED, refusal(() -> ledger.add(everything, 0, 1024)));
        assertTrue(ledger.all().isEmpty());
        // Et un plafond haut ne se laisse pas tromper par un compte qui ferait le tour d'un int.
        ledger.add(hold(id(2), OWNER_1, MOON, 10), Integer.MAX_VALUE, Integer.MAX_VALUE);
        assertEquals(Refused.Reason.LIMIT_REACHED,
                refusal(() -> ledger.add(everything, Integer.MAX_VALUE, Integer.MAX_VALUE)));
        assertEquals(10, ledger.chunksTotal());
    }

    @Test
    void aRefusedHoldChangesNothingInMemoryNorOnDisk() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 4), 4, 0);
        long revision = ledger.revision();
        assertThrows(Refused.class, () -> ledger.add(hold(id(2), OWNER_1, MOON, 1), 4, 0));
        assertEquals(revision, ledger.revision());
        assertTrue(ledger.get(id(2)).isEmpty());
        assertEquals(1, new HoldLedger(RecordStore.open(dir)).all().size());
    }

    @Test
    void anIdentifierIsUsedOnce() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 1), 0, 0);
        assertThrows(IllegalArgumentException.class, () -> ledger.add(hold(id(1), OWNER_2, MARS, 1), 0, 0));
        assertEquals(OWNER_1, ledger.get(id(1)).orElseThrow().owner());
    }

    @Test
    void dueHoldsAreThoseWhoseTimeIsPassedAndNeverTheOnesWithoutAnExpiry() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 1).withExpiry(10), 0, 0);
        ledger.add(hold(id(2), OWNER_1, MOON, 1).withExpiry(20), 0, 0);
        ledger.add(hold(id(3), OWNER_1, MOON, 1), 0, 0);
        assertEquals(List.of(), ledger.due(9.999));
        assertEquals(List.of(id(1)), ledger.due(10).stream().map(HoldRecord::id).toList());
        assertEquals(List.of(id(1), id(2)), ledger.due(1e12).stream().map(HoldRecord::id).sorted().toList());
        assertEquals(3, ledger.all().size(), "due only reads");
    }

    @Test
    void holdsAreFoundByOwnerAndByWorld() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        ledger.add(hold(id(1), OWNER_1, MOON, 1), 0, 0);
        ledger.add(hold(id(2), OWNER_1, MARS, 1), 0, 0);
        ledger.add(hold(id(3), OWNER_2, MOON, 1), 0, 0);
        assertEquals(List.of(id(1), id(2)), ledger.heldBy(OWNER_1).stream().map(HoldRecord::id).sorted().toList());
        assertEquals(List.of(id(1), id(3)), ledger.in(MOON).stream().map(HoldRecord::id).sorted().toList());
        assertEquals(List.of(), ledger.heldBy(id(77)));
        assertEquals(List.of(), ledger.in(Id.parse("t:none")));
        ledger.remove(id(1));
        assertEquals(List.of(id(3)), ledger.in(MOON).stream().map(HoldRecord::id).toList());
        assertEquals(1, ledger.chunksOf(OWNER_1));
    }

    @Test
    void theRevisionChangesWithEveryChange() throws IOException {
        HoldLedger ledger = new HoldLedger(RecordStore.open(dir));
        long start = ledger.revision();
        ledger.add(hold(id(1), OWNER_1, MOON, 1), 0, 0);
        long added = ledger.revision();
        assertNotEquals(start, added);
        ledger.remove(id(1));
        assertNotEquals(added, ledger.revision());
        long removed = ledger.revision();
        ledger.remove(id(1));
        assertEquals(removed, ledger.revision(), "nothing changed");
    }

    @Test
    void aFormatFromALaterEngineIsReportedIgnoredAndLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new HoldLedger(store).add(full(), 0, 0);
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key futureKey = new Key("holds", "all", id(7).toString());
        store.commit(new Transaction().put(futureKey, future));

        RecordStore again = RecordStore.open(dir);
        HoldLedger reopened = new HoldLedger(again);
        assertEquals(1, reopened.problems().size(), reopened.problems().toString());
        assertTrue(reopened.problems().get(0).text().contains(id(7).toString()), reopened.problems().toString());
        assertTrue(reopened.get(id(7)).isEmpty());
        assertEquals(List.of(A), reopened.all().stream().map(HoldRecord::id).toList());
        assertArrayEquals(future, again.get(futureKey).orElseThrow(), "the record was touched");
    }

    @Test
    void aTruncatedOrNamelessRecordIsReportedNotFatal() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new HoldLedger(store).add(full(), 0, 0);
        store.commit(new Transaction().put(new Key("holds", "all", id(8).toString()), new byte[] {0, 0, 0, 1, 0}));
        store.commit(new Transaction().put(new Key("holds", "all", "not a uuid"), new byte[] {1}));

        HoldLedger reopened = new HoldLedger(RecordStore.open(dir));
        assertEquals(2, reopened.problems().size(), reopened.problems().toString());
        assertEquals(List.of(A), reopened.all().stream().map(HoldRecord::id).toList());
    }

    @Test
    void anAbandonedBatchGivesTheMemoryBack() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        HoldLedger ledger = new HoldLedger(store);
        ledger.add(full(), 0, 0);
        ledger.add(hold(B, OWNER_2, MARS, 2), 0, 0);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            ledger.add(hold(id(5), OWNER_1, MOON, 4), 0, 0);
            ledger.remove(B);
            ledger.remove(A);
            ledger.add(full(), 0, 0);
            throw new IllegalStateException("not paid");
        }));

        assertEquals(List.of(A, B), ledger.all().stream().map(HoldRecord::id).sorted().toList());
        assertTrue(ledger.get(id(5)).isEmpty(), "the hold made in the batch is still there");
        assertEquals(full(), ledger.get(A).orElseThrow());
        assertEquals(hold(B, OWNER_2, MARS, 2), ledger.get(B).orElseThrow());
        assertEquals(full().chunks(), ledger.chunksOf(OWNER_1));
        assertEquals(2, ledger.chunksOf(OWNER_2));
        // Et la mémoire dit ce que le disque dit.
        store.flush();
        HoldLedger reopened = new HoldLedger(new CachedStore(RecordBackend.open(dir), Runnable::run));
        assertEquals(List.of(A, B), reopened.all().stream().map(HoldRecord::id).sorted().toList());
    }

    @Test
    void aCommittedBatchKeepsItsChanges() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        HoldLedger ledger = new HoldLedger(store);
        store.batch(false, () -> {
            ledger.add(full(), 0, 0);
            ledger.add(hold(B, OWNER_2, MARS, 2), 0, 0);
            ledger.remove(B);
        });
        assertEquals(List.of(A), ledger.all().stream().map(HoldRecord::id).toList());
    }
}
