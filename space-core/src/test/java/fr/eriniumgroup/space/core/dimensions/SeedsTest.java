package fr.eriniumgroup.space.core.dimensions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SeedsTest {
    private static final Id CINDER = Id.parse("eriniumspace:cinder");
    private static final Id LUNA = Id.parse("eriniumspace:luna");

    @Test
    void theSameInputsGiveTheSameSeed() {
        assertEquals(Seeds.derive(12345, CINDER), Seeds.derive(12345, CINDER));
        assertEquals(Seeds.derive(12345, CINDER, LUNA), Seeds.derive(12345, CINDER, LUNA));
    }

    @Test
    void theValueIsFixedForeverBecauseAWorldKeepsItsTerrainByIt() {
        // Valeurs relevées une fois ; les changer change le terrain de tous les mondes déjà engendrés.
        assertEquals(-1742761132232543524L, Seeds.derive(12345, CINDER));
    }

    @Test
    void twoKeysTwoSeeds() {
        assertNotEquals(Seeds.derive(12345, CINDER), Seeds.derive(12345, LUNA));
    }

    @Test
    void twoUniversesTwoSeeds() {
        assertNotEquals(Seeds.derive(1, CINDER), Seeds.derive(2, CINDER));
    }

    @Test
    void aSurfaceDependsOnItsBodyAndOnItsOwnName() {
        Id ground = Id.parse("eriniumspace:ground");
        Id caves = Id.parse("eriniumspace:caves");
        assertNotEquals(Seeds.derive(7, CINDER, ground), Seeds.derive(7, CINDER, caves));
        assertNotEquals(Seeds.derive(7, CINDER, ground), Seeds.derive(7, LUNA, ground));
        assertNotEquals(Seeds.derive(7, CINDER, LUNA), Seeds.derive(7, LUNA, CINDER), "the order counts");
    }

    @Test
    void tenThousandKeysDoNotCollide() {
        Set<Long> seen = new HashSet<>();
        for (int i = 0; i < 10_000; i++) {
            assertTrue(seen.add(Seeds.derive(99, new Id("t", "body_" + i))), "collision at " + i);
        }
    }

    @Test
    void aDecimalNumberIsTakenAsIs() {
        assertEquals(123, Seeds.parse("123"));
        assertEquals(-5, Seeds.parse("-5"));
        assertEquals(0, Seeds.parse("0"));
        assertEquals(Long.MAX_VALUE, Seeds.parse("9223372036854775807"));
        assertEquals(Long.MIN_VALUE, Seeds.parse("-9223372036854775808"));
    }

    @Test
    void anyOtherTextIsHashedAndStaysTheSame() {
        assertEquals(5316878342923708264L, Seeds.parse("Mars"));
        assertEquals(Seeds.parse("Mars"), Seeds.parse("Mars"));
        assertNotEquals(Seeds.parse("Mars"), Seeds.parse("mars"));
        // Un nombre trop grand pour tenir dans un long est un texte comme un autre.
        assertEquals(Seeds.parse("9223372036854775808"), Seeds.parse("9223372036854775808"));
        assertNotEquals(Seeds.parse("9223372036854775808"), Seeds.parse("9223372036854775809"));
        assertEquals(-3750763034362895579L, Seeds.parse(""), "the empty text is the hash offset");
    }

    @Test
    void nullIsRefused() {
        assertThrows(NullPointerException.class, () -> Seeds.parse(null));
        assertThrows(NullPointerException.class, () -> Seeds.derive(1, null));
    }

    /** Un secteur repris puis réapproché redonne le même contenu : sa graine ne change jamais non plus. */
    @Test
    void aSectorDependsOnItsFrameItsPlaceAndItsFiller() {
        SectorKey sector = new SectorKey(Ref.body(LUNA), 1, 0, -2);
        long seed = Seeds.derive(7, sector, CINDER);
        assertEquals(-6121727371653262335L, seed, "relevée une fois, ne change plus jamais");
        Set<Long> others = new HashSet<>(List.of(seed, Seeds.derive(8, sector, CINDER), Seeds.derive(7, sector, LUNA),
                Seeds.derive(7, new SectorKey(Ref.system(LUNA), 1, 0, -2), CINDER),
                Seeds.derive(7, new SectorKey(Ref.body(LUNA), 0, 1, -2), CINDER),
                Seeds.derive(7, new SectorKey(Ref.body(LUNA), 1, -2, 0), CINDER),
                Seeds.derive(7, new SectorKey(Ref.body(LUNA), 1, 0, -3), CINDER)));
        assertEquals(7, others.size());
    }
}
