package fr.eriniumgroup.space.core.vessels;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class DestinationTest {
    private static final Id MOON = new Id("test", "moon");
    private static final Id CAVES = new Id("test", "caves");

    @Test
    void surfaceKeysRoundTripWithAndWithoutAPoint() {
        Destination anywhere = Destination.surface(MOON, CAVES);
        assertEquals("test:moon#test:caves", anywhere.key());
        assertEquals(new Destination.SurfacePoint(MOON, CAVES, OptionalInt.empty(), OptionalInt.empty()),
                anywhere.asSurface().orElseThrow());

        Destination pad = Destination.surface(MOON, CAVES, -12, 340);
        assertEquals("test:moon#test:caves@-12,340", pad.key());
        assertEquals(OptionalInt.of(-12), pad.asSurface().orElseThrow().x());
        assertEquals(OptionalInt.of(340), pad.asSurface().orElseThrow().z());
        assertEquals(pad, new Destination(Destination.SURFACE, pad.key()));
        assertTrue(Destination.orbit(MOON).asSurface().isEmpty());
    }

    @Test
    void malformedSurfaceKeysAreRefused() {
        for (String key : new String[] {"test:moon", "test:moon#test:caves@1", "test:moon#test:caves@1,x",
                "test:moon#test:caves@+1,2", "test:moon#test:caves@1,2,3"}) {
            assertThrows(IllegalArgumentException.class, () -> new Destination(Destination.SURFACE, key), key);
        }
    }

    @Test
    void aUuidKeyHasOneSpelling() {
        java.util.UUID id = java.util.UUID.fromString("abcdef01-2345-6789-abcd-ef0123456789");
        for (Id type : new Id[] {Destination.VESSEL, Destination.OBJECT, Destination.REGION}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new Destination(type, id.toString().toUpperCase(java.util.Locale.ROOT)));
            assertEquals(id.toString(), new Destination(type, id.toString()).key());
        }
    }
}
