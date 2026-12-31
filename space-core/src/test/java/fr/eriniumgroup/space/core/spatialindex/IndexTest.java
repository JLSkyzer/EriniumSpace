package fr.eriniumgroup.space.core.spatialindex;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndex.Entry;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class IndexTest {
    private static final Id SOL = Id.parse("t:sol");
    private static final Ref ORIGIN = Ref.system(SOL);

    static Stream<SpatialIndexFactory> both() {
        return Stream.of(FrameIndex.FACTORY, LinearIndex.FACTORY);
    }

    /** Où sont les repères, et combien de fois on l'a demandé. */
    private static final class World implements SpatialIndex.Frames {
        final Map<Ref, Pose> poses = new HashMap<>();
        final Map<Ref, Integer> asked = new HashMap<>();

        World() {
            poses.put(ORIGIN, Pose.at(SpacePos.origin(SOL)));
        }

        @Override
        public Optional<Pose> pose(Ref frame) {
            asked.merge(frame, 1, Integer::sum);
            return Optional.ofNullable(poses.get(frame));
        }

        void place(Ref ref, double x, double y, double z) {
            poses.put(ref, Pose.at(sol(x, y, z)));
        }
    }

    private final World world = new World();

    private static SpacePos sol(double x, double y, double z) {
        return SpacePos.origin(SOL).plus(new Vec3d(x, y, z));
    }

    private static Ref thing(String name) {
        return new Ref(Ref.OBJECT, name);
    }

    private static Entry entry(Ref ref, Ref frame, double x, double y, double z, double radius) {
        return new Entry(ref, frame, new Vec3d(x, y, z), radius);
    }

    /** Ce que rend une recherche, qui ne doit rien dire deux fois et ne demander chaque repère qu'une fois. */
    /** Combien de choses un index du moteur garde ; celui d'un mod n'a pas à le dire. */
    private static int size(SpatialIndex index) {
        return index instanceof FrameIndex frames ? frames.size() : ((LinearIndex) index).size();
    }

    private Set<Ref> near(SpatialIndex index, SpacePos centre, double radius) {
        world.asked.clear();
        List<Ref> found = new ArrayList<>();
        index.near(centre, radius, world, found::add);
        return once(found);
    }

    private Set<Ref> along(SpatialIndex index, SpacePos from, Vec3d motion, double radius) {
        world.asked.clear();
        List<Ref> found = new ArrayList<>();
        index.along(from, motion, radius, world, found::add);
        return once(found);
    }

    private Set<Ref> once(List<Ref> found) {
        Set<Ref> set = new HashSet<>(found);
        assertEquals(found.size(), set.size(), "a thing was given twice");
        world.asked.forEach((frame, times) -> assertEquals(1, times, frame + " was asked more than once"));
        return set;
    }

    // --- La vérité, calculée sans arrondi ---

    private static BigDecimal exact(double value) {
        return new BigDecimal(value);
    }

    private static BigDecimal[] minus(SpacePos place, Vec3d local, SpacePos from) {
        return new BigDecimal[] {
                BigDecimal.valueOf(place.x()).subtract(BigDecimal.valueOf(from.x())).add(exact(place.dx()))
                        .subtract(exact(from.dx())).add(exact(local.x())),
                BigDecimal.valueOf(place.y()).subtract(BigDecimal.valueOf(from.y())).add(exact(place.dy()))
                        .subtract(exact(from.dy())).add(exact(local.y())),
                BigDecimal.valueOf(place.z()).subtract(BigDecimal.valueOf(from.z())).add(exact(place.dz()))
                        .subtract(exact(from.dz())).add(exact(local.z()))};
    }

    private static BigDecimal dot(BigDecimal[] a, BigDecimal[] b) {
        return a[0].multiply(b[0]).add(a[1].multiply(b[1])).add(a[2].multiply(b[2]));
    }

    private int closeCalls;

    /** Vrai si cette chose touche la boule qui va de {@code from} à {@code from + motion}, bornes comprises. */
    private boolean touches(Entry entry, SpacePos from, Vec3d motion, double radius) {
        Pose frame = world.poses.get(entry.frame());
        if (frame == null || !frame.position().system().equals(from.system())) {
            return false;
        }
        // Les cas nets se jugent en double, à un milliardième près ; les autres exactement.
        Vec3d at = frame.position().relativeTo(from).plus(entry.local());
        double way = motion.length();
        double t = way == 0 ? 0 : Math.max(0, Math.min(1,
                (at.x() * motion.x() + at.y() * motion.y() + at.z() * motion.z()) / (way * way)));
        double distance = at.minus(motion.scale(t)).length();
        double reach = radius + entry.radius();
        double doubt = 1e-9 * (at.length() + way + reach);
        if (Math.abs(distance - reach) > doubt) {
            return distance < reach;
        }
        closeCalls++;
        BigDecimal[] place = minus(frame.position(), entry.local(), from);
        BigDecimal[] move = {exact(motion.x()), exact(motion.y()), exact(motion.z())};
        BigDecimal limit = exact(radius).add(exact(entry.radius()));
        limit = limit.multiply(limit);
        BigDecimal ahead = dot(place, move);
        BigDecimal square = dot(move, move);
        if (ahead.signum() <= 0) {
            return dot(place, place).compareTo(limit) <= 0;
        }
        if (ahead.compareTo(square) >= 0) {
            BigDecimal[] end = {place[0].subtract(move[0]), place[1].subtract(move[1]), place[2].subtract(move[2])};
            return dot(end, end).compareTo(limit) <= 0;
        }
        return dot(place, place).multiply(square).subtract(ahead.multiply(ahead))
                .compareTo(limit.multiply(square)) <= 0;
    }

    private static Vec3d direction(Random random) {
        Vec3d v = new Vec3d(random.nextGaussian(), random.nextGaussian(), random.nextGaussian());
        return v.scale(1 / v.length());
    }

    private static double spread(Random random, double low, double high) {
        return low * Math.pow(high / low, random.nextDouble());
    }

    /** Un univers d'essai : trois systèmes, des astres, des lunes, des véhicules et ce qu'ils portent. */
    private final class Drawing {
        final Random random = new Random(20261231);
        final List<Id> systems = List.of(SOL, Id.parse("t:vega"), Id.parse("t:rigel"));
        final List<Ref> bodies = new ArrayList<>();
        final List<Ref> moons = new ArrayList<>();
        final List<Ref> ships = new ArrayList<>();
        final List<Ref> rocks = new ArrayList<>();
        final Map<Ref, Entry> truth = new LinkedHashMap<>();
        final List<SpatialIndex> indexes = List.of(FrameIndex.FACTORY.create(), LinearIndex.FACTORY.create());

        Drawing() {
            systems.forEach(id -> world.poses.put(Ref.system(id), Pose.at(SpacePos.origin(id))));
            for (int i = 0; i < 2_000; i++) {
                UUID id = new UUID(7, i);
                if (i < 60) {
                    bodies.add(Ref.body(Id.parse("t:body" + i)));
                    draw(bodies.get(i));
                } else if (i < 260) {
                    moons.add(Ref.body(Id.parse("t:moon" + i)));
                    draw(moons.get(moons.size() - 1));
                } else if (i < 760) {
                    ships.add(Ref.vessel(id));
                    draw(ships.get(ships.size() - 1));
                } else {
                    rocks.add(Ref.object(id));
                    draw(rocks.get(rocks.size() - 1));
                }
            }
        }

        <T> T one(List<T> of) {
            return of.get(random.nextInt(of.size()));
        }

        /** Donne une place à cette chose, neuve ou non, et suit ce qu'elle porte. */
        void draw(Ref ref) {
            Ref frame;
            double away;
            double radius;
            if (bodies.contains(ref)) {
                frame = Ref.system(one(systems));
                away = spread(random, 1e9, 1e12);
                radius = spread(random, 1e5, 1e8);
            } else if (moons.contains(ref)) {
                frame = one(bodies);
                away = spread(random, 1e6, 1e9);
                radius = spread(random, 1e4, 1e6);
            } else if (ships.contains(ref)) {
                frame = one(random.nextInt(4) == 0 ? bodies : moons);
                away = spread(random, 10, 1e7);
                radius = random.nextBoolean() ? 0 : spread(random, 1, 100);
            } else {
                int where = random.nextInt(10);
                frame = where == 0 ? Ref.system(one(systems))
                        : one(where == 1 ? bodies : where < 4 ? moons : ships);
                away = where == 0 ? spread(random, 1, 1e12) : spread(random, 1, 1e4);
                radius = random.nextBoolean() ? 0 : spread(random, 0.1, 10);
            }
            Entry entry = new Entry(ref, frame, direction(random).scale(away), radius);
            truth.put(ref, entry);
            indexes.forEach(index -> index.put(entry));
            move(ref);
        }

        /** Un repère est n'importe où dans la boule de son entrée ; ce qui le suit va avec lui. */
        void move(Ref ref) {
            Entry entry = truth.get(ref);
            Pose frame = entry == null ? null : world.poses.get(entry.frame());
            if (rocks.contains(ref) || entry == null) {
                return;
            }
            if (frame == null) {
                world.poses.remove(ref);
            } else {
                Vec3d aside = direction(random).scale(entry.radius() * 0.99 * random.nextDouble());
                world.poses.put(ref, Pose.at(frame.position().plus(entry.local()).plus(aside)));
            }
            List.copyOf(truth.values()).stream().filter(e -> e.frame().equals(ref)).forEach(e -> move(e.ref()));
        }

        SpacePos centreOf(Entry entry) {
            return world.poses.get(entry.frame()).position().plus(entry.local());
        }

        void check(String name, SpacePos from, Vec3d motion, double radius, int[] counts) {
            Set<Ref> frames = motion == null ? near(indexes.get(0), from, radius)
                    : along(indexes.get(0), from, motion, radius);
            Set<Ref> linear = motion == null ? near(indexes.get(1), from, radius)
                    : along(indexes.get(1), from, motion, radius);
            assertEquals(linear, frames, name + ": the two indexes disagree");
            Vec3d way = motion == null ? Vec3d.ZERO : motion;
            int touching = 0;
            for (Entry entry : truth.values()) {
                if (touches(entry, from, way, radius)) {
                    touching++;
                    assertTrue(frames.contains(entry.ref()), name + ": " + entry + " was forgotten");
                }
            }
            counts[0] += touching;
            counts[1] += frames.size() - touching;
            counts[2] += touching > 0 ? 1 : 0;
        }
    }

    @Test
    void framesAgreesWithLinear() {
        Drawing drawing = new Drawing();
        Random random = drawing.random;
        int[] counts = new int[3];
        for (int i = 0; i < 1_000; i++) {
            // De temps en temps, des choses changent de place ou de repère, disparaissent ou reviennent.
            if (i % 20 == 19) {
                for (int j = 0; j < 40; j++) {
                    drawing.draw(drawing.one(drawing.one(List.of(drawing.moons, drawing.ships, drawing.rocks))));
                }
                Ref gone = drawing.one(drawing.one(List.of(drawing.ships, drawing.rocks)));
                Entry removed = drawing.truth.remove(gone);
                for (SpatialIndex index : drawing.indexes) {
                    assertEquals(removed != null, index.remove(gone));
                    assertEquals(drawing.truth.size(), size(index));
                }
                drawing.move(drawing.one(drawing.bodies));
            }
            Entry target = drawing.one(List.copyOf(drawing.truth.values()));
            double radius = spread(random, 1, 1e13);
            double reach = radius + target.radius();
            SpacePos there = drawing.centreOf(target);
            // Une fois sur deux juste au bord, là où l'arrondi décide.
            // Une fois sur trois le long d'un axe : la boule touche alors sa boîte, que rien n'élargit.
            double side = random.nextBoolean() ? 1 : -1;
            Vec3d aside = i % 3 != 0 ? direction(random) : i % 9 == 0 ? new Vec3d(side, 0, 0)
                    : i % 9 == 3 ? new Vec3d(0, side, 0) : new Vec3d(0, 0, side);
            SpacePos from = there.plus(aside.scale(i % 2 == 0 ? reach : 2 * reach * random.nextDouble()));
            if (i < 500) {
                drawing.check("near " + i, from, null, radius, counts);
            } else {
                double length = spread(random, 1, 1e13);
                Vec3d way = direction(random);
                // Le trajet passe d'équerre à côté de la cible, au plus près en son milieu, ou part au hasard.
                boolean grazing = i % 4 < 2;
                if (grazing) {
                    way = new Vec3d(aside.y() * way.z() - aside.z() * way.y(),
                            aside.z() * way.x() - aside.x() * way.z(), aside.x() * way.y() - aside.y() * way.x());
                    way = way.scale(1 / way.length());
                }
                SpacePos start = grazing ? from.plus(way.scale(-length / 2)) : from;
                drawing.check("along " + i, start, way.scale(length), radius, counts);
            }
        }
        assertTrue(counts[0] > 20_000 && counts[2] > 400 && closeCalls > 300,
                counts[0] + " touching, " + counts[2] + " searches with one, " + closeCalls + " close calls: too few");
        assertTrue(counts[1] < counts[0] / 100, counts[1] + " given for nothing, " + counts[0] + " touching");
    }

    @ParameterizedTest
    @MethodSource("both")
    void anInfiniteRadiusReturnsEverythingOfTheSystem(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        Ref planet = Ref.body(Id.parse("t:planet"));
        Ref far = Ref.system(Id.parse("t:far"));
        world.place(planet, 1e11, 0, 0);
        world.poses.put(far, Pose.at(SpacePos.origin(Id.parse("t:far"))));
        index.put(entry(planet, ORIGIN, 1e11, 0, 0, 1e6));
        index.put(entry(thing("rock"), planet, 2e6, 0, 0, 1));
        index.put(entry(thing("dust"), ORIGIN, -5e14, 3, 0, 0));
        index.put(entry(thing("edge"), ORIGIN, 9e18, 9e18, -9e18, 0));
        index.put(entry(thing("elsewhere"), far, 0, 0, 0, 1));
        Set<Ref> all = Set.of(planet, thing("rock"), thing("dust"), thing("edge"));
        double endless = Double.POSITIVE_INFINITY;
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            for (double radius : new double[] {1e20, 1e100, 1e200, Double.MAX_VALUE, endless}) {
                assertEquals(all, near(index, sol(3, 0, 0), radius), "near, radius " + radius);
                assertEquals(all, near(index, sol(-9e18, -9e18, 9e18), radius), "from the other end, " + radius);
                assertEquals(all, along(index, sol(3, 0, 0), new Vec3d(0, 5, 0), radius), "along, radius " + radius);
            }
            for (double length : new double[] {1e13, 1e19, 1e100, Double.MAX_VALUE, endless}) {
                Vec3d east = new Vec3d(length, 0, 0);
                assertEquals(Set.of(planet, thing("rock")), along(index, sol(3, 0, 0), east, 0), "a way of " + length);
                assertTrue(along(index, sol(3, 0, 0), new Vec3d(0, -length, 0), 0).isEmpty(), "down for " + length);
            }
            assertEquals(all, along(index, sol(3, 0, 0), new Vec3d(endless, 0, -endless), endless));
        });
    }

    /** Une boule infinie, dans l'arbre ou plus bas, est de toutes les recherches, et ne gêne plus une fois partie. */
    @ParameterizedTest
    @MethodSource("both")
    void whatIsEverywhereIsAlwaysFound(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        Ref ship = thing("ship");
        world.place(ship, 1e9, 0, 0);
        index.put(entry(ship, ORIGIN, 1e9, 0, 0, 10));
        index.put(entry(thing("small"), ship, 5, 0, 0, 1));
        assertTrue(near(index, sol(0, 0, 0), 10).isEmpty());
        index.put(entry(thing("fog"), ship, 5, 0, 0, Double.POSITIVE_INFINITY));
        index.put(entry(thing("giant"), ship, 5, 0, 0, 1e200));
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(Set.of(thing("fog"), thing("giant")), near(index, sol(0, 0, 0), 10));
            assertEquals(Set.of(thing("fog"), thing("giant")), along(index, sol(0, 0, 0), new Vec3d(0, 1e300, 0), 0));
        });
        index.remove(thing("fog"));
        index.remove(thing("giant"));
        assertTrue(near(index, sol(0, 0, 0), 10).isEmpty());
        assertEquals(Set.of(ship, thing("small")), near(index, sol(1e9, 0, 0), 5));
    }

    @ParameterizedTest
    @MethodSource("both")
    void movingAFrameNeedsNoWrite(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        // Un repère qui n'est pas une chose rangée va où il veut.
        Ref comet = Ref.body(Id.parse("t:comet"));
        world.place(comet, 0, 0, 0);
        index.put(entry(thing("probe"), comet, 0, 100, 0, 1));
        assertEquals(Set.of(thing("probe")), near(index, sol(0, 100, 0), 1));
        world.place(comet, 5e12, -3, 0);
        assertTrue(near(index, sol(0, 100, 0), 1).isEmpty(), "it left with its frame");
        assertEquals(Set.of(thing("probe")), near(index, sol(5e12, 97, 0), 1));
        assertEquals(Set.of(thing("probe")), along(index, sol(5e12, 0, 0), new Vec3d(0, 1000, 0), 0));
        // Un repère rangé bouge dans la boule de son entrée, et ce qu'il porte avec lui, à tous les étages.
        Ref ship = thing("ship");
        Ref crate = thing("crate");
        index.put(entry(ship, comet, 0, 0, 0, 5_000));
        index.put(entry(crate, ship, 50, 0, 0, 200));
        index.put(entry(thing("bolt"), crate, 0, 0, 3, 0));
        for (double x : new double[] {-4_990, 0, 4_990}) {
            world.place(ship, 5e12 + x, -3, 0);
            world.place(crate, 5e12 + x + 50 - 190, -3, 0);
            assertTrue(near(index, sol(5e12 + x - 140, -3, 3), 0.01).contains(thing("bolt")), "ship at " + x);
        }
    }

    @ParameterizedTest
    @MethodSource("both")
    void removedEntriesNeverComeBack(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        List<Ref> things = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            things.add(thing("t" + i));
            index.put(entry(things.get(i), ORIGIN, i * 10, 0, 0, 1));
        }
        assertEquals(300, size(index));
        assertEquals(Set.copyOf(things), near(index, sol(0, 0, 0), 1e4));
        for (int i = 0; i < 300; i += 2) {
            assertTrue(index.remove(things.get(i)));
            assertFalse(index.remove(things.get(i)), "already gone");
        }
        for (int i = 1; i < 300; i += 4) {
            index.put(entry(things.get(i), ORIGIN, i * 10, 5e6, 0, 1));
        }
        assertEquals(150, size(index));
        Set<Ref> left = new HashSet<>();
        for (int i = 3; i < 300; i += 4) {
            left.add(things.get(i));
        }
        assertEquals(left, near(index, sol(0, 0, 0), 1e4), "neither what was removed, nor what went away");
        assertEquals(150, near(index, sol(0, 0, 0), 1e8).size());
        index.clear();
        assertEquals(0, size(index));
        assertTrue(near(index, sol(0, 0, 0), Double.POSITIVE_INFINITY).isEmpty());
        index.put(entry(things.get(0), ORIGIN, 0, 0, 0, 1));
        assertEquals(Set.of(things.get(0)), near(index, sol(0, 0, 0), 1));
    }

    @ParameterizedTest
    @MethodSource("both")
    void aFrameThatDisappearsHidesItsChildren(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        Ref ship = thing("ship");
        Ref crate = thing("crate");
        world.place(ship, 100, 0, 0);
        world.place(crate, 110, 0, 0);
        index.put(entry(ship, ORIGIN, 100, 0, 0, 1));
        index.put(entry(crate, ship, 10, 0, 0, 1));
        index.put(entry(thing("bolt"), crate, 1, 0, 0, 0));
        assertEquals(Set.of(ship, crate, thing("bolt")), near(index, sol(100, 0, 0), 50));
        Pose shipPose = world.poses.remove(ship);
        Pose cratePose = world.poses.remove(crate);
        assertEquals(Set.of(ship), near(index, sol(100, 0, 0), 50), "its own entry still stands");
        assertEquals(Set.of(ship), near(index, sol(100, 0, 0), Double.POSITIVE_INFINITY));
        world.poses.put(ship, shipPose);
        world.poses.put(crate, cratePose);
        assertEquals(Set.of(ship, crate, thing("bolt")), near(index, sol(100, 0, 0), 50), "it came back");
        // Le repère n'est plus une chose rangée, mais il a encore une place : ce qu'il porte reste.
        assertTrue(index.remove(ship));
        assertEquals(Set.of(crate, thing("bolt")), near(index, sol(100, 0, 0), 50));
        // Passé dans un autre système, il emporte ce qu'il porte.
        Id vega = Id.parse("t:vega");
        world.poses.put(crate, Pose.at(SpacePos.origin(vega)));
        world.poses.put(ship, Pose.at(new SpacePos(vega, -10, 0, 0)));
        assertTrue(near(index, sol(100, 0, 0), 50).isEmpty());
        assertEquals(Set.of(crate, thing("bolt")), near(index, SpacePos.origin(vega), 50));
    }

    @ParameterizedTest
    @MethodSource("both")
    void aThingThatChangesFrameTakesItsOwnAlong(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        Ref here = Ref.body(Id.parse("t:here"));
        Ref there = Ref.body(Id.parse("t:there"));
        Ref ship = thing("ship");
        world.place(here, 0, 0, 0);
        world.place(there, 1e10, 0, 0);
        world.place(ship, 500, 0, 0);
        index.put(entry(here, ORIGIN, 0, 0, 0, 100));
        index.put(entry(there, ORIGIN, 1e10, 0, 0, 100));
        index.put(entry(ship, here, 500, 0, 0, 1));
        index.put(entry(thing("crate"), ship, 2_000, 0, 0, 1));
        assertEquals(Set.of(thing("crate")), near(index, sol(2_500, 0, 0), 5));
        world.place(ship, 1e10 + 500, 0, 0);
        index.put(entry(ship, there, 500, 0, 0, 1));
        assertTrue(near(index, sol(2_500, 0, 0), 5).isEmpty());
        assertEquals(Set.of(thing("crate")), near(index, sol(1e10 + 2_500, 0, 0), 5));
        assertEquals(4, size(index));
    }

    /** Des choses qui se portent en rond n'ont pas de place ; les ranger et chercher rend quand même la main. */
    @ParameterizedTest
    @MethodSource("both")
    void aLoopOfFramesDoesNotHang(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        Ref a = thing("a");
        Ref b = thing("b");
        Ref c = thing("c");
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            index.put(entry(thing("other"), ORIGIN, 0, 0, 0, 1));
            index.put(entry(thing("self"), thing("self"), 3, 0, 0, 1));
            index.put(entry(a, b, 10, 0, 0, 1));
            index.put(entry(b, c, 10, 0, 0, 1));
            index.put(entry(c, a, 10, 0, 0, 1));
            assertEquals(Set.of(thing("other")), near(index, sol(0, 0, 0), 1e3));
            assertEquals(Set.of(thing("other")), near(index, sol(0, 0, 0), Double.POSITIVE_INFINITY));
            // La boucle se défait : tout le monde retrouve une place.
            index.put(entry(b, ORIGIN, 1e6, 0, 0, 1));
            world.place(b, 1e6, 0, 0);
            world.place(a, 1e6 + 10, 0, 0);
            world.place(c, 1e6 + 20, 0, 0);
            index.put(entry(c, a, 10, 0, 0, 1));
            assertEquals(Set.of(a, b, c), near(index, sol(1e6, 0, 0), 25));
            assertEquals(Set.of(thing("other")), near(index, sol(0, 0, 0), 25), "and the radii shrank back");
            assertTrue(index.remove(thing("self")));
            assertEquals(4, size(index));
        });
    }

    /** Ce qui fait l'intérêt de l'arbre par repère : ce qui est loin n'est pas demandé. */
    @Test
    void aSearchOnlyAsksTheFramesItTouches() {
        SpatialIndex index = FrameIndex.FACTORY.create();
        for (int i = 0; i < 1_000; i++) {
            Ref planet = Ref.body(Id.parse("t:p" + i));
            world.place(planet, i * 1e9, 0, 0);
            index.put(entry(planet, ORIGIN, i * 1e9, 0, 0, 1e6));
            index.put(entry(thing("rock" + i), planet, 2e6, 0, 0, 1));
        }
        assertEquals(Set.of(thing("rock500")), near(index, sol(500e9 + 2e6, 0, 0), 10));
        assertEquals(Set.of(ORIGIN, Ref.body(Id.parse("t:p500"))), world.asked.keySet());
        // Un rayon démesuré, puis revenu à la normale, ne laisse pas la planète partout.
        index.put(entry(thing("rock7"), Ref.body(Id.parse("t:p7")), 2e13, 0, 0, 1));
        index.put(entry(thing("rock7"), Ref.body(Id.parse("t:p7")), 2e6, 0, 0, 1));
        near(index, sol(500e9 + 2e6, 0, 0), 10);
        assertEquals(Set.of(ORIGIN, Ref.body(Id.parse("t:p500"))), world.asked.keySet());
    }

    /** Des milliers de choses rangées dans l'ordre ne font ni une pile trop profonde ni une recherche fausse. */
    @Test
    void aLongRowPutInOrderIsStillATree() {
        SpatialIndex index = FrameIndex.FACTORY.create();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> {
            for (int i = 0; i < 50_000; i++) {
                index.put(entry(thing("t" + i), ORIGIN, i * 100.0, 0, 0, 1));
            }
            Ref carrier = ORIGIN;
            for (int i = 0; i < 1_000; i++) {
                Ref next = thing("chain" + i);
                index.put(entry(next, carrier, 0, 1, 0, 0));
                world.place(next, 0, i + 1, 0);
                carrier = next;
            }
            assertEquals(Set.of(thing("t4000"), thing("t4001")), near(index, sol(400_050, 0, 0), 50));
            assertTrue(near(index, sol(0, 1_000, 0), 0.5).contains(thing("chain999")), "at the end of a long chain");
        });
    }

    @ParameterizedTest
    @MethodSource("both")
    void whatIsNotANumberIsRefused(SpatialIndexFactory factory) {
        SpatialIndex index = factory.create();
        SpacePos here = sol(0, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> index.near(here, -1, world, ref -> { }));
        assertThrows(IllegalArgumentException.class, () -> index.near(here, Double.NaN, world, ref -> { }));
        assertThrows(IllegalArgumentException.class, () -> index.along(here, Vec3d.ZERO, -1, world, ref -> { }));
        assertThrows(IllegalArgumentException.class,
                () -> index.along(here, new Vec3d(0, Double.NaN, 0), 1, world, ref -> { }));
        assertThrows(IllegalArgumentException.class, () -> entry(thing("a"), ORIGIN, 0, 0, 0, -1));
        assertThrows(IllegalArgumentException.class, () -> entry(thing("a"), ORIGIN, 0, 0, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> entry(thing("a"), ORIGIN, Double.NaN, 0, 0, 1));
        assertDoesNotThrow(() -> index.near(here, 0, world, ref -> { }));
    }

    @Test
    void theFactoriesSayTheirNames() {
        assertEquals(SpatialIndexFactory.FRAMES, FrameIndex.FACTORY.id());
        assertEquals(Id.parse("eriniumspace:frames"), FrameIndex.FACTORY.id());
        assertEquals(Id.parse("eriniumspace:linear"), LinearIndex.FACTORY.id());
    }
}
