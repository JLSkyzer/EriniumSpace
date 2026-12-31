package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.event.ObjectRemovedEvent;
import fr.eriniumgroup.space.api.event.ProximityEvent;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.spatial.CollisionResponse;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.api.spatial.SpatialService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce qui se rencontre dans l'espace, et ce qui s'en approche, par la seule API des mods. Les réglages et ce qui guette
 * valent pour tout le serveur : chaque essai a son lot à lui, et son système, où rien d'autre ne se trouve.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class CollisionGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final ResourceKey<Level> ZONE = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_zone"));
    private static final double TICK = 0.05;

    /** Ce que la règle d'essai fait du profil d'une chose. */
    private static final Map<Ref, PhysicalProfile> PROFILES = new HashMap<>();
    /** Ce que répondent, dans cet ordre, les deux règles d'essai au choc d'une chose. */
    private static final Map<Ref, Function<CollisionEvent, CollisionResponse>> FIRST = new HashMap<>();
    private static final Map<Ref, Function<CollisionEvent, CollisionResponse>> LAST = new HashMap<>();
    private static int stages;
    /** Celui de l'essai en cours : un essai qui n'a pas fini à temps n'a rien rendu. */
    private static Stage current;

    private CollisionGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.physicalProfile(new PhysicalProfileRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_collision_profile");
            }

            @Override
            public int priority() {
                return 0;
            }

            @Override
            public PhysicalProfile profile(Ref ref, PhysicalProfile current) {
                return PROFILES.getOrDefault(ref, current);
            }
        });
        // Déclarée la première : c'est le rang qui compte.
        event.collisionRule(rule("test_last_answer", -10, LAST));
        event.collisionRule(rule("test_first_answer", 10, FIRST));
    }

    private static CollisionRule rule(String name, int priority,
            Map<Ref, Function<CollisionEvent, CollisionResponse>> answers) {
        return new CollisionRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, name);
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public Optional<CollisionResponse> respond(CollisionEvent event) {
                Function<CollisionEvent, CollisionResponse> answer = answers.getOrDefault(event.first(),
                        answers.get(event.second()));
                return answer == null ? Optional.empty() : Optional.ofNullable(answer.apply(event));
            }
        };
    }

    /** Un système vide, ce que l'essai y pose, et ce qu'on lui en dit. */
    private static class Stage {
        final GameTestHelper helper;
        final SpaceService space;
        final SpatialService spatial;
        final Id system;
        final SpacePos origin;
        final List<CollisionEvent> hits = new ArrayList<>();
        final List<Integer> ticks = new ArrayList<>();
        final List<ProximityEvent> nears = new ArrayList<>();
        final Set<Ref> mine = new HashSet<>();
        final List<Runnable> left = new ArrayList<>();
        private boolean closed;
        private String broken = "over";

        /** Tout est regardé à chaque tick, et rien n'est remis au suivant : un essai qui veut autre chose le dit. */
        Stage(GameTestHelper helper, String name) {
            if (current != null) {
                current.close();
            }
            current = this;
            Settings.reset();
            Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 1);
            Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 0);
            PROFILES.clear();
            FIRST.clear();
            LAST.clear();
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.spatial = space.spatial();
            this.system = new Id(EriniumSpace.ID, "collision_" + name + "_" + ++stages);
            this.origin = SpacePos.origin(system);
            space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
            left.add(() -> space.bodies().removeSystem(system));
            listen(CollisionEvent.class, event -> {
                if (mine.contains(event.first()) || mine.contains(event.second())) {
                    hits.add(event);
                    ticks.add(tick());
                }
            });
            listen(ProximityEvent.class, event -> {
                if (mine.contains(event.first())) {
                    nears.add(event);
                }
            });
        }

        int tick() {
            return helper.getLevel().getServer().getTickCount();
        }

        final <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
            Consumer<T> registered = listener::accept;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
            left.add(() -> MinecraftForge.EVENT_BUS.unregister(registered));
        }

        // Ce qu'on pose

        Anchor fixed(double x, double y, double z) {
            return new Anchor(Ref.system(system), Motion.fixed(x, y, z));
        }

        Ref point(double x, double y, double z) {
            return object(fixed(x, y, z));
        }

        Ref object(Anchor at) {
            UUID id = space.objects().spawn(TestDeclarations.PROBE, at, new CompoundTag(), Double.POSITIVE_INFINITY).id();
            left.add(() -> space.objects().remove(id));
            return own(Ref.object(id));
        }

        Ref region(Anchor at) {
            UUID id = space.regions().request(RegionGameTests.PLAIN).inSpace(new Id(EriniumSpace.ID, "test"), 1, 1)
                    .anchor(at).create().id();
            left.add(() -> space.regions().remove(id));
            return own(Ref.region(id));
        }

        Ref body(String name, double radius, double gravity) {
            Id id = new Id(EriniumSpace.ID, system.path() + "_" + name);
            space.bodies().put(Body.builder(id).system(system).radius(radius).gravity(gravity)
                    .sphereOfInfluence(gravity > 0 ? 100 * radius : 0).build());
            left.add(() -> space.bodies().remove(id, RemovalPolicy.REFUSE));
            return own(Ref.body(id));
        }

        /** Un véhicule libre dont un trajet dure autant de secondes. */
        Ref ship(Anchor at, int trip) {
            CompoundTag data = new CompoundTag();
            data.putInt("Mass", trip);
            UUID id = space.vessels().request(TestDeclarations.SHIP).data(data).free(at).create().id();
            left.add(() -> space.vessels().remove(id));
            return own(Ref.vessel(id));
        }

        Ref own(Ref ref) {
            mine.add(ref);
            return ref;
        }

        void dress(Ref ref, PhysicalProfile profile) {
            PROFILES.put(ref, profile);
            spatial.refresh(ref);
        }

        /** Le temps de l'univers va autant de fois plus vite, le temps de cet essai. */
        void rate(double wanted) {
            double before = space.timeRate();
            left.add(() -> space.setTimeRate(before));
            space.setTimeRate(wanted);
        }

        void launch(Ref ref, double x, double y, double z) {
            check(spatial.setVelocity(ref, new Vec3d(x, y, z)), ref + " did not take its velocity");
        }

        // Ce qu'on en voit

        Pose pose(Ref ref) {
            return space.poseOf(ref).orElseThrow(() -> new GameTestAssertException("no place for " + ref));
        }

        Vec3d at(Ref ref) {
            return pose(ref).position().relativeTo(origin);
        }

        Vec3d velocity(Ref ref) {
            return pose(ref).velocity();
        }

        /** Les chocs où est cette chose. */
        List<CollisionEvent> of(Ref ref) {
            return hits.stream().filter(hit -> hit.involves(ref)).toList();
        }

        /** Le seul choc de ces deux choses. */
        CollisionEvent only(Ref one, Ref other) {
            List<CollisionEvent> both = of(one).stream().filter(hit -> hit.involves(other)).toList();
            same(1, both.size(), "meetings of " + one + " and " + other);
            return both.get(0);
        }

        /** Vers cette chose, quel que soit l'ordre des deux. */
        Vec3d normal(CollisionEvent hit, Ref towards) {
            return hit.normal().scale(hit.first().equals(towards) ? 1 : -1);
        }

        void check(boolean right, String wrong) {
            helper.assertTrue(right, wrong);
        }

        /** Personne ne s'est rencontré. */
        void none(List<CollisionEvent> met, String when) {
            helper.assertTrue(met.isEmpty(), "meetings " + when + ": " + met.stream().map(hit -> hit.first() + " and "
                    + hit.second() + " at " + hit.time() + ", " + hit.speed() + " m/s, " + hit.source()).toList());
        }

        void same(Object expected, Object found, String what) {
            helper.assertTrue(expected.equals(found), what + ": " + found + " instead of " + expected);
        }

        void near(double expected, double found, double by, String what) {
            helper.assertTrue(Math.abs(expected - found) <= by, what + ": " + found + " instead of " + expected);
        }

        void near(Vec3d expected, Vec3d found, double by, String what) {
            helper.assertTrue(expected.minus(found).length() <= by, what + ": " + found + " instead of " + expected);
        }

        /** Une étape ; si elle échoue, tout est rendu avant qu'un autre essai ne commence, et les suivantes sont sautées. */
        Runnable step(Runnable work) {
            return () -> {
                if (closed) {
                    return;
                }
                try {
                    work.run();
                } catch (RuntimeException e) {
                    close();
                    throw e;
                }
            };
        }

        /** Ce qu'on attend : une panne est un échec, pas la fin du serveur. */
        Runnable until(Runnable check) {
            return () -> {
                if (closed) {
                    throw new GameTestAssertException(broken);
                }
                try {
                    check.run();
                } catch (GameTestAssertException e) {
                    throw e;
                } catch (RuntimeException e) {
                    broken = e.toString();
                    EriniumSpace.LOGGER.error("a test broke while waiting", e);
                    close();
                    throw new GameTestAssertException(broken);
                }
            };
        }

        void close() {
            if (closed) {
                return;
            }
            closed = true;
            PROFILES.clear();
            FIRST.clear();
            LAST.clear();
            for (int i = left.size() - 1; i >= 0; i--) {
                try {
                    left.get(i).run();
                } catch (RuntimeException e) {
                    // Une règle d'essai a pu la retirer avant nous.
                    EriniumSpace.LOGGER.debug("already gone", e);
                }
            }
            Settings.reset();
        }
    }

    /** Une boule d'autant de mètres et de kilos, qui heurte ces couches. */
    private static PhysicalProfile ball(double radius, double mass, Id... hits) {
        return PhysicalProfile.builder().shape(SpaceShapes.sphere(radius)).mass(mass).hits(hits).build();
    }

    private static long[] counts() {
        return SpaceServer.get().collisionCounts();
    }

    private static boolean refused(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException e) {
            return e.getMessage() != null && !e.getMessage().isBlank();
        }
    }

    // Qui guette quoi

    /** Deux cents objets l'un sur l'autre et un autre qui les traverse : personne n'a dit qu'ils se heurtent. */
    @GameTest(template = "empty", batch = "collisionNothing", timeoutTicks = 200)
    public static void nothingDeclaredNothingWatched(GameTestHelper helper) {
        Stage stage = new Stage(helper, "nothing");
        long[][] before = new long[1][];
        Ref[] shot = new Ref[1];
        helper.startSequence()
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 200; i++) {
                        stage.point(0, 0, 0);
                    }
                    shot[0] = stage.point(-5000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    before[0] = counts();
                    stage.launch(shot[0], 50_000, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.at(shot[0]).x() > 5000, "it did not go through them");
                    long[] now = counts();
                    stage.same(List.of(0L, 0L, 0L), List.of(now[0], now[1], now[2]), "watchers, things, pairs");
                    stage.same(List.of(before[0][3], before[0][4]), List.of(now[3], now[4]), "searches and pairs judged");
                    stage.none(stage.hits, "in all");
                    stage.same(List.of(), stage.nears, "approaches");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Cinquante kilomètres par tick contre vingt mètres : l'instant, la place et la vitesse sont ceux du choc. */
    @GameTest(template = "empty", batch = "collisionFast", timeoutTicks = 200)
    public static void aFastObjectHitsAStation(GameTestHelper helper) {
        Stage stage = new Stage(helper, "fast");
        Ref station = stage.region(stage.fixed(0, 0, 0));
        Ref shot = stage.point(-200_000, 0, 0);
        stage.dress(station, ball(20, 0));
        stage.dress(shot, ball(1, 500, Ref.REGION));
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.launch(shot, 1e6, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(shot, station);
                    stage.near(1e6, hit.speed(), 1e4, "speed");
                    stage.near(start[0] + (200_000 - 21) / 1e6, hit.time(), 1e-6, "time");
                    stage.same(stage.system, hit.position().system(), "system");
                    stage.near(new Vec3d(-20, 0, 0), hit.position().relativeTo(stage.origin), 0.01, "place");
                    stage.near(new Vec3d(-1, 0, 0), stage.normal(hit, shot), 1e-6, "normal");
                    stage.near(new Vec3d(1e6, 0, 0), hit.relativeVelocity().scale(hit.first().equals(shot) ? 1 : -1),
                            1, "relative velocity");
                    stage.near(0.5 * 500 * 1e12, hit.energy().orElseThrow(), 1e10, "energy");
                    stage.same(CollisionEvent.Source.ENGINE, hit.source(), "source");
                    stage.check(!hit.coarse(), "coarse");
                    stage.same(station, hit.other(shot), "the other");
                    stage.check(stage.at(shot).x() > 100_000, "without an answer it goes through");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Une route libre, courbée par l'astre qu'elle traverse. */
    @GameTest(template = "empty", batch = "collisionPlanet", timeoutTicks = 300)
    public static void aCraftHitsAPlanetFromSpace(GameTestHelper helper) {
        Stage stage = new Stage(helper, "planet");
        Ref planet = stage.body("planet", 1000, 9.8);
        Ref ship = stage.ship(stage.fixed(-3000, 300, 0), 30);
        stage.dress(ship, ball(5, 1000, Ref.BODY));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> stage.launch(ship, 5000, 0, 0)))
                .thenIdle(40)
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(ship, planet);
                    double fall = 2 * 9.8e6 * (1 / 1005.0 - 1 / Math.hypot(3000, 300));
                    double speed = Math.sqrt(25e6 + fall);
                    stage.near(speed, hit.speed(), 0.05, "speed, the fall included");
                    stage.near(1000, hit.position().distanceTo(stage.origin), 0.01, "distance to the centre");
                    stage.check(hit.position().relativeTo(stage.origin).x() < -900, "on the wrong side: " + hit.position());
                    stage.near(0.5 * 1000 * speed * speed, hit.energy().orElseThrow(), 1e6, "energy");
                    stage.check(stage.at(ship).x() > 1010, "it is still inside: " + stage.at(ship));
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "collisionTrip", timeoutTicks = 300)
    public static void aTravellingVesselIsInterrupted(GameTestHelper helper) {
        Stage stage = new Stage(helper, "trip");
        stage.body("goal", 100, 0);
        Ref wall = stage.point(-50_000, 0, 0);
        Ref ship = stage.ship(stage.fixed(-100_000, 0, 0), 30);
        UUID id = UUID.fromString(ship.key());
        stage.dress(wall, ball(2000, 0, Ref.VESSEL));
        FIRST.put(ship, hit -> CollisionResponse.builder().interrupt(ship).build());
        Vec3d[] stopped = new Vec3d[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.rate(10);
                    stage.space.vessels().travel(id,
                            Destination.orbit(new Id(EriniumSpace.ID, stage.system.path() + "_goal")));
                }))
                .thenIdle(50)
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(ship, wall);
                    VesselState state = stage.space.vessels().get(id).orElseThrow().state();
                    stage.check(state instanceof VesselState.Free, "its trip goes on: " + state);
                    stopped[0] = stage.at(ship);
                    double from = stage.pose(ship).position().distanceTo(hit.position());
                    stage.check(from < 1000, "it stopped " + from + " m from the meeting");
                    stage.check(hit.speed() > 1000, "speed " + hit.speed());
                    stage.near(2000, stage.pose(ship).position().distanceTo(stage.pose(wall).position()), 1,
                            "where it stopped");
                }))
                .thenIdle(20)
                .thenExecute(stage.step(() -> {
                    stage.near(stopped[0], stage.at(ship), 1e-6, "it moved again");
                    stage.same(1, stage.hits.size(), "meetings");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    // Répondre

    /** Deux murs pareils, et deux règles qui font rebondir : un seul choc est annulé. */
    @GameTest(template = "empty", batch = "collisionCancelled", timeoutTicks = 200)
    public static void aCancelledCollisionPassesThrough(GameTestHelper helper) {
        Stage stage = new Stage(helper, "cancelled");
        List<Ref> asked = new ArrayList<>();
        Ref[] shots = new Ref[2];
        for (int i = 0; i < 2; i++) {
            stage.dress(stage.region(stage.fixed(0, i * 1000, 0)), ball(20, 0));
            Ref shot = stage.point(-1000, i * 1000, 0);
            shots[i] = shot;
            stage.dress(shot, ball(1, 10, Ref.REGION));
            FIRST.put(shot, hit -> {
                asked.add(shot);
                return CollisionResponse.bounce(1);
            });
        }
        stage.listen(CollisionEvent.class, hit -> {
            if (hit.involves(shots[0])) {
                hit.setCanceled(true);
            }
        });
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.launch(shots[0], 10_000, 0, 0);
                    stage.launch(shots[1], 10_000, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.same(2, stage.hits.size(), "meetings");
                    stage.same(List.of(shots[1]), asked, "which one a rule was asked about");
                    stage.near(new Vec3d(10_000, 0, 0), stage.velocity(shots[0]), 1e-6, "velocity of the cancelled one");
                    stage.check(stage.at(shots[0]).x() > 1000, "it did not go through: " + stage.at(shots[0]));
                    stage.near(new Vec3d(-10_000, 0, 0), stage.velocity(shots[1]), 1e-3, "velocity of the other");
                    stage.check(stage.at(shots[1]).x() < -1000, "it did not bounce: " + stage.at(shots[1]));
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** De biais, et de masses différentes : rien ne se perd, et chacune repart de l'instant du choc. */
    @GameTest(template = "empty", batch = "collisionBounce", timeoutTicks = 200)
    public static void bounceKeepsMomentum(GameTestHelper helper) {
        Stage stage = new Stage(helper, "bounce");
        Vec3d[] from = {new Vec3d(-100, 0, 0), new Vec3d(100, 10, 0)};
        Vec3d[] before = {new Vec3d(800, 0, 0), new Vec3d(-600, 50, 0)};
        double[] mass = {3, 5};
        Ref[] both = new Ref[2];
        for (int i = 0; i < 2; i++) {
            both[i] = stage.point(from[i].x(), from[i].y(), from[i].z());
            stage.dress(both[i], ball(10, mass[i], Ref.OBJECT));
        }
        FIRST.put(both[0], hit -> CollisionResponse.bounce(1));
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    for (int i = 0; i < 2; i++) {
                        stage.launch(both[i], before[i].x(), before[i].y(), before[i].z());
                    }
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(both[0], both[1]);
                    Vec3d[] after = {stage.velocity(both[0]), stage.velocity(both[1])};
                    Vec3d given = before[0].scale(mass[0]).plus(before[1].scale(mass[1]));
                    Vec3d kept = after[0].scale(mass[0]).plus(after[1].scale(mass[1]));
                    stage.near(given, kept, given.length() * 1e-6, "momentum");
                    double energy = 0;
                    double left = 0;
                    for (int i = 0; i < 2; i++) {
                        energy += mass[i] * before[i].dot(before[i]);
                        left += mass[i] * after[i].dot(after[i]);
                        stage.check(after[i].minus(before[i]).length() > 100, "it did not bounce: " + after[i]);
                        Vec3d met = from[i].plus(before[i].scale(hit.time() - start[0]));
                        stage.near(met.plus(after[i].scale(stage.space.time() - hit.time())), stage.at(both[i]), 1e-3,
                                "place of number " + i);
                    }
                    stage.near(energy, left, energy * 1e-6, "energy");
                    stage.check(after[0].y() < 0, "a slanting blow leaves it straight: " + after[0]);
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Vingt mètres d'un mur à l'autre, deux puis vingt rebonds par tick : chacun part du précédent, dans le même tick.
     * Au-delà du plafond, elle perd du temps mais ne sort pas.
     */
    @GameTest(template = "empty", batch = "collisionRicochet", timeoutTicks = 200)
    public static void bouncesInOneTickFollowEachOther(GameTestHelper helper) {
        Stage stage = new Stage(helper, "ricochet");
        PhysicalProfile wall = PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(1, 50, 50))).build();
        Ref west = stage.region(stage.fixed(-12, 0, 0));
        Ref east = stage.region(stage.fixed(12, 0, 0));
        stage.dress(west, wall);
        stage.dress(east, wall);
        Ref shot = stage.point(0, 0, 0);
        UUID id = UUID.fromString(shot.key());
        stage.dress(shot, ball(1, 1, Ref.REGION));
        FIRST.put(shot, hit -> CollisionResponse.bounce(1));
        double[] start = new double[1];
        var sequence = helper.startSequence().thenIdle(3);
        int[][] cases = {{800, 20}, {8000, 0}, {8000, 3}};
        for (int[] speedAndMost : cases) {
            double speed = speedAndMost[0];
            int most = speedAndMost[1];
            String with = " at " + speed + " m/s with " + most;
            sequence.thenExecute(stage.step(() -> {
                Settings.hold(SpaceConfig.COLLISIONS_MAX_BOUNCES, most);
                stage.space.objects().move(id, stage.fixed(0, 0, 0));
                stage.hits.clear();
                start[0] = stage.space.time();
                stage.launch(shot, speed, 0, 0);
            })).thenIdle(10).thenExecute(stage.step(() -> {
                double passed = stage.space.time() - start[0];
                stage.check(Math.abs(stage.at(shot).x()) < 11, "it got out" + with + ": " + stage.at(shot));
                if (most == 3) {
                    stage.check(!stage.hits.isEmpty() && stage.hits.size() < passed * speed / 20 / 2,
                            stage.hits.size() + " bounces" + with);
                    return;
                }
                stage.same((int) Math.floor((passed * speed + 10) / 20), stage.hits.size(), "bounces" + with);
                for (int i = 0; i < stage.hits.size(); i++) {
                    CollisionEvent hit = stage.hits.get(i);
                    stage.check(hit.involves(i % 2 == 0 ? east : west), "bounce " + i + " on the wrong wall" + with);
                    stage.near(start[0] + (10 + 20 * i) / speed, hit.time(), 1e-3, "time of bounce " + i + with);
                }
            }));
        }
        sequence.thenExecute(stage::close).thenSucceed();
    }

    /** Une masse inconnue, d'un côté ou de l'autre : rien n'est inventé, et l'énergie n'est pas dite. */
    @GameTest(template = "empty", batch = "collisionMassless", timeoutTicks = 200)
    public static void aThingWithoutMassDoesNotBounce(GameTestHelper helper) {
        Stage stage = new Stage(helper, "massless");
        Ref light = stage.point(-1000, 0, 0);
        Ref wall = stage.region(stage.fixed(0, 0, 0));
        Ref heavy = stage.point(-1000, 1000, 0);
        Ref unknown = stage.point(0, 1000, 0);
        stage.dress(light, ball(1, 0, Ref.REGION));
        stage.dress(wall, ball(20, 0));
        stage.dress(heavy, ball(1, 10, Ref.OBJECT));
        stage.dress(unknown, ball(20, 0));
        FIRST.put(light, hit -> CollisionResponse.bounce(1));
        FIRST.put(heavy, hit -> CollisionResponse.bounce(1));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.launch(light, 10_000, 0, 0);
                    stage.launch(heavy, 10_000, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.only(light, wall).energy().isEmpty(), "an energy without a mass");
                    stage.check(stage.only(heavy, unknown).energy().isEmpty(), "an energy with one mass");
                    stage.near(new Vec3d(10_000, 0, 0), stage.velocity(light), 1e-6, "the one without mass");
                    stage.near(new Vec3d(10_000, 0, 0), stage.velocity(heavy), 1e-6, "the one that met it");
                    stage.near(new Vec3d(0, 1000, 0), stage.at(unknown), 1e-6, "place of the other");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un harpon se plante dans une coque qui avance : là où il l'a touchée, et pas où elle est quand on l'apprend. */
    @GameTest(template = "empty", batch = "collisionAttach", timeoutTicks = 200)
    public static void aThingAttachesWhereItTouched(GameTestHelper helper) {
        Stage stage = new Stage(helper, "attach");
        Ref hull = stage.point(0, 0, 0);
        Ref harpoon = stage.point(-1000, 0, 0);
        stage.dress(hull, ball(20, 0));
        stage.dress(harpoon, ball(1, 0, Ref.OBJECT));
        FIRST.put(harpoon, hit -> CollisionResponse.builder().attach(harpoon, hull).attach(hull, harpoon).build());
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.launch(hull, 0, 3000, 0);
                    stage.launch(harpoon, 7000, 3000, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.only(harpoon, hull);
                    Anchor held = stage.space.objects().get(UUID.fromString(harpoon.key())).orElseThrow().anchor();
                    stage.same(hull, held.around(), "what it holds to");
                    stage.near(new Vec3d(-21, 0, 0), stage.at(harpoon).minus(stage.at(hull)), 0.01, "where it holds");
                    // Chacune accrochée à l'autre n'aurait plus de place : la seconde demande est sautée.
                    Anchor hullAt = stage.space.objects().get(UUID.fromString(hull.key())).orElseThrow().anchor();
                    stage.same(Ref.system(stage.system), hullAt.around(), "what the hull holds to");
                    stage.near(new Vec3d(0, 3000, 0), stage.velocity(hull), 1e-6, "velocity of the hull");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * La règle retire l'autre chose, ou celle qui avance, d'elle-même ou par sa réponse : ce qui restait du tick se juge
     * quand même, sans rien inventer pour celle qui n'est plus là.
     */
    @GameTest(template = "empty", batch = "collisionRemoves", timeoutTicks = 200)
    public static void aRuleThatRemovesTheOtherSideIsSafe(GameTestHelper helper) {
        Stage stage = new Stage(helper, "removes");
        Ref[] shots = new Ref[4];
        Ref[] nearer = new Ref[4];
        Ref[] farther = new Ref[4];
        for (int i = 0; i < 4; i++) {
            shots[i] = stage.point(-1000, i * 1000, 0);
            nearer[i] = stage.point(0, i * 1000, 0);
            farther[i] = stage.point(500, i * 1000, 0);
            stage.dress(shots[i], ball(1, 10, Ref.OBJECT));
            stage.dress(nearer[i], ball(20, 0));
            stage.dress(farther[i], ball(20, 0));
        }
        FIRST.put(nearer[0], hit -> {
            stage.space.objects().remove(UUID.fromString(nearer[0].key()));
            return null;
        });
        FIRST.put(nearer[1], hit -> {
            stage.space.objects().remove(UUID.fromString(shots[1].key()));
            return CollisionResponse.bounce(1);
        });
        FIRST.put(nearer[2], hit -> CollisionResponse.builder().remove(nearer[2]).build());
        // Qui a disparu, par la règle ou par sa réponse : dit une fois, d'où que vienne le retrait.
        List<Ref> gone = new ArrayList<>();
        stage.listen(ObjectRemovedEvent.class, event -> gone.add(event.object().ref()));
        List<Ref> after = new ArrayList<>();
        LAST.put(nearer[0], hit -> {
            after.add(nearer[0]);
            return null;
        });
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    for (Ref shot : shots) {
                        stage.launch(shot, 50_000, 0, 0);
                    }
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(1, new HashSet<>(stage.ticks).size(), "ticks it took");
                    for (int i = 0; i < 4; i++) {
                        stage.only(shots[i], nearer[i]);
                        stage.same(i == 1 ? 1 : 2, stage.of(shots[i]).size(), "meetings of shot " + i);
                    }
                    stage.check(stage.space.poseOf(nearer[0]).isEmpty(), "not removed by the rule");
                    stage.check(stage.space.poseOf(shots[1]).isEmpty(), "not removed by the second rule");
                    stage.check(stage.space.poseOf(nearer[2]).isEmpty(), "not removed by the answer");
                    stage.same(List.of(), after, "rules asked about what is gone");
                    gone.retainAll(stage.mine);
                    stage.same(Set.of(nearer[0], shots[1], nearer[2]), Set.copyOf(gone), "what is told gone");
                    stage.same(3, gone.size(), "times it was told");
                    stage.near(new Vec3d(0, 1000, 0), stage.at(nearer[1]), 1e-9, "what the vanished one met");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Celle qui lève ne répond pas, le journal ne le dit qu'une fois, et la suivante est demandée. */
    @GameTest(template = "empty", batch = "collisionBroken", timeoutTicks = 200)
    public static void aBrokenRuleGivesWayToTheNext(GameTestHelper helper) {
        Stage stage = new Stage(helper, "broken");
        String cause = "this collision rule is broken on purpose";
        Logs logs = new Logs();
        stage.left.add(logs::close);
        SpaceServer.get().restartSpatial(() -> 0);
        stage.left.add(() -> SpaceServer.get().restartSpatial());
        List<Ref> shots = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            stage.dress(stage.region(stage.fixed(0, i * 1000, 0)), ball(20, 0));
            Ref shot = stage.point(-1000, i * 1000, 0);
            shots.add(shot);
            stage.dress(shot, ball(1, 10, Ref.REGION));
            FIRST.put(shot, hit -> {
                throw new IllegalStateException(cause);
            });
            LAST.put(shot, hit -> CollisionResponse.bounce(0.5));
        }
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> shots.forEach(shot -> stage.launch(shot, 10_000, 0, 0))))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.same(5, stage.hits.size(), "meetings");
                    shots.forEach(shot -> stage.near(new Vec3d(-5000, 0, 0), stage.velocity(shot), 1e-3,
                            "velocity of " + shot));
                    stage.same(1, logs.count(cause), "times it was logged");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    // Ce qui n'est pas un chemin

    /**
     * Dix heures de plus, puis un mod qui pose un véhicule de l'autre côté d'un astre : personne n'a rien traversé. La même
     * route, parcourue pour de bon, se dit.
     */
    @GameTest(template = "empty", batch = "collisionJump", timeoutTicks = 300)
    public static void aTimeJumpInventsNoCollision(GameTestHelper helper) {
        Stage stage = new Stage(helper, "jump");
        Ref star = stage.body("star", 1000, 0);
        Ref wall = stage.region(stage.fixed(0, 50_000, 0));
        Ref shot = stage.point(-1e6, 50_000, 0);
        Ref ship = stage.ship(stage.fixed(-3000, 0, 0), 30);
        UUID id = UUID.fromString(ship.key());
        stage.dress(wall, ball(20, 0));
        stage.dress(shot, ball(1, 1, Ref.REGION));
        stage.dress(ship, ball(5, 1, Ref.BODY));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> stage.launch(shot, 1000, 0, 0)))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    double before = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(before));
                    stage.space.setTime(before + 36_000);
                    stage.check(stage.at(shot).x() > 1e6, "the jump did not take it beyond the wall");
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.space.vessels().release(id, stage.fixed(3000, 0, 0))))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.space.vessels().release(id, stage.fixed(-3000, 0, 0));
                    stage.space.vessels().release(id, stage.fixed(3000, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "in all");
                    stage.launch(ship, -60_000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.only(ship, star);
                    stage.same(1, stage.hits.size(), "meetings on a real way");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Deux véhicules qu'un mod place à chaque tick : celui dont il dit la vitesse passe par là, l'autre saute. */
    @GameTest(template = "empty", batch = "collisionDriven", timeoutTicks = 200)
    public static void aDrivenVesselHasAWayOnlyIfItsSpeedSaysSo(GameTestHelper helper) {
        Stage stage = new Stage(helper, "driven");
        Ref[] ships = new Ref[2];
        for (int i = 0; i < 2; i++) {
            stage.dress(stage.region(stage.fixed(0, i * 1000, 0)), ball(20, 0));
            ships[i] = stage.ship(stage.fixed(-3500, i * 1000, 0), 30);
            stage.dress(ships[i], ball(5, 10, Ref.REGION));
        }
        int[] steps = new int[1];
        helper.startSequence().thenIdle(3)
                .thenExecuteFor(8, stage.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        stage.space.vessels().drive(UUID.fromString(ships[i].key()),
                                new Pose(stage.origin.plus(new Vec3d(-3500 + 1000 * steps[0], i * 1000, 0)), Quat.IDENTITY,
                                        i == 0 ? new Vec3d(20_000, 0, 0) : Vec3d.ZERO, Vec3d.ZERO));
                    }
                    steps[0]++;
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.at(ships[0]).x() > 1000 && stage.at(ships[1]).x() > 1000, "they did not go by");
                    stage.same(1, stage.of(ships[0]).size(), "meetings of the one that says its speed");
                    stage.near(20_000, stage.hits.get(0).speed(), 1, "speed");
                    stage.near(-20, stage.hits.get(0).position().relativeTo(stage.origin).x(), 0.01, "place");
                    stage.none(stage.of(ships[1]), "of the one that jumps");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un lot abandonné ne laisse ni trajet, ni regard ; un déplacement accepté est un saut, pas un chemin. */
    @GameTest(template = "empty", batch = "collisionRolledBack", timeoutTicks = 200)
    public static void aRolledBackMoveIsNotAPath(GameTestHelper helper) {
        Stage stage = new Stage(helper, "rolled_back");
        Ref wall = stage.region(stage.fixed(0, 0, 0));
        Ref shot = stage.point(-1000, 0, 0);
        UUID id = UUID.fromString(shot.key());
        stage.dress(wall, ball(20, 0));
        stage.dress(shot, ball(1, 1, Ref.REGION));
        ProximityWatch[] lost = new ProximityWatch[1];
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    abandon(stage, () -> {
                        stage.launch(shot, 1e6, 0, 0);
                        stage.space.objects().move(id, stage.fixed(1000, 0, 0));
                        lost[0] = stage.spatial.watch(wall, 1e4, Set.of(Ref.OBJECT));
                        stage.check(lost[0].isOpen(), "closed from the start");
                    });
                    stage.near(new Vec3d(-1000, 0, 0), stage.at(shot), 1e-9, "where it still is");
                    stage.check(!lost[0].isOpen(), "a watch of an abandoned batch");
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "of a way that was undone");
                    stage.same(List.of(), stage.nears, "approaches for a watch that was undone");
                    stage.space.objects().move(id, stage.fixed(1000, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "of a jump");
                    start[0] = stage.space.time();
                    stage.launch(shot, -2000, 0, 0);
                }))
                .thenIdle(3)
                // Une heure posée puis rendue ne lui fait ni sauter ni perdre son chemin.
                .thenExecute(stage.step(() -> abandon(stage, () -> stage.space.setTime(start[0] + 1e6))))
                .thenIdle(15)
                .thenExecute(stage.step(() -> stage.near(start[0] + 979 / 2000.0, stage.only(shot, wall).time(), 1e-6,
                        "time")))
                .thenExecute(stage::close).thenSucceed();
    }

    private static void abandon(Stage stage, Runnable work) {
        try {
            stage.space.storage().batch(Durability.DEFERRED, batch -> {
                work.run();
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            stage.same("not paid", expected.getMessage(), "why it was given up");
        }
    }

    /**
     * Un véhicule va chez un autre, s'y range, le suit et repart : il ne l'a jamais heurté. Le mur sur son chemin, si.
     */
    @GameTest(template = "empty", batch = "collisionParked", timeoutTicks = 300)
    public static void parkedAndAttachedThingsNeverCollide(GameTestHelper helper) {
        Stage stage = new Stage(helper, "parked");
        Ref station = stage.ship(stage.fixed(0, 0, 0), 30);
        Ref ship = stage.ship(stage.fixed(-10_000, 0, 0), 30);
        UUID id = UUID.fromString(ship.key());
        Ref wall = stage.point(-5000, 0, 0);
        // Une antenne accrochée à la station, et ce qu'elle porte.
        Ref mast = stage.object(new Anchor(station, Motion.fixed(0, 0, 40)));
        Ref dish = stage.object(new Anchor(mast, Motion.fixed(0, 0, 5)));
        stage.dress(station, ball(50, 1000, Ref.VESSEL, Ref.OBJECT));
        stage.dress(ship, ball(10, 10, Ref.VESSEL, Ref.OBJECT));
        stage.dress(wall, ball(20, 0));
        stage.dress(mast, ball(10, 1, Ref.VESSEL, Ref.OBJECT));
        stage.dress(dish, ball(10, 1, Ref.VESSEL, Ref.OBJECT));
        Ref shot = stage.point(0, -3000, 0);
        stage.dress(shot, ball(1, 1, Ref.VESSEL));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.rate(20);
                    stage.space.vessels().travel(id, Destination.vessel(UUID.fromString(station.key())));
                }))
                .thenIdle(45)
                .thenExecute(stage.step(() -> {
                    VesselState state = stage.space.vessels().get(id).orElseThrow().state();
                    stage.check(state instanceof VesselState.Parked, "it did not arrive: " + state);
                    stage.only(ship, wall);
                    stage.same(1, stage.of(ship).size(), "meetings on the way in");
                    stage.launch(station, 0, 2000, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.near(stage.at(station), stage.at(ship), 1000, "it stayed behind");
                    stage.space.vessels().travel(id, Destination.object(UUID.fromString(wall.key())));
                }))
                .thenIdle(45)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.of(ship).size(), "meetings in all");
                    stage.none(stage.of(mast), "of the mast");
                    stage.none(stage.of(dish), "of the dish");
                    // Ce qui n'y tient pas la heurte bien.
                    Vec3d to = stage.at(station).minus(stage.at(shot));
                    Vec3d moving = to.scale(4).plus(new Vec3d(0, 2000, 0));
                    stage.launch(shot, moving.x(), moving.y(), moving.z());
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> stage.only(shot, station)))
                .thenExecute(stage::close).thenSucceed();
    }

    // Ce qui s'approche

    /** À travers un rayon de cent mètres et sa marge : une entrée, une sortie, chacune à son heure. */
    @GameTest(template = "empty", batch = "collisionProximity", timeoutTicks = 300)
    public static void proximityEntersAndLeavesOnce(GameTestHelper helper) {
        Stage stage = new Stage(helper, "proximity");
        Ref base = stage.region(stage.fixed(0, 0, 0));
        Ref probe = stage.point(-300, 0, 0);
        UUID id = UUID.fromString(probe.key());
        stage.dress(base, PhysicalProfile.builder().shape(SpaceShapes.sphere(10)).proximity(100, Set.of(Ref.OBJECT))
                .build());
        double[] start = new double[1];
        ProximityWatch[] watch = new ProximityWatch[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(), stage.nears, "approaches too early");
                    start[0] = stage.space.time();
                    stage.launch(probe, 1000, 0, 0);
                }))
                .thenIdle(15)
                .thenExecute(stage.step(() -> {
                    stage.same(2, stage.nears.size(), "approaches");
                    ProximityEvent in = stage.nears.get(0);
                    ProximityEvent out = stage.nears.get(1);
                    stage.same(base, in.first(), "who watches");
                    stage.same(probe, in.second(), "who comes");
                    stage.check(in.entering() && !out.entering(), "in and out are the wrong way round");
                    stage.near(100, in.distance(), 0.01, "distance when it comes");
                    stage.near(100, in.radius(), 0, "radius");
                    stage.near(start[0] + 0.190, in.time(), 1e-5, "time when it comes");
                    stage.check(in.watch().isEmpty(), "a watch nobody opened");
                    // La sortie se voit à la fin d'un pas.
                    stage.check(out.distance() > 105 && out.time() >= start[0] + 0.415
                            && out.time() <= start[0] + 0.415 + TICK + 1e-6, "left at " + out.time() + ", "
                            + out.distance());
                    stage.none(stage.hits, "an approach is not a meeting");
                    stage.nears.clear();
                    stage.space.objects().move(id, stage.fixed(105, 0, 0));
                }))
                .thenIdle(3)
                // Au bord, elle ne va pas et vient.
                .thenExecute(stage.step(() -> stage.space.objects().move(id, stage.fixed(112, 0, 0))))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.space.objects().move(id, stage.fixed(109, 0, 0))))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(true), stage.nears.stream().map(ProximityEvent::entering).toList(), "at the edge");
                    stage.space.objects().move(id, stage.fixed(116, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(true, false), stage.nears.stream().map(ProximityEvent::entering).toList(),
                            "beyond the margin");
                    stage.nears.clear();
                    Settings.hold(SpaceConfig.PROXIMITY_EXIT_MARGIN, 0.0);
                    stage.space.objects().move(id, stage.fixed(109, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.space.objects().move(id, stage.fixed(111, 0, 0))))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(true, false), stage.nears.stream().map(ProximityEvent::entering).toList(),
                            "without any margin");
                    stage.nears.clear();
                    // Un mod qui n'a pas fait la chose, pour un moment.
                    watch[0] = stage.spatial.watch(probe, 50, Set.of(Ref.REGION));
                    stage.space.objects().move(id, stage.fixed(30, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    List<ProximityEvent> told = stage.nears.stream().filter(near -> near.watch().isPresent()).toList();
                    stage.same(1, told.size(), "approaches for the watch");
                    stage.check(told.get(0).watch().orElseThrow() == watch[0], "another watch");
                    stage.same(probe, told.get(0).first(), "around what");
                    stage.near(20, told.get(0).distance(), 0.01, "distance for the watch");
                    stage.nears.clear();
                    watch[0].close();
                    watch[0].close();
                    stage.check(!watch[0].isOpen(), "still open");
                    stage.space.objects().remove(id);
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.nears.size(), "told when it disappears");
                    ProximityEvent gone = stage.nears.get(0);
                    stage.check(!gone.entering() && gone.first().equals(base)
                            && gone.distance() == Double.POSITIVE_INFINITY, "how it left: " + gone.distance());
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un regard se ferme avec sa chose, et une question absurde est refusée. */
    @GameTest(template = "empty", batch = "collisionWatch", timeoutTicks = 200)
    public static void aWatchEndsWithItsThing(GameTestHelper helper) {
        Stage stage = new Stage(helper, "watch");
        Ref base = stage.point(0, 0, 0);
        ProximityWatch watch = stage.spatial.watch(base, 100, Set.of(Ref.OBJECT));
        Ref other = stage.point(10, 0, 0);
        helper.startSequence()
                .thenExecute(stage.step(() -> {
                    stage.check(refused(() -> stage.spatial.watch(base, -1, Set.of())), "a negative distance");
                    stage.check(refused(() -> stage.spatial.watch(base, Double.NaN, Set.of())), "no distance");
                    stage.check(refused(() -> stage.spatial.watch(base, Double.POSITIVE_INFINITY, Set.of())), "endless");
                    stage.check(refused(() -> stage.spatial.watch(Ref.object(UUID.randomUUID()), 1, Set.of())),
                            "around nothing");
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.nears.size(), "what is near from the start");
                    stage.same(other, stage.nears.get(0).second(), "who");
                    stage.space.objects().remove(UUID.fromString(base.key()));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.check(!watch.isOpen(), "open around nothing");
                    stage.same(1, stage.nears.size(), "told for a thing that is gone");
                    stage.same(0L, counts()[0], "watchers left");
                    stage.same(0L, counts()[1], "things followed for nobody");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    // Donner une vitesse

    @GameTest(template = "empty", batch = "collisionVelocity", timeoutTicks = 200)
    public static void aVelocityIsTakenOnlyByWhatCanMove(GameTestHelper helper) {
        Stage stage = new Stage(helper, "velocity");
        helper.startSequence()
                .thenExecute(stage.step(() -> {
                    Vec3d east = new Vec3d(100, 0, 0);
                    Ref planet = stage.body("planet", 1000, 9.8);
                    Ref object = stage.point(0, 5000, 0);
                    Ref ship = stage.ship(stage.fixed(0, -5000, 0), 10);
                    Ref region = stage.region(stage.fixed(0, 0, 9000));
                    stage.launch(object, 100, 0, 0);
                    stage.near(east, stage.velocity(object), 1e-3, "velocity of an object");
                    stage.near(new Vec3d(0, 5000, 0), stage.at(object), 1e-2, "place of an object");
                    stage.launch(ship, 100, 0, 0);
                    stage.near(east, stage.velocity(ship), 1e-3, "velocity of a free vessel");
                    UUID id = UUID.fromString(ship.key());
                    stage.same(planet, ((VesselState.Free) stage.space.vessels().get(id).orElseThrow().state()).anchor()
                            .around(), "what it goes around");
                    stage.check(!stage.spatial.setVelocity(planet, east), "a body moves by itself");
                    stage.check(!stage.spatial.setVelocity(region, east), "a region moves by itself");
                    stage.check(!stage.spatial.setVelocity(Ref.object(UUID.randomUUID()), east), "nothing moves");
                    Id goal = Id.parse(planet.key());
                    stage.space.vessels().travel(id, Destination.orbit(goal));
                    stage.check(!stage.spatial.setVelocity(ship, east), "a vessel on a trip");
                    stage.space.vessels().abort(id);
                    stage.space.vessels().park(id, Destination.orbit(goal));
                    stage.check(!stage.spatial.setVelocity(ship, east), "a parked vessel");
                    stage.check(refused(() -> stage.spatial.setVelocity(object, new Vec3d(Double.NaN, 0, 0))), "no number");
                    stage.check(refused(() -> stage.spatial.setVelocity(object,
                            new Vec3d(0, Double.POSITIVE_INFINITY, 0))), "an endless velocity");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    // Les plafonds et le retard

    /** Une paire par tick : tout finit par se dire, avec sa vraie heure. Zéro : tout se dit d'un coup. */
    @GameTest(template = "empty", batch = "collisionPairs", timeoutTicks = 600)
    public static void aFullTickOnlyDelays(GameTestHelper helper) {
        Stage stage = new Stage(helper, "pairs");
        List<Ref> shots = lanes(stage, 12);
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    Settings.hold(SpaceConfig.COLLISIONS_MAX_PAIRS, 1);
                    start[0] = stage.space.time();
                    shots.forEach(shot -> stage.launch(shot, 100_000, 0, 0));
                }))
                .thenIdle(200)
                .thenExecute(stage.step(() -> {
                    shots.forEach(shot -> {
                        stage.same(1, stage.of(shot).size(), "meetings of " + shot);
                        stage.near(start[0] + 979 / 1e5, stage.of(shot).get(0).time(), 1e-6, "time");
                    });
                    stage.check(new HashSet<>(stage.ticks).size() > 5, "ticks it took: " + stage.ticks);
                    stage.hits.clear();
                    stage.ticks.clear();
                    Settings.hold(SpaceConfig.COLLISIONS_MAX_PAIRS, 0);
                    shots.forEach(shot -> {
                        stage.space.objects().move(UUID.fromString(shot.key()), stage.fixed(-1000, lane(stage, shot), 0));
                        stage.launch(shot, 100_000, 0, 0);
                    });
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(12, stage.hits.size(), "meetings without a limit");
                    stage.same(1, new HashSet<>(stage.ticks).size(), "ticks it took without a limit");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Autant de murs et de projectiles qui vont chacun vers le sien, à un kilomètre. */
    private static List<Ref> lanes(Stage stage, int count) {
        List<Ref> shots = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            stage.dress(stage.region(stage.fixed(0, i * 1000, 0)), ball(20, 0));
            Ref shot = stage.point(-1000, i * 1000, 0);
            stage.dress(shot, ball(1, 1, Ref.REGION));
            shots.add(shot);
        }
        return shots;
    }

    private static double lane(Stage stage, Ref shot) {
        return Math.rint(stage.at(shot).y() / 1000) * 1000;
    }

    /** Personne ne regarde : le choc se dit plus tard, et à sa vraie heure. */
    @GameTest(template = "empty", batch = "collisionIdle", timeoutTicks = 400)
    public static void whatNobodySeesIsLookedAtLessOften(GameTestHelper helper) {
        Stage stage = new Stage(helper, "idle");
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 60);
        Ref shot = lanes(stage, 1).get(0);
        double[] start = new double[2];
        int[] launched = new int[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.launch(shot, 100_000, 0, 0);
                }))
                .thenIdle(20)
                .thenExecute(stage.step(() -> stage.none(stage.hits, "looked at every tick")))
                .thenIdle(60)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.hits.size(), "meetings seen late");
                    stage.near(start[0] + 979 / 1e5, stage.hits.get(0).time(), 1e-6, "time");
                    stage.hits.clear();
                    stage.ticks.clear();
                    Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 0);
                    stage.space.objects().move(UUID.fromString(shot.key()), stage.fixed(-1000, 0, 0));
                }))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    launched[0] = stage.tick();
                    stage.launch(shot, 100_000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.hits.size(), "meetings with 0");
                    stage.check(stage.ticks.get(0) - launched[0] <= 2, "told " + (stage.ticks.get(0) - launched[0])
                            + " ticks later with 0");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Cinquante secondes par tick : coupées, sauf si l'on n'en veut pas ; trop peu de morceaux se dit. */
    @GameTest(template = "empty", batch = "collisionPieces", timeoutTicks = 400)
    public static void aLongStepIsCutAndSaysWhenItCannot(GameTestHelper helper) {
        Stage stage = new Stage(helper, "pieces");
        List<Ref> shots = lanes(stage, 3);
        double[][] settings = {{1, 4}, {1, 0}, {0, 4}};
        double[] start = new double[1];
        var sequence = helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> stage.rate(1000)));
        for (int i = 0; i < 3; i++) {
            Ref shot = shots.get(i);
            double[] held = settings[i];
            sequence.thenExecute(stage.step(() -> {
                Settings.hold(SpaceConfig.COLLISIONS_MAX_STEP_SECONDS, held[0]);
                Settings.hold(SpaceConfig.COLLISIONS_MAX_PIECES, (int) held[1]);
                start[0] = stage.space.time();
                stage.launch(shot, 40, 0, 0);
            })).thenIdle(5).thenExecute(stage.step(() -> {
                stage.same(1, stage.of(shot).size(), "meetings with " + Arrays.toString(held));
                CollisionEvent hit = stage.of(shot).get(0);
                stage.near(start[0] + 979 / 40.0, hit.time(), 1e-3, "time with " + Arrays.toString(held));
                stage.same(held[0] == 1 && held[1] == 4, hit.coarse(), "coarse with " + Arrays.toString(held));
            }));
        }
        sequence.thenExecute(stage::close).thenSucceed();
    }

    /** Coupées, les recherches de chocs s'arrêtent et reprennent ; les approches, elles, se disent toujours. */
    @GameTest(template = "empty", batch = "collisionDisabled", timeoutTicks = 200)
    public static void theSettingTurnsMeetingsOff(GameTestHelper helper) {
        Stage stage = new Stage(helper, "disabled");
        List<Ref> shots = lanes(stage, 2);
        helper.startSequence()
                .thenExecute(stage.step(() -> Settings.hold(SpaceConfig.COLLISIONS_ENABLED, false)))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(0L, counts()[0], "watchers");
                    stage.launch(shots.get(0), 100_000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "while it is off");
                    Settings.hold(SpaceConfig.COLLISIONS_ENABLED, true);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> stage.launch(shots.get(1), 100_000, 0, 0)))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.hits.size(), "meetings once it is on again");
                    stage.same(1, stage.of(shots.get(1)).size(), "of the second");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Un travail plus pressé qui n'en finit pas : la recherche des chocs attend sans que rien ne s'empile, puis rattrape
     * tout le temps passé.
     */
    @GameTest(template = "empty", batch = "collisionStarved", timeoutTicks = 400)
    public static void waitingForItsTurnLosesNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper, "starved");
        List<Ref> shots = lanes(stage, 3);
        SpaceServer server = SpaceServer.get();
        boolean[] busy = {true};
        int[] turns = new int[1];
        stage.left.add(() -> busy[0] = false);
        Runnable[] greedy = new Runnable[1];
        greedy[0] = () -> {
            turns[0]++;
            if (busy[0]) {
                server.submitWork(SectorPriority.PLAYERS, greedy[0]);
            }
        };
        double[] start = new double[1];
        int[] waiting = new int[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 1);
                    Settings.hold(SpaceConfig.SECTOR_CLIMB_AFTER_TICKS, 0);
                    server.submitWork(SectorPriority.PLAYERS, greedy[0]);
                    start[0] = stage.space.time();
                    shots.forEach(shot -> stage.launch(shot, 100_000, 0, 0));
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> waiting[0] = server.workWaiting()))
                .thenIdle(60)
                .thenExecute(stage.step(() -> {
                    stage.check(turns[0] > 60, "the other work did not hold the place: " + turns[0]);
                    stage.none(stage.hits, "it did not wait");
                    stage.same(waiting[0], server.workWaiting(), "works waiting");
                    busy[0] = false;
                }))
                .thenIdle(60)
                .thenExecute(stage.step(() -> shots.forEach(shot -> {
                    stage.same(1, stage.of(shot).size(), "meetings of " + shot);
                    stage.near(start[0] + 979 / 1e5, stage.of(shot).get(0).time(), 1e-6, "time");
                })))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un travail qui lève à chaque tick : le journal le dit une fois par minute, et les autres se font. */
    @GameTest(template = "empty", batch = "collisionWork", timeoutTicks = 200)
    public static void aWorkThatAlwaysThrowsIsSaidOnceAMinute(GameTestHelper helper) {
        Stage stage = new Stage(helper, "work");
        String cause = "this work is broken on purpose";
        long[] millis = new long[1];
        SpaceServer server = SpaceServer.get();
        Logs logs = new Logs();
        stage.left.add(logs::close);
        stage.left.add(server::restartSpatial);
        server.restartSpatial(() -> millis[0]);
        int[] done = new int[1];
        Runnable once = stage.step(() -> {
            server.submitWork(SectorPriority.PHYSICS, () -> {
                throw new IllegalStateException(cause);
            });
            server.submitWork(SectorPriority.PHYSICS, () -> done[0]++);
        });
        helper.startSequence()
                .thenExecuteFor(10, once)
                .thenIdle(2)
                .thenExecute(stage.step(() -> {
                    stage.check(done[0] >= 10, "the others were not done: " + done[0]);
                    stage.same(1, logs.count(cause), "times it was logged in the first minute");
                    millis[0] += 60_000;
                }))
                .thenExecuteFor(5, once)
                .thenIdle(2)
                .thenExecute(stage.step(() -> stage.same(2, logs.count(cause), "times it was logged in two minutes")))
                .thenExecute(stage::close).thenSucceed();
    }

    // Les véhicules qui volent

    /** Deux véhicules dans la zone de vol, loin de ceux des autres essais. */
    private static final class Air extends Stage {
        final ServerLevel level;
        private final Chunks.Await wait;
        private final double altitude;
        private final Set<ChunkPos> forced = new LinkedHashSet<>();

        Air(GameTestHelper helper, String name, int slot) {
            super(helper, name);
            Settings.hold(SpaceConfig.HOLD_UNMANNED, false);
            this.level = helper.getLevel().getServer().getLevel(ZONE);
            helper.assertTrue(level != null, "no test_zone dimension");
            this.wait = new Chunks.Await(helper);
            this.altitude = 100_000 + slot * 5000;
            left.add(() -> forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false)));
        }

        Ref craft(Id type, double east) {
            UUID id = space.vessels().request(type).at(Destination.orbit(HOME)).create().id();
            left.add(() -> space.vessels().remove(id));
            place(Ref.vessel(id), east);
            return own(Ref.vessel(id));
        }

        void place(Ref craft, double east) {
            space.vessels().fly(UUID.fromString(craft.key()), Ref.body(HOME), new Vec3d(east, altitude, 0));
        }

        VesselState.Flying state(Ref craft) {
            VesselState state = space.vessels().get(UUID.fromString(craft.key())).orElseThrow().state();
            helper.assertTrue(state instanceof VesselState.Flying, "not flying: " + state);
            return (VesselState.Flying) state;
        }

        /** Sa place depuis le centre de l'astre, en mètres. */
        double east(Ref craft) {
            return state(craft).offset().x();
        }

        PilotableBody body(Ref craft) {
            return (PilotableBody) space.vessels().bodyOf(UUID.fromString(craft.key()))
                    .orElseThrow(() -> new GameTestAssertException("no body for " + craft));
        }

        TestDrone drone(Ref craft) {
            return TestDrone.CRAFTS.get(UUID.fromString(craft.key()));
        }

        /** Leurs corps sont là, dans des chunks qui tournent. */
        void ready(Ref... crafts) {
            List<BlockPos> middles = new ArrayList<>();
            for (Ref craft : crafts) {
                Vec3d at = state(craft).at().position();
                ChunkPos middle = new ChunkPos(BlockPos.containing(at.x(), at.y(), at.z()));
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        ChunkPos chunk = new ChunkPos(middle.x + x, middle.z + z);
                        if (level.setChunkForced(chunk.x, chunk.z, true)) {
                            forced.add(chunk);
                        }
                    }
                }
                middles.add(middle.getWorldPosition().above(128));
            }
            wait.until(level, middles);
            for (Ref craft : crafts) {
                body(craft);
            }
        }

        /** Quelqu'un à côté : AxionEngine ne simule que ce que quelqu'un peut voir. */
        void witness(Ref craft) {
            ServerPlayer player = TestPlayers.connected(helper);
            left.add(() -> player.server.getPlayerList().remove(player));
            player.setGameMode(GameType.CREATIVE);
            player.getAbilities().flying = true;
            Vec3d at = state(craft).at().position();
            player.teleportTo(level, at.x(), at.y() + 2, at.z() + 12, 0, 0);
        }

        void move(Ref craft, double speed) {
            body(craft).setMotion(new Vec3d(speed, 0, 0), Vec3d.ZERO);
        }
    }

    /** Un corps de mod que rien n'arrête dans son monde : le moteur lui donne l'impulsion du rebond, une fois. */
    @GameTest(template = "empty", batch = "collisionPush", timeoutTicks = 800)
    public static void aCraftIsPushedByWhatHasNoBody(GameTestHelper helper) {
        Air air = new Air(helper, "push", 0);
        Ref craft = air.craft(TestDrone.TYPE, 0);
        Ref buoy = air.object(new Anchor(Ref.body(HOME), Motion.fixed(60, air.altitude, 0)));
        air.dress(craft, ball(10, 2000, Ref.OBJECT));
        air.dress(buoy, ball(10, 1e30));
        FIRST.put(craft, hit -> CollisionResponse.bounce(0.5));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(craft)))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.same(0, air.drone(craft).impulses.size(), "impulses too early");
                    Vec3d carried = air.pose(Ref.body(HOME)).velocity();
                    air.check(air.spatial.setVelocity(craft, carried.plus(new Vec3d(200, 0, 0))), "no velocity in flight");
                    air.near(new Vec3d(200, 0, 0), air.drone(craft).velocity, 1e-3, "velocity in its world");
                }))
                .thenExecuteFor(12, air.step(() -> air.drone(craft).step()))
                .thenIdle(3)
                .thenExecute(air.step(() -> {
                    CollisionEvent hit = air.only(craft, buoy);
                    air.same(CollisionEvent.Source.ENGINE, hit.source(), "source");
                    air.near(200, hit.speed(), 1, "speed");
                    air.same(1, air.drone(craft).impulses.size(), "impulses");
                    air.near(new Vec3d(-1.5 * 200 * 2000, 0, 0), air.drone(craft).impulses.get(0), 5000, "impulse");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /**
     * L'un dans l'autre et amarrés, que ce soit l'un ou l'autre qui le dise : ce n'est pas un choc. Une fois détachés, le
     * même passage en est un.
     */
    @GameTest(template = "empty", batch = "collisionDocked", timeoutTicks = 800)
    public static void dockedCraftNeverCollide(GameTestHelper helper) {
        Air air = new Air(helper, "docked", 1);
        Ref one = air.craft(TestDrone.TYPE, 0);
        Ref other = air.craft(TestDrone.TYPE, 100);
        air.dress(one, ball(10, 10, Ref.VESSEL));
        air.dress(other, ball(10, 10));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(one, other)))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.drone(one).links.add(BodyLink.builder("hatch")
                            .otherVessel(UUID.fromString(other.key())).otherSocket("hatch").build());
                    air.move(one, 400);
                }))
                .thenExecuteFor(10, air.step(() -> air.drone(one).step()))
                .thenIdle(2)
                .thenExecute(air.step(() -> {
                    air.check(air.east(one) > air.east(other) + 30, "it did not go through: " + air.east(one));
                    air.none(air.hits, "while docked");
                    air.drone(one).links.clear();
                    air.drone(other).links.add(BodyLink.builder("hatch")
                            .otherVessel(UUID.fromString(one.key())).otherSocket("hatch").build());
                    air.move(one, -400);
                }))
                .thenExecuteFor(10, air.step(() -> air.drone(one).step()))
                .thenIdle(2)
                .thenExecute(air.step(() -> {
                    air.check(air.east(one) < air.east(other) - 30, "it did not come back: " + air.east(one));
                    air.none(air.hits, "while docked the other way");
                    air.drone(other).links.clear();
                    air.move(one, 400);
                }))
                .thenExecuteFor(10, air.step(() -> air.drone(one).step()))
                .thenIdle(2)
                .thenExecute(air.step(() -> {
                    air.check(air.east(one) > air.east(other) + 30, "it did not go again: " + air.east(one));
                    air.only(one, other);
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /**
     * Deux caisses dans la même case se rentrent dedans : AxionEngine le dit pour chaque forme, de chaque côté et à chaque
     * tick, et le moteur le voit aussi. Un seul choc est dit ; un autre, plus tard, en est un second.
     */
    @GameTest(template = "empty", batch = "collisionAxion", timeoutTicks = 1200)
    public static void twoCraftInOneCellAreLeftToAxionEngine(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Air air = new Air(helper, "axion", 2);
        Ref striker = air.craft(TestDeclarations.CRATE, 0);
        Ref target = air.craft(TestDeclarations.CRATE, 12);
        air.dress(striker, ball(2, 0, Ref.VESSEL));
        air.dress(target, ball(2, 0, Ref.VESSEL));
        List<CollisionEvent> asked = new ArrayList<>();
        FIRST.put(striker, hit -> {
            asked.add(hit);
            return CollisionResponse.bounce(1);
        });
        double[] kept = new double[1];
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(striker, target)))
                .thenExecute(air.step(() -> air.witness(striker)))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.check(SpaceServer.get().collidePhysically(striker, target), "not in the hands of AxionEngine");
                    air.move(target, 0);
                    air.move(striker, 20);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > 3, "not hit yet")))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    CollisionEvent hit = air.only(striker, target);
                    air.same(CollisionEvent.Source.AXION, hit.source(), "source");
                    air.near(20, hit.speed(), 5, "speed");
                    air.check(air.normal(hit, striker).x() < -0.9, "normal " + hit.normal());
                    air.check(hit.energy().orElse(0) > 0, "AxionEngine knows their masses: " + hit.energy());
                    // L'astre qui les porte a avancé depuis.
                    Vec3d carried = air.pose(Ref.body(HOME)).velocity().scale(air.space.time() - hit.time());
                    air.check(air.pose(target).position().distanceTo(hit.position().plus(carried)) < 30, "place");
                    air.same(1, asked.size(), "rules asked");
                    // Le rebond est celui d'AxionEngine : la réponse n'en ajoute pas un.
                    kept[0] = air.body(target).velocity().x();
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.near(kept[0], air.body(target).velocity().x(), 0.5, "velocity after the answer");
                    air.same(1, air.hits.size(), "meetings");
                    air.move(target, 0);
                    air.move(striker, 20);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > 3, "not hit again yet")))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.same(2, air.hits.size(), "meetings after a second blow");
                    Settings.hold(SpaceConfig.COLLISIONS_AXION_MIN_IMPULSE, 1e9);
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.move(target, 0);
                    air.move(striker, 20);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > 3, "not hit a third time")))
                .thenIdle(5)
                .thenExecute(air.step(() -> air.same(2, air.hits.size(), "meetings under the least impulse")))
                .thenExecute(air::close).thenSucceed();
    }

    /** Un frôlement ne se dit pas, sauf si l'on met le seuil à zéro ; sans attente, chaque tick de contact est un choc. */
    @GameTest(template = "empty", batch = "collisionSoft", timeoutTicks = 1600)
    public static void aSoftTouchIsToldOnlyIfAsked(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Air air = new Air(helper, "soft", 3);
        Ref striker = air.craft(TestDeclarations.CRATE, 0);
        Ref target = air.craft(TestDeclarations.CRATE, 4);
        air.dress(striker, ball(1, 0, Ref.VESSEL));
        air.dress(target, ball(1, 0));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(striker, target)))
                .thenExecute(air.step(() -> air.witness(striker)))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.move(target, 0);
                    air.move(striker, 0.4);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > 0.05, "not touched yet")))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.none(air.hits, "a soft touch");
                    Settings.hold(SpaceConfig.COLLISIONS_AXION_MIN_SPEED, 0.0);
                    Settings.hold(SpaceConfig.COLLISIONS_AXION_MIN_IMPULSE, 0.0);
                    Settings.hold(SpaceConfig.COLLISIONS_AXION_REARM_TICKS, 0);
                    air.move(target, -0.4);
                    air.move(striker, 0.4);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > -0.35, "not touched again yet")))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.check(!air.hits.isEmpty(), "with 0 all is told");
                    air.check(air.hits.stream().allMatch(hit -> hit.source() == CollisionEvent.Source.AXION
                            && hit.speed() < 2), "how it was told");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /**
     * Le moteur les voit se toucher, chacune dans sa case ; puis leurs cases n'en font qu'une, et AxionEngine les voit à
     * son tour : c'est le même choc.
     */
    @GameTest(template = "empty", batch = "collisionHands", timeoutTicks = 1600)
    public static void aPairChangingHandsHitsOnce(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Air air = new Air(helper, "hands", 4);
        Settings.hold(SpaceConfig.JOIN_DISTANCE, 1.0);
        Settings.hold(SpaceConfig.SPLIT_DISTANCE, 2.0);
        Ref striker = air.craft(TestDeclarations.CRATE, 0);
        Ref target = air.craft(TestDeclarations.CRATE, 30);
        air.dress(striker, ball(6, 0, Ref.VESSEL));
        air.dress(target, ball(6, 0));
        double[] apart = new double[1];
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(striker, target)))
                .thenExecute(air.step(() -> {
                    air.witness(striker);
                    air.witness(target);
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.check(!SpaceServer.get().collidePhysically(striker, target), "already in the same cell");
                    air.move(striker, 10);
                }))
                .thenWaitUntil(air.until(() -> {
                    apart[0] = air.east(target) - air.east(striker);
                    helper.assertTrue(apart[0] < 11, "still " + apart[0] + " m apart");
                }))
                .thenExecute(air.step(() -> {
                    CollisionEvent hit = air.only(striker, target);
                    air.same(CollisionEvent.Source.ENGINE, hit.source(), "source");
                    air.near(10, hit.speed(), 1, "speed");
                    Settings.hold(SpaceConfig.JOIN_DISTANCE, 1000.0);
                    Settings.hold(SpaceConfig.SPLIT_DISTANCE, 1500.0);
                }))
                .thenWaitUntil(air.until(() -> {
                    air.ready(striker, target);
                    helper.assertTrue(SpaceServer.get().collidePhysically(striker, target), "still in two cells");
                    helper.assertTrue(air.body(target).velocity().x() > 1, "AxionEngine has not seen them touch yet");
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> air.same(1, air.hits.size(), "meetings in all")))
                .thenExecute(air::close).thenSucceed();
    }
}
