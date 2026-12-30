package fr.eriniumgroup.space.core.view;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FragmentsTest {
    private static final long ANY = Long.MAX_VALUE;

    @Test
    void aMessageIsCutThenJoinedAsItWas() {
        byte[] whole = new byte[1000];
        for (int i = 0; i < whole.length; i++) {
            whole[i] = (byte) i;
        }
        List<byte[]> parts = Fragments.split(whole, 300);
        assertEquals(4, parts.size());
        Fragments.Joiner joiner = new Fragments.Joiner();
        for (int i = 0; i < 3; i++) {
            assertTrue(joiner.add(7, i, 4, parts.get(i), ANY).isEmpty());
        }
        assertArrayEquals(whole, joiner.add(7, 3, 4, parts.get(3), ANY).orElseThrow());
    }

    @Test
    void anEmptyMessageIsOnePart() {
        assertEquals(1, Fragments.split(new byte[0], 10).size());
    }

    @Test
    void aMissingOrStrangePartDropsTheMessageAndTheNextOneStartsClean() {
        Fragments.Joiner joiner = new Fragments.Joiner();
        assertTrue(joiner.add(1, 0, 3, new byte[] {1}, ANY).isEmpty());
        assertTrue(joiner.add(1, 2, 3, new byte[] {3}, ANY).isEmpty());
        assertTrue(joiner.add(1, 1, 3, new byte[] {2}, ANY).isEmpty(), "a dropped message took a part");
        assertEquals(Optional.empty(), joiner.add(2, 1, 2, new byte[] {9}, ANY), "a part without a start");
        joiner.add(3, 0, 2, new byte[] {4}, ANY);
        assertArrayEquals(new byte[] {4, 5}, joiner.add(3, 1, 2, new byte[] {5}, ANY).orElseThrow());
    }

    @Test
    void aMessageOverTheLimitIsDropped() {
        Fragments.Joiner joiner = new Fragments.Joiner();
        assertTrue(joiner.add(1, 0, 2, new byte[6], 10).isEmpty());
        assertTrue(joiner.add(1, 1, 2, new byte[6], 10).isEmpty());
        assertArrayEquals(new byte[] {1}, joiner.add(2, 0, 1, new byte[] {1}, 10).orElseThrow());
    }
}
