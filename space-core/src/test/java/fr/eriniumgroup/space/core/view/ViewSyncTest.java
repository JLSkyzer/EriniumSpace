package fr.eriniumgroup.space.core.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.motion.Ref;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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

    /** Les points d'une chose partent et s'en vont sans elle. */
    @Test
    void thePointsOfAThingAreSentApart() {
        Ref ship = Ref.vessel(new UUID(0, 1));
        ViewSync.Entry itself = new ViewSync.Entry(ViewSync.Kind.VESSEL, ship.key());
        ViewSync.Entry points = ViewSync.Entry.integrity(ship);
        assertNotEquals(points, ViewSync.Entry.integrity(Ref.object(new UUID(0, 1))));
        ViewSync sync = new ViewSync();
        sync.update(Map.of(itself, new byte[] {1}, points, new byte[] {1}), 1000);
        assertEquals(List.of(points), sync.update(Map.of(itself, new byte[] {1}, points, new byte[] {2}), 1000).packets()
                .get(0).stream().map(ViewSync.Change::entry).toList());
        ViewSync.Change gone = sync.update(Map.of(itself, new byte[] {1}), 1000).packets().get(0).get(0);
        assertEquals(points, gone.entry());
        assertNull(gone.value());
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
    void somethingBiggerThanAPacketGoesAloneInItsOwn() {
        ViewSync sync = new ViewSync();
        Map<ViewSync.Entry, byte[]> visible = new LinkedHashMap<>();
        visible.put(entry("small"), new byte[1]);
        visible.put(entry("big"), new byte[2 * LIMIT]);
        visible.put(entry("other"), new byte[1]);
        ViewSync.Update update = sync.update(visible, LIMIT);
        assertEquals(3, update.packets().size());
        assertEquals(2 * LIMIT, update.packets().get(1).get(0).value().length);
        assertEquals(3, changes(update).size());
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
