package fr.eriniumgroup.space.core.world_generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Universe;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DefinitionLoaderTest {
    private static final Id STAR = Id.parse("t:star");
    private static final Id BAD = Id.parse("t:bad");
    private static final String STAR_JSON = """
            {"format":1,"name":"Star","type":"star","radius":100,"surface_gravity":1,"sphere_of_influence":1,
             "rotation_period":10,"color":"#ffcc00"}""";
    private static final String PLANET_JSON = """
            {"format":1,"name":"P","type":"planet","parent":"t:star","radius":10,"surface_gravity":1,
             "sphere_of_influence":50,"rotation_period":10,"color":"#112233",
             "orbit":{"semi_major_axis":1000,"eccentricity":0,"inclination":90,"ascending_node":0,
                      "argument_of_periapsis":0,"mean_anomaly_at_epoch":0,"period":100}}""";

    @Test
    void loadsTheShippedExampleUniverse() throws IOException {
        Path folder = Path.of("../space-mod/src/main/resources/data/eriniumspace/eriniumspace/bodies");
        Map<Id, String> json = new HashMap<>();
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString().replace(".json", "");
                json.put(new Id("eriniumspace", name), Files.readString(file));
            }
        }
        Universe.Built built = DefinitionLoader.loadBodies(json);
        assertEquals(java.util.List.of(), built.problems());
        assertEquals(4, built.universe().bodies().size());
        assertEquals("eriniumspace:home",
                built.universe().bodyByDimension(Id.parse("minecraft:overworld")).orElseThrow().id().toString());
    }

    @Test
    void anglesAreReadInDegrees() {
        Universe.Built built = DefinitionLoader.loadBodies(Map.of(STAR, STAR_JSON, Id.parse("t:p"), PLANET_JSON));
        assertEquals(Math.PI / 2, built.universe().body(Id.parse("t:p")).orElseThrow().orbit().inclination(), 1e-12);
        assertEquals(0x112233, built.universe().body(Id.parse("t:p")).orElseThrow().color());
    }

    private static void assertRejected(String badJson, String expectedWord) {
        Universe.Built built = DefinitionLoader.loadBodies(Map.of(STAR, STAR_JSON, BAD, badJson));
        assertEquals(1, built.universe().bodies().size(), "the healthy star must still load");
        assertEquals(1, built.problems().size(), built.problems()::toString);
        String problem = built.problems().get(0);
        assertTrue(problem.contains("t:bad") && problem.contains(expectedWord), problem);
    }

    @Test
    void badFilesAreReportedByIdAndField() {
        assertRejected(PLANET_JSON.replace("\"format\":1", "\"format\":2"), "format");
        assertRejected(PLANET_JSON.replace("\"radius\":10,", ""), "radius");
        assertRejected(PLANET_JSON.replace("\"radius\":10,", "\"radius\":1e999,"), "radius");
        assertRejected(PLANET_JSON.replace("\"radius\":10,", "\"radius\":-1,"), "radius");
        assertRejected(PLANET_JSON.replace("\"planet\"", "\"banana\""), "type");
        assertRejected(PLANET_JSON.replace("\"period\":100", "\"period\":0"), "period");
        assertRejected(PLANET_JSON.replace("#112233", "blue"), "color");
        assertRejected("{ not json", "JSON");
        assertRejected("[]", "JSON");
        assertRejected("{\"format\":1,\"name\":\"x\",\"type\":\"planet\",\"parent\":\"t:star\",\"radius\":1,"
                + "\"surface_gravity\":1,\"sphere_of_influence\":1,\"rotation_period\":1,\"color\":\"#000000\"}",
                "orbit");
    }

    private static final String COLOR = "\"color\":\"#112233\"";

    private static String withSurface(String dimension, String landing) {
        return PLANET_JSON.replace(COLOR, COLOR + ",\"surface\":{\"dimension\":\"" + dimension
                + "\",\"landing\":" + landing + "}");
    }

    @Test
    void badLandingPointsRejectOnlyTheirFile() {
        for (String landing : new String[] {"[0,null,0]", "[0,{},0]", "[0,[],0]", "[0,\"1\",0]",
                "[0,3000000000,0]", "[0,100.7,0]", "[0,1e999,0]", "[0,1]"}) {
            assertRejected(withSurface("t:d", landing), "surface.landing");
        }
    }

    @Test
    void idErrorsNameTheField() {
        assertRejected(withSurface("moon", "[0,0,0]"), "surface.dimension");
        assertRejected(PLANET_JSON.replace("\"parent\":\"t:star\"", "\"parent\":\"star\""),
                "parent");
    }

    @Test
    void aForgottenParentDoesNotReplaceTheStar() {
        assertRejected(PLANET_JSON.replace("\"parent\"", "\"Parent\""), "orbit");
    }

    @Test
    void outOfRangeOrbitsAreRefusedAtLoadTime() {
        assertRejected(PLANET_JSON.replace("semi_major_axis\":1000", "semi_major_axis\":1e19"),
                "semi_major_axis");
        assertRejected(PLANET_JSON.replace("period\":100", "period\":1e-320"), "period");
    }
}
