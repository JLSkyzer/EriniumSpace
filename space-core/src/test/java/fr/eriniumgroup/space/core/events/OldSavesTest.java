package fr.eriniumgroup.space.core.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.weather.BoostLedger;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Ce qu'un monde a sauvegardé avant le format 2 (scénarios, enchaînements, orages) se relit. */
class OldSavesTest {
    private static final Id NAME = Id.parse("test:old");

    @TempDir
    Path dir;

    private static void save(RecordStore store, String table, String key, byte[] bytes) {
        store.commit(new Transaction().put(new Key(table, "all", key), bytes));
    }

    @Test
    void aScenarioRunOfTheFirstFormatIsReadBack() throws IOException {
        RecordStore store = RecordStore.open(dir);
        UUID event = new UUID(0, 7);
        save(store, "event_scenarios", NAME.toString(), Wire.bytes(out -> {
            out.writeInt(1);
            out.writeInt(3);
            out.writeDouble(120);
            out.writeBoolean(true);
            Wire.uuid(out, event);
        }));
        ScenarioRuns runs = new ScenarioRuns(store);
        assertEquals(List.of(), runs.problems());
        ScenarioRuns.Run run = runs.get(NAME).orElseThrow();
        assertEquals("", run.instance());
        assertEquals(3, run.step());
        assertEquals(120, run.readyAt());
        assertEquals(event, run.event());
        assertEquals(Carried.NONE, run.given());
        assertEquals(Carried.NONE, run.last());
    }

    @Test
    void aChainOfTheFirstFormatIsReadBack() throws IOException {
        RecordStore store = RecordStore.open(dir);
        UUID id = new UUID(0, 8);
        save(store, "event_chains", id.toString(), Wire.bytes(out -> {
            out.writeInt(1);
            Wire.id(out, NAME);
            out.writeDouble(60);
            out.writeInt(2);
        }));
        ChainQueue chains = new ChainQueue(store);
        assertEquals(List.of(), chains.problems());
        assertEquals(List.of(new ChainQueue.Link(id, NAME, 60, 2, Carried.NONE)), chains.all());
    }

    @Test
    void aStormOfTheFirstFormatIsReadBack() throws IOException {
        RecordStore store = RecordStore.open(dir);
        save(store, "solar_boosts", NAME.toString(), Wire.bytes(out -> {
            out.writeInt(1);
            out.writeInt(1);
            out.writeDouble(0.5);
            out.writeLong(100);
        }));
        BoostLedger boosts = new BoostLedger(store);
        assertTrue(boosts.problems().isEmpty());
        assertEquals(List.of(new BoostLedger.Boost(null, 0.5, 100)), boosts.running(NAME, 0));
    }
}
