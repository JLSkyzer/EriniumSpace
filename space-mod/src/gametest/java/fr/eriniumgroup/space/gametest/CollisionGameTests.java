package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.event.ObjectRemovedEvent;
import fr.eriniumgroup.space.api.event.ProximityEvent;
import fr.eriniumgroup.space.api.event.RegionRemoveEvent;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.spatial.CollisionResponse;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.api.spatial.SpatialService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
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
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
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
import net.minecraft.gametest.framework.GameTestSequence;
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
    /** En mètres : deux surfaces aussi proches se touchent (PairJudge.SKIN, dit dans MODDING.md). */
    private static final double TOUCH = 1e-3;
    /** La loi d'un astre qui tourne sur lui-même autour de l'axe {@code y}, à cette vitesse, en radians par seconde. */
    private static final Id SPINNING = new Id(EriniumSpace.ID, "test_spinning");
    private static final double TURNING = 2 * Math.PI / 10;

    /** Ce que la règle d'essai fait du profil d'une chose. */
    private static final Map<Ref, PhysicalProfile> PROFILES = new HashMap<>();
    /** Ce qu'elle fait avant de répondre pour une chose. */
    private static final Map<Ref, Runnable> ASKED = new HashMap<>();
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
                ASKED.getOrDefault(ref, () -> {
                }).run();
                return PROFILES.getOrDefault(ref, current);
            }
        });
        event.motionType(new MotionType() {
            @Override
            public Id id() {
                return SPINNING;
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                Vec3d axis = new Vec3d(0, 1, 0);
                return context -> context.poseOf(anchor.around()).map(around -> new Pose(around.position(),
                        Quat.axisAngle(axis, TURNING * context.time() % (2 * Math.PI)), around.velocity(),
                        axis.scale(TURNING))).orElse(null);
            }

            @Override
            public double maxSpeed(Motion motion) {
                return 0;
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
            ASKED.clear();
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
            return body(name, radius, gravity, Motion.fixed(0, 0, 0));
        }

        /** Un astre, ou le même mis ailleurs. */
        Ref body(String name, double radius, double gravity, Motion motion) {
            Id id = new Id(EriniumSpace.ID, system.path() + "_" + name);
            space.bodies().put(Body.builder(id).system(system).radius(radius).gravity(gravity)
                    .sphereOfInfluence(gravity > 0 ? 100 * radius : 0).motion(motion).build());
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
            ASKED.clear();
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
     * Au-delà du plafond, elle perd du temps mais ne sort pas. Il tient aussi quand la réponse agit deux fois sur elle.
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
        // Ce n'est pas un véhicule en trajet : l'arrêter est refusé, et ne change rien.
        List<Function<CollisionEvent, CollisionResponse>> answers = List.of(hit -> CollisionResponse.bounce(1),
                hit -> CollisionResponse.builder().interrupt(shot).bounce(1).build(),
                hit -> CollisionResponse.builder().velocity(shot, stage.velocity(shot)).bounce(1).build());
        double[] start = new double[1];
        var sequence = helper.startSequence().thenIdle(3);
        int[][] cases = {{800, 20, 0}, {8000, 0, 0}, {8000, 3, 0}, {8000, 3, 1}, {8000, 3, 2}};
        for (int[] one : cases) {
            double speed = one[0];
            int most = one[1];
            String with = " at " + speed + " m/s with " + most + ", answer " + one[2];
            sequence.thenExecute(stage.step(() -> {
                FIRST.put(shot, answers.get(one[2]));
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
                stage.same(bounces(10, passed * speed), stage.hits.size(), "bounces" + with);
                for (int i = 0; i < stage.hits.size(); i++) {
                    CollisionEvent hit = stage.hits.get(i);
                    stage.check(hit.involves(i % 2 == 0 ? east : west), "bounce " + i + " on the wrong wall" + with);
                    stage.near(start[0] + way(10, i) / speed, hit.time(), 1e-3, "time of bounce " + i + with);
                }
            }));
        }
        sequence.thenExecute(stage::close).thenSucceed();
    }

    /**
     * Après trente ans d'univers, un aller de quatre centimètres dure moins que ce que l'heure sait compter : sans
     * plafond, tous les rebonds auraient lieu au même instant. On repart alors de maintenant, sans sortir. Entre deux
     * murs, et dans une seule forme creuse.
     */
    @GameTest(template = "empty", batch = "collisionClock", timeoutTicks = 200)
    public static void bouncesTooShortForTheClockComeToAnEnd(GameTestHelper helper) {
        Stage stage = new Stage(helper, "clock");
        Settings.hold(SpaceConfig.COLLISIONS_MAX_BOUNCES, 0);
        double before = stage.space.time();
        stage.left.add(() -> stage.space.setTime(before));
        stage.space.setTime(1e9);
        PhysicalProfile wall = PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(1, 50, 50))).build();
        stage.dress(stage.region(stage.fixed(-2.02, 0, 0)), wall);
        stage.dress(stage.region(stage.fixed(2.02, 0, 0)), wall);
        hollow(stage, 1000, 1.02);
        Ref[] shots = {stage.point(0, 0, 0), stage.point(0, 1000, 0)};
        for (Ref shot : shots) {
            stage.dress(shot, ball(1, 1, Ref.REGION));
            // Un essai qui échoue ne doit pas arrêter le serveur.
            FIRST.put(shot, hit -> stage.of(shot).size() < 500 ? CollisionResponse.bounce(1) : CollisionResponse.pass());
        }
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    for (Ref shot : shots) {
                        stage.launch(shot, 1e6, 0, 0);
                    }
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        int met = stage.of(shots[i]).size();
                        stage.check(met >= 10 && met <= 50, "number " + i + " met " + met + " times in ten ticks");
                        stage.near(0, stage.at(shots[i]).x(), 0.03, "place of number " + i);
                    }
                }))
                .thenExecute(stage::close).thenSucceed();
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
     * Dix heures de plus, puis un mod qui pose un véhicule, ou le corps d'un engin en vol, de l'autre côté d'un astre :
     * personne n'a rien traversé. La même route, parcourue pour de bon, se dit.
     */
    @GameTest(template = "empty", batch = "collisionJump", timeoutTicks = 800)
    public static void aTimeJumpInventsNoCollision(GameTestHelper helper) {
        Air stage = new Air(helper, "jump", 11);
        // Seul un corps d'AxionEngine sait être téléporté dans l'espace.
        Ref craft = AxionBridge.ready() ? stage.craft(TestDeclarations.CRATE, 0) : null;
        if (craft != null) {
            stage.dress(craft, ball(2, 0, Ref.BODY));
        }
        Ref star = stage.body("star", 1000, 0);
        Ref wall = stage.region(stage.fixed(0, 50_000, 0));
        Ref shot = stage.point(-1e6, 50_000, 0);
        Ref ship = stage.ship(stage.fixed(-3000, 0, 0), 30);
        UUID id = UUID.fromString(ship.key());
        stage.dress(wall, ball(20, 0));
        stage.dress(shot, ball(1, 1, Ref.REGION));
        stage.dress(ship, ball(5, 1, Ref.BODY));
        helper.startSequence()
                .thenWaitUntil(stage.until(() -> {
                    if (craft != null) {
                        stage.ready(craft);
                    }
                }))
                .thenIdle(3)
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
                    if (craft != null) {
                        SpacePos home = stage.pose(Ref.body(HOME)).position();
                        stage.near(stage.altitude, stage.pose(craft).position().relativeTo(home).y(), 1000, "height before");
                        stage.body(craft).teleport(Pose.at(home.plus(new Vec3d(0, -stage.altitude, 0))));
                        stage.near(-stage.altitude, stage.pose(craft).position().relativeTo(home).y(), 1, "height after");
                    }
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

    // Ce qu'on apprend tard

    /** Personne ne les voit : un regard toutes les trois secondes. */
    private static Stage unseen(GameTestHelper helper, String name) {
        Stage stage = new Stage(helper, name);
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 60);
        return stage;
    }

    /**
     * Le choc s'apprend deux secondes plus tard. Entre-temps un mod a posé un projectile ailleurs, accroché un autre et donné
     * une vitesse à un troisième : c'est lui qui a le dernier mot. Le même, laissé à sa route, rebondit.
     */
    @GameTest(template = "empty", batch = "collisionLate", timeoutTicks = 400)
    public static void aModThatMovedAThingSinceHasTheLastWord(GameTestHelper helper) {
        Stage stage = unseen(helper, "late");
        List<Ref> shots = lanes(stage, 5);
        Ref mast = stage.point(0, -5000, 0);
        for (int i = 0; i < 5; i++) {
            Ref shot = shots.get(i);
            FIRST.put(shot, i == 4 ? hit -> CollisionResponse.builder().remove(shot).bounce(1).build()
                    : hit -> CollisionResponse.bounce(1));
        }
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> shots.forEach(shot -> stage.launch(shot, 10_000, 0, 0))))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "seen too early");
                    stage.space.objects().move(id(shots.get(0)), stage.fixed(0, 9000, 0));
                    stage.space.objects().move(id(shots.get(1)), new Anchor(mast, Motion.fixed(0, 0, 40)));
                    stage.launch(shots.get(2), 0, 500, 0);
                    stage.space.objects().move(id(shots.get(4)), stage.fixed(0, 9500, 0));
                }))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    shots.forEach(shot -> stage.same(1, stage.of(shot).size(), "meetings of " + shot));
                    stage.near(new Vec3d(0, 9000, 0), stage.at(shots.get(0)), 1e-6, "the one a mod put elsewhere");
                    stage.same(mast, stage.space.objects().get(id(shots.get(1))).orElseThrow().anchor().around(),
                            "what the one a mod attached holds to");
                    stage.near(new Vec3d(0, 500, 0), stage.velocity(shots.get(2)), 1e-6, "the one a mod turned");
                    stage.near(new Vec3d(-10_000, 0, 0), stage.velocity(shots.get(3)), 1e-3, "the one left alone");
                    stage.check(stage.space.poseOf(shots.get(4)).isEmpty(), "what is to be removed still is");
                    stage.same(List.of(true, true, true, false, true),
                            shots.stream().map(shot -> stage.of(shot).get(0).late()).toList(), "said to be late");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    private static UUID id(Ref ref) {
        return UUID.fromString(ref.key());
    }

    /**
     * Deux guetteurs qui ne regardent pas au même tick touchent la même chose : le premier regard trouve le second choc et la
     * fait repartir. L'autre choc, plus ancien, s'apprend ensuite : il est dit, et rien n'en est refait.
     */
    @GameTest(template = "empty", batch = "collisionCrossed", timeoutTicks = 400)
    public static void twoLateMeetingsOfOneThingKeepTheMomentum(GameTestHelper helper) {
        Stage stage = unseen(helper, "crossed");
        Id target = new Id(EriniumSpace.ID, "test_target");
        Ref[] all = {stage.point(-610, 0, 0), stage.point(0, -310, 0), stage.point(0, 0, 0)};
        double[] mass = {1, 2, 3};
        stage.dress(all[2], PhysicalProfile.builder().shape(SpaceShapes.sphere(5)).mass(3).layers(target).build());
        FIRST.put(all[2], hit -> CollisionResponse.bounce(1));
        helper.startSequence()
                .thenExecute(stage.step(() -> stage.dress(all[0], ball(5, 1, target))))
                .thenIdle(20)
                .thenExecute(stage.step(() -> stage.dress(all[1], ball(5, 2, target))))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.launch(all[0], 1000, 0, 0);
                    stage.launch(all[1], 0, 1000, 0);
                }))
                .thenIdle(100)
                .thenExecute(stage.step(() -> {
                    CollisionEvent second = stage.only(all[0], all[2]);
                    CollisionEvent first = stage.only(all[1], all[2]);
                    stage.near(0.3, second.time() - first.time(), 1e-3, "from one to the other");
                    Vec3d kept = Vec3d.ZERO;
                    for (int i = 0; i < 3; i++) {
                        kept = kept.plus(stage.velocity(all[i]).scale(mass[i]));
                    }
                    stage.near(new Vec3d(1000, 2000, 0), kept, 1e-2, "momentum");
                    stage.near(new Vec3d(-500, 0, 0), stage.velocity(all[0]), 1e-2, "the one that was looked at first");
                    stage.check(!second.late() && first.late(), "which one is late: " + second.late() + ", " + first.late());
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Deux cibles l'une derrière l'autre, et une seule paire par tick : c'est toujours la plus proche qui est dite d'abord. */
    @GameTest(template = "empty", batch = "collisionOrder", timeoutTicks = 800)
    public static void aLookCutShortStillTellsInOrder(GameTestHelper helper) {
        Stage stage = new Stage(helper, "order");
        List<Ref> shots = new ArrayList<>();
        List<Ref> near = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            for (int turn = 0; turn < 2; turn++) {
                boolean nearest = turn == i % 2;
                Ref target = stage.region(stage.fixed(nearest ? 0 : 300, i * 1000, 0));
                stage.dress(target, ball(20, 0));
                if (nearest) {
                    near.add(target);
                }
            }
            Ref shot = stage.point(-1000, i * 1000, 0);
            stage.dress(shot, ball(1, 1, Ref.REGION));
            FIRST.put(shot, hit -> CollisionResponse.bounce(1));
            shots.add(shot);
        }
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    Settings.hold(SpaceConfig.COLLISIONS_MAX_PAIRS, 1);
                    shots.forEach(shot -> stage.launch(shot, 100_000, 0, 0));
                }))
                .thenIdle(300)
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        Ref shot = shots.get(i);
                        stage.same(List.of(near.get(i)), stage.of(shot).stream().map(hit -> hit.other(shot)).toList(),
                                "what shot " + i + " met");
                        stage.near(new Vec3d(-100_000, 0, 0), stage.velocity(shot), 1e-3, "velocity of shot " + i);
                    }
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Une règle change la route d'une troisième chose, maintenant : ce que celle-ci a déjà touché se dit quand même. */
    @GameTest(template = "empty", batch = "collisionThird", timeoutTicks = 400)
    public static void aThirdThingIsChangedFromNow(GameTestHelper helper) {
        Stage stage = unseen(helper, "third");
        List<Ref> shots = lanes(stage, 2);
        Ref third = shots.get(1);
        FIRST.put(shots.get(0), hit -> CollisionResponse.builder().velocity(third, new Vec3d(0, 700, 0)).build());
        FIRST.put(third, hit -> CollisionResponse.bounce(1));
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.launch(shots.get(0), 10_000, 0, 0);
                    stage.launch(third, 5000, 0, 0);
                }))
                .thenIdle(80)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.of(shots.get(0)).size(), "meetings of the first");
                    stage.same(1, stage.of(third).size(), "meetings of the third thing");
                    CollisionEvent met = stage.of(third).get(0);
                    stage.near(start[0] + 979 / 5000.0, met.time(), 1e-6, "time");
                    stage.check(met.late(), "it has changed its way since");
                    stage.near(new Vec3d(0, 700, 0), stage.velocity(third), 1e-6, "velocity a rule gave it");
                    stage.check(stage.at(third).x() > 1000, "changed from where it is: " + stage.at(third));
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un projectile finit avant qu'on ait regardé où il est passé : son choc se dit, tant qu'il existe encore. */
    @GameTest(template = "empty", batch = "collisionExpiry", timeoutTicks = 400)
    public static void aThingThatExpiresIsJudgedToItsEnd(GameTestHelper helper) {
        Stage stage = new Stage(helper, "expiry");
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 400);
        List<Ref> shots = lanes(stage, 3);
        List<String> told = new ArrayList<>();
        FIRST.put(shots.get(0), hit -> CollisionResponse.bounce(1));
        FIRST.put(shots.get(1), hit -> CollisionResponse.builder().remove(shots.get(1)).build());
        stage.listen(CollisionEvent.class, hit -> shots.stream().filter(hit::involves).forEach(shot -> told.add("met "
                + shots.indexOf(shot) + " " + stage.space.poseOf(shot).isPresent())));
        stage.listen(ObjectRemovedEvent.class, event -> {
            if (shots.contains(event.object().ref())) {
                told.add("gone " + shots.indexOf(event.object().ref()) + " " + event.cause());
            }
        });
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    for (int i = 0; i < 3; i++) {
                        stage.launch(shots.get(i), 10_000, 0, 0);
                        // Le dernier finit avant d'arriver au mur.
                        stage.space.objects().setLifetime(id(shots.get(i)), i == 2 ? 0.05 : 0.5);
                    }
                }))
                .thenIdle(40)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of("met 0 true", "gone 0 EXPIRED"), told.stream().filter(one -> one.contains(" 0 "))
                            .toList(), "what is told of the first");
                    stage.same(List.of("met 1 true", "gone 1 REMOVED"), told.stream().filter(one -> one.contains(" 1 "))
                            .toList(), "what is told of the one its rule removes");
                    stage.near(start[0] + 979 / 1e4, stage.of(shots.get(0)).get(0).time(), 1e-6, "time");
                    stage.check(told.contains("gone 2 EXPIRED"), "the last did not end: " + told);
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Une région finit de la même façon : ce qui l'a touchée se dit, et rebondit, avant qu'elle ne s'en aille. */
    @GameTest(template = "empty", batch = "collisionRegionExpiry", timeoutTicks = 400)
    public static void aRegionThatExpiresIsJudgedToItsEnd(GameTestHelper helper) {
        Stage stage = new Stage(helper, "region_expiry");
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 400);
        Ref wall = stage.region(stage.fixed(0, 0, 0));
        Ref shot = stage.point(-1000, 0, 0);
        stage.dress(wall, ball(20, 0));
        stage.dress(shot, ball(1, 1, Ref.REGION));
        FIRST.put(shot, hit -> CollisionResponse.bounce(1));
        List<String> told = new ArrayList<>();
        stage.listen(CollisionEvent.class, hit -> {
            if (hit.involves(wall)) {
                told.add("met " + stage.space.regions().get(id(wall)).isPresent());
            }
        });
        stage.listen(RegionRemoveEvent.class, event -> {
            if (event.region().id().equals(id(wall))) {
                told.add("gone " + event.expired());
            }
        });
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.launch(shot, 10_000, 0, 0);
                    stage.space.regions().setLifetime(id(wall), 0.5);
                }))
                .thenIdle(40)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of("met true", "gone true"), told, "what is told");
                    stage.near(new Vec3d(-10_000, 0, 0), stage.velocity(shot), 1e-3, "velocity of what met it");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Un projectile enfermé finit après des dizaines de rebonds que personne n'a regardés : tous se disent avant sa fin, tant
     * que le réglage les permet, et sans limite s'il est à zéro.
     */
    @GameTest(template = "empty", batch = "collisionLastBounces", timeoutTicks = 400)
    public static void everyBounceBeforeTheEndIsTold(GameTestHelper helper) {
        Stage stage = new Stage(helper, "last_bounces");
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 400);
        hollow(stage, 0);
        int[] most = {100, 0};
        Ref[] shots = new Ref[2];
        double[] start = new double[2];
        double[] end = new double[2];
        stage.listen(ObjectRemovedEvent.class, event -> {
            int which = Arrays.asList(shots).indexOf(event.object().ref());
            if (which >= 0) {
                end[which] = stage.space.time();
            }
        });
        GameTestSequence sequence = helper.startSequence();
        for (int i = 0; i < 2; i++) {
            int which = i;
            sequence.thenExecute(stage.step(() -> {
                Settings.hold(SpaceConfig.COLLISIONS_MAX_BOUNCES, most[which]);
                shots[which] = stage.point(0, 0, 0);
                stage.dress(shots[which], ball(1, 1, Ref.REGION));
                FIRST.put(shots[which], hit -> CollisionResponse.bounce(1));
            })).thenIdle(5).thenExecute(stage.step(() -> {
                start[which] = stage.space.time();
                stage.launch(shots[which], 10_000, 0, 0);
                stage.space.objects().setLifetime(id(shots[which]), 0.5);
            })).thenIdle(30).thenExecute(stage.step(() -> {
                double passed = end[which] - start[which];
                stage.check(passed >= 0.5, "it did not end: " + passed);
                int expected = bounces(99, passed * 10_000);
                stage.check(expected > 20, "too few bounces to prove anything: " + expected);
                stage.same(expected, stage.of(shots[which]).size(), "bounces with a limit of " + most[which]);
            }));
        }
        sequence.thenExecute(stage::close).thenSucceed();
    }

    /**
     * Le même, mais c'est ce qu'il heurte qui finit : une station creuse qui guette, lui ne guettant rien ; puis un mur
     * sur deux, l'autre restant là ; puis un mur derrière un voile, traversé seulement à l'aller et que personne n'avait
     * encore vu. Tout ce qui a eu lieu avant la fin se dit, et une seule fois.
     */
    @GameTest(template = "empty", batch = "collisionLastWall", timeoutTicks = 400)
    public static void everyBounceOnWhatEndsIsTold(GameTestHelper helper) {
        Stage stage = new Stage(helper, "last_wall");
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 40);
        Settings.hold(SpaceConfig.COLLISIONS_MAX_BOUNCES, 100);
        Ref[] ending = {hollow(stage, 0, Ref.OBJECT), stage.region(stage.fixed(101, 5000, 0)),
                stage.region(stage.fixed(101, 10_000, 0))};
        Ref veil = stage.region(stage.fixed(-400, 10_000, 0));
        PhysicalProfile wall = PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(1, 50, 50))).build();
        Ref staying = stage.region(stage.fixed(-101, 5000, 0));
        List.of(ending[1], staying, veil, ending[2]).forEach(one -> stage.dress(one, wall));
        Ref[] shots = {stage.point(0, 0, 0), stage.point(0, 5000, 0), stage.point(-500, 10_000, 0)};
        stage.dress(shots[0], ball(1, 1));
        stage.dress(shots[1], ball(1, 1, Ref.REGION));
        stage.dress(shots[2], ball(1, 1, Ref.REGION));
        double[] start = new double[1];
        double[] end = new double[2];
        stage.listen(RegionRemoveEvent.class, event -> {
            for (int i = 0; i < 2; i++) {
                if (event.region().id().equals(id(ending[i]))) {
                    end[i] = stage.space.time();
                }
            }
        });
        FIRST.put(shots[0], hit -> CollisionResponse.bounce(1));
        FIRST.put(shots[1], hit -> CollisionResponse.bounce(1));
        // Il recule à peine : le voile est loin de sa nouvelle route.
        FIRST.put(shots[2], hit -> hit.involves(veil) ? CollisionResponse.pass()
                : CollisionResponse.builder().velocity(shots[2], new Vec3d(-10, 0, 0)).build());
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    for (int i = 0; i < 3; i++) {
                        stage.launch(shots[i], 10_000, 0, 0);
                        stage.space.regions().setLifetime(id(ending[i]), 0.5);
                    }
                }))
                // Bien après que le second a regardé de lui-même.
                .thenIdle(100)
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        double passed = end[i] - start[0];
                        stage.check(passed >= 0.5 && passed < 1, "number " + i + " ended after " + passed);
                        int expected = bounces(99, passed * 10_000);
                        // Reparti du mur qui a fini, il va encore toucher l'autre.
                        int after = i == 1 ? expected % 2 : 0;
                        List<CollisionEvent> met = stage.of(shots[i]);
                        stage.same(expected + after, met.size(), "bounces of number " + i);
                        for (int j = 0; j < met.size(); j++) {
                            // L'heure de l'univers s'arrondit à chaque rebond, d'autant plus qu'elle est grande.
                            stage.near(start[0] + way(99, j) / 1e4, met.get(j).time(),
                                    1e-7 + 2 * (j + 1) * Math.ulp(start[0]), "time of bounce " + j);
                        }
                    }
                    stage.near(start[0] + 98 / 1e4, stage.only(shots[2], veil).time(), 1e-5, "time of the veil");
                    stage.near(start[0] + 599 / 1e4, stage.only(shots[2], ending[2]).time(), 1e-5, "time of the wall behind");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Trois secondes sans regarder, et des astres qu'un mod déplace pendant ce temps : chacun est jugé là où il était, et
     * changer l'univers ne fait regarder personne.
     */
    @GameTest(template = "empty", batch = "collisionSkies", timeoutTicks = 400)
    public static void aBodyPutElsewhereIsJudgedWhereItWas(GameTestHelper helper) {
        Stage stage = unseen(helper, "skies");
        Ref planet = stage.body("planet", 100, 0);
        Ref before = stage.point(-1000, 0, 0);
        Ref early = stage.point(-1000, 50_000, 0);
        Ref after = stage.point(-11_000, 50_000, 0);
        // Accroché à l'astre, il le suit : il n'a rien traversé.
        Ref carried = stage.object(new Anchor(planet, Motion.fixed(0, 0, 500)));
        List.of(before, early, after, carried).forEach(shot -> stage.dress(shot, ball(1, 1, Ref.BODY, Ref.OBJECT)));
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    List.of(before, early, after).forEach(shot -> stage.launch(shot, 10_000, 0, 0));
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    long looks = counts()[3];
                    for (int i = 1; i <= 5; i++) {
                        stage.body("other" + i, 10, 0, Motion.fixed(0, 0, i * 1e7));
                        stage.body("planet", 100, 0, Motion.fixed(0, i * 10_000, 0));
                    }
                    stage.same(looks, counts()[3], "looks made because the universe changed");
                }))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    stage.near(start[0] + 899 / 1e4, stage.only(before, planet).time(), 1e-6, "where it was");
                    stage.near(start[0] + 10_899 / 1e4, stage.only(after, planet).time(), 1e-6, "where it went");
                    stage.none(stage.of(early), "of the one that was there before it");
                    stage.none(stage.of(carried), "of what it carries");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Ce qui attendait est jugé avant que l'heure ne saute, et chaque choc garde la sienne. */
    @GameTest(template = "empty", batch = "collisionBeforeJump", timeoutTicks = 400)
    public static void whatWaitedIsJudgedBeforeATimeJump(GameTestHelper helper) {
        Stage stage = unseen(helper, "before_jump");
        List<Ref> shots = lanes(stage, 4);
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(start[0]));
                    shots.forEach(shot -> stage.launch(shot, 10_000, 0, 0));
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "seen too early");
                    stage.space.setTime(start[0] + 36_000);
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> shots.forEach(shot -> {
                    stage.same(1, stage.of(shot).size(), "meetings of " + shot);
                    stage.near(start[0] + 979 / 1e4, stage.of(shot).get(0).time(), 1e-6, "time");
                })))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Deux chocs à dire, et le premier fait sauter l'heure : la chose du second, qu'un mod avait posée ailleurs entre-temps,
     * est toujours en retard, et on la laisse où il l'a mise.
     */
    @GameTest(template = "empty", batch = "collisionJumpWhileTelling", timeoutTicks = 400)
    public static void aTimeJumpWhileTellingForgetsNoChange(GameTestHelper helper) {
        Stage stage = unseen(helper, "jump_while_telling");
        List<Ref> shots = lanes(stage, 2);
        shots.forEach(shot -> FIRST.put(shot, hit -> CollisionResponse.bounce(1)));
        double[] start = new double[1];
        stage.listen(CollisionEvent.class, hit -> {
            if (hit.involves(shots.get(0))) {
                stage.space.setTime(start[0] + 1000);
            }
        });
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(start[0]));
                    stage.launch(shots.get(0), 10_000, 0, 0);
                    stage.launch(shots.get(1), 9000, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "seen too early");
                    stage.space.objects().move(id(shots.get(1)), stage.fixed(0, 9000, 0));
                }))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.of(shots.get(0)).size(), "meetings of the first");
                    stage.same(1, stage.of(shots.get(1)).size(), "meetings of the second");
                    stage.same(1, new HashSet<>(stage.ticks).size(), "ticks they were told in");
                    stage.check(stage.space.time() > start[0] + 1000, "the time did not jump");
                    stage.check(stage.of(shots.get(1)).get(0).late(), "a mod has put it elsewhere since");
                    stage.near(new Vec3d(0, 9000, 0), stage.at(shots.get(1)), 1e-6, "where the mod put it");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Une chose touchée puis partie très loin avant qu'on regarde ; et ce que portent deux astres qui se croisent. */
    @GameTest(template = "empty", batch = "collisionFrames", timeoutTicks = 400)
    public static void whatMovingFramesCarryMeets(GameTestHelper helper) {
        Stage stage = unseen(helper, "frames");
        double since = stage.space.time();
        Ref east = stage.body("east", 10, 0, Motion.linear(new Vec3d(-60_000, 0, 0), new Vec3d(30_000, 0, 0), since));
        Ref west = stage.body("west", 10, 0, Motion.linear(new Vec3d(60_000, 0, 0), new Vec3d(-30_000, 0, 0), since));
        Ref[] going = new Ref[3];
        for (int i = 0; i < 3; i++) {
            going[i] = stage.object(new Anchor(east, Motion.fixed(0, 2000 * (i + 1), 0)));
            stage.dress(going[i], ball(20, 1, Ref.OBJECT));
        }
        // Sur un astre qui vient en face ; sur un véhicule libre ; et posée là, puis emportée par un mod.
        Ref facing = stage.object(new Anchor(west, Motion.fixed(0, 2000, 0)));
        Ref raft = stage.ship(stage.fixed(0, 4000, 500), 30);
        Ref rafted = stage.object(new Anchor(raft, Motion.fixed(0, 0, -500)));
        Ref taken = stage.point(0, 6000, 0);
        List.of(facing, rafted, taken).forEach(target -> stage.dress(target, ball(20, 0)));
        // Un mur qui guette, et ce qu'un mod conduit devant lui sans que rien ne dise sa vitesse à l'index.
        Ref gate = stage.region(stage.fixed(0, -9000, 0));
        stage.dress(gate, ball(20, 0, Ref.VESSEL));
        Ref driven = stage.ship(stage.fixed(-5500, -9000, 0), 30);
        stage.dress(driven, ball(5, 0));
        int[] steps = new int[1];
        helper.startSequence()
                .thenExecuteFor(12, stage.step(() -> stage.space.vessels().drive(id(driven), new Pose(stage.origin
                        .plus(new Vec3d(-5500 + 1000 * steps[0]++, -9000, 0)), Quat.IDENTITY, new Vec3d(20_000, 0, 0),
                        Vec3d.ZERO))))
                .thenIdle(38)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.space.time() > since + 2.1, "they have not met yet");
                    stage.space.vessels().release(id(raft), stage.fixed(0, 1e9, 0));
                    stage.space.objects().move(id(taken), stage.fixed(3e8, 0, 0));
                }))
                .thenIdle(80)
                .thenExecute(stage.step(() -> {
                    CollisionEvent crossed = stage.only(going[0], facing);
                    stage.near(since + (120_000 - 40) / 60_000.0, crossed.time(), 1e-6, "time between two bodies");
                    stage.near(60_000, crossed.speed(), 1e-3, "speed between two bodies");
                    for (Ref[] pair : new Ref[][] {{going[1], rafted}, {going[2], taken}}) {
                        CollisionEvent met = stage.only(pair[0], pair[1]);
                        stage.near(since + (60_000 - 40) / 30_000.0, met.time(), 1e-6, "time with what is gone");
                        stage.near(30_000, met.speed(), 1e-3, "speed with what is gone");
                        stage.check(met.late(), "it, or what carried it, is elsewhere since");
                    }
                    stage.near(20_000, stage.only(gate, driven).speed(), 1, "speed of what a mod drives");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Une forme qui change entre deux regards : ce qui est passé se juge avec l'ancienne. */
    @GameTest(template = "empty", batch = "collisionShape", timeoutTicks = 400)
    public static void aThingThatChangesShapeIsJudgedAsItWas(GameTestHelper helper) {
        Stage stage = unseen(helper, "shape");
        Ref[] walls = new Ref[2];
        Ref[] shots = new Ref[2];
        for (int i = 0; i < 2; i++) {
            walls[i] = stage.region(stage.fixed(0, i * 1000, 0));
            stage.dress(walls[i], ball(i == 0 ? 20 : 1, 0));
            shots[i] = stage.point(-1000, i * 1000 + 15, 0);
            stage.dress(shots[i], ball(1, 1, Ref.REGION));
        }
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> List.of(shots).forEach(shot -> stage.launch(shot, 10_000, 0, 0))))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "seen too early");
                    stage.dress(walls[0], ball(1, 0));
                    stage.dress(walls[1], ball(20, 0));
                }))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    stage.only(shots[0], walls[0]);
                    stage.none(stage.of(shots[1]), "of the one that passed a small wall");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Au large d'un astre qui file à trente kilomètres par seconde, un véhicule qu'un mod conduit et qui le suit : le poser
     * deux kilomètres plus loin est un saut, y aller à quatre kilomètres par seconde est un trajet.
     */
    @GameTest(template = "empty", batch = "collisionFollow", timeoutTicks = 200)
    public static void aTeleportNearAFastPlanetIsNoWay(GameTestHelper helper) {
        Stage stage = new Stage(helper, "follow");
        double since = stage.space.time();
        Vec3d speed = new Vec3d(30_000, 0, 0);
        Ref planet = stage.body("planet", 1000, 9.8, Motion.linear(Vec3d.ZERO, speed, since));
        Ref wall = stage.region(new Anchor(planet, Motion.fixed(0, 3000, 0)));
        Ref ship = stage.ship(new Anchor(planet, Motion.fixed(0, 3000, -1000)), 30);
        stage.dress(wall, ball(20, 0));
        stage.dress(ship, ball(5, 10, Ref.REGION));
        double[] side = {-1000, 0};
        Runnable drive = stage.step(() -> {
            side[0] += side[1] * TICK;
            // Sa place compte au tick qui vient.
            Vec3d at = speed.scale(stage.space.time() + TICK - since).plus(new Vec3d(0, 3000, side[0]));
            stage.space.vessels().drive(id(ship), new Pose(stage.origin.plus(at), Quat.IDENTITY,
                    speed.plus(new Vec3d(0, 0, side[1])), Vec3d.ZERO));
        });
        helper.startSequence()
                .thenExecuteFor(5, drive)
                .thenExecute(() -> side[0] = 1000)
                .thenExecuteFor(5, drive)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.at(ship).z() > 900, "it is not on the other side: " + stage.at(ship));
                    stage.none(stage.hits, "of a teleport");
                    side[1] = -4000;
                }))
                .thenExecuteFor(10, drive)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.at(ship).z() < -900, "it did not come back: " + stage.at(ship));
                    stage.near(4000, stage.only(ship, wall).speed(), 1, "speed, that of the planet left out");
                    stage.near(-25, stage.normal(stage.hits.get(0), wall).z() * 25, 0.1, "from which side");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Placés un tick sur trois : la vitesse que dit le mod explique le chemin, ou il dit lui-même si c'en est un. Avec une
     * tolérance nulle, ce qu'il ne dit pas est un saut.
     */
    @GameTest(template = "empty", batch = "collisionSaid", timeoutTicks = 200)
    public static void aModSaysItselfWhatIsAWay(GameTestHelper helper) {
        Stage stage = new Stage(helper, "said");
        Ref[] things = new Ref[5];
        for (int i = 0; i < 5; i++) {
            stage.dress(stage.region(stage.fixed(0, i * 1000, 0)), ball(20, 0));
            things[i] = i < 3 ? stage.ship(stage.fixed(-7500, i * 1000, 0), 30) : stage.point(-7500, i * 1000, 0);
            stage.dress(things[i], ball(5, 10, Ref.REGION));
        }
        // Celui-ci ne cherche rien : c'est le mur qui guette.
        Ref passive = stage.point(-7500, 5000, 0);
        stage.dress(passive, ball(5, 10));
        stage.dress(stage.region(stage.fixed(0, 5000, 0)), ball(20, 0, Ref.OBJECT));
        Vec3d fast = new Vec3d(20_000, 0, 0);
        int[] steps = new int[1];
        Runnable back = stage.step(() -> {
            int step = steps[0]++;
            if (step % 3 == 0) {
                double x = 7500 - 1000 * step;
                stage.space.vessels().drive(id(things[0]), said(stage, x, 0, fast.scale(-1)));
                stage.space.vessels().drive(id(things[1]), said(stage, x, 1000, Vec3d.ZERO), Displacement.WAY);
            }
        });
        helper.startSequence().thenIdle(3)
                .thenExecuteFor(18, stage.step(() -> {
                    int step = steps[0]++;
                    double x = -7500 + 1000 * step;
                    if (step % 3 == 0) {
                        stage.space.vessels().drive(id(things[0]), said(stage, x, 0, fast));
                        stage.space.vessels().drive(id(things[1]), said(stage, x, 1000, Vec3d.ZERO), Displacement.WAY);
                        stage.space.vessels().drive(id(things[2]), said(stage, x, 2000, fast), Displacement.JUMP);
                    }
                    stage.space.objects().move(id(things[3]), stage.fixed(x, 3000, 0), Displacement.WAY);
                    stage.space.objects().move(id(things[4]), stage.fixed(x, 4000, 0));
                    stage.space.objects().move(id(passive), stage.fixed(x, 5000, 0), Displacement.WAY);
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(1, 1, 0, 1, 0), Arrays.stream(things).map(thing -> stage.of(thing).size()).toList(),
                            "meetings of each");
                    stage.near(20_000, stage.of(passive).get(0).speed(), 1, "speed of what the wall watches");
                    stage.same(1, stage.of(passive).size(), "meetings of what the wall watches");
                    for (int i : new int[] {0, 1, 3}) {
                        stage.near(20_000, stage.of(things[i]).get(0).speed(), 1, "speed of number " + i);
                        stage.near(-20, stage.of(things[i]).get(0).position().relativeTo(stage.origin).x(), 0.01, "place");
                    }
                    stage.hits.clear();
                    steps[0] = 0;
                    Settings.hold(SpaceConfig.COLLISIONS_PATH_TOLERANCE, 0.0);
                }))
                .thenIdle(3)
                .thenExecuteFor(18, back)
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.at(things[0]).x() < -1000 && stage.at(things[1]).x() < -1000, "they did not go back");
                    stage.none(stage.of(things[0]), "of what is not said to be a way");
                    stage.same(1, stage.of(things[1]).size(), "meetings of what is said to be one");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    private static Pose said(Stage stage, double x, double y, Vec3d velocity) {
        return new Pose(stage.origin.plus(new Vec3d(x, y, 0)), Quat.IDENTITY, velocity, Vec3d.ZERO);
    }

    /** Un lot abandonné rend aussi ce qu'un mod avait dit être un trajet ; et le temps arrêté n'en laisse faire aucun. */
    @GameTest(template = "empty", batch = "collisionUnsaid", timeoutTicks = 200)
    public static void aWayThatIsGivenUpOrTakesNoTimeMeetsNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper, "unsaid");
        Ref wall = stage.region(stage.fixed(0, 0, 0));
        Ref shot = stage.point(-1000, 0, 0);
        Ref ship = stage.ship(stage.fixed(0, -1000, 0), 30);
        // Sa vitesse dit qu'il pourrait revenir, en un tick, d'où on ne l'aura finalement pas posé.
        Ref driven = stage.ship(stage.fixed(0, -1000, 0), 30);
        Vec3d back = new Vec3d(0, -40_000, 0);
        stage.space.vessels().drive(id(driven), said(stage, 0, -1000, back));
        stage.dress(wall, ball(20, 0));
        stage.dress(shot, ball(1, 1, Ref.REGION));
        stage.dress(ship, ball(1, 1, Ref.REGION));
        stage.dress(driven, ball(1, 1, Ref.REGION));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> abandon(stage, () -> {
                    stage.space.vessels().drive(id(driven), said(stage, 0, 1000, back), Displacement.JUMP);
                    stage.space.objects().move(id(shot), stage.fixed(1000, 0, 0), Displacement.WAY);
                    stage.space.vessels().drive(id(ship), Pose.at(stage.origin.plus(new Vec3d(0, 1000, 0))),
                            Displacement.WAY);
                })))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.near(new Vec3d(-1000, 0, 0), stage.at(shot), 1e-9, "where it still is");
                    stage.none(stage.hits, "of a way that was undone");
                    stage.rate(0);
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.space.objects().move(id(shot), stage.fixed(1000, 0, 0),
                        Displacement.WAY)))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "of a way that took no time");
                    stage.space.setTimeRate(1);
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.space.objects().move(id(shot), stage.fixed(-1000, 0, 0),
                        Displacement.WAY)))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.only(shot, wall)))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Un mod conduit un véhicule à travers un mur et le dit ; au même tick, un lot qui le mettait ailleurs est abandonné :
     * le trajet a bien eu lieu.
     */
    @GameTest(template = "empty", batch = "collisionKeptWay", timeoutTicks = 200)
    public static void aWaySurvivesABatchThatIsGivenUp(GameTestHelper helper) {
        Stage stage = new Stage(helper, "kept_way");
        List<Ref> walls = new ArrayList<>();
        List<Ref> ships = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            walls.add(stage.region(stage.fixed(i * 1000, 0, 0)));
            stage.dress(walls.get(i), ball(20, 0));
            ships.add(stage.ship(stage.fixed(i * 1000, -1000, 0), 30));
            stage.dress(ships.get(i), ball(1, 1, Ref.REGION));
        }
        // Le dernier y est posé, et non mené : un trajet abandonné ne lui en invente pas un.
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        stage.space.vessels().drive(id(ships.get(i)), said(stage, i * 1000, 1000, Vec3d.ZERO),
                                i == 3 ? Displacement.JUMP : Displacement.WAY);
                    }
                    abandon(stage, () -> {
                        stage.space.vessels().drive(id(ships.get(0)), said(stage, 0, 5000, Vec3d.ZERO), Displacement.JUMP);
                        stage.space.vessels().drive(id(ships.get(1)), said(stage, 1000, 5000, Vec3d.ZERO), Displacement.WAY);
                        stage.space.vessels().release(id(ships.get(2)), stage.fixed(2000, 5000, 0));
                        stage.space.vessels().drive(id(ships.get(3)), said(stage, 3000, -5000, Vec3d.ZERO),
                                Displacement.WAY);
                    });
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        stage.near(new Vec3d(i * 1000, 1000, 0), stage.at(ships.get(i)), 1e-9, "place of number " + i);
                    }
                    stage.same(List.of(1, 1, 1, 0), ships.stream().map(ship -> stage.of(ship).size()).toList(),
                            "meetings of each");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** L'heure arrêtée, puis repartie, puis reculée : personne n'a rien traversé, et ce qui vole ensuite heurte encore. */
    @GameTest(template = "empty", batch = "collisionBack", timeoutTicks = 300)
    public static void stoppedAndRewoundTimeInventsNothing(GameTestHelper helper) {
        Stage stage = new Stage(helper, "back");
        List<Ref> shots = lanes(stage, 2);
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(start[0]));
                    stage.rate(0);
                    stage.launch(shots.get(0), 100_000, 0, 0);
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "while the time is stopped");
                    stage.space.setTimeRate(1);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.near(start[0] + 979 / 1e5, stage.only(shots.get(0), stage.hits.get(0).other(shots.get(0))).time(),
                            1e-6, "time once it goes again");
                    stage.hits.clear();
                    // Il est au-delà de son mur : mille secondes plus tôt, il était loin en deçà.
                    stage.space.setTime(start[0] - 1000);
                    stage.check(stage.at(shots.get(0)).x() < -1e7, "it did not go back: " + stage.at(shots.get(0)));
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.none(stage.hits, "of a time that goes back");
                    stage.launch(shots.get(1), 100_000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.of(shots.get(1)).size(), "meetings in the past");
                    stage.check(stage.of(shots.get(1)).get(0).time() < start[0] - 990, "time of a meeting in the past");
                    stage.same(1, stage.hits.size(), "meetings in all");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Pendant qu'il demande à un mod de quoi une chose est faite, le moteur ne peut pas la voir changer d'heure. */
    @GameTest(template = "empty", batch = "collisionAsked", timeoutTicks = 200)
    public static void theTimeCannotBeSetWhileTheEngineAsks(GameTestHelper helper) {
        Stage stage = unseen(helper, "asked");
        List<Ref> shots = lanes(stage, 1);
        Ref asked = stage.point(0, -5000, 0);
        List<String> said = new ArrayList<>();
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(start[0]));
                    stage.launch(shots.get(0), 10_000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    ASKED.put(asked, () -> {
                        try {
                            stage.space.setTime(start[0] + 36_000);
                            said.add("done");
                        } catch (IllegalStateException e) {
                            said.add(e.getMessage());
                        }
                    });
                    stage.dress(asked, ball(1, 0));
                }))
                .thenIdle(80)
                .thenExecute(stage.step(() -> {
                    stage.check(!said.isEmpty(), "never asked");
                    stage.check(said.stream().allMatch(one -> one.contains("time")), "what it was told: " + said);
                    stage.check(stage.space.time() < start[0] + 1000, "the time was set");
                    stage.same(1, stage.hits.size(), "meetings that were waiting");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * Une station creuse, d'une seule région : ce qui rebondit dedans y reste, même quand un seul regard couvre plusieurs
     * rebonds.
     */
    @GameTest(template = "empty", batch = "collisionHollow", timeoutTicks = 400)
    public static void whatBouncesInAHollowStationStaysIn(GameTestHelper helper) {
        Stage stage = unseen(helper, "hollow");
        hollow(stage, 0);
        Ref shot = stage.point(0, 0, 0);
        stage.dress(shot, ball(1, 1, Ref.REGION));
        FIRST.put(shot, hit -> CollisionResponse.bounce(1));
        double[] start = new double[1];
        helper.startSequence().thenIdle(5)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.launch(shot, 300, 0, 0);
                }))
                .thenIdle(130)
                .thenExecute(stage.step(() -> Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 1)))
                .thenIdle(70)
                .thenExecute(stage.step(() -> {
                    double passed = stage.space.time() - start[0];
                    stage.check(Math.abs(stage.at(shot).x()) < 100, "it got out: " + stage.at(shot));
                    stage.same(bounces(99, passed * 300), stage.hits.size(), "bounces");
                    for (int i = 0; i < stage.hits.size(); i++) {
                        CollisionEvent hit = stage.hits.get(i);
                        stage.near(start[0] + way(99, i) / 300, hit.time(), 1e-3, "time of bounce " + i);
                        stage.check(!hit.coarse(), "bounce " + i + " is coarse");
                    }
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /**
     * {@return le chemin fait à ce rebond, le premier étant 0, par ce qui part du milieu de deux murs} Il s'arrête à
     * {@link #TOUCH} de chacun : une traversée est plus courte que la place, toujours d'autant. Sans en tenir compte, l'heure
     * attendue s'écarte de deux dix-millionièmes de seconde par rebond à 10 km/s, et un essai tombe quand un serveur
     * chargé en laisse passer cinquante.
     *
     * @param half la place qu'il a de chaque côté, en mètres
     */
    private static double way(double half, int bounce) {
        return (half - TOUCH) * (2 * bounce + 1);
    }

    /** {@return combien de rebonds il a faits après ce chemin} */
    private static int bounces(double half, double way) {
        return (int) Math.floor((way / (half - TOUCH) + 1) / 2);
    }

    /** Une région faite de deux murs, à cent mètres de part et d'autre de là, et qui heurte ces couches. */
    private static Ref hollow(Stage stage, double y, Id... hits) {
        return hollow(stage, y, 100, hits);
    }

    private static Ref hollow(Stage stage, double y, double room, Id... hits) {
        Ref station = stage.region(stage.fixed(0, y, 0));
        SpaceShape.Convex wall = SpaceShapes.box(new Vec3d(1, 50, 50)).parts().get(0).convex();
        stage.dress(station, PhysicalProfile.builder().shape(SpaceShapes.compound(List.of(
                new SpaceShape.Part(new Vec3d(-room - 1, 0, 0), Quat.IDENTITY, wall),
                new SpaceShape.Part(new Vec3d(room + 1, 0, 0), Quat.IDENTITY, wall)))).hits(hits).build());
        return station;
    }

    // Ce qu'une réponse sait faire d'autre

    /** Une vitesse donnée part du choc ; {@code pass} arrête là les règles ; une couche de mod se heurte comme une sorte. */
    @GameTest(template = "empty", batch = "collisionAnswers", timeoutTicks = 200)
    public static void anAnswerTurnsAThingOrLetsItPass(GameTestHelper helper) {
        Stage stage = new Stage(helper, "answers");
        List<Ref> shots = lanes(stage, 2);
        Id shield = new Id(EriniumSpace.ID, "test_shield");
        Ref plain = stage.region(stage.fixed(0, 2000, 0));
        Ref shielded = stage.region(stage.fixed(300, 2000, 0));
        stage.dress(plain, ball(20, 0));
        stage.dress(shielded, PhysicalProfile.builder().shape(SpaceShapes.sphere(20)).layers(shield).build());
        Ref picky = stage.point(-1000, 2000, 0);
        stage.dress(picky, ball(1, 1, shield));
        shots.add(picky);
        List<Ref> asked = new ArrayList<>();
        FIRST.put(shots.get(0), hit -> CollisionResponse.builder().velocity(shots.get(0), new Vec3d(0, 500, 0)).build());
        FIRST.put(shots.get(1), hit -> CollisionResponse.pass());
        shots.forEach(shot -> LAST.put(shot, hit -> {
            asked.add(shot);
            return CollisionResponse.bounce(1);
        }));
        double[] start = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    shots.forEach(shot -> stage.launch(shot, 10_000, 0, 0));
                }))
                .thenIdle(10)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(1, 1, 1), shots.stream().map(shot -> stage.of(shot).size()).toList(), "meetings");
                    double since = stage.space.time() - start[0] - 979 / 1e4;
                    stage.near(new Vec3d(0, 500, 0), stage.velocity(shots.get(0)), 1e-6, "velocity a rule gave");
                    stage.near(new Vec3d(-21, 500 * since, 0), stage.at(shots.get(0)), 0.01, "place, from the meeting on");
                    stage.near(new Vec3d(10_000, 0, 0), stage.velocity(shots.get(1)), 1e-6, "velocity of what passes");
                    stage.only(picky, shielded);
                    stage.near(new Vec3d(-10_000, 0, 0), stage.velocity(picky), 1e-3, "velocity of the one that met a layer");
                    stage.same(List.of(picky), asked, "of which the last rule was asked");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un auditeur qui lève annule, une règle cherche, une autre change l'heure : ce qui reste à dire se dit quand même. */
    @GameTest(template = "empty", batch = "collisionAnything", timeoutTicks = 300)
    public static void rulesAndListenersMayDoAnything(GameTestHelper helper) {
        Stage stage = new Stage(helper, "anything");
        String cause = "this listener is broken on purpose";
        Logs logs = new Logs();
        stage.left.add(logs::close);
        stage.left.add(() -> SpaceServer.get().restartSpatial());
        SpaceServer.get().restartSpatial(() -> 0);
        List<Ref> shots = lanes(stage, 4);
        List<Ref> asked = new ArrayList<>();
        int[] seen = new int[1];
        double[] start = new double[2];
        stage.listen(CollisionEvent.class, hit -> {
            if (hit.involves(shots.get(0))) {
                throw new IllegalStateException(cause);
            }
        });
        shots.forEach(shot -> FIRST.put(shot, hit -> {
            asked.add(shot);
            if (shot.equals(shots.get(1))) {
                seen[0] = stage.spatial.within(hit.position(), 100, ref -> true).size();
            } else if (shot.equals(shots.get(2))) {
                start[1] = start[0] + 36_000;
                stage.space.setTime(start[1]);
            }
            return CollisionResponse.bounce(1);
        }));
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.left.add(() -> stage.space.setTime(start[0]));
                    // Chacun touche un peu après le précédent, dans le même tick.
                    for (int i = 0; i < 4; i++) {
                        stage.launch(shots.get(i), 50_000 - 1000 * i, 0, 0);
                    }
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> {
                    stage.same(List.of(1, 1, 1, 1), shots.stream().map(shot -> stage.of(shot).size()).toList(), "meetings");
                    stage.same(shots.subList(1, 4), asked, "which ones a rule was asked about");
                    stage.same(1, logs.count(cause), "times the listener was logged");
                    stage.near(new Vec3d(50_000, 0, 0), stage.velocity(shots.get(0)), 1e-6, "the one its listener broke");
                    stage.check(seen[0] >= 1, "a rule found nothing around the meeting");
                    for (int i = 1; i < 4; i++) {
                        stage.near(start[0] + 979 / (50_000.0 - 1000 * i), stage.of(shots.get(i)).get(0).time(), 1e-6,
                                "time of number " + i);
                        stage.near(new Vec3d(-50_000 + 1000 * i, 0, 0), stage.velocity(shots.get(i)), 1e-3,
                                "velocity of number " + i);
                    }
                    // Depuis l'heure que la règle a posée, et non depuis dix heures plus tôt.
                    stage.near(-21 - 48_000 * (stage.space.time() - start[1]), stage.at(shots.get(2)).x(), 1,
                            "where the one whose rule set the time is");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un trajet touche un mur : un rebond l'arrête, et le véhicule repart d'où il l'a touché. */
    @GameTest(template = "empty", batch = "collisionTripBounce", timeoutTicks = 300)
    public static void aBounceEndsATrip(GameTestHelper helper) {
        Stage stage = new Stage(helper, "trip_bounce");
        stage.body("goal", 100, 0);
        Ref wall = stage.point(-50_000, 0, 0);
        Ref ship = stage.ship(stage.fixed(-100_000, 0, 0), 30);
        stage.dress(wall, ball(2000, 1e30));
        stage.dress(ship, ball(5, 10, Ref.OBJECT));
        FIRST.put(ship, hit -> CollisionResponse.bounce(0.5));
        double[] away = new double[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.rate(10);
                    stage.space.vessels().travel(id(ship),
                            Destination.orbit(new Id(EriniumSpace.ID, stage.system.path() + "_goal")));
                }))
                .thenIdle(50)
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(ship, wall);
                    VesselState state = stage.space.vessels().get(id(ship)).orElseThrow().state();
                    stage.check(state instanceof VesselState.Free, "its trip goes on: " + state);
                    double leaving = stage.velocity(ship).dot(stage.normal(hit, ship));
                    double coming = -hit.relativeVelocity().dot(hit.normal());
                    stage.near(coming / 2, leaving, coming * 1e-3, "speed at which it leaves");
                    away[0] = stage.pose(ship).position().distanceTo(stage.pose(wall).position());
                    stage.check(away[0] > 2005, "it is in the wall: " + away[0]);
                }))
                .thenIdle(20)
                .thenExecute(stage.step(() -> {
                    double now = stage.pose(ship).position().distanceTo(stage.pose(wall).position());
                    stage.check(now > away[0] + 100, "it does not go away: " + now + " after " + away[0]);
                    stage.same(1, stage.hits.size(), "meetings");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un astre que sa loi fait tourner emporte ce qu'il touche de côté : cela compte dans la vitesse, pas dans le rebond. */
    @GameTest(template = "empty", batch = "collisionSpin", timeoutTicks = 200)
    public static void aSpinningSurfaceCountsInTheSpeed(GameTestHelper helper) {
        Stage stage = new Stage(helper, "spin");
        Ref top = stage.body("top", 1000, 0, new Motion(SPINNING, "{}"));
        List<Ref> shots = List.of(stage.point(3000, 0, 0), stage.point(0, 0, 3000), stage.point(0, 3000, 0));
        shots.forEach(shot -> {
            stage.dress(shot, ball(1, 1, Ref.BODY));
            FIRST.put(shot, hit -> CollisionResponse.bounce(1));
        });
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> shots.forEach(shot -> {
                    Vec3d in = stage.at(shot).scale(-20_000 / 3000.0);
                    stage.launch(shot, in.x(), in.y(), in.z());
                })))
                .thenIdle(6)
                .thenExecute(stage.step(() -> {
                    double turning = 1000 * TURNING;
                    // Au pôle, rien ne tourne ; à l'équateur, tout le tour en dix secondes.
                    List<Double> speeds = shots.stream().map(shot -> stage.only(shot, top).speed()).sorted().toList();
                    stage.near(20_000, speeds.get(0), 0.1, "speed at a pole");
                    stage.near(Math.hypot(20_000, turning), speeds.get(1), 0.1, "speed at the equator");
                    stage.near(Math.hypot(20_000, turning), speeds.get(2), 0.1, "speed elsewhere at the equator");
                    shots.forEach(shot -> {
                        Vec3d out = stage.normal(stage.only(shot, top), shot);
                        stage.near(out.scale(20_000), stage.velocity(shot), 1, "velocity after it");
                    });
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un guetteur qui voit à mille kilomètres ne fait pas chercher si loin ce qui vient de changer de route ; il le voit. */
    @GameTest(template = "empty", batch = "collisionWide", timeoutTicks = 200)
    public static void aWideWatchDoesNotWidenEveryLook(GameTestHelper helper) {
        Stage stage = new Stage(helper, "wide");
        Id target = new Id(EriniumSpace.ID, "test_target");
        Ref guard = stage.point(0, 1_000_150, 0);
        stage.spatial.watch(guard, 1e6, Set.of(target));
        for (int i = 0; i < 300; i++) {
            stage.point(i * 100, 300_000, 0);
        }
        Ref wall = stage.region(stage.fixed(0, 0, 0));
        stage.dress(wall, ball(20, 0));
        Ref shot = stage.point(600, 0, 0);
        stage.dress(shot, PhysicalProfile.builder().shape(SpaceShapes.sphere(1)).mass(1).hits(Ref.REGION).layers(target)
                .build());
        FIRST.put(shot, hit -> CollisionResponse.builder().velocity(shot, new Vec3d(0, 10_000, 0)).build());
        double[] start = new double[1];
        Map<Integer, Long> found = new HashMap<>();
        Runnable count = stage.step(() -> found.put(stage.tick(), counts()[6]));
        helper.startSequence()
                .thenExecuteFor(10, count)
                .thenExecute(stage.step(() -> {
                    start[0] = stage.space.time();
                    stage.launch(shot, -10_000, 0, 0);
                }))
                .thenExecuteFor(10, count)
                .thenExecute(stage.step(() -> {
                    stage.near(start[0] + 579 / 1e4, stage.only(shot, wall).time(), 1e-6, "time");
                    int met = stage.ticks.get(0);
                    long usual = found.get(met) - found.get(met - 1);
                    long then = found.get(met + 1) - found.get(met);
                    stage.check(usual >= 300, "the guard does not see them: " + usual);
                    stage.check(then - usual < 50, then + " things found in the tick it turned, " + usual + " before");
                    stage.same(1, stage.nears.size(), "approaches");
                    stage.near(start[0] + 579 / 1e4 + 149 / 1e4, stage.nears.get(0).time(), 1e-5, "time it is seen coming");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Un regard à zéro mètre : une fois au contact, un rien ne fait pas aller et venir. */
    @GameTest(template = "empty", batch = "collisionZero", timeoutTicks = 200)
    public static void aWatchAtNoDistanceDoesNotFlicker(GameTestHelper helper) {
        Stage stage = new Stage(helper, "zero");
        Ref base = stage.point(0, 0, 0);
        Ref probe = stage.point(20, 0, 0);
        stage.dress(base, ball(10, 0));
        stage.dress(probe, ball(1, 0));
        stage.spatial.watch(base, 0, Set.of(Ref.OBJECT));
        List<List<Boolean>> seen = new ArrayList<>();
        var sequence = helper.startSequence().thenIdle(3);
        for (double x : new double[] {11, 11.004, 11, 11.004, 11.02}) {
            sequence.thenExecute(stage.step(() -> stage.space.objects().move(id(probe), stage.fixed(x, 0, 0))))
                    .thenIdle(3)
                    .thenExecute(stage.step(() -> seen.add(stage.nears.stream().map(ProximityEvent::entering).toList())));
        }
        sequence.thenExecute(stage.step(() -> stage.same(List.of(List.of(true), List.of(true), List.of(true),
                List.of(true), List.of(true, false)), seen, "in and out"))).thenExecute(stage::close).thenSucceed();
    }

    /**
     * À cent mille milliards de mètres de l'origine, une place ne s'écrit qu'à un centimètre et demi près : deux choses qui
     * avancent côte à côte et se touchent ne se heurtent pas à chaque arrondi.
     */
    @GameTest(template = "empty", batch = "collisionFar", timeoutTicks = 200)
    public static void farFromTheOriginATouchIsOneMeeting(GameTestHelper helper) {
        Stage stage = new Stage(helper, "far");
        Vec3d speed = new Vec3d(12_345.678, 0, 0);
        double since = stage.space.time();
        Ref one = stage.object(new Anchor(Ref.system(stage.system), Motion.linear(new Vec3d(1e14, 0, 0), speed,
                since - 0.37)));
        Ref other = stage.object(new Anchor(Ref.system(stage.system),
                Motion.linear(new Vec3d(1e14 + 20 + 0.37 * speed.x(), 0, 0), speed, since)));
        stage.dress(one, ball(10, 0, Ref.OBJECT));
        stage.dress(other, ball(10, 0));
        stage.spatial.watch(one, 0, Set.of(Ref.OBJECT));
        helper.startSequence().thenIdle(80)
                .thenExecute(stage.step(() -> {
                    stage.check(stage.hits.size() <= 1, stage.hits.size() + " meetings");
                    stage.same(List.of(true), stage.nears.stream().map(ProximityEvent::entering).toList(), "in and out");
                    // Séparées pour de bon, puis revenues : c'en est un autre.
                    stage.hits.clear();
                    stage.launch(other, speed.x() + 1000, 0, 0);
                }))
                .thenIdle(5)
                .thenExecute(stage.step(() -> stage.launch(other, speed.x() - 2000, 0, 0)))
                .thenIdle(10)
                .thenExecute(stage.step(() -> stage.near(2000, stage.only(one, other).speed(), 1, "speed when it is back")))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Fermé dans un lot abandonné, un regard ne l'est pas ; ouvert dans ce lot, il ne l'a jamais été. */
    @GameTest(template = "empty", batch = "collisionReopened", timeoutTicks = 200)
    public static void anAbandonedBatchReopensAWatch(GameTestHelper helper) {
        Stage stage = new Stage(helper, "reopened");
        Ref base = stage.point(0, 0, 0);
        Ref probe = stage.point(1000, 0, 0);
        ProximityWatch watch = stage.spatial.watch(base, 100, Set.of(Ref.OBJECT));
        ProximityWatch[] lost = new ProximityWatch[1];
        helper.startSequence().thenIdle(3)
                .thenExecute(stage.step(() -> {
                    abandon(stage, () -> {
                        lost[0] = stage.spatial.watch(base, 100, Set.of(Ref.OBJECT));
                        lost[0].close();
                        watch.close();
                        stage.check(!watch.isOpen(), "still open");
                    });
                    stage.check(watch.isOpen(), "closed by a batch that was given up");
                    stage.check(!lost[0].isOpen(), "opened by a batch that was given up");
                    stage.space.objects().move(id(probe), stage.fixed(50, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.same(1, stage.nears.size(), "approaches");
                    stage.check(stage.nears.get(0).watch().orElseThrow() == watch, "another watch");
                    // Retirée avec sa chose dans un lot abandonné, elle revient avec elle.
                    abandon(stage, () -> stage.space.objects().remove(id(base)));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> {
                    stage.check(watch.isOpen(), "closed with a thing that is still there");
                    stage.space.objects().move(id(probe), stage.fixed(1000, 0, 0));
                }))
                .thenIdle(3)
                .thenExecute(stage.step(() -> stage.same(List.of(true, false), stage.nears.stream()
                        .map(ProximityEvent::entering).toList(), "in and out")))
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

        /** Un mur de quarante mètres de côté et de deux d'épaisseur, qui heurte ces couches. */
        Ref wall(double east, double north, Id... hits) {
            Ref wall = region(new Anchor(Ref.body(HOME), Motion.fixed(east, altitude, north)));
            dress(wall, PhysicalProfile.builder().shape(SpaceShapes.box(new Vec3d(1, 20, 20))).hits(hits).build());
            return wall;
        }

        /** La somme des impulsions que son corps a reçues. */
        Vec3d pushes(Ref craft) {
            return drone(craft).impulses.stream().reduce(Vec3d.ZERO, Vec3d::plus);
        }

        List<Boolean> late(Ref craft) {
            return of(craft).stream().map(CollisionEvent::late).toList();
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
        Runnable lead = () -> air.check(air.spatial.setVelocity(striker,
                air.pose(Ref.body(HOME)).velocity().plus(new Vec3d(20, 0, 0))), "no velocity in flight");
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(striker, target)))
                .thenExecute(air.step(() -> air.witness(striker)))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.check(SpaceServer.get().collidePhysically(striker, target), "not in the hands of AxionEngine");
                    air.move(target, 0);
                    lead.run();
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
                    air.check(!hit.late(), "its velocity was given before");
                    // Le rebond est celui d'AxionEngine : la réponse n'en ajoute pas un.
                    kept[0] = air.body(target).velocity().x();
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.near(kept[0], air.body(target).velocity().x(), 0.5, "velocity after the answer");
                    air.same(1, air.hits.size(), "meetings");
                    air.move(target, 0);
                }))
                .thenWaitUntil(air.until(() -> {
                    // Un mod le mène en redisant sa vitesse à chaque tick : il l'a donnée depuis le choc, qui s'apprend après.
                    lead.run();
                    helper.assertTrue(air.hits.size() > 1, "not told of a second blow yet");
                }))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.same(2, air.hits.size(), "meetings after a second blow");
                    air.check(air.hits.get(1).late(), "it was given a velocity since");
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

    /**
     * Contre deux murs qui se touchent, un engin reçoit une impulsion et une seule. Il a volé jusqu'à maintenant : le mur
     * juste derrière, il l'a touché aussi, et cela se dit, sans qu'on lui réponde. De même si la réponse, ou celui qui
     * l'apprend, lui donne une vitesse.
     */
    @GameTest(template = "empty", batch = "collisionTwice", timeoutTicks = 800)
    public static void aCraftAgainstTwoThingsIsPushedOnce(GameTestHelper helper) {
        Air air = new Air(helper, "twice", 5);
        Ref[] crafts = new Ref[3];
        Vec3d[] wanted = new Vec3d[1];
        for (int i = 0; i < 3; i++) {
            crafts[i] = air.craft(TestDrone.TYPE, i * 3000);
            air.dress(crafts[i], ball(10, 2000, Ref.REGION));
            air.wall(i * 3000 + 60, 20);
            air.wall(i * 3000 + 60, -20);
            air.wall(i * 3000 + 60.3, 0);
        }
        FIRST.put(crafts[0], hit -> CollisionResponse.bounce(1));
        FIRST.put(crafts[1], hit -> CollisionResponse.builder().velocity(crafts[1], wanted[0]).build());
        FIRST.put(crafts[2], hit -> CollisionResponse.bounce(1));
        air.listen(CollisionEvent.class, hit -> {
            if (hit.involves(crafts[2]) && air.of(crafts[2]).size() == 1) {
                air.check(air.spatial.setVelocity(crafts[2], wanted[0]), "no velocity in flight");
            }
        });
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(crafts)))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    wanted[0] = air.pose(Ref.body(HOME)).velocity().plus(new Vec3d(-50, 0, 0));
                    List.of(crafts).forEach(craft -> air.move(craft, 200));
                }))
                .thenExecuteFor(12, air.step(() -> List.of(crafts).forEach(craft -> air.drone(craft).step())))
                .thenIdle(3)
                .thenExecute(air.step(() -> {
                    air.near(new Vec3d(-2 * 200 * 2000, 0, 0), air.pushes(crafts[0]), 8000, "impulses in all");
                    air.near(Vec3d.ZERO, air.pushes(crafts[1]), 0, "impulses of the one its answer turns");
                    air.near(Vec3d.ZERO, air.pushes(crafts[2]), 0, "impulses of the one a listener turns");
                    for (int i = 1; i < 3; i++) {
                        air.near(new Vec3d(-50, 0, 0), air.drone(crafts[i]).velocity, 1, "velocity of number " + i);
                    }
                    air.same(List.of(List.of(false, false, true), List.of(false, false, true), List.of(false, true, true)),
                            List.of(crafts).stream().map(air::late).toList(), "told, and said to be late");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /**
     * Deux murs qui regardent chacun à son tour, et un engin qui les heurte au même instant : les deux chocs se disent, à
     * des ticks différents, et un seul le repousse.
     */
    @GameTest(template = "empty", batch = "collisionTurns", timeoutTicks = 800)
    public static void aCraftToldOfTwoMeetingsApartIsPushedOnce(GameTestHelper helper) {
        Air air = new Air(helper, "turns", 9);
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 20);
        Ref craft = air.craft(TestDrone.TYPE, 0);
        air.dress(craft, ball(10, 2000));
        FIRST.put(craft, hit -> CollisionResponse.bounce(1));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(craft)))
                .thenExecute(air.step(() -> air.wall(60, 20, Ref.VESSEL)))
                .thenIdle(10)
                .thenExecute(air.step(() -> air.wall(60, -20, Ref.VESSEL)))
                .thenIdle(2)
                .thenExecute(air.step(() -> air.move(craft, 200)))
                .thenExecuteFor(12, air.step(() -> air.drone(craft).step()))
                .thenIdle(30)
                .thenExecute(air.step(() -> {
                    air.same(2, air.of(craft).size(), "meetings");
                    air.near(air.hits.get(0).time(), air.hits.get(1).time(), 1e-6, "their moments");
                    air.check(air.ticks.get(1) - air.ticks.get(0) >= 5, "told almost together: " + air.ticks);
                    air.near(new Vec3d(-2 * 200 * 2000, 0, 0), air.pushes(craft), 8000, "impulses in all");
                    air.same(List.of(false, true), air.late(craft), "said to be late");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /**
     * Un engin est repoussé, et une caisse accrochée à lui a touché un autre mur juste après : ce qui la porte a changé
     * de vitesse, elle reste accrochée.
     */
    @GameTest(template = "empty", batch = "collisionCargo", timeoutTicks = 800)
    public static void whatAPushedCraftCarriesIsLateToo(GameTestHelper helper) {
        Air air = new Air(helper, "cargo", 12);
        Ref craft = air.craft(TestDrone.TYPE, 0);
        air.dress(craft, ball(10, 2000, Ref.REGION));
        Ref cargo = air.object(new Anchor(craft, Motion.fixed(0, 0, 100)));
        air.dress(cargo, ball(1, 1, Ref.REGION));
        air.wall(60, 0);
        air.wall(51.3, 100);
        FIRST.put(craft, hit -> CollisionResponse.bounce(1));
        FIRST.put(cargo, hit -> CollisionResponse.bounce(1));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(craft)))
                .thenIdle(5)
                .thenExecute(air.step(() -> air.move(craft, 200)))
                .thenExecuteFor(12, air.step(() -> air.drone(craft).step()))
                .thenIdle(3)
                .thenExecute(air.step(() -> {
                    air.same(List.of(false), air.late(craft), "meetings of the craft, and if late");
                    air.near(new Vec3d(-2 * 200 * 2000, 0, 0), air.pushes(craft), 8000, "impulses in all");
                    air.same(List.of(true), air.late(cargo), "meetings of what it carries, and if late");
                    air.same(craft, air.space.objects().get(id(cargo)).orElseThrow().anchor().around(), "what holds it");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /** Un mod donne sa vitesse à un engin après son choc et avant qu'on l'apprenne, fût-ce la même : il la garde. */
    @GameTest(template = "empty", batch = "collisionGiven", timeoutTicks = 800)
    public static void aCraftGivenAVelocitySinceKeepsIt(GameTestHelper helper) {
        Air air = new Air(helper, "given", 10);
        Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 20);
        double[] wanted = {-30, 200};
        Ref[] crafts = new Ref[2];
        for (int i = 0; i < 2; i++) {
            crafts[i] = air.craft(TestDrone.TYPE, i * 3000);
            air.dress(crafts[i], ball(10, 2000));
            FIRST.put(crafts[i], hit -> CollisionResponse.bounce(1));
        }
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(crafts)))
                .thenExecute(air.step(() -> {
                    air.wall(60, 0, Ref.VESSEL);
                    air.wall(3060, 0, Ref.VESSEL);
                }))
                .thenIdle(2)
                .thenExecute(air.step(() -> List.of(crafts).forEach(craft -> air.move(craft, 200))))
                .thenExecuteFor(10, air.step(() -> List.of(crafts).forEach(craft -> air.drone(craft).step())))
                .thenExecute(air.step(() -> {
                    air.none(air.hits, "seen too early");
                    Vec3d carried = air.pose(Ref.body(HOME)).velocity();
                    for (int i = 0; i < 2; i++) {
                        air.check(air.spatial.setVelocity(crafts[i], carried.plus(new Vec3d(wanted[i], 0, 0))),
                                "no velocity in flight");
                    }
                }))
                .thenIdle(30)
                .thenExecute(air.step(() -> {
                    for (int i = 0; i < 2; i++) {
                        air.same(List.of(true), air.late(crafts[i]), "meetings of number " + i + ", and if late");
                        air.near(Vec3d.ZERO, air.pushes(crafts[i]), 0, "impulses of number " + i);
                        air.near(new Vec3d(wanted[i], 0, 0), air.drone(crafts[i]).velocity, 1e-3,
                                "velocity of number " + i);
                    }
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /** Posé de l'autre côté d'un mur, un engin en vol ne l'a pas traversé ; y revenir en volant, si. */
    @GameTest(template = "empty", batch = "collisionPlaced", timeoutTicks = 800)
    public static void aFlyingCraftPutElsewhereMeetsNothing(GameTestHelper helper) {
        Air air = new Air(helper, "placed", 8);
        Ref craft = air.craft(TestDrone.TYPE, 0);
        Ref buoy = air.object(new Anchor(Ref.body(HOME), Motion.fixed(60, air.altitude, 0)));
        air.dress(craft, ball(10, 2000, Ref.OBJECT));
        air.dress(buoy, ball(10, 0));
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(craft)))
                .thenIdle(5)
                .thenExecute(air.step(() -> {
                    air.move(craft, 200);
                    air.place(craft, 120);
                }))
                .thenIdle(3)
                .thenExecute(air.step(() -> {
                    air.near(120, air.east(craft), 30, "where it was put");
                    air.none(air.hits, "of a craft put there");
                }))
                .thenWaitUntil(air.until(() -> air.ready(craft)))
                .thenIdle(5)
                .thenExecute(air.step(() -> air.move(craft, -200)))
                .thenExecuteFor(12, air.step(() -> air.drone(craft).step()))
                .thenIdle(3)
                .thenExecute(air.step(() -> air.near(200, air.only(craft, buoy).speed(), 1, "speed on its way back")))
                .thenExecute(air::close).thenSucceed();
    }

    /** Personne ne le voit, et un mod le conduit à chaque tick : il suit toujours sa route, et chasse ce qu'il touche. */
    @GameTest(template = "empty", batch = "collisionPushed", timeoutTicks = 400)
    public static void aDrivenCraftPushesWhatItMeets(GameTestHelper helper) {
        Stage stage = unseen(helper, "pushed");
        Ref craft = stage.ship(stage.fixed(-1000, 0, 0), 30);
        Ref rock = stage.point(0, 0, 0);
        stage.dress(craft, ball(5, 10, Ref.OBJECT));
        stage.dress(rock, ball(5, 10));
        FIRST.put(rock, hit -> CollisionResponse.bounce(1));
        int[] steps = new int[1];
        helper.startSequence().thenIdle(3)
                .thenExecuteFor(80, stage.step(() -> stage.space.vessels().drive(id(craft),
                        said(stage, -1000 + 200 * steps[0]++, 0, new Vec3d(4000, 0, 0)))))
                .thenExecute(stage.step(() -> {
                    CollisionEvent hit = stage.only(craft, rock);
                    stage.near(4000, hit.speed(), 1, "speed");
                    stage.check(!hit.late(), "it never left its way");
                    stage.near(new Vec3d(8000, 0, 0), stage.velocity(rock), 1, "velocity of what it met");
                }))
                .thenExecute(stage::close).thenSucceed();
    }

    /** Garé, conduit par un mod ou sans engin chargé : rien ne le fera reculer, il renvoie donc tout. */
    @GameTest(template = "empty", batch = "collisionStill", timeoutTicks = 200)
    public static void whatWillNotMoveIsAWall(GameTestHelper helper) {
        Air air = new Air(helper, "still", 7);
        Ref dock = air.body("dock", 10, 0);
        Ref parked = air.ship(air.fixed(0, 0, 0), 30);
        air.space.vessels().park(id(parked), Destination.orbit(Id.parse(dock.key())));
        Ref driven = air.ship(air.fixed(0, 5000, 0), 30);
        air.space.vessels().drive(id(driven), Pose.at(air.origin.plus(new Vec3d(0, 5000, 0))));
        Ref empty = air.craft(TestDeclarations.NO_CRAFT, 0);
        Ref free = air.ship(air.fixed(0, 9000, 0), 30);
        List<Ref> targets = List.of(parked, driven, empty, free);
        List<Ref> shots = new ArrayList<>();
        for (Ref target : targets) {
            air.dress(target, ball(5, 1));
            Ref shot = air.object(target == empty
                    ? new Anchor(Ref.body(HOME), Motion.fixed(-1000, air.altitude, 0))
                    : new Anchor(Ref.system(air.system), Motion.fixed(air.at(target).x() - 1000, air.at(target).y(),
                            air.at(target).z())));
            air.dress(shot, ball(1, 1, Ref.VESSEL));
            FIRST.put(shot, hit -> CollisionResponse.bounce(1));
            shots.add(shot);
        }
        Vec3d[] carried = new Vec3d[4];
        helper.startSequence().thenIdle(3)
                .thenExecute(air.step(() -> {
                    // Garé, il tourne autour de son quai : visé d'où il était il y a trois ticks, il serait touché de côté.
                    Vec3d now = air.at(parked);
                    air.space.objects().move(id(shots.get(0)), air.fixed(now.x() - 1000, now.y(), now.z()));
                    for (int i = 0; i < 4; i++) {
                        carried[i] = air.velocity(targets.get(i));
                        Vec3d to = carried[i].plus(new Vec3d(20_000, 0, 0));
                        air.launch(shots.get(i), to.x(), to.y(), to.z());
                    }
                }))
                .thenIdle(6)
                .thenExecute(air.step(() -> {
                    for (int i = 0; i < 4; i++) {
                        CollisionEvent hit = air.only(shots.get(i), targets.get(i));
                        air.near(0.5 * 0.5 * 4e8, hit.energy().orElseThrow(), 1e6, "energy, both masses said, of " + i);
                        air.near(new Vec3d(i == 3 ? 0 : -20_000, 0, 0), air.velocity(shots.get(i)).minus(carried[i]), 100,
                                "velocity after meeting number " + i);
                    }
                    air.near(new Vec3d(20_000, 0, 0), air.velocity(free), 1, "velocity of the one that can move");
                }))
                .thenExecute(air::close).thenSucceed();
    }

    /** Un contact d'AxionEngine et l'heure qui saute dans le même tick : il se dit, une fois, à l'heure où il a eu lieu. */
    @GameTest(template = "empty", batch = "collisionTouched", timeoutTicks = 1200)
    public static void aContactBeforeATimeJumpIsStillTold(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Air air = new Air(helper, "touched", 6);
        Ref striker = air.craft(TestDeclarations.CRATE, 0);
        Ref target = air.craft(TestDeclarations.CRATE, 12);
        air.dress(striker, ball(2, 0, Ref.VESSEL));
        air.dress(target, ball(2, 0, Ref.VESSEL));
        double[] before = new double[1];
        helper.startSequence()
                .thenWaitUntil(air.until(() -> air.ready(striker, target)))
                .thenExecute(air.step(() -> air.witness(striker)))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    air.move(target, 0);
                    air.move(striker, 20);
                }))
                .thenWaitUntil(air.until(() -> helper.assertTrue(air.body(target).velocity().x() > 3, "not hit yet")))
                .thenExecute(air.step(() -> {
                    air.none(air.hits, "told before the end of the tick");
                    before[0] = air.space.time();
                    air.left.add(() -> air.space.setTime(before[0]));
                    air.space.setTime(before[0] - 1000);
                }))
                .thenIdle(20)
                .thenExecute(air.step(() -> {
                    CollisionEvent hit = air.only(striker, target);
                    air.same(CollisionEvent.Source.AXION, hit.source(), "source");
                    air.near(before[0], hit.time(), 2 * TICK, "time");
                }))
                .thenExecute(air::close).thenSucceed();
    }
}
