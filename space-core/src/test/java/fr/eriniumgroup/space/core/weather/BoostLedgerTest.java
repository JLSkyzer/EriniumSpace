package fr.eriniumgroup.space.core.weather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BoostLedgerTest {
    private static final Id SUN = Id.parse("t:sun");
    private static final Id OTHER = Id.parse("t:other");

    @TempDir
    Path dir;

    private BoostLedger open() throws IOException {
        return new BoostLedger(RecordStore.open(dir));
    }

    @Test
    void aBoostEndsAtItsTime() throws IOException {
        BoostLedger ledger = open();
        assertTrue(ledger.add(SUN, 0.5, 100, 160));
        assertEquals(0.5, ledger.strongest(SUN, 100), 0);
        assertEquals(0.5, ledger.strongest(SUN, 159), 0);
        assertEquals(0, ledger.strongest(SUN, 160), 0);
        assertEquals(0, ledger.strongest(OTHER, 100), 0);
    }

    @Test
    void theStrongestRunningBoostCounts() throws IOException {
        BoostLedger ledger = open();
        ledger.add(SUN, 0.3, 0, 1000);
        ledger.add(SUN, 0.9, 0, 100);
        ledger.add(SUN, 2, 0, 10);
        assertEquals(2, ledger.strongest(SUN, 5), 0, "a storm may exceed 1");
        assertEquals(0.9, ledger.strongest(SUN, 50), 0);
        assertEquals(0.3, ledger.strongest(SUN, 500), 0);
        // Rappelé à chaque tick : une seule entrée le porte, les plus faibles d'avant ne sont pas perdues.
        for (int now = 500; now < 600; now++) {
            ledger.add(SUN, 0.6, now, now + 20);
        }
        assertEquals(0.6, ledger.strongest(SUN, 600), 0);
        assertEquals(0.3, ledger.strongest(SUN, 700), 0);
        assertThrows(IllegalArgumentException.class, () -> ledger.add(SUN, 0, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> ledger.add(SUN, Double.NaN, 0, 10));
        assertThrows(IllegalArgumentException.class, () -> ledger.add(SUN, 0.5, 10, 10));
    }

    @Test
    void aStarKeepsEveryBoostThatStillSaysSomething() throws IOException {
        BoostLedger ledger = open();
        // Aucune n'en couvre une autre : plus forte et plus courte à chaque fois.
        for (int i = 0; i < 40; i++) {
            ledger.add(SUN, 0.01 * (i + 1), 0, 10_000 - i);
        }
        assertEquals(40, open().running(SUN, 0).size());
        assertEquals(0.4, ledger.strongest(SUN, 0), 1e-12);
        assertEquals(0, ledger.strongest(SUN, 10_001), 0);
    }

    @Test
    void aNamedBoostIsReplacedAndCalledOffAlone() throws IOException {
        BoostLedger ledger = open();
        Id mine = Id.parse("test:mine");
        ledger.add(SUN, 1, 0, 100);
        ledger.put(SUN, mine, 5, 0, 100);
        ledger.put(SUN, mine, 3, 0, 100);
        assertEquals(3, open().strongest(SUN, 0), 0);
        assertTrue(ledger.cancel(SUN, mine, 0));
        assertFalse(ledger.cancel(SUN, mine, 0));
        assertEquals(1, ledger.strongest(SUN, 0), 0);
        assertTrue(ledger.calm(SUN, 0));
        assertFalse(ledger.calm(SUN, 0));
        assertEquals(0, ledger.strongest(SUN, 0), 0);
    }

    @Test
    void boostsAreReadBackAfterARestart() throws IOException {
        open().add(SUN, 0.7, 0, 500);
        BoostLedger reopened = open();
        assertEquals(0.7, reopened.strongest(SUN, 100), 0);
        assertTrue(reopened.problems().isEmpty());
    }

    @Test
    void anAbandonedBatchLeavesTheBoosts() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        BoostLedger ledger = new BoostLedger(store);
        ledger.add(SUN, 0.2, 0, 500);
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            ledger.add(SUN, 0.9, 0, 900);
            ledger.add(OTHER, 0.9, 0, 900);
            throw new IllegalStateException("stop");
        }));
        assertEquals(0.2, ledger.strongest(SUN, 10), 0);
        assertEquals(0, ledger.strongest(OTHER, 10), 0);
    }

    @Test
    void anUnreadableRecordIsKeptAsItIs() throws IOException {
        RecordStore store = RecordStore.open(dir);
        store.commit(new Transaction().put(new Key("solar_boosts", "all", SUN.toString()), new byte[] {9, 9}));
        BoostLedger ledger = new BoostLedger(store);
        assertEquals(1, ledger.problems().size(), ledger.problems().toString());
        assertFalse(ledger.add(SUN, 0.5, 0, 100));
        assertEquals(0, ledger.strongest(SUN, 10), 0);
        assertTrue(ledger.add(OTHER, 0.5, 0, 100));
        assertEquals(2, store.readShard("solar_boosts", "all").get(SUN.toString()).length);
    }
}
