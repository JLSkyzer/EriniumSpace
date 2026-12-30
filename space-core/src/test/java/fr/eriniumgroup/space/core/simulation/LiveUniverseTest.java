package fr.eriniumgroup.space.core.simulation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LiveUniverseTest {
    @TempDir
    Path dir;

    private static final Id SUN = Id.parse("t:sun");
    private static final Id PLANET = Id.parse("t:planet");
    private static final Id MOON = Id.parse("t:moon");
    private static final Id AIR = Id.parse("t:air");

    private final Body sun = Body.builder(SUN).radius(100).build();
    private final Body planet = Body.builder(PLANET).radius(10).parent(SUN).motion(Motion.fixed(1000, 0, 0)).build();
    private final Body moon = Body.builder(MOON).radius(1).parent(PLANET).motion(Motion.fixed(0, 0, 50)).build();

    /** Ce que le moteur dit au cœur, et ce que le cœur lui dit. */
    private static final class Hooks implements LiveUniverse.Hooks {
        final List<Universes.Changes> changes = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        boolean cancel;
        Boolean forced;
        Id busy;
        int restored;

        @Override
        public Optional<Boolean> beforeRemove(Body body, boolean reattach) {
            return cancel ? Optional.empty() : Optional.of(forced != null ? forced : reattach);
        }

        @Override
        public boolean inUse(Id body) {
            return body.equals(busy);
        }

        @Override
        public void changed(Universe universe, Universes.Changes diff) {
            changes.add(diff);
        }

        @Override
        public void restored(Universe universe) {
            restored++;
        }

        @Override
        public void problem(Notice notice) {
            problems.add(notice.text());
        }
    }

    private final Hooks hooks = new Hooks();
    private CachedStore store;

    private LiveUniverse open(BodyLayers layers, DefinitionLoader loader) throws IOException {
        store = new CachedStore(RecordBackend.open(dir), Runnable::run);
        return new LiveUniverse(new Motions(), loader, store, layers, hooks);
    }

    private BodyLayers code() {
        BodyLayers layers = new BodyLayers();
        layers.bodies().declare(SUN, sun);
        layers.bodies().declare(PLANET, planet);
        layers.bodies().declare(MOON, moon);
        return layers;
    }

    private LiveUniverse open() throws IOException {
        return open(code(), new DefinitionLoader(new Motions()));
    }

    private static double gravity(LiveUniverse live, Id id) {
        return live.universe().body(id).orElseThrow().gravity();
    }

    @Test
    void changesMadeInGameSurviveReloadsAndRestarts() throws IOException {
        LiveUniverse live = open();
        Universe before = live.universe();
        live.put(List.of(planet.toBuilder().gravity(3).build()));
        assertEquals(3, gravity(live, PLANET));
        assertEquals(0, before.body(PLANET).orElseThrow().gravity(), "a snapshot never changes");
        assertEquals(Set.of(Ref.body(PLANET)), hooks.changes.get(hooks.changes.size() - 1).changed());

        live.data(List.of(), List.of(planet.toBuilder().gravity(2).build()), Map.of());
        assertEquals(3, gravity(live, PLANET));
        store.flush();

        LiveUniverse again = open();
        assertEquals(3, gravity(again, PLANET));
        assertTrue(again.reset(PLANET));
        assertFalse(again.reset(PLANET), "nothing left to undo");
        assertEquals(0, gravity(again, PLANET));
        again.data(List.of(), List.of(planet.toBuilder().gravity(2).build()), Map.of());
        assertEquals(2, gravity(again, PLANET));
        store.flush();
        assertEquals(0, gravity(open(), PLANET));
    }

    @Test
    void aRemovalLeavesAMarkAndRespectsWhatDependsOnIt() throws IOException {
        LiveUniverse live = open();
        assertFalse(live.remove(Id.parse("t:none"), false));
        LiveUniverse.Refused refused = assertThrows(LiveUniverse.Refused.class, () -> live.remove(PLANET, false));
        assertEquals(LiveUniverse.Reason.DEPENDENTS, refused.reason());
        hooks.cancel = true;
        assertEquals(LiveUniverse.Reason.CANCELLED,
                assertThrows(LiveUniverse.Refused.class, () -> live.remove(MOON, false)).reason());
        hooks.cancel = false;
        hooks.busy = MOON;
        assertEquals(LiveUniverse.Reason.DEPENDENTS,
                assertThrows(LiveUniverse.Refused.class, () -> live.remove(MOON, true)).reason());
        hooks.busy = null;

        hooks.forced = true; // Un auditeur a choisi le rattachement.
        assertTrue(live.remove(PLANET, false));
        Body kept = live.universe().body(MOON).orElseThrow();
        assertEquals(Optional.of(SUN), kept.parent());
        assertEquals(new SpacePos(StarSystem.DEFAULT, 1000, 0, 50),
                live.universe().poseOf(Ref.body(MOON), 0).orElseThrow().position(), "where it was");
        live.data(List.of(), List.of(planet), Map.of());
        assertTrue(live.universe().body(PLANET).isEmpty());
        store.flush();
        LiveUniverse again = open();
        assertTrue(again.universe().body(PLANET).isEmpty());
        assertEquals(Optional.of(SUN), again.universe().body(MOON).orElseThrow().parent());
        assertTrue(again.reset(PLANET));
        assertTrue(again.universe().body(PLANET).isPresent());
    }

    @Test
    void aBodyAddedInGameIsResetAway() throws IOException {
        LiveUniverse live = open();
        Id rock = Id.parse("t:rock");
        live.put(List.of(Body.builder(rock).radius(1).parent(SUN).build()));
        assertTrue(live.reset(rock));
        assertTrue(live.universe().body(rock).isEmpty());
        store.flush();
        assertTrue(open().universe().body(rock).isEmpty());
    }

    @Test
    void putIsWholeOrNothing() throws IOException {
        LiveUniverse live = open();
        Id a = Id.parse("t:a");
        assertThrows(IllegalArgumentException.class, () -> live.put(List.of(
                Body.builder(a).radius(1).parent(SUN).build(),
                Body.builder(Id.parse("t:b")).radius(1).parent(Id.parse("t:nowhere")).build())));
        assertTrue(live.universe().body(a).isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> live.put(List.of(planet.toBuilder().parent(MOON).build())));
        // Un astre peut précéder son parent dans la liste.
        Id b = Id.parse("t:b");
        live.put(List.of(Body.builder(a).radius(1).parent(b).build(), Body.builder(b).radius(1).build()));
        assertTrue(live.universe().body(a).isPresent());
    }

    @Test
    void anAbandonedBatchUndoesBodyChanges() throws IOException {
        LiveUniverse live = open();
        assertThrows(IllegalStateException.class, () -> store.batch(true, () -> {
            live.put(List.of(planet.toBuilder().gravity(7).build()));
            live.remove(MOON, false);
            assertEquals(7, gravity(live, PLANET));
            throw new IllegalStateException("not paid");
        }));
        assertEquals(0, gravity(live, PLANET));
        assertTrue(live.universe().body(MOON).isPresent());
        assertEquals(2, hooks.restored, "the engine is told, so that it resends what it derived");
        store.flush();
        LiveUniverse again = open();
        assertEquals(0, gravity(again, PLANET));
        assertTrue(again.universe().body(MOON).isPresent());
    }

    @Test
    void systemsFollowTheSameRules() throws IOException {
        LiveUniverse live = open();
        Id far = Id.parse("t:far");
        live.putSystems(List.of(StarSystem.builder(far).position(new GalacticPos(4, 0, 0)).build()));
        Id rock = Id.parse("t:rock");
        live.put(List.of(Body.builder(rock).system(far).radius(1).build()));
        assertEquals(LiveUniverse.Reason.DEPENDENTS,
                assertThrows(LiveUniverse.Refused.class, () -> live.removeSystem(far)).reason());
        assertThrows(LiveUniverse.Refused.class, () -> live.removeSystem(StarSystem.DEFAULT));
        store.flush();
        LiveUniverse again = open();
        assertTrue(again.universe().system(far).isPresent());
        assertTrue(again.remove(rock, false));
        assertTrue(again.removeSystem(far));
        assertFalse(again.removeSystem(far));
        assertFalse(again.resetSystem(Id.parse("t:none")));
        assertTrue(again.universe().system(far).isEmpty());
    }

    @Test
    void newerDataIsNeverRewritten() throws IOException {
        DefinitionLoader.ComponentRule two = new DefinitionLoader.ComponentRule(2, (json, from) -> json, json -> {
        });
        DefinitionLoader newer = new DefinitionLoader(new Motions(), key -> Optional.of(two));
        LiveUniverse live = open(code(), newer);
        live.put(List.of(planet.toBuilder().component(AIR, "{\"v\":2}").build()));
        store.flush();

        DefinitionLoader.ComponentRule one = new DefinitionLoader.ComponentRule(1, (json, from) -> json, json -> {
        });
        DefinitionLoader older = new DefinitionLoader(new Motions(), key -> Optional.of(one));
        LiveUniverse back = open(code(), older);
        Body kept = back.universe().body(PLANET).orElseThrow();
        assertEquals(Optional.of("{\"v\":2}"), kept.component(AIR));
        assertEquals(LiveUniverse.Reason.NEWER_DATA, assertThrows(LiveUniverse.Refused.class,
                () -> back.put(List.of(kept.toBuilder().component(AIR, "{\"v\":1}").build()))).reason());
        back.put(List.of(kept.toBuilder().gravity(5).build())); // le reste se change, le composant reste à sa version
        store.flush();
        LiveUniverse forth = open(code(), newer);
        assertEquals(5, gravity(forth, PLANET));
        forth.put(List.of(forth.universe().body(PLANET).orElseThrow().toBuilder()
                .component(AIR, "{\"v\":3}").build()));
    }
}
