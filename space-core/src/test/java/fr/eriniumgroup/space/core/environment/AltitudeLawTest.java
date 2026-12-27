package fr.eriniumgroup.space.core.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class AltitudeLawTest {
    private static final double[] HEIGHTS = {-300, -1, 0, 49, 50, 51, 100, 149, 150, 151, 500, 4000};

    private static AltitudeLaw example() {
        return BuiltinAltitudeLaws.exponentialFade(50, 150, 20);
    }

    private static void assertIdentity(AltitudeLaw law, String what) {
        for (double h : HEIGHTS) {
            assertEquals(h, law.altitude(h), 0, what + " altitude of " + h);
            assertEquals(h, law.height(h), 0, what + " height of " + h);
            assertEquals(1, law.metresPerBlock(h), 0, what + " metres per block at " + h);
        }
    }

    @Test
    void withoutDeclarationAltitudeEqualsHeight() {
        assertIdentity(BuiltinAltitudeLaws.identity(), "identity");
    }

    @Test
    void altitudeAndScaleAreContinuousAtBothBounds() {
        AltitudeLaw law = example();
        for (double bound : new double[] {50, 150}) {
            assertEquals(law.altitude(bound - 1e-7), law.altitude(bound + 1e-7), 1e-4, "altitude at " + bound);
            assertEquals(law.metresPerBlock(bound - 1e-7), law.metresPerBlock(bound + 1e-7), 1e-5, "scale at " + bound);
        }
        assertEquals(1, law.metresPerBlock(50), 1e-9);
        assertEquals(20, law.metresPerBlock(150), 1e-9);
    }

    @Test
    void altitudeGrowsStrictly() {
        AltitudeLaw law = example();
        double before = law.altitude(-200.5);
        for (double h = -200; h <= 1000; h += 0.5) {
            double now = law.altitude(h);
            assertTrue(now > before, "altitude does not grow at " + h + ": " + before + " then " + now);
            before = now;
        }
    }

    @Test
    void theScaleIsTheSlopeOfTheAltitude() {
        AltitudeLaw law = example();
        for (double h : new double[] {-10, 20, 75, 100, 125, 300}) {
            double slope = (law.altitude(h + 1e-4) - law.altitude(h - 1e-4)) / 2e-4;
            assertEquals(law.metresPerBlock(h), slope, 1e-4, "at " + h);
        }
    }

    @Test
    void heightIsTheInverseOfAltitude() {
        AltitudeLaw law = example();
        for (double h : HEIGHTS) {
            assertEquals(h, law.height(law.altitude(h)), 1e-9, "height " + h);
        }
        assertTrue(law.altitude(500) > 500, "the law must stretch, or this proves nothing");
    }

    @Test
    void scaleOfOneIsTheIdentity() {
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(50, 150, 1), "scale 1");
    }

    @Test
    void badParametersFallBackToTheIdentity() {
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(150, 150, 20), "far = near");
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(150, 50, 20), "far < near");
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(50, 150, 0.5), "scale below one");
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(50, 150, -20), "negative scale");
        for (double bad : new double[] {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertIdentity(BuiltinAltitudeLaws.exponentialFade(bad, 150, 20), "near " + bad);
            assertIdentity(BuiltinAltitudeLaws.exponentialFade(50, bad, 20), "far " + bad);
            assertIdentity(BuiltinAltitudeLaws.exponentialFade(50, 150, bad), "scale " + bad);
        }
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(-1e308, 1e308, 20), "a span that overflows");
        assertIdentity(BuiltinAltitudeLaws.exponentialFade(0, 1e300, 1e300), "an altitude that overflows");
    }

    @Test
    void aNumericExample() {
        AltitudeLaw law = example();
        assertEquals(50, law.altitude(50), 1e-9);
        assertEquals(684.2, law.altitude(150), 0.1);
        assertEquals(7684.2, law.altitude(500), 0.1);
        assertEquals(20, law.metresPerBlock(500), 0);
        assertEquals(-30, law.altitude(-30), 0);
        assertEquals(1, law.metresPerBlock(Double.NaN), 0, "an unknown height scales nothing");
    }

    @Test
    void theBuiltinLawIsReadFromItsReference() {
        Id fade = BuiltinAltitudeLaws.EXPONENTIAL_FADE;
        assertEquals("eriniumspace:exponential_fade", fade.toString());
        AltitudeLaw law = BuiltinAltitudeLaws.of(new LawRef(fade, "{\"near\":50,\"far\":150,\"scale\":20}")).orElseThrow();
        assertEquals(7684.2, law.altitude(500), 0.1);
        for (String bad : new String[] {"{}", "{\"near\":50,\"far\":150}", "{\"near\":\"50\",\"far\":150,\"scale\":20}",
                "{\"near\":50,\"far\":150,\"scale\":null}", "[1]", "not json {"}) {
            assertIdentity(BuiltinAltitudeLaws.of(new LawRef(fade, bad)).orElseThrow(), bad);
        }
        assertEquals(Optional.empty(), BuiltinAltitudeLaws.of(LawRef.of(Id.parse("t:other"))),
                "a law of a mod is not ours to read");
    }
}
