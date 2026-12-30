package fr.eriniumgroup.space.core.world_generation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefinitionLoaderTest {
    private static final Id ID = Id.parse("t:p");
    private static final Id AIR = Id.parse("t:air");

    private final DefinitionLoader loader = new DefinitionLoader(new Motions());

    private static final String PLANET = """
            {"format":1,"name":"P","type":"eriniumspace:moon","parent":"t:star","radius":10,"gravity":1.5,
             "sphere_of_influence":50,"rotation_period":20,
             "motion":{"type":"eriniumspace:kepler","params":{"semi_major_axis":1000,"inclination":1.5,"period":100}},
             "surfaces":[{"dimension":"t:d","entry_y":300,"exit_y":400,"box":[0,0,0,99,319,99],"arrival":[5,6]},
                         {"id":"t:under","dimension":"t:d","entry_y":-10,"exit_y":-5,"box":[0,-64,0,99,-1,99]}],
             "components":{"t:air":{"pressure":1}}}""";

    private static Body expected() {
        return Body.builder(ID).name(Label.literal("P")).type(Body.MOON).parent(Id.parse("t:star")).radius(10)
                .gravity(1.5).sphereOfInfluence(50).rotationPeriod(20)
                .motion(Motion.kepler(new OrbitElements(1000, 0, 1.5, 0, 0, 0, 100)))
                .surface(Surface.builder(Surface.MAIN, Id.parse("t:d")).box(new Box(0, 0, 0, 99, 319, 99))
                        .arrival(5, 6).heights(300, 400).build())
                .surface(Surface.builder(Id.parse("t:under"), Id.parse("t:d")).box(new Box(0, -64, 0, 99, -1, 99))
                        .heights(-10, -5).build())
                .component(AIR, "{\"pressure\":1}").build();
    }

    @Test
    void aBodyFromADataPackEqualsTheSameBodyBuiltInCode() {
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, PLANET));
        assertEquals(List.of(), loaded.problems());
        assertEquals(List.of(expected()), loaded.items());
        assertEquals(2, loaded.items().get(0).surfaces().size());
    }

    @Test
    void whatIsWrittenReadsBackTheSame() {
        Body body = expected().toBuilder().name(new Label("body.t.p", "Pea")).luminosity(3).build();
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, loader.write(body, Map.of())));
        assertEquals(List.of(), loaded.problems());
        assertEquals(List.of(body), loaded.items());

        StarSystem system = StarSystem.builder(ID).name(Label.literal("Far")).position(new GalacticPos(1, 2, 3))
                .component(AIR, "{}").build();
        DefinitionLoader.Loaded<StarSystem> systems = loader.loadSystems(Map.of(ID, loader.write(system, Map.of())));
        assertEquals(List.of(), systems.problems());
        assertEquals(List.of(system), systems.items());
    }

    @Test
    void aDataPackMayWriteARepulsiveBodyTurningBackwards() {
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID,
                PLANET.replace("\"gravity\":1.5", "\"gravity\":-4").replace("\"rotation_period\":20",
                        "\"rotation_period\":-20")));
        assertEquals(List.of(), loaded.problems());
        assertEquals(List.of(expected().toBuilder().gravity(-4).rotationPeriod(-20).build()), loaded.items());
        assertRejected(PLANET.replace("\"gravity\":1.5", "\"gravity\":1e999"), "gravity");
        assertRejected(PLANET.replace("\"sphere_of_influence\":50", "\"sphere_of_influence\":-1"), "sphere_of_influence");
    }

    private static String surface(int entry, int exit) {
        return "{\"format\":1,\"radius\":1,\"surfaces\":[{\"dimension\":\"t:d\",\"entry_y\":" + entry
                + ",\"exit_y\":" + exit + "}]}";
    }

    @Test
    void enteringAboveTheExitIsRefusedWithAMessage() {
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, surface(320, 320)));
        assertEquals(List.of(), loaded.items());
        assertEquals(1, loaded.problems().size());
        assertTrue(loaded.problems().get(0).text().contains("must be below"), loaded.problems()::toString);
    }

    private void assertRejected(String badJson, String expectedWord) {
        DefinitionLoader.Loaded<Body> loaded =
                loader.loadBodies(Map.of(Id.parse("t:bad"), badJson, ID, PLANET));
        assertEquals(List.of(expected()), loaded.items(), "the healthy body must still load");
        assertEquals(1, loaded.problems().size(), loaded.problems()::toString);
        String problem = loaded.problems().get(0).text();
        assertTrue(problem.contains("t:bad") && problem.contains(expectedWord), problem);
    }

    @Test
    void badFilesAreReportedByIdAndField() {
        assertRejected(PLANET.replace("\"format\":1", "\"format\":2"), "format");
        assertRejected(PLANET.replace("\"radius\":10,", ""), "radius");
        assertRejected(PLANET.replace("\"radius\":10,", "\"radius\":1e999,"), "radius");
        assertRejected(PLANET.replace("\"radius\":10,", "\"radius\":-1,"), "radius");
        assertRejected(PLANET.replace("\"gravity\":1.5", "\"surface_gravity\":1.5"), "surface_gravity");
        assertRejected(PLANET.replace("\"eriniumspace:moon\"", "\"moon\""), "type");
        assertRejected(PLANET.replace("\"parent\":\"t:star\"", "\"parent\":\"star\""), "parent");
        assertRejected(PLANET.replace("\"period\":100", "\"period\":0"), "period");
        assertRejected(PLANET.replace("\"semi_major_axis\":1000", "\"semi_major_axis\":1e19"), "semi_major_axis");
        assertRejected(PLANET.replace("\"inclination\":1.5", "\"inclinaison\":1.5"), "inclinaison");
        assertRejected(PLANET.replace("[0,0,0,99,319,99]", "[0,0,0,99,319]"), "box");
        assertRejected(PLANET.replace("[5,6]", "[5.5,6]"), "arrival");
        assertRejected(PLANET.replace("[5,6]", "[500,6]"), "outside");
        assertRejected(PLANET.replace("\"t:under\"", "\"eriniumspace:surface\""), "twice");
        assertRejected("{ not json", "JSON");
        assertRejected("[]", "JSON");
    }

    // Les champs des surfaces à la demande (tâche 10)

    private static String withSurface(String fields) {
        return "{\"format\":1,\"radius\":1,\"surfaces\":[{\"dimension\":\"t:d\",\"entry_y\":100,\"exit_y\":200"
                + (fields.isEmpty() ? "" : "," + fields) + "}]}";
    }

    private Surface onlySurface(String fields) {
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, withSurface(fields)));
        assertEquals(List.of(), loaded.problems());
        return loaded.items().get(0).surfaces().get(0);
    }

    private String problemOf(String fields) {
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, withSurface(fields)));
        assertEquals(List.of(), loaded.items(), "the file should have been refused");
        assertEquals(1, loaded.problems().size(), loaded.problems()::toString);
        return loaded.problems().get(0).text();
    }

    @Test
    void aSurfaceReadsItsTemplateSeedLawsProviderAndKeepLoaded() {
        Surface surface = onlySurface("\"template\":\"t:flat\",\"seed\":-12345678901234,"
                + "\"clock\":{\"law\":\"t:day\",\"params\":{\"period\":2400}},\"weather\":{\"law\":\"t:rain\"},"
                + "\"provider\":\"t:maker\",\"keep_loaded\":true");
        assertEquals(Optional.of(Id.parse("t:flat")), surface.template());
        assertEquals(-12345678901234L, surface.seed().orElseThrow());
        assertEquals(Optional.of(new LawRef(Id.parse("t:day"), "{\"period\":2400}")), surface.clock());
        assertEquals(Optional.of(LawRef.of(Id.parse("t:rain"))), surface.weather());
        assertEquals(Optional.of(Id.parse("t:maker")), surface.provider());
        assertTrue(surface.keepLoaded());
    }

    @Test
    void aSeedIsANumberOrAText() {
        assertEquals(42L, onlySurface("\"seed\":42").seed().orElseThrow());
        assertEquals(42L, onlySurface("\"seed\":\"42\"").seed().orElseThrow());
        assertEquals(fr.eriniumgroup.space.core.dimensions.Seeds.parse("Mars"),
                onlySurface("\"seed\":\"Mars\"").seed().orElseThrow());
        assertEquals(Long.MAX_VALUE, onlySurface("\"seed\":9223372036854775807").seed().orElseThrow());
        assertTrue(problemOf("\"seed\":1.5").contains("seed"));
        assertTrue(problemOf("\"seed\":99999999999999999999").contains("seed"));
        assertTrue(problemOf("\"seed\":true").contains("seed"));
    }

    @Test
    void aTemplateNeedsItsWorldAndALawNeedsItsName() {
        // Le monde que la surface prendra est toujours à dire : le modèle ne le nomme pas.
        String noWorld = "{\"format\":1,\"radius\":1,\"surfaces\":[{\"template\":\"t:flat\",\"entry_y\":100,\"exit_y\":200}]}";
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, noWorld));
        assertEquals(List.of(), loaded.items());
        assertTrue(loaded.problems().get(0).text().contains("dimension"), loaded.problems()::toString);
        assertTrue(problemOf("\"clock\":{\"params\":{}}").contains("clock.law"));
        assertTrue(problemOf("\"weather\":{\"law\":3}").contains("weather.law"));
        assertTrue(problemOf("\"clock\":\"t:day\"").contains("clock"));
        assertTrue(problemOf("\"template\":\"no namespace\"").contains("template"));
        assertTrue(problemOf("\"keep_loaded\":\"yes\"").contains("keep_loaded"));
        assertTrue(problemOf("\"clock\":{\"law\":\"t:day\",\"period\":2}").contains("period"));
    }

    @Test
    void anOldFileReadsAsBeforeWithNoTemplateAndNothingKept() {
        Surface surface = onlySurface("");
        assertTrue(surface.template().isEmpty());
        assertTrue(surface.seed().isEmpty());
        assertTrue(surface.clock().isEmpty());
        assertTrue(surface.weather().isEmpty());
        assertTrue(surface.provider().isEmpty());
        assertFalse(surface.keepLoaded());
    }

    @Test
    void theNewFieldsAreWrittenBackAndToBuilderKeepsThem() {
        Surface full = Surface.builder(Surface.MAIN, Id.parse("t:d")).heights(100, 200).template(Id.parse("t:flat"))
                .seed(7).clock(new LawRef(Id.parse("t:day"), "{\"period\":2400}")).weather(LawRef.of(Id.parse("t:rain")))
                .provider(Id.parse("t:maker")).keepLoaded(true).build();
        assertEquals(full, full.toBuilder().build());
        Body body = Body.builder(ID).radius(5).surface(full).build();
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(Map.of(ID, loader.write(body, Map.of())));
        assertEquals(List.of(), loaded.problems());
        assertEquals(List.of(body), loaded.items());
        // Une surface sans rien de tout cela s'écrit comme avant : aucun champ en plus.
        Surface plain = Surface.builder(Surface.MAIN, Id.parse("t:d")).heights(100, 200).build();
        String written = loader.write(Body.builder(ID).radius(5).surface(plain).build(), Map.of());
        assertFalse(written.contains("template") || written.contains("seed") || written.contains("keep_loaded")
                || written.contains("clock") || written.contains("weather") || written.contains("provider"), written);
        assertFalse(plain.equals(full));
    }

    @Test
    void componentsOfALoadedKeyAreConvertedAndCheckedOthersKept() {
        DefinitionLoader.ComponentRule rule = new DefinitionLoader.ComponentRule(2,
                (json, from) -> json.replace("\"p\"", "\"pressure\""), json -> {
                    if (!json.contains("pressure")) {
                        throw new IllegalArgumentException("no pressure");
                    }
                });
        DefinitionLoader checked = new DefinitionLoader(new Motions(),
                key -> key.equals(AIR) ? Optional.of(rule) : Optional.empty());
        String old = "{\"format\":1,\"radius\":1,\"components\":{\"t:air\":{\"p\":1},\"t:other\":{\"a\":1}}}";
        Body read = checked.loadBodies(Map.of(ID, old)).items().get(0);
        assertEquals(Optional.of("{\"pressure\":1}"), read.component(AIR));
        assertEquals(Optional.of("{\"a\":1}"), read.component(Id.parse("t:other")));
        assertTrue(checked.write(read, Map.of()).contains("\"component_versions\":{\"t:air\":2}"));

        String bad = "{\"format\":1,\"radius\":1,\"components\":{\"t:air\":{}},\"component_versions\":{\"t:air\":2}}";
        assertTrue(checked.loadBodies(Map.of(ID, bad)).problems().get(0).text().contains("t:air"));

        String newer = "{\"format\":1,\"radius\":1,\"components\":{\"t:air\":{\"z\":1}},"
                + "\"component_versions\":{\"t:air\":5}}";
        DefinitionLoader.Loaded<Body> kept = checked.loadBodies(Map.of(ID, newer));
        assertEquals(Map.of(ID, Map.of(AIR, 5)), kept.componentVersions());
        assertEquals(Optional.of("{\"z\":1}"), kept.items().get(0).component(AIR));
        assertTrue(checked.write(kept.items().get(0), kept.componentVersions().get(ID)).contains("\"t:air\":5"));
    }

    @Test
    void theShippedExampleUniverseIsValid() throws IOException {
        Path folder = Path.of("../space-example/src/main/resources/data/eriniumspace_example/eriniumspace/bodies");
        Map<Id, String> json = new HashMap<>();
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String name = file.getFileName().toString().replace(".json", "");
                json.put(new Id("eriniumspace_example", name), Files.readString(file));
            }
        }
        DefinitionLoader.Loaded<Body> loaded = loader.loadBodies(json);
        assertEquals(List.of(), loaded.problems());
        Universes.Built built = Universes.of(List.of(), loaded.items(), new Motions());
        assertEquals(List.of(), built.problems());
        assertEquals(4, built.universe().bodies().size());
        Body home = built.universe().bodyByDimension(Id.parse("minecraft:overworld")).orElseThrow();
        assertEquals("eriniumspace_example:home", home.id().toString());
        assertEquals("Terra", home.name().fallback());
        assertEquals(100, home.surface(Surface.MAIN).orElseThrow().entryY());
        Body moon = built.universe().body(Id.parse("eriniumspace_example:moon")).orElseThrow();
        assertEquals(Optional.of(home.id()), moon.parent());
    }
}
