package fr.eriniumgroup.space.core.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ViewSyncTest {
    private static final int LIMIT = 4096;

    private static ViewSync.Entry entry(String id) {
        return new ViewSync.Entry(ViewSync.Kind.OBJECT, id);
    }

    private static List<ViewSync.Change> changes(ViewSync.Update update) {
        return update.packets().stream().flatMap(List::stream).toList();
    }

    @Test
    void theFirstUpdateSendsEverythingAndTheNextNothing() {
        ViewSync sync = new ViewSync();
        Map<ViewSync.Entry, byte[]> visible = Map.of(entry("a"), new byte[] {1}, entry("b"), new byte[] {2});
        assertEquals(2, changes(sync.update(visible, LIMIT)).size());
        assertTrue(sync.update(visible, LIMIT).packets().isEmpty());
    }

    @Test
    void onlyWhatChangedOrLeftIsSent() {
        ViewSync sync = new ViewSync();
        sync.update(Map.of(entry("a"), new byte[] {1}, entry("b"), new byte[] {2}), LIMIT);
        List<ViewSync.Change> next = changes(sync.update(Map.of(entry("a"), new byte[] {9}), LIMIT));
        assertEquals(2, next.size());
        for (ViewSync.Change change : next) {
            if (change.entry().equals(entry("a"))) {
                assertArrayEquals(new byte[] {9}, change.value());
            } else {
                assertEquals(entry("b"), change.entry());
                assertNull(change.value());
            }
        }
    }

    @Test
    void theSameIdOfAnotherKindIsAnotherThing() {
        ViewSync sync = new ViewSync();
        Map<ViewSync.Entry, byte[]> visible = new LinkedHashMap<>();
        visible.put(new ViewSync.Entry(ViewSync.Kind.BODY, "x:y"), new byte[] {1});
        visible.put(new ViewSync.Entry(ViewSync.Kind.SYSTEM, "x:y"), new byte[] {1});
        assertEquals(2, changes(sync.update(visible, LIMIT)).size());
    }

    @Test
    void packetsStayUnderTheLimit() {
        ViewSync sync = new ViewSync();
        Map<ViewSync.Entry, byte[]> visible = new LinkedHashMap<>();
        for (int i = 0; i < 500; i++) {
            visible.put(entry("object-" + i), new byte[100]);
        }
        ViewSync.Update update = sync.update(visible, LIMIT);
        assertTrue(update.packets().size() > 1);
        for (int i = 0; i < update.packets().size(); i++) {
            byte[] packet = ViewCodec.packet(i == 0, i == update.packets().size() - 1, update.packets().get(i));
            assertTrue(packet.length <= LIMIT, packet.length + " bytes");
        }
        assertEquals(500, changes(update).size());
    }

    @Test
    void somethingTooBigForAPacketIsLeftOutAndSaid() {
        ViewSync sync = new ViewSync();
        sync.update(Map.of(entry("big"), new byte[10]), LIMIT);
        ViewSync.Update update = sync.update(Map.of(entry("big"), new byte[2 * LIMIT], entry("small"), new byte[1]),
                LIMIT);
        assertEquals(List.of(entry("big")), update.oversized());
        List<ViewSync.Change> sent = changes(update);
        assertEquals(2, sent.size());
        assertTrue(sent.stream().anyMatch(c -> c.entry().equals(entry("big")) && c.value() == null),
                "the stale copy was not withdrawn");
    }

    @Test
    void afterAResetEverythingIsSentAgain() {
        ViewSync sync = new ViewSync();
        Map<ViewSync.Entry, byte[]> visible = Map.of(entry("a"), new byte[] {1});
        sync.update(visible, LIMIT);
        sync.reset();
        assertEquals(new ArrayList<>(List.of(entry("a"))),
                changes(sync.update(visible, LIMIT)).stream().map(ViewSync.Change::entry).toList());
    }
}
