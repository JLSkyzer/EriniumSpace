package fr.eriniumgroup.space.api.environment;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class BodyEnvironmentTest {
    private static final Id OXYGEN = Id.parse("t:oxygen");

    private static BodyEnvironment full() {
        AtmosphereProfile air = new AtmosphereProfile(101.325, 8500, 40_000, Map.of(OXYGEN, 0.21), 288);
        LawRef altitude = new LawRef(BuiltinAltitudeLaws.EXPONENTIAL_FADE, "{\"near\":50,\"far\":150,\"scale\":20}");
        LawRef sky = new LawRef(BuiltinSkyVisibility.DAYLIGHT, "{\"night_degrees\":-10}");
        return new BodyEnvironment(air, 0.3, 33, 1.0e-7, 0.9, Optional.of(altitude), OptionalDouble.of(63),
                Optional.of(sky));
    }

    @Test
    void bodyEnvironmentRoundTripsThroughItsCodecAndUpgradesFromV0() {
        assertEquals("eriniumspace:environment", BodyEnvironment.KEY.id().toString());
        assertEquals(2, BodyEnvironment.KEY.version());
        String json = BodyEnvironment.KEY.encode(full());
        assertEquals(full(), BodyEnvironment.KEY.decode(json), json);

        // A data pack writes no version: it is read as version 0, which has the same shape.
        String written = "{\"atmosphere\":{\"surface_pressure\":101.325,\"scale_height\":8500,\"ceiling\":40000,"
                + "\"composition\":{\"t:oxygen\":0.21},\"surface_temperature\":288},\"albedo\":0.3,\"greenhouse\":33,"
                + "\"background_radiation\":1.0E-7,\"magnetic_shield\":0.9,\"altitude\":{\"law\":"
                + "\"eriniumspace:exponential_fade\",\"params\":{\"near\":50,\"far\":150,\"scale\":20}},\"zero_y\":63,"
                + "\"sky\":{\"law\":\"eriniumspace:daylight\",\"params\":{\"night_degrees\":-10}}}";
        assertEquals(full(), BodyEnvironment.KEY.decode(BodyEnvironment.KEY.upgrader().upgrade(written, 0)));

        Body body = BodyEnvironment.KEY.set(Body.builder(Id.parse("t:body")).radius(1000), full()).build();
        assertEquals(Optional.of(full()), BodyEnvironment.KEY.read(body));
    }

    @Test
    void whatIsNotWrittenIsTheVacuum() {
        BodyEnvironment bare = BodyEnvironment.KEY.decode("{}");
        assertEquals(BodyEnvironment.builder().build(), bare);
        assertEquals(AtmosphereProfile.NONE, bare.atmosphere());
        assertEquals(0, bare.albedo() + bare.greenhouse() + bare.backgroundRadiation() + bare.magneticShield(), 0);
        assertEquals(Optional.empty(), bare.altitude());
        assertEquals(OptionalDouble.empty(), bare.zeroY());
        assertEquals(Optional.empty(), bare.sky());
        assertEquals(full(), full().toBuilder().build(), "a builder keeps every value");
        assertEquals("{}", BodyEnvironment.KEY.encode(bare));
        BodyEnvironment cold = BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(0, 0, Double.POSITIVE_INFINITY, Map.of(), 100)).build();
        assertEquals(cold, BodyEnvironment.KEY.decode(BodyEnvironment.KEY.encode(cold)), "a temperature without air");
    }

    @Test
    void badBodyEnvironmentDataIsRefused() {
        for (String bad : new String[] {
                "[]", "{\"albdo\":0.3}", "{\"albedo\":2}", "{\"albedo\":\"0.3\"}", "{\"greenhouse\":-1}",
                "{\"background_radiation\":-1}", "{\"magnetic_shield\":-0.1}", "{\"zero_y\":\"63\"}",
                "{\"atmosphere\":{\"surface_pressure\":-5}}", "{\"atmosphere\":{}}",
                "{\"atmosphere\":{\"surface_pressure\":10}}",
                "{\"atmosphere\":{\"surface_pressure\":10,\"scale_height\":100,\"presure\":1}}",
                "{\"atmosphere\":{\"surface_pressure\":10,\"scale_height\":100,\"composition\":{\"NO\":1}}}",
                "{\"atmosphere\":{\"surface_pressure\":10,\"scale_height\":100,\"composition\":{\"t:o\":\"1\"}}}",
                "{\"altitude\":{}}", "{\"altitude\":{\"law\":\"t:law\",\"params\":3}}",
                "{\"altitude\":{\"law\":\"t:law\",\"param\":{}}}"}) {
            assertThrows(IllegalArgumentException.class, () -> BodyEnvironment.KEY.decode(bad), bad);
        }
        assertTrue(BodyEnvironment.KEY.decode("{\"altitude\":{\"law\":\"t:law\"}}").altitude().isPresent(),
                "a law of a mod that is not loaded is kept");
    }

    @Test
    void theBuilderCopiesAndRefuses() {
        assertEquals(full(), full().toBuilder().build());
        assertEquals(0.5, full().toBuilder().albedo(0.5).build().albedo(), 0);
        assertEquals(full().atmosphere(), full().toBuilder().albedo(0.5).build().atmosphere());
        assertThrows(IllegalArgumentException.class, () -> BodyEnvironment.builder().magneticShield(2).build());
        assertThrows(IllegalArgumentException.class, () -> BodyEnvironment.builder().zeroY(Double.NaN).build());
    }
}
