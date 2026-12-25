package fr.eriniumgroup.space.core.holds;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class HoldRecordTest {
    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OWNER = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final Id WORLD = Id.parse("t:world");

    private static HoldRecord hold(int minX, int minZ, int maxX, int maxZ) {
        return new HoldRecord(ID, OWNER, WORLD, minX, minZ, maxX, maxZ, false, Double.POSITIVE_INFINITY, "");
    }

    @Test
    void countsItsChunksBothEndsIncluded() {
        assertEquals(1, hold(3, -4, 3, -4).chunks());
        assertEquals(6, hold(0, 0, 2, 1).chunks());
        assertEquals(6, hold(-2, -1, -1, 1).chunks());
    }

    @Test
    void theCountOfTheWholeWorldDoesNotOverflow() {
        long side = 2L * HoldRecord.MAX_COORD + 1;
        assertEquals(side * side, hold(-HoldRecord.MAX_COORD, -HoldRecord.MAX_COORD, HoldRecord.MAX_COORD,
                HoldRecord.MAX_COORD).chunks());
        assertTrue(side * side > Integer.MAX_VALUE, "this is meant to be larger than an int");
    }

    @Test
    void containsTheChunksOfItsRectangleOnly() {
        HoldRecord hold = hold(-1, 2, 1, 3);
        assertTrue(hold.contains(-1, 2));
        assertTrue(hold.contains(1, 3));
        assertTrue(hold.contains(0, 2));
        assertFalse(hold.contains(-2, 2));
        assertFalse(hold.contains(2, 3));
        assertFalse(hold.contains(0, 1));
        assertFalse(hold.contains(0, 4));
    }

    @Test
    void anExpiryThatIsInfiniteNeverExpires() {
        assertFalse(hold(0, 0, 0, 0).expires());
        assertTrue(hold(0, 0, 0, 0).withExpiry(5.0).expires());
        assertEquals(5.0, hold(0, 0, 0, 0).withExpiry(5.0).expiresAt());
    }

    @Test
    void absurdRecordsAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> hold(1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> hold(0, 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> hold(-HoldRecord.MAX_COORD - 1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> hold(0, 0, HoldRecord.MAX_COORD + 1, 0));
        assertThrows(IllegalArgumentException.class, () -> hold(0, -HoldRecord.MAX_COORD - 1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> hold(0, 0, 0, HoldRecord.MAX_COORD + 1));
        assertThrows(IllegalArgumentException.class, () -> new HoldRecord(ID, OWNER, WORLD, 0, 0, 0, 0, false,
                Double.NaN, ""));
        assertThrows(IllegalArgumentException.class, () -> new HoldRecord(ID, OWNER, WORLD, 0, 0, 0, 0, false, 1,
                "x".repeat(HoldRecord.MAX_REASON + 1)));
        assertThrows(NullPointerException.class, () -> new HoldRecord(null, OWNER, WORLD, 0, 0, 0, 0, false, 1, ""));
        assertThrows(NullPointerException.class, () -> new HoldRecord(ID, null, WORLD, 0, 0, 0, 0, false, 1, ""));
        assertThrows(NullPointerException.class, () -> new HoldRecord(ID, OWNER, null, 0, 0, 0, 0, false, 1, ""));
        assertThrows(NullPointerException.class, () -> new HoldRecord(ID, OWNER, WORLD, 0, 0, 0, 0, false, 1, null));
    }

    @Test
    void theLongestReasonAndTheEdgesOfTheWorldAreAccepted() {
        new HoldRecord(ID, OWNER, WORLD, -HoldRecord.MAX_COORD, -HoldRecord.MAX_COORD, HoldRecord.MAX_COORD,
                HoldRecord.MAX_COORD, true, 0, "x".repeat(HoldRecord.MAX_REASON));
    }

    @Test
    void eachWitherChangesItsFieldAndNothingElse() {
        HoldRecord base = hold(0, 0, 1, 1);
        HoldRecord later = base.withExpiry(9.5);
        assertEquals(new HoldRecord(ID, OWNER, WORLD, 0, 0, 1, 1, false, 9.5, ""), later);
        assertEquals(Double.POSITIVE_INFINITY, base.expiresAt(), "the record is immutable");
    }
}
