package fr.eriniumgroup.space.core.events;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import fr.eriniumgroup.space.core.storage.RecordStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EventManagerTest {
    @TempDir
    Path dir;

    private static final Universe EMPTY = Universe.of(List.of()).universe();

    private static final EventType STORM = new EventType() {
        @Override
        public Id id() {
            return Id.parse("test:storm");
        }

        @Override
        public double interval() {
            return 1000;
        }

        @Override
        public double duration() {
            return 100;
        }
    };

    private EventManager open(Path where) throws IOException {
        return new EventManager(RecordStore.open(where), 7);
    }

    @Test
    void aNewWorldHasNoPast() throws IOException {
        EventManager events = open(dir);
        events.advance(EMPTY, List.of(STORM), 50_500);
        assertTrue(events.history(50_500).isEmpty());
        assertTrue(events.active(50_500).isEmpty());
    }

    @Test
    void anOccurrenceStartsAndEndsOnce() throws IOException {
        EventManager events = open(dir);
        events.advance(EMPTY, List.of(STORM), 500);
        List<EventManager.Change> started = events.advance(EMPTY, List.of(STORM), 1010);
        assertEquals(List.of(SpaceEvent.State.ACTIVE), started.stream().map(EventManager.Change::state).toList());
        assertTrue(events.advance(EMPTY, List.of(STORM), 1020).isEmpty());
        assertEquals(1, events.active(1020).size());
        List<EventManager.Change> ended = events.advance(EMPTY, List.of(STORM), 1100);
        assertEquals(List.of(SpaceEvent.State.ENDED), ended.stream().map(EventManager.Change::state).toList());
        assertEquals(1, events.history(1100).size());
    }

    @Test
    void offlineCatchUpGivesTheSameEventsAsLivePlayAndIsBounded() throws IOException {
        EventManager live = open(dir.resolve("live"));
        EventManager offline = open(dir.resolve("offline"));
        live.advance(EMPTY, List.of(STORM), 0);
        offline.advance(EMPTY, List.of(STORM), 0);
        for (double t = 100; t <= 5500; t += 100) {
            live.advance(EMPTY, List.of(STORM), t);
        }
        offline.advance(EMPTY, List.of(STORM), 5500);
        assertEquals(live.history(5500), offline.history(5500));
        assertEquals(5, offline.history(5500).size());

        offline.advance(EMPTY, List.of(STORM), 1_000_000_500);
        assertEquals(5 + EventManager.CATCH_UP, offline.history(1_000_000_600).size());
    }

    @Test
    void historySurvivesRestartAndStaysBounded() throws IOException {
        EventManager events = open(dir);
        events.advance(EMPTY, List.of(STORM), 0);
        for (int i = 1; i <= EventManager.HISTORY + 30; i++) {
            events.advance(EMPTY, List.of(STORM), i * 1000 + 500);
        }
        double now = (EventManager.HISTORY + 30) * 1000 + 500;
        assertEquals(EventManager.HISTORY, events.history(now).size());
        assertEquals(events.history(now), open(dir).history(now));
    }

    @Test
    void anotherModCanScheduleItsOwn() throws IOException {
        EventManager events = open(dir);
        SpaceEvent wreck = new SpaceEvent(UUID.randomUUID(), Id.parse("other:wreck"), 10, 20, null);
        events.schedule(wreck);
        events.schedule(wreck);
        assertEquals(1, events.advance(EMPTY, List.of(), 15).size());
        assertEquals(wreck, open(dir).active(15).get(0));
    }
}
