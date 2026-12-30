package fr.eriniumgroup.space.core.doses;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.internal.Blob;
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

class DoseLedgerTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");

    @TempDir
    Path dir;

    private DoseLedger open() throws IOException {
        return new DoseLedger(RecordStore.open(dir));
    }

    @Test
    void doseAccumulatesPerSubject() throws IOException {
        DoseLedger ledger = open();
        assertTrue(ledger.add(A, 1.5));
        assertTrue(ledger.add(A, 2));
        assertTrue(ledger.add(B, 0.25));
        assertEquals(3.5, ledger.dose(A), 1e-12);
        assertEquals(0.25, ledger.dose(B), 1e-12);
        assertEquals(0, ledger.dose(UUID.randomUUID()), 0);
    }

    @Test
    void aDoseCanBeReplacedAndForgotten() throws IOException {
        DoseLedger ledger = open();
        ledger.add(A, 5);
        assertTrue(ledger.set(A, 1.25));
        assertTrue(ledger.set(B, 3));
        assertEquals(1.25, open().dose(A), 1e-12);
        assertEquals(3, open().dose(B), 1e-12);
        assertTrue(ledger.set(A, 0));
        assertEquals(0, open().dose(A), 0);
        assertThrows(IllegalArgumentException.class, () -> ledger.set(A, -1));
        assertThrows(IllegalArgumentException.class, () -> ledger.set(A, Double.NaN));
    }

    @Test
    void doseDecays() throws IOException {
        DoseLedger ledger = open();
        ledger.add(A, 10);
        ledger.add(B, 0.5);
        ledger.decay(2, 1800);
        assertEquals(9, ledger.dose(A), 1e-12);
        assertEquals(0, ledger.dose(B), 0, "never below zero");
        ledger.decay(0, 3600);
        ledger.decay(-1, 3600);
        ledger.decay(Double.NaN, 3600);
        ledger.decay(2, -3600);
        assertEquals(9, ledger.dose(A), 1e-12);
        DoseLedger reopened = open();
        assertEquals(9, reopened.dose(A), 1e-12);
        assertEquals(0, reopened.dose(B), 0);
        reopened.decay(Double.POSITIVE_INFINITY, 1);
        assertEquals(0, reopened.dose(A), 0);
        assertEquals(0, open().dose(A), 0);
    }

    @Test
    void doseRoundTripsThroughItsBlob() throws IOException {
        DoseLedger ledger = open();
        ledger.add(A, 1.0 / 3);
        ledger.add(B, 123456.789);
        DoseLedger reopened = open();
        assertEquals(List.of(), reopened.problems());
        assertEquals(1.0 / 3, reopened.dose(A), 0);
        assertEquals(123456.789, reopened.dose(B), 0);
        byte[] written = RecordStore.open(dir).get(new Key("doses", "all", A.toString())).orElseThrow();
        Blob stored = Wire.read(written, Wire::data);
        assertEquals(1, stored.version(), "the record says its version");
    }

    @Test
    void aNewerDoseFormatIsKeptAndFlagged() throws IOException {
        Key key = new Key("doses", "all", A.toString());
        byte[] newer = Wire.bytes(out -> Wire.data(out, new Blob(2, new byte[] {1, 2, 3})));
        RecordStore.open(dir).commit(new Transaction().put(key, newer));

        DoseLedger ledger = open();
        assertEquals(1, ledger.problems().size(), ledger.problems().toString());
        assertTrue(ledger.problems().get(0).text().contains(A.toString()), ledger.problems().get(0).text());
        assertTrue(ledger.problems().get(0).text().contains("newer"), ledger.problems().get(0).text());
        assertFalse(ledger.add(A, 5), "what a newer engine wrote is never replaced");
        ledger.decay(1000, 3600);
        assertEquals(0, ledger.dose(A), 0);
        assertArrayEquals(newer, RecordStore.open(dir).get(key).orElseThrow());
        assertTrue(ledger.add(B, 1), "the others still count");
    }

    @Test
    void anUnreadableDoseIsKeptAndFlagged() throws IOException {
        Key key = new Key("doses", "all", A.toString());
        byte[] broken = Wire.bytes(out -> Wire.data(out, new Blob(1, Wire.bytes(o -> o.writeDouble(-4)))));
        RecordStore.open(dir).commit(new Transaction().put(key, broken));

        DoseLedger ledger = open();
        assertEquals(1, ledger.problems().size(), ledger.problems().toString());
        assertFalse(ledger.add(A, 5));
        assertArrayEquals(broken, RecordStore.open(dir).get(key).orElseThrow());
    }

    @Test
    void aRolledBackBatchRestoresTheLedger() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        DoseLedger ledger = new DoseLedger(store);
        ledger.add(A, 1);
        ledger.add(B, 7);
        UUID c = UUID.randomUUID();
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            ledger.add(A, 5);
            ledger.add(c, 2);
            ledger.decay(Double.POSITIVE_INFINITY, 1);
            throw new IllegalStateException("not this time");
        }));
        assertEquals(1, ledger.dose(A), 0);
        assertEquals(7, ledger.dose(B), 0);
        assertEquals(0, ledger.dose(c), 0);
    }

    @Test
    void anImpossibleDoseIsRefused() throws IOException {
        DoseLedger ledger = open();
        for (double bad : new double[] {-1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> ledger.add(A, bad), "dose " + bad);
        }
        assertTrue(ledger.add(A, 0));
        assertTrue(RecordStore.open(dir).get(new Key("doses", "all", A.toString())).isEmpty(), "nothing to keep");
        ledger.add(A, Double.MAX_VALUE);
        ledger.add(A, Double.MAX_VALUE);
        assertEquals(Double.MAX_VALUE, ledger.dose(A), 0, "the sum saturates");
    }
}
