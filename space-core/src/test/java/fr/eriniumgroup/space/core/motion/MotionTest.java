package fr.eriniumgroup.space.core.motion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import org.junit.jupiter.api.Test;

class MotionTest {

    @Test
    void factoriesWriteTheParametersInRadians() {
        JsonObject fixed = JsonParser.parseString(Motion.fixed(1.5, -2, 1e15).params()).getAsJsonObject();
        assertEquals(1.5, fixed.get("x").getAsDouble());
        assertEquals(-2, fixed.get("y").getAsDouble());
        assertEquals(1e15, fixed.get("z").getAsDouble());

        Motion orbit = Motion.kepler(new OrbitElements(1000, 0.5, 0.1, 0.2, 0.3, 0.4, 600));
        JsonObject params = JsonParser.parseString(orbit.params()).getAsJsonObject();
        assertEquals(Motion.KEPLER, orbit.type());
        assertEquals(1000, params.get("semi_major_axis").getAsDouble());
        assertEquals(0.5, params.get("eccentricity").getAsDouble());
        assertEquals(0.1, params.get("inclination").getAsDouble());
        assertEquals(0.2, params.get("ascending_node").getAsDouble());
        assertEquals(0.3, params.get("argument_of_periapsis").getAsDouble());
        assertEquals(0.4, params.get("mean_anomaly_at_epoch").getAsDouble());
        assertEquals(600, params.get("period").getAsDouble());
    }

    @Test
    void codeWritesForTheCurrentVersion() {
        assertEquals(Motion.CURRENT, Motion.still().version());
        assertEquals(3, new Motion(Motion.FIXED, "{}", 3).version());
        assertThrows(IllegalArgumentException.class, () -> new Motion(Motion.FIXED, "{}", -2));
        assertThrows(IllegalArgumentException.class, () -> Motion.fixed(Double.NaN, 0, 0));
    }
}
