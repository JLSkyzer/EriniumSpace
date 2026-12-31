package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.universe.Motions;
import fr.eriniumgroup.space.core.universe.Universes;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.LongSupplier;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce que coûtent aujourd'hui les recherches dans l'espace : le point de comparaison du lot 5, à refaire après chacune de
 * ses tâches (lignes {@code [spatial-measure] …} du journal). Joué seulement avec {@code -Pmeasure=<n'importe quoi>}, sur
 * une machine au repos.
 *
 * <p>Chaque ligne donne deux passages. Le premier suit le protocole du lot : {@value #WARM} appels de chauffe, puis la
 * médiane de {@value #SAMPLES} relevés. Le second recommence sur le même code déjà chaud : l'écart entre les deux dit si
 * la chauffe suffisait. Un appel plus court que {@value #SHORTEST_NANOS} ns est relevé par groupes, l'horloge de Windows
 * n'avançant que par pas de 100 ns. {@code work} est ce que les appels ont réellement rendu.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SpatialMeasureGameTests {
    private static final int WARM = 2000;
    private static final int SAMPLES = 200;
    private static final long SHORTEST_NANOS = 20_000;
    /** Une chauffe s'arrête là même si elle n'a pas fait tous ses appels ; la ligne dit combien elle en a fait. */
    private static final long LONGEST_WARM_NANOS = 15_000_000_000L;
    private static final Id STAR = new Id(EriniumSpace.ID, "measure_star");
    private static final Ref SYSTEM = Ref.system(StarSystem.DEFAULT);
    /** Loin de tout ce que les autres essais posent. */
    private static final double FAR = 3e11;

    private SpatialMeasureGameTests() {
    }

    // M1 : les astres

    @GameTest(template = "empty", batch = "spatialMeasureBodies", timeoutTicks = 200)
    public static void measureTheBodies(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        for (int count : new int[] {10, 100, 1000, 10_000}) {
            long start = System.nanoTime();
            Universes.Built built = Universes.of(List.of(), bodies(count), new Motions());
            double building = (System.nanoTime() - start) / 1e6;
            Universe universe = built.universe();
            helper.assertTrue(built.problems().isEmpty() && universe.bodies().size() == count,
                    "refused bodies: " + built.problems());
            Id moon = moon(count - 1);
            Ref last = Ref.body(moon);
            log("M1 universe of %d bodies built in %.1f ms", count, building);
            SpacePos centre = SpacePos.origin(StarSystem.DEFAULT);
            SpacePos outside = centre.plus(new Vec3d(0, 5e14, 0));
            // Le temps avance d'un tick à chaque appel : c'est toujours la première question d'un instant. Sur la lune, au
            // contraire, l'instant ne change pas : c'est la question reposée. Un cache par instant ne sert que la seconde.
            double[] time = {0};
            helper.assertTrue(universe.dominantBodyAt(centre, 0).map(Body::id).equals(Optional.of(STAR)),
                    "the star does not hold its centre");
            helper.assertTrue(universe.dominantBodyAt(outside, 0).isEmpty(), "something holds the point outside");
            measure("M1 dominantBodyAt, " + count + " bodies, centre of the star", () ->
                    universe.dominantBodyAt(centre, time[0] += 0.05).isPresent() ? 1 : 0);
            measure("M1 dominantBodyAt, " + count + " bodies, outside of everything", () ->
                    universe.dominantBodyAt(outside, time[0] += 0.05).isPresent() ? 0 : 1);
            SpacePos near = universe.poseOf(last, 0).orElseThrow().position();
            measure("M1 dominantBodyAt, " + count + " bodies, on a moon", () ->
                    universe.dominantBodyAt(near, 0).filter(body -> body.id().equals(moon)).isPresent() ? 1 : 0);
            measure("M1 poseOf a moon, " + count + " bodies", () ->
                    universe.poseOf(last, time[0] += 0.05).isPresent() ? 1 : 0);
            // Ce que ces appels calculent vraiment : les lois comptées une à une, hors du temps mesuré.
            long[] laws = {0};
            Universe counted = Universes.of(List.of(), bodies(count), counting(laws)).universe();
            log("M1 laws computed by one call among %d bodies: centre %d, outside %d, on a moon %d, poseOf %d", count,
                    laws(laws, () -> counted.dominantBodyAt(centre, 0)),
                    laws(laws, () -> counted.dominantBodyAt(outside, 0)),
                    laws(laws, () -> counted.dominantBodyAt(near, 0)), laws(laws, () -> counted.poseOf(last, 0)));
        }
        helper.succeed();
    }

    /** Une étoile, une planète pour dix astres, et des lunes : tous d'un système, tous avec une sphère d'influence. */
    private static List<Body> bodies(int count) {
        List<Body> bodies = new ArrayList<>();
        bodies.add(Body.builder(STAR).type(new Id(EriniumSpace.ID, "star")).radius(4e7).sphereOfInfluence(1e14).build());
        int planets = Math.max(1, count / 10);
        Random random = new Random(5);
        for (int i = 0; i < planets; i++) {
            bodies.add(Body.builder(planet(i)).parent(STAR).radius(1e4).sphereOfInfluence(1e6)
                    .motion(Motion.kepler(new OrbitElements(1e9 + i * 1e8, 0.01 + random.nextDouble() * 0.1,
                            random.nextDouble() * 0.1, random.nextDouble() * 6, random.nextDouble() * 6,
                            random.nextDouble() * 6, 14_400 + i))).build());
        }
        for (int i = planets + 1; i < count; i++) {
            // Les lunes d'une même planète sont à des distances différentes : leurs sphères ne se recouvrent pas.
            bodies.add(Body.builder(moon(i)).parent(planet(i % planets)).radius(1e3).sphereOfInfluence(1e4)
                    .motion(Motion.kepler(new OrbitElements(1e5 + i / planets * 3e4, random.nextDouble() * 0.01,
                            random.nextDouble() * 0.1, random.nextDouble() * 6, random.nextDouble() * 6,
                            random.nextDouble() * 6, 1200 + i))).build());
        }
        return bodies;
    }

    private static Id planet(int number) {
        return new Id(EriniumSpace.ID, "measure_planet_" + number);
    }

    private static Id moon(int number) {
        return new Id(EriniumSpace.ID, "measure_moon_" + number);
    }

    /** Les lois du moteur, chaque calcul de l'une d'elles ajouté au compteur. */
    private static Motions counting(long[] count) {
        Motions motions = new Motions();
        for (Id law : List.of(Motion.FIXED, Motion.KEPLER)) {
            MotionType real = new Motions().type(law).orElseThrow();
            motions.replace(new MotionType() {
                @Override
                public Id id() {
                    return law;
                }

                @Override
                public Function<MotionContext, Pose> read(Anchor anchor) {
                    Function<MotionContext, Pose> read = real.read(anchor);
                    return context -> {
                        count[0]++;
                        return read.apply(context);
                    };
                }

                @Override
                public double maxSpeed(Motion motion) {
                    return real.maxSpeed(motion);
                }

                @Override
                public DistanceRange distance(Motion motion) {
                    return real.distance(motion);
                }
            });
        }
        return motions;
    }

    private static long laws(long[] count, Runnable call) {
        count[0] = 0;
        call.run();
        return count[0];
    }

    // M2 : les lois

    @GameTest(template = "empty", batch = "spatialMeasureLaws", timeoutTicks = 200)
    public static void measureTheLaws(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        Motions motions = new Motions();
        Universe universe = Universes.of(List.of(), bodies(10), motions).universe();
        MotionContext[] ticks = new MotionContext[1024];
        for (int i = 0; i < ticks.length; i++) {
            ticks[i] = Universes.context(universe, i * 0.05);
        }
        int[] next = {0};
        for (Motion motion : List.of(Motion.fixed(1e7, 2e3, -4e6), orbit(1e7, 0.2, 3600), new Motion(Motion.HYPERBOLIC,
                "{\"semi_major_axis\":1e7,\"eccentricity\":1.4,\"mean_motion\":1e-3}"))) {
            Anchor anchor = new Anchor(SYSTEM, motion);
            Function<MotionContext, Pose> law = motions.compile(anchor);
            helper.assertTrue(law != null && law.apply(ticks[3]).equals(motions.at(anchor, ticks[3])),
                    "the two ways differ for " + motion.type());
            measure("M2 Motions.at, " + motion.type().path(), () ->
                    motions.at(anchor, ticks[next[0]++ & 1023]) != null ? 1 : 0);
            measure("M2 compiled law, " + motion.type().path(), () ->
                    law.apply(ticks[next[0]++ & 1023]) != null ? 1 : 0);
        }
        helper.succeed();
    }

    private static Motion orbit(double semiMajorAxis, double meanAnomaly, double period) {
        return Motion.kepler(new OrbitElements(semiMajorAxis, 0.05, 0.1, 0.2, 0.3, meanAnomaly, period));
    }

    // M3 : les objets et les zones

    @GameTest(template = "empty", batch = "spatialMeasureObjects", timeoutTicks = 200)
    public static void measureTheObjects(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Settings.reset();
        SpacePos centre = SpacePos.origin(StarSystem.DEFAULT).plus(new Vec3d(FAR, 0, 0));
        Ref star = Ref.body(new Id(EriniumSpace.ID, "sun"));
        for (int count : new int[] {1000, 10_000}) {
            // Un sur cent à moins de 9 km du centre de la recherche, le reste dans un cube de 200 000 km.
            Random random = new Random(7);
            objects(helper, space, count, "fixed", centre, i -> {
                double reach = i % 100 == 0 ? 5e3 : 1e8;
                return new Anchor(SYSTEM, Motion.fixed(FAR + spread(random, reach), spread(random, reach),
                        spread(random, reach)));
            });
            // Un sur cent sur une même orbite, à la file ; le reste sur des orbites de toutes tailles.
            Anchor leader = new Anchor(star, orbit(1e9, 1, 1e6));
            SpacePos there = space.poseOf(leader, space.time()).orElseThrow().position();
            objects(helper, space, count, "orbiting the star", there, i -> new Anchor(star, i % 100 == 0
                    ? orbit(1e9, 1 + i / 100 * 5e-8, 1e6)
                    : orbit(1e8 + random.nextDouble() * 1e10, random.nextDouble() * 6, 1e6)));
        }
        helper.succeed();
    }

    private static double spread(Random random, double reach) {
        return (random.nextDouble() * 2 - 1) * reach;
    }

    private static void objects(GameTestHelper helper, SpaceService space, int count, String how, SpacePos centre,
            IntFunction<Anchor> places) {
        List<UUID> made = new ArrayList<>();
        int before = space.objects().all().size();
        long start = System.nanoTime();
        space.storage().batch(Durability.DEFERRED, batch -> {
            for (int i = 0; i < count; i++) {
                made.add(space.objects().spawn(TestDeclarations.PROBE, places.apply(i), new CompoundTag(),
                        Double.POSITIVE_INFINITY).id());
            }
        });
        log("M3 %d objects %s made in %.0f ms (%d were there before)", count, how, (System.nanoTime() - start) / 1e6,
                before);
        try {
            start = System.nanoTime();
            int near = space.objects().within(centre, 10_000, type -> true).size();
            log("M3 first search after %d objects %s were made: %.1f ms", count, how, (System.nanoTime() - start) / 1e6);
            int all = space.objects().within(centre, Double.POSITIVE_INFINITY, type -> true).size();
            helper.assertTrue(near >= count / 100 && near < count && all >= count,
                    how + ": " + near + " within 10 km, " + all + " in the whole system");
            measure("M3 ObjectService.within, " + count + " objects " + how + ", 10 km", () ->
                    space.objects().within(centre, 10_000, type -> true).size());
            measure("M3 ObjectService.within, " + count + " objects " + how + ", whole system", () ->
                    space.objects().within(centre, Double.POSITIVE_INFINITY, type -> true).size());
        } finally {
            space.storage().batch(Durability.DEFERRED, batch -> made.forEach(id -> space.objects().remove(id)));
        }
        helper.assertTrue(space.objects().all().size() == before, "objects left behind");
    }

    /** Ce que l'index coûte à chaque tick une fois réveillé, puis la première recherche d'un tick. */
    @GameTest(template = "empty", batch = "spatialMeasureUpkeep", timeoutTicks = 2000)
    public static void measureTheUpkeep(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Settings.reset();
        SpacePos centre = SpacePos.origin(StarSystem.DEFAULT).plus(new Vec3d(FAR, 0, 0));
        Ref star = Ref.body(new Id(EriniumSpace.ID, "sun"));
        List<UUID> made = new ArrayList<>();
        List<Double> upkeep = new ArrayList<>();
        List<Double> searches = new ArrayList<>();
        Random random = new Random(7);
        GameTestSequence sequence = helper.startSequence();
        upkeep(sequence, space, "10000 fixed objects", centre, made, upkeep, searches, i -> new Anchor(SYSTEM,
                Motion.fixed(FAR + spread(random, 1e8), spread(random, 1e8), spread(random, 1e8))));
        upkeep(sequence, space, "10000 orbiting objects", centre, made, upkeep, searches, i -> new Anchor(star,
                orbit(1e8 + random.nextDouble() * 1e10, random.nextDouble() * 6, 1e6)));
        sequence.thenSucceed();
    }

    private static void upkeep(GameTestSequence sequence, SpaceService space, String what, SpacePos centre, List<UUID> made,
            List<Double> upkeep, List<Double> searches, IntFunction<Anchor> places) {
        sequence.thenExecute(() -> {
            space.storage().batch(Durability.DEFERRED, batch -> {
                for (int i = 0; i < 10_000; i++) {
                    made.add(space.objects().spawn(TestDeclarations.PROBE, places.apply(i), new CompoundTag(),
                            Double.POSITIVE_INFINITY).id());
                }
            });
            space.objects().within(centre, 10_000, type -> true);
        }).thenIdle(200).thenExecuteFor(200, () -> {
            upkeep.add(SpaceServer.get().spatialNanos() / 1e3);
            long start = System.nanoTime();
            space.objects().within(centre, 10_000, type -> true);
            searches.add((System.nanoTime() - start) / 1e3);
        }).thenExecute(() -> {
            log("M4 upkeep of one tick, %s, %d sorted: %s", what, SpaceServer.spatialSize(), spread(upkeep));
            log("M4 first search of a tick, 10 km, %s: %s", what, spread(searches));
            space.storage().batch(Durability.DEFERRED, batch -> made.forEach(id -> space.objects().remove(id)));
            made.clear();
            upkeep.clear();
            searches.clear();
        }).thenIdle(2);
    }

    private static String spread(List<Double> samples) {
        double[] sorted = samples.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        return String.format(Locale.ROOT, "median %.1f us (min %.1f, p95 %.1f, max %.1f; %d ticks)",
                sorted[sorted.length / 2], sorted[0], sorted[sorted.length * 95 / 100], sorted[sorted.length - 1],
                sorted.length);
    }

    @GameTest(template = "empty", batch = "spatialMeasureZones", timeoutTicks = 200)
    public static void measureTheZonesOfSpace(GameTestHelper helper) {
        if (idle(helper)) {
            return;
        }
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Settings.reset();
        int count = 1000;
        zones(helper, space, count, "fixed", i -> new Anchor(SYSTEM, Motion.fixed(FAR + i * 1e5, 0, 0)));
        zones(helper, space, count, "orbiting the star", i -> new Anchor(Ref.body(new Id(EriniumSpace.ID, "sun")),
                orbit(1e9 + i * 1e6, i * 6.0 / count, 1e6)));
        helper.succeed();
    }

    private static void zones(GameTestHelper helper, SpaceService space, int count, String how, IntFunction<Anchor> places) {
        List<UUID> made = new ArrayList<>();
        space.storage().batch(Durability.DEFERRED, batch -> {
            for (int i = 0; i < count; i++) {
                made.add(space.zones().create(ZoneGameTests.COUNTING, places.apply(i), ZoneShapes.sphere(1000),
                        new CompoundTag()).id());
            }
        });
        try {
            SpacePos inside = space.poseOf(places.apply(count / 2), space.time()).orElseThrow().position();
            SpacePos outside = inside.plus(new Vec3d(0, 5e6, 0));
            helper.assertTrue(space.zones().at(inside).stream().anyMatch(zone -> zone.id().equals(made.get(count / 2)))
                    && space.zones().at(outside).stream().noneMatch(zone -> made.contains(zone.id())), "wrong zones " + how);
            measure("M3 ZoneService.at, " + count + " zones " + how + ", inside one", () -> space.zones().at(inside).size());
            measure("M3 ZoneService.at, " + count + " zones " + how + ", outside of all", () ->
                    space.zones().at(outside).isEmpty() ? 1 : 0);
        } finally {
            space.storage().batch(Durability.DEFERRED, batch -> made.forEach(id -> space.zones().remove(id)));
        }
    }

    // Le chronomètre

    static boolean idle(GameTestHelper helper) {
        if (System.getProperty("eriniumspace.measure") != null) {
            return false;
        }
        helper.succeed();
        return true;
    }

    /** @param call rend ce qu'il a trouvé : la preuve qu'il a travaillé */
    private static void measure(String name, LongSupplier call) {
        StringBuilder line = new StringBuilder(name).append(':');
        long calls = 0;
        long work = 0;
        for (int round = 1; round <= 2; round++) {
            long begin = System.nanoTime();
            int warm = 0;
            while (warm < WARM && (warm < SAMPLES || System.nanoTime() - begin < LONGEST_WARM_NANOS)) {
                work += call.getAsLong();
                warm++;
            }
            long one = Math.max(1, (System.nanoTime() - begin) / warm);
            int group = one >= SHORTEST_NANOS ? 1 : (int) (SHORTEST_NANOS / one + 1);
            double[] samples = new double[SAMPLES];
            for (int i = 0; i < SAMPLES; i++) {
                long start = System.nanoTime();
                for (int j = 0; j < group; j++) {
                    work += call.getAsLong();
                }
                samples[i] = (System.nanoTime() - start) / 1e3 / group;
            }
            Arrays.sort(samples);
            calls += warm + (long) SAMPLES * group;
            line.append(String.format(Locale.ROOT,
                    " round %d median %.3f us (min %.3f, p95 %.3f; %d samples of %d call(s) after %d calls);", round,
                    (samples[SAMPLES / 2 - 1] + samples[SAMPLES / 2]) / 2, samples[0], samples[SAMPLES * 95 / 100],
                    SAMPLES, group, warm));
        }
        log("%s %d calls, work %d", line, calls, work);
        if (work < calls) {
            throw new GameTestAssertException(name + ": only " + work + " for " + calls
                    + " calls");
        }
    }

    private static void log(String format, Object... values) {
        EriniumSpace.LOGGER.info("[spatial-measure] {}", String.format(Locale.ROOT, format, values));
    }
}
