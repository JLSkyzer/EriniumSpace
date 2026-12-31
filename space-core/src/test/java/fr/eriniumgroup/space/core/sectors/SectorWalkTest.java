package fr.eriniumgroup.space.core.sectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.sectors.SectorWalk.Move;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SectorWalkTest {
    private static final Ref MOON = Ref.body(Id.parse("t:moon"));
    private static final SectorKey CENTRE = new SectorKey(MOON, -3, 7, 1_000_000_000_000L);

    private static List<SectorKey> all(SectorWalk walk, int effort) {
        List<SectorKey> found = new ArrayList<>();
        Move move;
        while ((move = walk.next(effort)) != Move.DONE) {
            if (move == Move.FOUND) {
                found.add(walk.sector());
            }
        }
        return found;
    }

    private static long squared(SectorKey key) {
        long x = key.x() - CENTRE.x();
        long y = key.y() - CENTRE.y();
        long z = key.z() - CENTRE.z();
        return x * x + y * y + z * z;
    }

    private static Set<SectorKey> ball(double radius) {
        Set<SectorKey> wanted = new HashSet<>();
        for (int x = -12; x <= 12; x++) {
            for (int y = -12; y <= 12; y++) {
                for (int z = -12; z <= 12; z++) {
                    if (x * x + y * y + z * z <= radius * radius) {
                        wanted.add(new SectorKey(MOON, CENTRE.x() + x, CENTRE.y() + y, CENTRE.z() + z));
                    }
                }
            }
        }
        return wanted;
    }

    /** Tous ceux de la boule, une fois chacun, du plus proche au plus lointain. */
    @ParameterizedTest
    @ValueSource(doubles = {0, 0.5, 1, 1.8, 8, 11.3})
    void everySectorInRangeComesOnceNearestFirst(double sectors) {
        List<SectorKey> found = all(new SectorWalk(CENTRE, sectors * 1024, 1024), 7);
        assertEquals(ball(sectors), new HashSet<>(found));
        assertEquals(found.size(), new HashSet<>(found).size());
        for (int i = 1; i < found.size(); i++) {
            assertTrue(squared(found.get(i - 1)) <= squared(found.get(i)), "nearest first at " + i);
        }
        assertEquals(CENTRE, found.get(0));
    }

    /** Un rayon d'une prise n'a pas de plafond : rien n'est préparé d'avance. */
    @Test
    void anEndlessBallStartsAtOnce() {
        SectorWalk walk = new SectorWalk(CENTRE, 1e18, 1024);
        assertEquals(Move.FOUND, walk.next(1000));
        assertEquals(CENTRE, walk.sector());
        for (int i = 0; i < 6; i++) {
            assertEquals(Move.FOUND, walk.next(1000));
            assertEquals(1, squared(walk.sector()));
        }
    }

    @Test
    void theEffortIsBounded() {
        SectorWalk walk = new SectorWalk(CENTRE, 8192, 1024);
        int pauses = 0;
        Move move;
        while ((move = walk.next(1)) != Move.DONE) {
            pauses += move == Move.PAUSED ? 1 : 0;
        }
        assertTrue(pauses > 0, "never paused");
    }

    @Test
    void whatIsCoveredIsWhatIsWalked() {
        SectorKey edge = new SectorKey(MOON, CENTRE.x() + 8, CENTRE.y(), CENTRE.z());
        assertTrue(SectorWalk.covers(CENTRE, edge, 8192, 1024));
        assertFalse(SectorWalk.covers(CENTRE, new SectorKey(MOON, CENTRE.x() + 8, CENTRE.y() + 1, CENTRE.z()), 8192, 1024));
        assertTrue(SectorWalk.covers(CENTRE, CENTRE, 0, 1024));
        assertFalse(SectorWalk.covers(CENTRE, new SectorKey(Ref.body(Id.parse("t:other")), CENTRE.x(), CENTRE.y(),
                CENTRE.z()), 8192, 1024), "another frame");
    }
}
