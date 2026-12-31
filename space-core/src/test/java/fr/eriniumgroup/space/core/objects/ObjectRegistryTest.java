package fr.eriniumgroup.space.core.objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ObjectRegistryTest {
    private static final Id SOL = Id.parse("t:sol");
    private static final Id FAR = Id.parse("t:far");
    private static final Id ROCK = Id.parse("t:rock");
    private static final Id PROBE = Id.parse("t:probe");

    @TempDir
    Path dir;

    /** Les repères que les essais font bouger. */
    private final Map<Ref, SpacePos> frames = new HashMap<>();
    private int framesAsked;
    private int positionsAsked;

    private final ObjectRegistry.Rules rules = new ObjectRegistry.Rules() {
        @Override
        public int motionVersion(Id law) {
            return law.equals(Motion.FIXED) || law.equals(Motion.KEPLER) ? 0 : -1;
        }

        @Override
        public double radius(FreeObject object) {
            return object.type().equals(PROBE) ? 50 : 0;
        }
    };

    private ObjectRegistry open() throws IOException {
        return new ObjectRegistry(RecordStore.open(dir), 100, rules);
    }

    private static FreeObject at(Id system, double x) {
        return object(ROCK, new Anchor(Ref.system(system), Motion.fixed(x, 0, 0)), Double.POSITIVE_INFINITY);
    }

    private static FreeObject object(Id type, Anchor anchor, double expiresAt) {
        return new FreeObject(UUID.randomUUID(), type, anchor, null, Blob.EMPTY, expiresAt);
    }

    private SpacePos frame(Ref ref) {
        if (ref.kind().equals(Ref.SYSTEM)) {
            return SpacePos.origin(Id.parse(ref.key()));
        }
        return frames.get(ref);
    }

    private List<FreeObject> near(ObjectRegistry registry, SpacePos centre, double radius) {
        return registry.within(centre, radius, type -> true, ref -> {
            framesAsked++;
            return Optional.ofNullable(frame(ref)).map(Pose::at);
        }, anchor -> {
            positionsAsked++;
            // Les essais n'ont besoin que des décalages fixes.
            SpacePos around = frame(anchor.around());
            String params = anchor.motion().params();
            double x = params.equals("{}") ? 0 : Double.parseDouble(params.substring(5, params.indexOf(',')));
            return Optional.ofNullable(around).map(p -> Pose.at(p.plus(new Vec3d(x, 0, 0))));
        });
    }

    private static Set<UUID> ids(List<FreeObject> objects) {
        return objects.stream().map(FreeObject::id).collect(Collectors.toSet());
    }

    private static SpacePos sol(double x) {
        return SpacePos.origin(SOL).plus(new Vec3d(x, 0, 0));
    }

    @Test
    void aSearchReturnsOnlyItsOwnSystemAndReadsNearbySectorsOnly() throws IOException {
        ObjectRegistry registry = open();
        FreeObject here = registry.add(at(SOL, 10));
        registry.add(at(FAR, 10));
        for (int i = 1; i <= 200; i++) {
            registry.add(at(SOL, i * 100_000.0));
        }
        positionsAsked = 0;
        assertEquals(Set.of(here.id()), ids(near(registry, sol(0), 500)));
        assertTrue(positionsAsked <= 2, "looked at " + positionsAsked + " objects");
        assertTrue(near(registry, sol(0), 1).isEmpty());
    }

    @Test
    void theRadiusOfAnObjectCountsAndTypesAreFiltered() throws IOException {
        ObjectRegistry registry = open();
        FreeObject probe = registry.add(object(PROBE, new Anchor(Ref.system(SOL), Motion.fixed(140, 0, 0)),
                Double.POSITIVE_INFINITY));
        assertEquals(Set.of(probe.id()), ids(near(registry, sol(0), 100)));
        assertTrue(registry.within(sol(0), 1000, ROCK::equals, ref -> Optional.of(Pose.at(sol(0))),
                anchor -> Optional.of(Pose.at(sol(0)))).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> near(registry, sol(0), -1));
    }

    /** Un rayon sans limite rend tout le système ; compté en secteurs, il dépasse ce qu'un {@code long} sait dire. */
    @ParameterizedTest
    @ValueSource(doubles = {1e9, 1e20, 5e20, 1e21, 1e100, Double.MAX_VALUE, Double.POSITIVE_INFINITY})
    void anImmenseOrInfiniteRadiusReturnsTheWholeSystemAtOnce(double radius) throws IOException {
        ObjectRegistry registry = open();
        FreeObject here = registry.add(at(SOL, 10));
        FreeObject there = registry.add(at(SOL, -5e8));
        registry.add(at(FAR, 10));
        Ref earth = Ref.body(Id.parse("t:earth"));
        frames.put(earth, sol(1e7));
        FreeObject around = registry.add(object(ROCK, new Anchor(earth, Motion.fixed(3, 0, 0)), Double.POSITIVE_INFINITY));
        assertEquals(Set.of(here.id(), there.id(), around.id()), assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> ids(near(registry, sol(0), radius))));
    }

    /** Un objet immense élargit toutes les recherches de son système : elles rendent quand même la main. */
    @Test
    void anImmenseObjectDoesNotStopTheSearchesOfItsSystem() throws IOException {
        ObjectRegistry registry = new ObjectRegistry(RecordStore.open(dir), 100, new ObjectRegistry.Rules() {
            @Override
            public int motionVersion(Id law) {
                return 0;
            }

            @Override
            public double radius(FreeObject object) {
                return object.type().equals(PROBE) ? Double.POSITIVE_INFINITY : 0;
            }
        });
        FreeObject immense = registry.add(object(PROBE, new Anchor(Ref.system(SOL), Motion.fixed(1e9, 0, 0)),
                Double.POSITIVE_INFINITY));
        registry.add(at(SOL, 1_000));
        assertEquals(Set.of(immense.id()), assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> ids(near(registry, sol(0), 10))));
    }

    @Test
    void whatFollowsAFrameIsSkippedWhenTheFrameIsTooFar() throws IOException {
        ObjectRegistry registry = open();
        Ref ship = Ref.vessel(UUID.randomUUID());
        frames.put(ship, sol(1_000_000));
        FreeObject towed = registry.add(object(ROCK, new Anchor(ship, Motion.fixed(30, 0, 0)),
                Double.POSITIVE_INFINITY));
        positionsAsked = 0;
        assertTrue(near(registry, sol(0), 1000).isEmpty());
        assertEquals(0, positionsAsked);
        // Le repère vient près : l'objet le suit.
        frames.put(ship, sol(0));
        assertEquals(Set.of(towed.id()), ids(near(registry, sol(0), 40)));
        frames.put(ship, sol(500));
        assertEquals(Set.of(towed.id()), ids(near(registry, sol(530), 1)));
    }

    @Test
    void movingAndRemovingKeepTheIndexRight() throws IOException {
        ObjectRegistry registry = open();
        FreeObject rock = registry.add(at(SOL, 10));
        registry.update(rock.withAnchor(new Anchor(Ref.system(SOL), Motion.fixed(5000, 0, 0))));
        assertTrue(near(registry, sol(0), 100).isEmpty());
        assertEquals(Set.of(rock.id()), ids(near(registry, sol(5000), 10)));
        registry.remove(rock.id());
        registry.remove(rock.id());
        assertTrue(near(registry, sol(5000), 10).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> registry.update(rock));
    }

    @Test
    void expiredObjectsAreListedOldestFirst() throws IOException {
        ObjectRegistry registry = open();
        FreeObject late = registry.add(object(ROCK, new Anchor(Ref.system(SOL), Motion.still()), 20));
        FreeObject soon = registry.add(object(ROCK, new Anchor(Ref.system(SOL), Motion.still()), 10));
        registry.add(at(SOL, 0));
        assertTrue(registry.due(9).isEmpty());
        assertEquals(List.of(soon, late), registry.due(20));
        registry.update(soon.expiring(100));
        assertEquals(List.of(late), registry.due(20));
    }

    @Test
    void everythingSurvivesAReopenAndWhatIsUnreadableIsLeftAlone() throws IOException {
        RecordStore store = RecordStore.open(dir);
        ObjectRegistry registry = new ObjectRegistry(store, 100, rules);
        FreeObject kept = registry.add(new FreeObject(UUID.randomUUID(), Id.parse("gone:thing"),
                new Anchor(Ref.system(SOL), Motion.fixed(1, 2, 3)), Owner.team("red"), new Blob(7, new byte[] {4}),
                90));
        Key broken = new Key("objects", "a", "a0000000-0000-0000-0000-000000000000");
        store.commit(new Transaction().put(broken, new byte[] {0, 0, 0, 99}));

        RecordStore again = RecordStore.open(dir);
        ObjectRegistry reopened = new ObjectRegistry(again, 100, rules);
        FreeObject back = reopened.get(kept.id()).orElseThrow();
        assertEquals(kept.withAnchor(new Anchor(Ref.system(SOL),
                new Motion(Motion.FIXED, kept.anchor().motion().params(), 0))), back);
        assertEquals(1, reopened.problems().size());
        assertTrue(again.get(broken).isPresent());
    }

    @Test
    void anAbandonedBatchLeavesTheObjectsAsTheyWere() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        ObjectRegistry registry = new ObjectRegistry(store, 100, rules);
        FreeObject removed = registry.add(at(SOL, 10));
        FreeObject moved = registry.add(object(PROBE,
                new Anchor(Ref.system(SOL), Motion.fixed(20, 0, 0)), 50));
        FreeObject made = at(SOL, 30);

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.add(made);
            registry.remove(removed.id());
            registry.update(moved.withAnchor(new Anchor(Ref.system(FAR), Motion.fixed(0, 0, 0))).expiring(5000));
            throw new IllegalStateException("not paid");
        }));

        assertTrue(registry.get(made.id()).isEmpty(), "the object created in the batch is still there");
        assertEquals(Set.of(removed.id(), moved.id()), ids(near(registry, SpacePos.origin(SOL), 100)));
        assertEquals(Set.of(), ids(near(registry, SpacePos.origin(FAR), 100)));
        assertEquals(List.of(moved.id()), registry.due(100).stream().map(FreeObject::id).toList());
    }
}
