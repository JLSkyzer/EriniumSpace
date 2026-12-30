package fr.eriniumgroup.space.core.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.universe.BodyLayers;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.core.world_generation.DefinitionLoader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Le cœur d'un univers dont une partie est engendrée : couche la plus basse, jamais sauvegardée, matérialisée à l'usage. */
class LiveUniverseProceduralTest {
    private static final Id SYSTEM = Id.parse("t:gen/0_0_0/system");
    private static final Id STAR = Id.parse("t:gen/0_0_0/star");
    private static final Id PLANET = Id.parse("t:gen/0_0_0/planet");
    private static final Id TWIN = Id.parse("t:gen/0_0_0/twin");

    @TempDir
    Path dir;

    private final List<Universes.Changes> changes = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private CachedStore store;

    private LiveUniverse open() throws IOException {
        store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        return new LiveUniverse(new Motions(), new DefinitionLoader(new Motions()), store, new BodyLayers(),
                new LiveUniverse.Hooks() {
                    @Override
                    public void changed(Universe universe, Universes.Changes diff) {
                        changes.add(diff);
                    }

                    @Override
                    public void problem(Notice notice) {
                        problems.add(notice.text());
                    }
                });
    }

    private static StarSystem system() {
        return StarSystem.builder(SYSTEM).position(new GalacticPos(20, 40, 60)).build();
    }

    private static Body star() {
        return Body.builder(STAR).system(SYSTEM).radius(700).gravity(274).build();
    }

    private static Body planet(double gravity) {
        return Body.builder(PLANET).system(SYSTEM).parent(STAR).motion(Motion.fixed(1000, 0, 0)).radius(60)
                .gravity(gravity).build();
    }

    private static Body twin() {
        return Body.builder(TWIN).system(SYSTEM).parent(STAR).motion(Motion.fixed(0, 0, 3000)).radius(30).build();
    }

    private static void generate(LiveUniverse live, double planetGravity) {
        live.procedural(List.of(system()), List.of(star(), planet(planetGravity), twin()));
    }

    private static double gravity(LiveUniverse live, Id body) {
        return live.universe().body(body).orElseThrow().gravity();
    }

    @Test
    void generatedBodiesAppearInOneChangeAndAreNotSaved() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        assertEquals(3, gravity(live, PLANET));
        assertTrue(live.universe().system(SYSTEM).isPresent());
        assertEquals(1, changes.size(), "one rebuild, one announcement");
        assertEquals(Set.of(Ref.body(STAR), Ref.body(PLANET), Ref.body(TWIN)), changes.get(0).added().stream()
                .filter(ref -> ref.kind().equals(Ref.BODY)).collect(java.util.stream.Collectors.toSet()));
        assertTrue(live.generated(PLANET));
        assertTrue(live.generatedSystem(SYSTEM));

        generate(live, 3);
        assertEquals(1, changes.size(), "the same bodies change nothing");
        store.flush();

        LiveUniverse again = open();
        assertTrue(again.universe().body(PLANET).isEmpty(), "the seed makes them again, nothing keeps them");
        assertTrue(again.universe().system(SYSTEM).isEmpty());
    }

    @Test
    void whatTheGeneratorNoLongerMakesIsGone() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        live.procedural(List.of(system()), List.of(star()));
        assertTrue(live.universe().body(PLANET).isEmpty());
        assertEquals(2, changes.size());
        assertTrue(changes.get(1).removed().contains(Ref.body(PLANET)));
    }

    @Test
    void materializingKeepsTheBodyItsAncestorsAndItsSystemForGood() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        int announced = changes.size();
        assertTrue(live.materialize(PLANET));
        assertFalse(live.generated(PLANET));
        assertFalse(live.generated(STAR), "its parent comes with it");
        assertFalse(live.generatedSystem(SYSTEM), "and its system");
        assertTrue(live.generated(TWIN), "a sibling is not used by anything");
        assertEquals(announced, changes.size(), "the universe shows the same thing as before");
        assertEquals(3, gravity(live, PLANET));
        store.flush();

        LiveUniverse again = open();
        assertEquals(3, gravity(again, PLANET));
        assertEquals(274, gravity(again, STAR));
        assertEquals(new GalacticPos(20, 40, 60), again.universe().system(SYSTEM).orElseThrow().position());
        assertTrue(again.universe().body(TWIN).isEmpty(), "what was never used is not kept");
        assertEquals(PLANET, again.universe().body(PLANET).orElseThrow().id());
        assertEquals(java.util.Optional.of(STAR), again.universe().body(PLANET).orElseThrow().parent());
    }

    @Test
    void onlyAGeneratedBodyCanBeMaterializedAndOnlyOnce() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        assertFalse(live.materialize(Id.parse("t:nothing")));
        assertTrue(live.materialize(PLANET));
        assertFalse(live.materialize(PLANET), "already kept");
        assertFalse(live.materialize(STAR), "kept with the planet");
        live.remove(TWIN, false);
        assertFalse(live.materialize(TWIN), "removed in game");
    }

    @Test
    void aNewVersionOfTheGeneratorNeverChangesAMaterializedBody() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        live.materialize(PLANET);
        store.flush();

        LiveUniverse again = open();
        again.procedural(List.of(system()), List.of(star(), planet(99), twin().toBuilder().radius(31).build()));
        assertEquals(3, gravity(again, PLANET), "built upon: it stays what it was");
        assertEquals(31, again.universe().body(TWIN).orElseThrow().radius(), "unused: it follows the generator");
    }

    @Test
    void aMaterializedBodyGoesBackToTheGeneratorOnReset() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        live.materialize(PLANET);
        live.procedural(List.of(system()), List.of(star(), planet(99), twin()));
        assertEquals(3, gravity(live, PLANET));
        assertTrue(live.reset(PLANET));
        assertEquals(99, gravity(live, PLANET), "the generator's version, since nothing is kept any more");
        assertTrue(live.generated(PLANET));
    }

    @Test
    void aGeneratedBodyRemovedInGameStaysRemovedAndResetGivesItBack() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        assertTrue(live.remove(TWIN, false));
        assertTrue(live.universe().body(TWIN).isEmpty());
        generate(live, 3);
        assertTrue(live.universe().body(TWIN).isEmpty(), "the generator makes it again, the removal still hides it");
        store.flush();
        LiveUniverse again = open();
        generate(again, 3);
        assertTrue(again.universe().body(TWIN).isEmpty(), "also after a restart");
        assertTrue(again.reset(TWIN));
        assertTrue(again.universe().body(TWIN).isPresent());
    }

    @Test
    void aGeneratedBodyThatContradictsTheUniverseIsDroppedAndReported() throws IOException {
        LiveUniverse live = open();
        Body lost = Body.builder(Id.parse("t:gen/9_9_9/rock")).system(Id.parse("t:no_such_system")).radius(10).build();
        live.procedural(List.of(), List.of(lost, Body.builder(Id.parse("t:gen/9_9_9/fine")).radius(10).build()));
        assertTrue(live.universe().body(lost.id()).isEmpty());
        assertTrue(live.universe().body(Id.parse("t:gen/9_9_9/fine")).isPresent(), "the others are kept");
        assertEquals(1, problems.size(), problems.toString());
        assertTrue(problems.get(0).contains("no_such_system"), problems.get(0));
        // Le même défaut redit à chaque réalisation ne remplit pas le journal.
        live.procedural(List.of(), List.of(lost, Body.builder(Id.parse("t:gen/9_9_9/fine")).radius(10).build()));
        assertEquals(1, problems.size(), problems.toString());
    }

    @Test
    void aMaterializationAbandonedWithItsBatchLeavesTheBodyGenerated() throws IOException {
        LiveUniverse live = open();
        generate(live, 3);
        try {
            store.batch(false, () -> {
                live.materialize(PLANET);
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            // Voulu.
        }
        assertTrue(live.generated(PLANET), "back to what it was");
        assertTrue(live.generated(STAR));
        assertEquals(3, gravity(live, PLANET));
        store.flush();
        assertTrue(open().universe().body(PLANET).isEmpty(), "nothing was written");
    }
}
