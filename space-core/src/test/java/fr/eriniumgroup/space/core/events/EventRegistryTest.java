package fr.eriniumgroup.space.core.events;

import static fr.eriniumgroup.space.core.events.SpaceEventImpl.State.ACTIVE;
import static fr.eriniumgroup.space.core.events.SpaceEventImpl.State.ENDED;
import static fr.eriniumgroup.space.core.events.SpaceEventImpl.State.SCHEDULED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EventRegistryTest {
    private static final Id STORM = Id.parse("test:storm");
    private static final Anchor SOMEWHERE = new Anchor(Ref.body(Id.parse("test:sun")), Motion.fixed(1, 2, 3));

    @TempDir
    Path dir;

    /** Ce que la partie jeu entendrait. */
    private static final class Heard implements EventRegistry.Listener {
        final List<String> calls = new ArrayList<>();
        final List<Double> starts = new ArrayList<>();
        boolean refuse;

        @Override
        public boolean starting(SpaceEventImpl event) {
            calls.add("start " + event.state());
            starts.add(event.start());
            return !refuse;
        }

        @Override
        public void ended(SpaceEventImpl event) {
            calls.add("end " + event.state());
        }
    }

    private static class Storms implements EventRegistry.Source {
        double interval = 1000;
        double duration = 100;
        final List<Boolean> caughtUp = new ArrayList<>();

        @Override
        public Id type() {
            return STORM;
        }

        @Override
        public double interval() {
            return interval;
        }

        @Override
        public double duration() {
            return duration;
        }

        @Override
        public Optional<EventRegistry.Prepared> prepare(double start, Random random, boolean catchUp) {
            caughtUp.add(catchUp);
            return Optional.of(new EventRegistry.Prepared(SOMEWHERE,
                    new Blob(3, Integer.toString(random.nextInt()).getBytes(StandardCharsets.UTF_8))));
        }
    }

    private final Heard heard = new Heard();
    private final Storms storms = new Storms();

    private EventRegistry open(Path where) throws IOException {
        return new EventRegistry(RecordStore.open(where), 7, 200, 20, law -> 0);
    }

    private static SpaceEventImpl planned(double start, double end) {
        return new SpaceEventImpl(UUID.randomUUID(), STORM, start, end, null, Blob.EMPTY, SCHEDULED);
    }

    @Test
    void aNewWorldHasNoPast() throws IOException {
        EventRegistry events = open(dir);
        events.advance(List.of(storms), 1_000_000, 1_000_000, heard);
        assertTrue(events.active().isEmpty());
        assertTrue(events.history().isEmpty());
        assertTrue(heard.calls.isEmpty());
    }

    @Test
    void anOccurrenceStartsAndEndsOnce() throws IOException {
        EventRegistry events = open(dir);
        events.advance(List.of(storms), 500, 500, heard);
        events.advance(List.of(storms), 1010, 500, heard);
        events.advance(List.of(storms), 1020, 500, heard);
        SpaceEventImpl storm = events.active().get(0);
        assertEquals(1000, storm.start());
        assertEquals(1100, storm.end());
        assertEquals(SOMEWHERE, storm.anchor());
        assertEquals(3, storm.data().version());
        events.advance(List.of(storms), 1100, 500, heard);
        events.advance(List.of(storms), 1200, 500, heard);
        assertEquals(List.of("start SCHEDULED", "end ENDED"), heard.calls);
        assertEquals(List.of(storm.id()), events.history().stream().map(SpaceEventImpl::id).toList());
    }

    @Test
    void aLongerPeriodDoesNotStallTheType() throws IOException {
        EventRegistry events = open(dir);
        events.advance(List.of(storms), 500, 500, heard);
        events.advance(List.of(storms), 50_010, 500, heard);
        int before = heard.starts.size();
        // Rangs 1 à 50 en périodes de mille ; en périodes de cinq mille le rang courant est 10.
        storms.interval = 5000;
        events.advance(List.of(storms), 50_020, 500, heard);
        assertEquals(before, heard.starts.size(), "recalibrating invents no occurrence");
        events.advance(List.of(storms), 55_010, 500, heard);
        assertEquals(before + 1, heard.starts.size());
        assertEquals(55_000, heard.starts.get(before));
    }

    @Test
    void aShorterPeriodCreatesNoBurst() throws IOException {
        EventRegistry events = open(dir);
        storms.interval = 5000;
        events.advance(List.of(storms), 50_010, 50_010, heard);
        storms.interval = 1000;
        events.advance(List.of(storms), 50_020, 50_010, heard);
        assertTrue(heard.starts.isEmpty(), heard.starts.toString());
        events.advance(List.of(storms), 51_010, 50_010, heard);
        assertEquals(List.of(51_000d), heard.starts);
    }

    @Test
    void aTypeSwitchedOffAndOnAgainDoesNotCatchUpWhatItMissed() throws IOException {
        EventRegistry events = open(dir);
        events.advance(List.of(storms), 500, 500, heard);
        storms.interval = 0;
        events.advance(List.of(storms), 600, 500, heard);
        storms.interval = 1000;
        events.advance(List.of(storms), 30_500, 500, heard);
        assertTrue(heard.starts.isEmpty(), heard.starts.toString());
    }

    @Test
    void whatPassedWithoutTheEngineIsRecordedQuietly() throws IOException {
        EventRegistry events = open(dir);
        events.advance(List.of(storms), 500, 500, heard);
        // Le serveur redémarre à 5050 : quatre occurrences finies, une en cours.
        EventRegistry again = open(dir);
        again.advance(List.of(storms), 5050, 5050, heard);
        assertEquals(4, again.history().size());
        assertEquals(1, again.active().size());
        assertEquals(List.of("start SCHEDULED"), heard.calls);
        assertEquals(List.of(true, true, true, true, true), storms.caughtUp);
    }

    @Test
    void offlineCatchUpIsDeterministicAndBounded() throws IOException {
        EventRegistry live = open(dir.resolve("live"));
        EventRegistry offline = open(dir.resolve("offline"));
        live.advance(List.of(storms), 0, 0, heard);
        offline.advance(List.of(storms), 0, 0, heard);
        for (int time = 250; time <= 5500; time += 250) {
            live.advance(List.of(storms), time, 0, heard);
        }
        offline.advance(List.of(storms), 5500, 5500, heard);
        assertEquals(live.history().stream().map(SpaceEventImpl::id).toList(),
                offline.history().stream().map(SpaceEventImpl::id).toList());
        offline.advance(List.of(storms), 1_000_000_600, 5500, heard);
        assertEquals(5 + 20, offline.history().size());
    }

    @Test
    void dataIsKeptAcrossARestart() throws IOException {
        EventRegistry events = open(dir);
        SpaceEventImpl event = events.add(planned(10, Double.POSITIVE_INFINITY), 20, heard).orElseThrow();
        events.setData(event.id(), new Blob(5, new byte[] {1, 2, 3}));
        EventRegistry reopened = open(dir);
        SpaceEventImpl read = reopened.get(event.id()).orElseThrow();
        assertEquals(new Blob(5, new byte[] {1, 2, 3}), read.data());
        assertEquals(ACTIVE, read.state());
        assertEquals(Double.POSITIVE_INFINITY, read.end());
        assertTrue(reopened.problems().isEmpty(), reopened.problems().toString());
        heard.calls.clear();
        reopened.advance(List.of(), 30, 30, heard);
        assertTrue(heard.calls.isEmpty(), "an active event does not start again: " + heard.calls);
    }

    @Test
    void anEventCanBeEndedBeforeItsTerm() throws IOException {
        EventRegistry events = open(dir);
        SpaceEventImpl running = events.add(planned(10, 1000), 20, heard).orElseThrow();
        SpaceEventImpl later = events.add(planned(500, 600), 20, heard).orElseThrow();
        assertEquals(SCHEDULED, later.state());
        heard.calls.clear();
        assertTrue(events.end(running.id(), 30, heard));
        assertEquals(30, events.get(running.id()).orElseThrow().end());
        assertEquals(ENDED, events.get(running.id()).orElseThrow().state());
        assertEquals(List.of("end ENDED"), heard.calls);
        assertFalse(events.end(running.id(), 31, heard));
        // Ce qui n'a jamais commencé disparaît sans début ni fin.
        assertTrue(events.end(later.id(), 30, heard));
        assertTrue(events.get(later.id()).isEmpty());
        assertEquals(1, heard.calls.size());
        assertThrows(IllegalArgumentException.class, () -> events.setData(running.id(), Blob.EMPTY));
    }

    @Test
    void aRefusedStartLeavesNothing() throws IOException {
        EventRegistry events = open(dir);
        heard.refuse = true;
        assertTrue(events.add(planned(10, 100), 20, heard).isEmpty());
        SpaceEventImpl later = events.add(planned(500, 600), 20, heard).orElseThrow();
        events.advance(List.of(), 550, 0, heard);
        assertTrue(events.get(later.id()).isEmpty());
        assertTrue(events.active().isEmpty());
        assertTrue(events.history().isEmpty());
        assertTrue(open(dir).history().isEmpty());
        assertTrue(open(dir).active().isEmpty());
    }

    @Test
    void anInstantEventStartsAndEnds() throws IOException {
        EventRegistry events = open(dir);
        SpaceEventImpl event = events.add(planned(20, 20), 20, heard).orElseThrow();
        assertEquals(ENDED, event.state());
        assertEquals(List.of("start SCHEDULED", "end ENDED"), heard.calls);
    }

    @Test
    void aListenerMayEndTheEventItIsBeingToldAbout() throws IOException {
        EventRegistry events = open(dir);
        EventRegistry.Listener ending = new EventRegistry.Listener() {
            @Override
            public boolean starting(SpaceEventImpl event) {
                events.end(event.id(), 20, this);
                return true;
            }

            @Override
            public void ended(SpaceEventImpl event) {
            }
        };
        SpaceEventImpl event = planned(10, 100);
        assertTrue(events.add(event, 20, ending).isEmpty());
        assertTrue(events.get(event.id()).isEmpty());
    }

    @Test
    void historyStaysBounded() throws IOException {
        EventRegistry events = new EventRegistry(RecordStore.open(dir), 7, 3, 20, law -> 0);
        for (int i = 1; i <= 8; i++) {
            events.add(planned(i * 10, i * 10 + 1), 1000, heard);
        }
        assertEquals(List.of(81d, 71d, 61d), events.history().stream().map(SpaceEventImpl::end).toList());
        assertEquals(3, new EventRegistry(RecordStore.open(dir), 7, 3, 20, law -> 0).history().size());
    }

    @Test
    void anUnreadableRecordIsReportedAndKept() throws IOException {
        RecordStore store = RecordStore.open(dir);
        UUID id = UUID.randomUUID();
        Key key = new Key("events", id.toString().substring(0, 1), id.toString());
        store.commit(new Transaction().put(key, new byte[] {1, 2, 3, 4, 5}));
        EventRegistry events = new EventRegistry(store, 7, 200, 20, law -> 0);
        assertEquals(1, events.problems().size());
        assertEquals(1, events.unreadable());
        events.advance(List.of(storms), 100, 100, heard);
        assertTrue(store.get(key).isPresent());
    }

    @Test
    void aDataPackFileNamesATypeAndWhatItChanges() {
        DefinitionLoader.Loaded<EventOverride> loaded = DefinitionLoader.loadEvents(Map.of(
                Id.parse("test:a"), "{\"format\":1,\"type\":\"a:b\",\"enabled\":false}",
                Id.parse("test:b"), "{\"format\":1,\"type\":\"a:c\",\"interval\":60,\"duration\":5}",
                Id.parse("test:c"), "{\"format\":1,\"type\":\"a:b\"}",
                Id.parse("test:d"), "{\"format\":1,\"type\":\"a:d\",\"intervall\":60}",
                Id.parse("test:e"), "{\"format\":1,\"type\":\"a:e\",\"enabled\":\"no\"}",
                Id.parse("test:f"), "{\"format\":1,\"type\":\"a:f\",\"catch_up\":0}"));
        assertEquals(List.of(
                new EventOverride(Id.parse("a:b"), false, OptionalDouble.empty(), OptionalDouble.empty()),
                new EventOverride(Id.parse("a:c"), true, OptionalDouble.of(60), OptionalDouble.of(5))),
                loaded.items());
        assertEquals(4, loaded.problems().size(), loaded.problems().toString());
        assertTrue(loaded.problems().stream().anyMatch(p -> p.text().contains("intervall")));
    }

    @Test
    void aDataPackCannotAskForAnEndlessCatchUp() {
        DefinitionLoader.Loaded<EventOverride> loaded = DefinitionLoader.loadEvents(Map.of(
                Id.parse("test:most"), "{\"format\":1,\"type\":\"a:b\",\"catch_up\":10000}",
                Id.parse("test:over"), "{\"format\":1,\"type\":\"a:c\",\"catch_up\":2000000000}"));
        assertEquals(1, loaded.items().size(), loaded.items().toString());
        assertEquals(Id.parse("a:b"), loaded.items().get(0).type());
        assertTrue(loaded.problems().size() == 1 && loaded.problems().get(0).text().contains("catch_up"),
                loaded.problems().toString());
    }

    @Test
    void anAbandonedBatchLeavesTheEventsAsTheyWere() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        EventRegistry registry = new EventRegistry(store, 1, 10, 5, law -> 0);
        Heard heard = new Heard();
        SpaceEventImpl running = registry.add(new SpaceEventImpl(UUID.randomUUID(), STORM, 0, 500, SOMEWHERE,
                Blob.EMPTY, SCHEDULED), 10, heard).orElseThrow();
        SpaceEventImpl made = new SpaceEventImpl(UUID.randomUUID(), STORM, 900, 950, SOMEWHERE, Blob.EMPTY,
                SCHEDULED);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.add(made, 10, heard);
            registry.end(running.id(), 20, heard);
            throw new IllegalStateException("not paid");
        }));

        assertTrue(registry.get(made.id()).isEmpty(), "the event created in the batch is still there");
        assertEquals(List.of(running), registry.active());
        assertTrue(registry.history().isEmpty());
    }

    /** Le format 2, écrit à la main : sans rang d'enchaînement ni dates réelles. */
    @Test
    void anEventSavedInTheSecondFormatIsStillRead() throws IOException {
        RecordStore store = RecordStore.open(dir);
        UUID id = UUID.randomUUID();
        store.commit(new Transaction().put(new Key("events", id.toString().substring(0, 1), id.toString()),
                fr.eriniumgroup.space.core.internal.Wire.bytes(out -> {
                    out.writeInt(2);
                    fr.eriniumgroup.space.core.internal.Wire.id(out, STORM);
                    out.writeDouble(10);
                    out.writeDouble(20);
                    out.writeByte(ENDED.ordinal());
                    out.writeBoolean(false);
                    fr.eriniumgroup.space.core.internal.Wire.data(out, Blob.EMPTY);
                })));
        EventRegistry events = new EventRegistry(store, 7, 200, 20, law -> 0);
        assertTrue(events.problems().isEmpty(), events.problems().toString());
        SpaceEventImpl read = events.get(id).orElseThrow();
        assertEquals(new SpaceEventImpl(id, STORM, 10, 20, null, Blob.EMPTY, ENDED), read);
    }

    @Test
    void depthAndRealDatesSurviveAReopening() throws IOException {
        RecordStore store = RecordStore.open(dir);
        long[] date = {1000};
        EventRegistry events = new EventRegistry(store, 7, 200, 20, law -> 0, () -> date[0]);
        SpaceEventImpl asked = new SpaceEventImpl(UUID.randomUUID(), STORM, 0, 500, SOMEWHERE, Blob.EMPTY, SCHEDULED)
                .linked(3, true);
        SpaceEventImpl running = events.add(asked, 10, heard).orElseThrow();
        assertEquals(1000, running.startedMillis());
        assertEquals(0, running.endedMillis());
        date[0] = 5000;
        events.end(running.id(), 20, heard);
        SpaceEventImpl read = new EventRegistry(store, 7, 200, 20, law -> 0).get(running.id()).orElseThrow();
        assertEquals(3, read.depth());
        assertTrue(read.unconditional());
        assertEquals(1000, read.startedMillis());
        assertEquals(5000, read.endedMillis());
    }

    @Test
    void theLastEndOutlivesTheHistory() throws IOException {
        RecordStore store = RecordStore.open(dir);
        EventRegistry events = new EventRegistry(store, 7, 0, 20, law -> 0);
        assertTrue(events.lastEnd(STORM).isEmpty());
        SpaceEventImpl running = events.add(new SpaceEventImpl(UUID.randomUUID(), STORM, 0, 500, SOMEWHERE,
                Blob.EMPTY, SCHEDULED), 10, heard).orElseThrow();
        events.end(running.id(), 40, heard);
        assertTrue(events.history().isEmpty());
        assertEquals(40, new EventRegistry(store, 7, 0, 20, law -> 0).lastEnd(STORM).orElseThrow());
    }

    @Test
    void aTypeMayCatchUpItsOwnNumberOfOccurrences() throws IOException {
        Storms two = new Storms() {
            @Override
            public int caughtUp() {
                return 2;
            }
        };
        two.duration = 1;
        RecordStore store = RecordStore.open(dir);
        EventRegistry events = new EventRegistry(store, 7, 200, 20, law -> 0);
        events.advance(List.of(two), 100, 100, heard);
        events.advance(List.of(two), 50_000, 50_000, heard);
        assertEquals(2, events.history().size() + events.active().size());
    }

    @Test
    void aLongStopStartsAtMostTheCurrentOccurrence() throws IOException {
        storms.duration = 100;
        EventRegistry events = new EventRegistry(RecordStore.open(dir), 7, 200, 20, law -> 0);
        events.advance(List.of(storms), 100, 100, heard);
        events.advance(List.of(storms), 50_050, 50_050, heard);
        assertEquals(20, events.history().size() + events.active().size());
        assertEquals(List.of("start SCHEDULED"), heard.calls);
    }

    @Test
    void theReasonOfAnEndIsSaid() throws IOException {
        List<EventRegistry.EndReason> reasons = new ArrayList<>();
        EventRegistry.Listener listener = new EventRegistry.Listener() {
            @Override
            public boolean starting(SpaceEventImpl event) {
                return true;
            }

            @Override
            public void ended(SpaceEventImpl event) {
            }

            @Override
            public void ended(SpaceEventImpl event, EventRegistry.EndReason reason) {
                reasons.add(reason);
            }
        };
        EventRegistry events = new EventRegistry(RecordStore.open(dir), 7, 200, 20, law -> 0);
        for (EventRegistry.EndReason reason : EventRegistry.EndReason.values()) {
            if (reason != EventRegistry.EndReason.EXPIRED) {
                UUID id = events.add(new SpaceEventImpl(UUID.randomUUID(), STORM, 0, 500, SOMEWHERE, Blob.EMPTY,
                        SCHEDULED), 10, listener).orElseThrow().id();
                events.end(id, 20, listener, reason);
            }
        }
        events.add(new SpaceEventImpl(UUID.randomUUID(), STORM, 0, 5, SOMEWHERE, Blob.EMPTY, SCHEDULED), 10, listener);
        assertEquals(List.of(EventRegistry.EndReason.STOPPED, EventRegistry.EndReason.CONDITION,
                EventRegistry.EndReason.ERROR, EventRegistry.EndReason.EXPIRED), reasons);
    }

    @Test
    void chainedEventsAreBoundedSavedAndRestoredOnAbandon() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        ChainQueue chains = new ChainQueue(store);
        ScenarioRuns runs = new ScenarioRuns(store);
        assertTrue(chains.add(STORM, 50, 1, 2));
        assertTrue(chains.add(STORM, 10, 2, 2));
        assertFalse(chains.add(STORM, 10, 2, 2), "the queue is full");
        assertEquals(List.of(10.0), chains.due(20).stream().map(ChainQueue.Link::due).toList());
        ScenarioRuns.Run run = new ScenarioRuns.Run(Id.parse("test:tale"), 1, 30, UUID.randomUUID());
        assertTrue(runs.put(run));

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            chains.remove(chains.due(20).get(0).id());
            runs.remove(run.scenario());
            throw new IllegalStateException("not paid");
        }));
        assertEquals(2, chains.all().size());
        assertEquals(run, runs.get(run.scenario()).orElseThrow());

        ChainQueue again = new ChainQueue(store);
        assertEquals(2, again.all().size());
        assertEquals(List.of(run), new ScenarioRuns(store).all());
    }

    @Test
    void aNewerScenarioProgressIsReportedAndNeverOverwritten() throws IOException {
        RecordStore store = RecordStore.open(dir);
        Key key = new Key("event_scenarios", "all", "test:tale");
        byte[] newer = {0, 0, 0, 9, 1};
        store.commit(new Transaction().put(key, newer));
        ScenarioRuns runs = new ScenarioRuns(store);
        assertEquals(1, runs.problems().size());
        assertEquals(1, runs.unreadable());
        store.commit(new Transaction().put(new Key("event_chains", "all", UUID.randomUUID().toString()), newer));
        assertEquals(1, new ChainQueue(store).unreadable());
        assertFalse(runs.put(new ScenarioRuns.Run(Id.parse("test:tale"), 0, 0, null)));
        org.junit.jupiter.api.Assertions.assertArrayEquals(newer, store.get(key).orElseThrow());
    }
}
