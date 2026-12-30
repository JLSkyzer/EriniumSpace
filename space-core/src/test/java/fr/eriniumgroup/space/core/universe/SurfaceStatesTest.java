package fr.eriniumgroup.space.core.universe;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.universe.SurfaceStates.Stage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SurfaceStatesTest {
    private static final Id BODY = Id.parse("t:planet");
    private static final Id OTHER_BODY = Id.parse("t:moon");
    private static final Id MAIN = Id.parse("eriniumspace:surface");
    private static final Id UNDER = Id.parse("t:under");

    @TempDir
    Path dir;

    @Test
    void aSurfaceWithoutAStateHasNone() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertTrue(states.get(BODY, MAIN).isEmpty());
        assertEquals(0, states.size());
        assertEquals(List.of(), states.problems());
    }

    @Test
    void eachSurfaceOfEachBodyKeepsItsOwnStateAcrossARestart() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertTrue(states.raise(BODY, MAIN, Stage.GENERATED));
        assertTrue(states.raise(BODY, UNDER, Stage.MODIFIED));
        assertTrue(states.raise(OTHER_BODY, MAIN, Stage.GENERATED));

        SurfaceStates reopened = new SurfaceStates(RecordStore.open(dir));
        assertEquals(List.of(), reopened.problems());
        assertEquals(3, reopened.size());
        assertEquals(Stage.GENERATED, reopened.get(BODY, MAIN).orElseThrow());
        assertEquals(Stage.MODIFIED, reopened.get(BODY, UNDER).orElseThrow());
        assertEquals(Stage.GENERATED, reopened.get(OTHER_BODY, MAIN).orElseThrow());
        assertTrue(reopened.get(OTHER_BODY, UNDER).isEmpty());
    }

    @Test
    void theStateOnlyGoesUp() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertTrue(states.raise(BODY, MAIN, Stage.MODIFIED));
        assertFalse(states.raise(BODY, MAIN, Stage.GENERATED), "a modified surface is not made intact again");
        assertFalse(states.raise(BODY, MAIN, Stage.MODIFIED), "nothing changed, nothing is written");
        assertEquals(Stage.MODIFIED, states.get(BODY, MAIN).orElseThrow());
        assertEquals(Stage.MODIFIED, new SurfaceStates(RecordStore.open(dir)).get(BODY, MAIN).orElseThrow());
        assertTrue(states.raise(BODY, UNDER, Stage.GENERATED));
        assertTrue(states.raise(BODY, UNDER, Stage.MODIFIED));
        assertEquals(Stage.MODIFIED, states.get(BODY, UNDER).orElseThrow());
    }

    @Test
    void forgettingGivesTheSurfaceNoStateAgain() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        states.raise(BODY, MAIN, Stage.MODIFIED);
        assertTrue(states.forget(BODY, MAIN));
        assertFalse(states.forget(BODY, MAIN));
        assertTrue(states.get(BODY, MAIN).isEmpty());
        assertEquals(0, new SurfaceStates(RecordStore.open(dir)).size());
    }

    @Test
    void anAbandonedBatchGivesTheMemoryBack() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        SurfaceStates states = new SurfaceStates(store);
        states.raise(BODY, MAIN, Stage.GENERATED);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            states.raise(BODY, MAIN, Stage.MODIFIED);
            states.raise(OTHER_BODY, MAIN, Stage.GENERATED);
            states.forget(BODY, MAIN);
            throw new IllegalStateException("not paid");
        }));

        assertEquals(Stage.GENERATED, states.get(BODY, MAIN).orElseThrow());
        assertTrue(states.get(OTHER_BODY, MAIN).isEmpty());
        assertEquals(1, states.size());
        store.flush();
        assertEquals(1, new SurfaceStates(new CachedStore(RecordBackend.open(dir), Runnable::run)).size());
    }

    @Test
    void aFormatFromALaterEngineIsReportedIgnoredAndLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        new SurfaceStates(store).raise(BODY, MAIN, Stage.GENERATED);
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key futureKey = new Key("surfaces", "states", "t:far#eriniumspace:surface");
        store.commit(new Transaction().put(futureKey, future));
        store.commit(new Transaction().put(new Key("surfaces", "states", "broken"), new byte[] {0, 0, 0, 1}));

        RecordStore again = RecordStore.open(dir);
        SurfaceStates reopened = new SurfaceStates(again);
        assertEquals(2, reopened.problems().size(), reopened.problems().toString());
        assertTrue(reopened.problems().stream().anyMatch(text -> text.text().contains("t:far")), reopened.problems().toString());
        assertEquals(1, reopened.size());
        assertEquals(Stage.GENERATED, reopened.get(BODY, MAIN).orElseThrow());
        assertArrayEquals(future, again.get(futureKey).orElseThrow(), "the record was touched");
    }

    /** Le support garde ce qu'un moteur plus récent y a écrit : ni une montée d'état ni un oubli ne le touchent. */
    @Test
    void aRecordFromALaterEngineIsNeverOverwrittenNorErased() throws IOException {
        RecordStore store = RecordStore.open(dir);
        byte[] future = Wire.bytes(out -> {
            out.writeInt(99);
            out.writeUTF("something this engine does not know");
        });
        Key futureKey = new Key("surfaces", "states", "t:far#eriniumspace:surface");
        store.commit(new Transaction().put(futureKey, future));

        RecordStore again = RecordStore.open(dir);
        SurfaceStates states = new SurfaceStates(again);
        assertEquals(1, states.problems().size());
        Id far = Id.parse("t:far");
        assertTrue(states.raise(far, MAIN, Stage.GENERATED), "the memory of this session follows");
        assertTrue(states.raise(far, MAIN, Stage.MODIFIED));
        assertEquals(Stage.MODIFIED, states.get(far, MAIN).orElseThrow());
        assertArrayEquals(future, again.get(futureKey).orElseThrow(), "a raise overwrote the later engine's record");
        assertTrue(states.forget(far, MAIN));
        assertArrayEquals(future, RecordStore.open(dir).get(futureKey).orElseThrow(),
                "forgetting erased the later engine's record");
    }

    @Test
    void aSurfaceIsNeverVisitedOnlyWhenAnEntryAndNobodyCame() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertFalse(states.neverVisited(BODY, MAIN), "no entry: nobody knows");
        states.raise(BODY, MAIN, Stage.GENERATED);
        assertTrue(states.neverVisited(BODY, MAIN));
        assertTrue(new SurfaceStates(RecordStore.open(dir)).neverVisited(BODY, MAIN), "lost across a restart");

        assertTrue(states.markVisited(BODY, MAIN));
        assertFalse(states.markVisited(BODY, MAIN), "nothing changed");
        assertFalse(states.neverVisited(BODY, MAIN));
        assertEquals(Stage.GENERATED, states.get(BODY, MAIN).orElseThrow(), "a visit does not raise the stage");
        SurfaceStates reopened = new SurfaceStates(RecordStore.open(dir));
        assertFalse(reopened.neverVisited(BODY, MAIN), "a visit was lost across a restart");

        assertTrue(states.markVisited(OTHER_BODY, MAIN), "a visit to a surface without an entry makes one");
        assertEquals(Stage.GENERATED, states.get(OTHER_BODY, MAIN).orElseThrow());

        states.raise(BODY, UNDER, Stage.GENERATED);
        states.raise(BODY, UNDER, Stage.MODIFIED);
        assertFalse(states.neverVisited(BODY, UNDER), "a changed surface is not an untouched one");
        assertEquals(List.of(), reopened.problems());
    }

    /** Un enregistrement écrit avant le suivi des visites ne dit pas si quelqu'un est venu : on le tient pour visité. */
    @Test
    void anOlderRecordCountsAsVisited() throws IOException {
        RecordStore store = RecordStore.open(dir);
        store.commit(new Transaction().put(new Key("surfaces", "states", "t:planet#eriniumspace:surface"),
                Wire.bytes(out -> {
                    out.writeInt(1);
                    Wire.id(out, BODY);
                    Wire.id(out, MAIN);
                    out.writeByte(0);
                })));
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertEquals(List.of(), states.problems());
        assertEquals(Stage.GENERATED, states.get(BODY, MAIN).orElseThrow());
        assertFalse(states.neverVisited(BODY, MAIN), "an old record was taken for an unvisited surface");
    }

    @Test
    void theLawsLaidAreKeptPerSurfaceAndForgottenWithIt() throws IOException {
        SurfaceStates states = new SurfaceStates(RecordStore.open(dir));
        assertTrue(states.lawsLaid(BODY, MAIN).isEmpty());
        assertTrue(states.markLawsLaid(BODY, MAIN, "clock:a|{}"));
        assertFalse(states.markLawsLaid(BODY, MAIN, "clock:a|{}"), "the same signature is not written twice");
        assertTrue(states.markLawsLaid(BODY, MAIN, "clock:b|{}"));

        SurfaceStates reopened = new SurfaceStates(RecordStore.open(dir));
        assertEquals(List.of(), reopened.problems());
        assertEquals("clock:b|{}", reopened.lawsLaid(BODY, MAIN).orElseThrow());
        assertTrue(reopened.lawsLaid(BODY, UNDER).isEmpty());
        assertEquals(0, reopened.size(), "the laws are not a surface state");

        assertTrue(reopened.forget(BODY, MAIN));
        assertTrue(new SurfaceStates(RecordStore.open(dir)).lawsLaid(BODY, MAIN).isEmpty());
    }

    @Test
    void anAbandonedBatchAlsoGivesBackTheVisitAndTheLaws() throws IOException {
        CachedStore store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        SurfaceStates states = new SurfaceStates(store);
        states.raise(BODY, MAIN, Stage.GENERATED);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            states.markVisited(BODY, MAIN);
            states.markLawsLaid(BODY, MAIN, "clock:a|{}");
            throw new IllegalStateException("not paid");
        }));

        assertTrue(states.neverVisited(BODY, MAIN));
        assertTrue(states.lawsLaid(BODY, MAIN).isEmpty());
    }
}
