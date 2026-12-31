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
import fr.eriniumgroup.space.core.internal.Wire;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.spatialindex.FrameIndex;
import fr.eriniumgroup.space.core.spatialindex.LiveIndex;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.RecordStore;
import fr.eriniumgroup.space.core.storage.Transaction;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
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
    private int positionsAsked;
    /** Le rayon d'une sonde ; une roche est un point. */
    private double probeRadius = 50;

    private static final ToIntFunction<Id> LAWS =
            law -> law.equals(Motion.FIXED) || law.equals(Motion.KEPLER) ? 0 : -1;

    private ObjectRegistry open() throws IOException {
        return new ObjectRegistry(RecordStore.open(dir), LAWS);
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

    /** Les essais n'ont besoin que des décalages fixes. */
    private static Vec3d offset(FreeObject object) {
        String params = object.anchor().motion().params();
        return new Vec3d(params.equals("{}") ? 0 : Double.parseDouble(params.substring(5, params.indexOf(','))), 0, 0);
    }

    private double radius(FreeObject object) {
        return object.type().equals(PROBE) ? probeRadius : 0;
    }

    /** L'index des recherches, tenu à jour par ce que le registre annonce, comme le serveur les relie. */
    private LiveIndex indexed(ObjectRegistry registry) {
        LiveIndex index = new LiveIndex(new FrameIndex(), new LiveIndex.Source() {
            @Override
            public Collection<Ref> all() {
                return registry.all().stream().map(object -> Ref.object(object.id())).toList();
            }

            @Override
            public Optional<LiveIndex.Place> place(Ref ref) {
                return registry.get(UUID.fromString(ref.key())).map(object ->
                        new LiveIndex.Place(object.anchor().around(), offset(object), radius(object), 0));
            }

            @Override
            public void problem(String what, RuntimeException cause) {
                throw new AssertionError(what, cause);
            }
        });
        registry.onChange(id -> index.changed(Ref.object(id)));
        return index;
    }

    private final Map<ObjectRegistry, LiveIndex> indexes = new HashMap<>();

    /** Ce que l'index propose, jugé à la vraie place : le rayon de l'objet compte. */
    private List<FreeObject> near(ObjectRegistry registry, SpacePos centre, double radius) {
        LiveIndex index = indexes.computeIfAbsent(registry, this::indexed);
        return index.near(centre, radius, 0, 1, ref -> Optional.ofNullable(frame(ref)).map(Pose::at)).stream()
                .map(ref -> registry.get(UUID.fromString(ref.key())).orElseThrow()).filter(object -> {
                    positionsAsked++;
                    return frame(object.anchor().around()).plus(offset(object)).distanceTo(centre)
                            <= radius + radius(object);
                }).toList();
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
    void theRadiusOfAnObjectCounts() throws IOException {
        ObjectRegistry registry = open();
        FreeObject probe = registry.add(object(PROBE, new Anchor(Ref.system(SOL), Motion.fixed(140, 0, 0)),
                Double.POSITIVE_INFINITY));
        assertEquals(Set.of(probe.id()), ids(near(registry, sol(0), 100)));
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
        ObjectRegistry registry = open();
        probeRadius = Double.POSITIVE_INFINITY;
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
        ObjectRegistry registry = new ObjectRegistry(store, LAWS);
        FreeObject kept = registry.add(new FreeObject(UUID.randomUUID(), Id.parse("gone:thing"),
                new Anchor(Ref.system(SOL), Motion.fixed(1, 2, 3)), Owner.team("red"), new Blob(7, new byte[] {4}),
                90));
        Key broken = new Key("objects", "a", "a0000000-0000-0000-0000-000000000000");
        store.commit(new Transaction().put(broken, new byte[] {0, 0, 0, 99}));

        RecordStore again = RecordStore.open(dir);
        ObjectRegistry reopened = new ObjectRegistry(again, LAWS);
        FreeObject back = reopened.get(kept.id()).orElseThrow();
        assertEquals(kept.withAnchor(new Anchor(Ref.system(SOL),
                new Motion(Motion.FIXED, kept.anchor().motion().params(), 0))), back);
        assertEquals(1, reopened.problems().size());
        assertEquals(1, reopened.unreadable());
        assertTrue(again.get(broken).isPresent());
    }

    @Test
    void anAbandonedBatchLeavesTheObjectsAsTheyWere() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        ObjectRegistry registry = new ObjectRegistry(store, LAWS);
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

    private static final FreeObject.Origin ORIGIN = new FreeObject.Origin(
            new SectorKey(Ref.body(Id.parse("t:moon")), -4, 5, 6), Id.parse("t:rocks"));

    private static FreeObject born(double x) {
        FreeObject object = at(SOL, x);
        return new FreeObject(object.id(), object.type(), object.anchor(), null, object.data(), object.expiresAt(), ORIGIN);
    }

    /** Un monde d'avant les secteurs : ses objets n'en ont pas, et se réécrivent sous la forme d'aujourd'hui. */
    @Test
    void anObjectOfFormatOneStillReads() throws IOException {
        RecordStore store = RecordStore.open(dir);
        UUID id = UUID.randomUUID();
        Anchor anchor = new Anchor(Ref.system(SOL), Motion.fixed(1, 2, 3));
        store.commit(new Transaction().put(new Key("objects", id.toString().substring(0, 1), id.toString()),
                Wire.bytes(out -> {
                    out.writeInt(1);
                    Wire.id(out, ROCK);
                    Wire.anchor(out, anchor, LAWS);
                    Wire.owner(out, Owner.team("red"));
                    Wire.data(out, new Blob(3, new byte[] {9}));
                    out.writeDouble(77);
                })));

        ObjectRegistry registry = open();
        assertEquals(List.of(), registry.problems());
        FreeObject old = registry.get(id).orElseThrow();
        assertEquals(Owner.team("red"), old.owner());
        assertEquals(77, old.expiresAt());
        assertTrue(old.originIfAny().isEmpty());
        registry.update(old.expiring(78));
        assertEquals(78, open().get(id).orElseThrow().expiresAt());
    }

    @Test
    void anObjectRemembersTheSectorItWasMadeFor() throws IOException {
        ObjectRegistry registry = open();
        FreeObject first = registry.add(born(1));
        FreeObject second = registry.add(born(2));
        registry.add(at(SOL, 3));
        registry.update(first.withAnchor(new Anchor(Ref.system(FAR), Motion.fixed(9, 9, 9))).withOwner(Owner.team("red")));
        assertEquals(Set.of(first.id(), second.id()), ids(registry.madeIn(ORIGIN.sector())));

        ObjectRegistry again = open();
        assertEquals(Set.of(first.id(), second.id()), ids(again.madeIn(ORIGIN.sector())));
        assertEquals(ORIGIN, again.get(first.id()).orElseThrow().origin());
        again.remove(first.id());
        assertEquals(Set.of(second.id()), ids(again.madeIn(ORIGIN.sector())));
        again.remove(second.id());
        assertEquals(List.of(), again.madeIn(ORIGIN.sector()));
    }

    @Test
    void anAbandonedBatchLeavesTheContentOfASectorAsItWas() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        ObjectRegistry registry = new ObjectRegistry(store, LAWS);
        FreeObject kept = registry.add(born(1));
        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.add(born(2));
            registry.remove(kept.id());
            throw new IllegalStateException("not paid");
        }));
        assertEquals(List.of(kept), registry.madeIn(ORIGIN.sector()));
    }

    @Test
    void anObjectKnowsWhatIsAttachedToIt() throws IOException {
        fr.eriniumgroup.space.core.storage.CachedStore store = new fr.eriniumgroup.space.core.storage.CachedStore(
                fr.eriniumgroup.space.core.storage.RecordBackend.open(dir), Runnable::run);
        ObjectRegistry registry = new ObjectRegistry(store, LAWS);
        FreeObject base = registry.add(at(SOL, 1));
        FreeObject other = registry.add(at(SOL, 2));
        Ref on = Ref.object(base.id());
        FreeObject held = registry.add(object(PROBE, new Anchor(on, Motion.fixed(1, 0, 0)), 50));
        assertEquals(Set.of(held.id()), registry.carriedBy(on));
        assertEquals(Set.of(), registry.carriedBy(Ref.object(other.id())));
        assertEquals(Set.of(), registry.carriedBy(Ref.system(SOL)));
        store.flush();
        assertEquals(Set.of(held.id()), open().carriedBy(on));

        assertThrows(IllegalStateException.class, () -> store.batch(false, () -> {
            registry.update(held.withAnchor(new Anchor(Ref.object(other.id()), Motion.fixed(1, 0, 0))));
            assertEquals(Set.of(), registry.carriedBy(on));
            assertEquals(Set.of(held.id()), registry.carriedBy(Ref.object(other.id())));
            registry.remove(held.id());
            assertEquals(Set.of(), registry.carriedBy(Ref.object(other.id())));
            throw new IllegalStateException("not paid");
        }));
        assertEquals(Set.of(held.id()), registry.carriedBy(on));
        assertEquals(Set.of(), registry.carriedBy(Ref.object(other.id())));
        registry.remove(held.id());
        assertEquals(Set.of(), registry.carriedBy(on));
    }
}
