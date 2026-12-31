package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.spatial.Hit;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.spatial.SpatialQuery;
import fr.eriniumgroup.space.api.spatial.SpatialService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.ForwardingPilotableBody;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.registration.Registry;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.SpatialIndexFactory;
import fr.eriniumgroup.space.core.spatialindex.FrameIndex;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.server.Registrations;
import fr.eriniumgroup.space.server.SpaceServer;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Chercher dans l'espace par la seule API des mods. Chaque essai a son système à lui, où rien d'autre ne se trouve, et le
 * retire à sa fin.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SpatialGameTests {
    /** Un objet dont les données disent le rayon et la forme. */
    private static final Id SHAPED = new Id(EriniumSpace.ID, "test_shaped");
    /** Un véhicule dont le corps, venu d'un mod, dit lui-même où il est. */
    private static final Id WANDERING = new Id(EriniumSpace.ID, "test_wandering");
    /** Une loi de mod dont la place change quand l'essai le veut, et qui ne dit sa vitesse que s'il le veut. */
    private static final Id JUMPING = new Id(EriniumSpace.ID, "test_jumping");
    /** Une loi de mod qui tourne sa chose avec le repère, à cent mètres de lui. */
    private static final Id BOLTED = new Id(EriniumSpace.ID, "test_bolted");
    private static final Vec3d ARM = new Vec3d(100, 0, 0);
    /** Une destination de mod : à cinquante mètres d'un véhicule, que dit sa clé. */
    private static final Id BERTH = new Id(EriniumSpace.ID, "test_berth");
    /** Une loi et une destination de mod qui lèvent tant que l'essai le veut. */
    private static final Id TRIP = new Id(EriniumSpace.ID, "test_trip");
    private static boolean tripping;
    /** Une forme de zone d'un mod : une boule de trente mètres, qui ne sait pas toujours dire son rayon. */
    private static final Id CLOUD = new Id(EriniumSpace.ID, "test_cloud");
    private static final Id BRITTLE = new Id(EriniumSpace.ID, "test_brittle_index");
    private static final Id FIRST_RULE = new Id(EriniumSpace.ID, "test_first_profile");
    private static final Id LAST_RULE = new Id(EriniumSpace.ID, "test_last_profile");
    /** Une règle qui ne sait dire ni sa place ni son nom quand l'essai le veut. */
    private static final Id FAILING_RULE = new Id(EriniumSpace.ID, "test_failing_profile");
    /** Ce qu'attend le moteur avant de reposer à un mod une question qui a échoué, en millisecondes. */
    private static final long MINUTE = 60_000;
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id CELLS = new Id(EriniumSpace.ID, "test");

    /** Ce que les deux règles d'essai font du profil d'une chose. */
    private static final Map<Ref, UnaryOperator<PhysicalProfile>> FIRST = new HashMap<>();
    private static final Map<Ref, UnaryOperator<PhysicalProfile>> LAST = new HashMap<>();
    /** Ce que fait en plus le type d'un objet quand on lui demande son profil. */
    private static final Map<UUID, Consumer<SpaceObject>> ASKED = new HashMap<>();
    private static final Map<UUID, SpacePos> WHERE = new HashMap<>();
    /** Comment ce même corps est tourné. */
    private static final Map<UUID, Quat> FACING = new HashMap<>();
    private static double jump;
    /** Combien de fois cette loi doit encore lever. */
    private static int stumbles;
    /** Vrai quand les objets et les zones d'essai ne savent plus dire leur taille. */
    private static boolean unsized;
    private static Quat turn = Quat.IDENTITY;
    private static double speed = Double.POSITIVE_INFINITY;
    /** Combien de fois cette loi a été calculée. */
    private static int jumps;
    /** Ce qui ne marche pas dans l'index et dans la règle d'essai ; vide : tout marche. */
    private static String brittle = "";
    private static String failing = "";
    /** Où dit être l'engin dont l'habillage donne lui-même la place. */
    private static SpacePos astray;

    private SpatialGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.objectType(new SpaceObjectType() {
            @Override
            public Id id() {
                return SHAPED;
            }

            @Override
            public double radius(SpaceObject object) {
                if (unsized || object.data().contains("Unsized")) {
                    throw new IllegalStateException("this size is broken on purpose");
                }
                return object.data().getDouble("Radius");
            }

            @Override
            public PhysicalProfile physics(SpaceObject object) {
                ASKED.getOrDefault(object.id(), same -> {
                }).accept(object);
                CompoundTag data = object.data();
                return !data.contains("X") ? PhysicalProfile.NONE : PhysicalProfile.builder().shape(SpaceShapes.box(
                        new Vec3d(data.getDouble("X"), data.getDouble("Y"), data.getDouble("Z")))).mass(500).build();
            }
        });
        event.vesselType(new VesselType() {
            @Override
            public Id id() {
                return WANDERING;
            }
        });
        event.vesselBodyProvider(wandering());
        event.motionType(new MotionType() {
            @Override
            public Id id() {
                return JUMPING;
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                return context -> {
                    jumps++;
                    if (stumbles > 0) {
                        stumbles--;
                        throw new IllegalStateException("this law is broken on purpose");
                    }
                    return context.poseOf(anchor.around()).map(around -> new Pose(around.position()
                            .plus(new Vec3d(jump, 0, 0)), turn, Vec3d.ZERO, Vec3d.ZERO)).orElse(null);
                };
            }

            @Override
            public double maxSpeed(Motion motion) {
                return speed;
            }
        });
        event.motionType(new MotionType() {
            @Override
            public Id id() {
                return BOLTED;
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                return context -> context.poseOf(anchor.around()).map(around -> new Pose(around.position()
                        .plus(around.orientation().rotate(ARM)), around.orientation(), Vec3d.ZERO, Vec3d.ZERO))
                        .orElse(null);
            }

            @Override
            public double maxSpeed(Motion motion) {
                return 0;
            }

            @Override
            public DistanceRange distance(Motion motion) {
                return motion.params().contains("told") ? new DistanceRange(ARM.length(), ARM.length())
                        : DistanceRange.ANY;
            }
        });
        event.destinationType(new DestinationType() {
            @Override
            public Id id() {
                return BERTH;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                return Optional.of(new Anchor(Ref.vessel(UUID.fromString(key)), Motion.fixed(50, 0, 0)));
            }

            @Override
            public Label name(String key) {
                return Label.literal(key);
            }
        });
        event.motionType(new MotionType() {
            @Override
            public Id id() {
                return TRIP;
            }

            @Override
            public Function<MotionContext, Pose> read(Anchor anchor) {
                return context -> {
                    if (tripping) {
                        throw new IllegalStateException("this led law is broken on purpose");
                    }
                    return context.poseOf(anchor.around()).orElse(null);
                };
            }
        });
        event.destinationType(new DestinationType() {
            @Override
            public Id id() {
                return TRIP;
            }

            @Override
            public Optional<Anchor> anchor(String key, MotionContext context) {
                if (tripping) {
                    throw new IllegalStateException("this berth is broken on purpose");
                }
                return Optional.of(new Anchor(Ref.system(Id.parse(key)), Motion.still()));
            }

            @Override
            public Label name(String key) {
                return Label.literal(key);
            }
        });
        event.zoneShape(new ZoneShape.Factory() {
            @Override
            public Id type() {
                return CLOUD;
            }

            @Override
            public ZoneShape read(String params) {
                return new Cloud();
            }
        });
        event.pilotableBodyDecorator(new Id(EriniumSpace.ID, "test_spatial_decorator"), (vessel, body) ->
                vessel.data().contains("Dressed") ? new ForwardingPilotableBody(body) {
                } : !vessel.data().contains("Astray") ? body : new ForwardingPilotableBody(body) {
                    @Override
                    public Pose pose() {
                        return astray == null ? super.pose() : Pose.at(astray);
                    }
                });
        event.physicalProfile(rule(LAST_RULE, 10, LAST));
        event.physicalProfile(rule(FIRST_RULE, -10, FIRST));
        event.physicalProfile(new PhysicalProfileRule() {
            @Override
            public Id id() {
                check("id");
                return FAILING_RULE;
            }

            @Override
            public int priority() {
                check("priority");
                return 0;
            }

            @Override
            public PhysicalProfile profile(Ref ref, PhysicalProfile current) {
                return current;
            }

            @Override
            public String toString() {
                check("name");
                return "the failing rule";
            }

            private void check(String what) {
                if (failing.equals(what) || !failing.isEmpty() && what.equals("name")) {
                    throw new IllegalStateException("this rule has no " + what + " on purpose");
                }
            }
        });
        event.spatialIndex(new SpatialIndexFactory() {
            @Override
            public Id id() {
                return BRITTLE;
            }

            @Override
            public SpatialIndex create() {
                return new Brittle();
            }
        });
    }

    private record Cloud() implements ZoneShape {
        @Override
        public Id type() {
            return CLOUD;
        }

        @Override
        public String params() {
            return "{}";
        }

        @Override
        public boolean contains(Vec3d offset) {
            return offset.length() <= 30;
        }

        @Override
        public double boundingRadius() {
            if (unsized) {
                throw new IllegalStateException("this size is broken on purpose");
            }
            return 30;
        }
    }

    private static PhysicalProfileRule rule(Id id, int priority, Map<Ref, UnaryOperator<PhysicalProfile>> changes) {
        return new PhysicalProfileRule() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public PhysicalProfile profile(Ref ref, PhysicalProfile current) {
                return changes.getOrDefault(ref, UnaryOperator.identity()).apply(current);
            }
        };
    }

    private static VesselBodyProvider wandering() {
        return new VesselBodyProvider() {
            @Override
            public Id id() {
                return WANDERING;
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                return !vessel.type().equals(WANDERING) ? Optional.empty() : Optional.of(new VesselBody() {
                    @Override
                    public WorldPos location() {
                        return at;
                    }

                    @Override
                    public Pose pose() {
                        SpacePos there = WHERE.get(vessel.id());
                        return there == null ? null : new Pose(there, FACING.getOrDefault(vessel.id(), Quat.IDENTITY),
                                Vec3d.ZERO, Vec3d.ZERO);
                    }

                    @Override
                    public void teleport(Pose pose) {
                    }

                    @Override
                    public void release() {
                        WHERE.remove(vessel.id());
                        FACING.remove(vessel.id());
                    }
                });
            }
        };
    }

    /** L'index du moteur, qui lève quand l'essai le veut. */
    private static final class Brittle implements SpatialIndex {
        private final SpatialIndex real = FrameIndex.FACTORY.create();

        private void check(String what) {
            if (brittle.equals(what)) {
                throw new IllegalStateException("this index is broken on purpose");
            }
        }

        @Override
        public void put(Entry entry) {
            real.put(entry);
        }

        @Override
        public boolean remove(Ref ref) {
            return real.remove(ref);
        }

        @Override
        public void clear() {
            real.clear();
        }

        @Override
        public void near(SpacePos centre, double radius, Frames frames, Consumer<Ref> found) {
            check("search");
            real.near(centre, radius, frames, found);
            if (brittle.equals("nothing")) {
                found.accept(null);
            }
        }

        @Override
        public void along(SpacePos from, Vec3d motion, double radius, Frames frames, Consumer<Ref> found) {
            check("search");
            real.along(from, motion, radius, frames, found);
        }
    }

    /** Un système vide, et ce que l'essai y pose. */
    private static final class Sky implements AutoCloseable {
        final GameTestHelper helper;
        final SpaceService space;
        final SpatialService spatial;
        final Id system;
        final SpacePos origin;
        private final List<Runnable> left = new ArrayList<>();

        Sky(GameTestHelper helper, String name) {
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.spatial = space.spatial();
            this.system = new Id(EriniumSpace.ID, "spatial_" + name);
            this.origin = SpacePos.origin(system);
            space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
            left.add(() -> space.bodies().removeSystem(system));
        }

        Ref star(double radius) {
            return body("star", Body.builder(id("star")).system(system).radius(radius));
        }

        Id id(String name) {
            return new Id(EriniumSpace.ID, system.path() + "_" + name);
        }

        Ref body(String name, Body.Builder body) {
            space.bodies().put(body.build());
            left.add(() -> space.bodies().remove(id(name), RemovalPolicy.REFUSE));
            return Ref.body(id(name));
        }

        SpacePos at(double x, double y, double z) {
            return origin.plus(new Vec3d(x, y, z));
        }

        Anchor fixed(double x, double y, double z) {
            return new Anchor(Ref.system(system), Motion.fixed(x, y, z));
        }

        Ref object(Id type, Anchor at, CompoundTag data) {
            UUID id = space.objects().spawn(type, at, data, Double.POSITIVE_INFINITY).id();
            left.add(() -> space.objects().remove(id));
            return Ref.object(id);
        }

        Ref point(double x, double y, double z) {
            return object(TestDeclarations.PROBE, fixed(x, y, z), new CompoundTag());
        }

        Ref ball(Anchor at, double radius) {
            CompoundTag data = new CompoundTag();
            data.putDouble("Radius", radius);
            return object(SHAPED, at, data);
        }

        Ref box(Anchor at, double x, double y, double z) {
            return object(SHAPED, at, half(x, y, z));
        }

        Ref ship(Destination at) {
            return track(space.vessels().request(TestDeclarations.SHIP).at(at).create());
        }

        Ref track(Vessel ship) {
            left.add(() -> space.vessels().remove(ship.id()));
            return ship.ref();
        }

        /** Un véhicule qu'un corps de mod place où dit {@link #WHERE}. */
        Ref wanderer() {
            BlockPos here = helper.absolutePos(BlockPos.ZERO);
            Ref ship = track(space.vessels().request(WANDERING).landed(HOME, Surface.MAIN, new WorldPos(
                    new Id("minecraft", "overworld"), new Vec3d(here.getX(), 200, here.getZ()), Quat.IDENTITY)).create());
            check(space.vessels().bodyOf(UUID.fromString(ship.key())).isPresent(), "no body in the world");
            return ship;
        }

        Ref region(Anchor at) {
            UUID id = space.regions().request(RegionGameTests.PLAIN).inSpace(CELLS, 1, 1).anchor(at).create().id();
            left.add(() -> space.regions().remove(id));
            return Ref.region(id);
        }

        Ref zone(Anchor at, double radius) {
            UUID id = space.zones().create(ZoneGameTests.COUNTING, at, ZoneShapes.sphere(radius), new CompoundTag()).id();
            left.add(() -> space.zones().remove(id));
            return Ref.zone(id);
        }

        void check(boolean right, String wrong) {
            helper.assertTrue(right, wrong);
        }

        void same(Object expected, Object found, String what) {
            helper.assertTrue(expected.equals(found), what + ": " + found + " instead of " + expected);
        }

        void near(double expected, double found, String what) {
            helper.assertTrue(Math.abs(expected - found) < 1e-3, what + ": " + found + " instead of " + expected);
        }

        /** Dans l'ordre où elle les rend. */
        List<Ref> found(SpatialQuery query) {
            return refs(spatial.find(query));
        }

        List<Ref> within(SpacePos centre, double radius) {
            return List.copyOf(spatial.within(centre, radius, ref -> true));
        }

        @Override
        public void close() {
            FIRST.clear();
            LAST.clear();
            ASKED.clear();
            // Le dernier posé d'abord : rien ne reste accroché à ce qu'on retire.
            for (int i = left.size() - 1; i >= 0; i--) {
                left.get(i).run();
            }
            left.clear();
        }
    }

    private static CompoundTag half(double x, double y, double z) {
        CompoundTag data = new CompoundTag();
        data.putDouble("X", x);
        data.putDouble("Y", y);
        data.putDouble("Z", z);
        return data;
    }

    private static List<Ref> refs(List<Hit> hits) {
        return hits.stream().map(Hit::ref).toList();
    }

    private static UUID id(Ref ref) {
        return UUID.fromString(ref.key());
    }

    private static boolean throwsA(Class<? extends RuntimeException> type, Runnable action) {
        try {
            action.run();
            return false;
        } catch (RuntimeException e) {
            return type.isInstance(e);
        }
    }

    // Trouver

    /** Un astre, un véhicule, un objet, une région et une zone dans la même boule, chacun à la distance de sa surface. */
    @GameTest(template = "empty", batch = "spatial")
    public static void everyKindIsFound(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "kinds")) {
            Ref star = sky.star(100);
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(0, 300, 0)).create());
            Ref zone = sky.zone(new Anchor(star, Motion.fixed(0, 0, 500)), 60);
            Ref region = sky.region(new Anchor(ship, Motion.fixed(0, 250, 0)));
            Ref object = sky.ball(sky.fixed(-700, 0, 0), 40);
            Ref far = sky.point(0, -5000, 0);
            List<Hit> hits = sky.spatial.find(SpatialQuery.sphere(sky.origin, 1000));
            sky.same(List.of(star, ship, zone, region, object), refs(hits), "what is in the ball");
            double[] distances = {0, 300, 440, 550, 660};
            for (int i = 0; i < distances.length; i++) {
                sky.near(distances[i], hits.get(i).distance(), "distance to " + hits.get(i).ref());
                sky.near(0, hits.get(i).position().distanceTo(sky.space.poseOf(hits.get(i).ref()).orElseThrow().position()),
                        "place of " + hits.get(i).ref());
            }
            sky.same(List.of(star, ship, zone, region, object), sky.within(sky.origin, 660), "within, edge included");
            sky.check(!sky.within(sky.origin, 659.9).contains(object), "found before its surface");
            sky.check(sky.within(sky.origin, Double.POSITIVE_INFINITY).contains(far), "lost in the whole system");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aRayStopsAtTheFirstShape(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "ray")) {
            Ref star = sky.star(1000);
            Ref wall = sky.box(sky.fixed(-5000, 0, 0), 10, 400, 400);
            Ref beside = sky.box(sky.fixed(-7000, 500, 0), 10, 400, 400);
            Ref point = sky.point(-8000, 0, 0);
            SpacePos from = sky.at(-10_000, 0, 0);
            Vec3d east = new Vec3d(1e-9, 0, 0);
            Hit first = sky.spatial.raycast(from, east, 1e6, ref -> !ref.equals(point)).orElseThrow();
            sky.same(wall, first.ref(), "the first thing on the way");
            sky.near(4990, first.distance(), "distance to the wall");
            sky.near(0, first.position().distanceTo(sky.at(-5010, 0, 0)), "where it touches");
            Hit behind = sky.spatial.raycast(from, east, Double.POSITIVE_INFINITY,
                    ref -> ref.kind().equals(Ref.BODY)).orElseThrow();
            sky.same(star, behind.ref(), "through what the filter refuses");
            sky.near(9000, behind.distance(), "distance to the star along an endless ray");
            sky.check(sky.spatial.raycast(from, east, 4989, ref -> !ref.equals(point)).isEmpty(), "beyond its reach");
            sky.check(sky.spatial.raycast(from, new Vec3d(-1, 0, 0), 1e9, ref -> true).isEmpty(), "behind its back");
            // Une boule qui avance touche ce que la ligne seule manque.
            List<Hit> thick = sky.spatial.find(SpatialQuery.segment(from, sky.at(-4000, 0, 0), 101));
            sky.same(List.of(point, beside, wall), refs(thick), "along a thick segment");
            sky.near(4990 - 101, thick.get(2).distance(), "a ball touches a wall before its centre");
            sky.same(List.of(point, wall), sky.found(SpatialQuery.segment(from, sky.at(-4000, 0, 0), 99)),
                    "along a thinner one");
            sky.check(throwsA(IllegalArgumentException.class,
                    () -> sky.spatial.raycast(from, Vec3d.ZERO, 10, ref -> true)), "a ray without direction");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void filtersKindsTypesAndLimit(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "filters")) {
            Ref star = sky.star(10);
            Ref ball = sky.ball(sky.fixed(100, 0, 0), 1);
            Ref point = sky.point(200, 0, 0);
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(300, 0, 0)).create());
            Ref last = sky.point(400_000, 0, 0);
            SpatialQuery all = SpatialQuery.sphere(sky.origin, Double.POSITIVE_INFINITY);
            sky.same(List.of(star, ball, point, ship, last), sky.found(all), "everything");
            sky.same(List.of(ball, point, last), sky.found(all.kinds(Set.of(Ref.OBJECT))), "one kind");
            sky.same(List.of(), sky.found(all.kinds(Set.of(Ref.OBJECT)).kinds(Set.of(Ref.BODY))), "two kinds, narrowed");
            sky.same(List.of(point, last), sky.found(all.types(TestDeclarations.PROBE::equals)), "one type");
            sky.same(List.of(ball, point, ship, last), sky.found(all.types(type -> true)), "a body has no type");
            sky.same(List.of(star, point, ship), sky.found(all.except(ball).except(last)), "without two");
            sky.same(List.of(point, ship), sky.found(all.filter(ref -> !ref.equals(star)).filter(ref -> !ref.equals(ball))
                    .limit(2)), "the two nearest of what is left");
            for (int limit = 1; limit <= 6; limit++) {
                sky.same(sky.found(all).subList(0, Math.min(limit, 5)), sky.found(all.limit(limit)), "limit " + limit);
            }
            sky.same(sky.found(all), sky.found(all.limit(2).limit(0)), "zero is no limit");
            List<Ref> asked = new ArrayList<>();
            sky.found(all.filter(asked::add).limit(4));
            sky.same(List.of(star, ball, point, ship), asked, "what the filter was asked");
            sky.same(List.of(point), sky.found(all.filter(ref -> {
                if (!ref.equals(point)) {
                    throw new IllegalStateException("this filter is broken on purpose");
                }
                return true;
            })), "a filter that throws refuses");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aBoxQueryFollowsItsOrientation(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "box")) {
            Ref ahead = sky.point(0, 0, -900);
            Ref aside = sky.point(900, 0, 0);
            Ref edge = sky.ball(sky.fixed(0, 60, 0), 15);
            Vec3d half = new Vec3d(50, 50, 1000);
            Pose straight = Pose.at(sky.origin);
            Pose turned = new Pose(sky.origin, Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2), Vec3d.ZERO, Vec3d.ZERO);
            sky.same(List.of(edge, ahead), sky.found(SpatialQuery.box(straight, half)), "along its axis");
            sky.same(List.of(edge, aside), sky.found(SpatialQuery.box(turned, half)), "after a quarter turn");
            sky.near(45, sky.spatial.find(SpatialQuery.box(straight, half)).get(0).distance(), "from its centre");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void nearestIgnoresTheOneAsked(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "nearest")) {
            Ref mine = sky.point(0, 0, 0);
            Ref big = sky.ball(sky.fixed(5000, 0, 0), 4500);
            sky.point(700, 0, 0);
            Hit nearest = sky.spatial.nearest(sky.origin, Double.POSITIVE_INFINITY, ref -> !ref.equals(mine)).orElseThrow();
            sky.same(big, nearest.ref(), "the nearest surface");
            sky.near(500, nearest.distance(), "its distance");
            sky.same(mine, sky.spatial.nearest(sky.origin, 10, ref -> true).orElseThrow().ref(), "without the filter");
            sky.check(sky.spatial.nearest(sky.origin, 499, ref -> !ref.equals(mine)).isEmpty(), "beyond the limit");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void distanceGoesFromSurfaceToSurface(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "distance"); Sky other = new Sky(helper, "distance_other")) {
            Ref star = sky.star(100);
            Ref ball = sky.ball(sky.fixed(1000, 0, 0), 50);
            Ref box = sky.box(sky.fixed(0, 1000, 0), 30, 20, 10);
            Ref elsewhere = other.point(0, 0, 0);
            sky.near(850, sky.spatial.distance(star, ball).orElseThrow(), "two balls");
            sky.near(880, sky.spatial.distance(star, box).orElseThrow(), "a ball and a box");
            sky.near(880, sky.spatial.distance(box, star).orElseThrow(), "the other way");
            sky.near(0, sky.spatial.distance(box, box).orElseThrow(), "itself");
            sky.check(sky.spatial.distance(star, elsewhere).isEmpty(), "between two systems");
            sky.check(sky.spatial.distance(star, Ref.object(UUID.randomUUID())).isEmpty(), "to nothing");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aBodyOrAHullBlocksALine(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "blocked")) {
            Ref star = sky.star(100);
            Ref wall = sky.box(sky.fixed(0, 1000, 0), 1, 50, 50);
            sky.point(0, 2000, 0);
            SpatialService spatial = sky.spatial;
            sky.check(spatial.blocked(sky.at(-500, 0, 0), sky.at(500, 0, 0), ref -> true), "through the star");
            sky.check(!spatial.blocked(sky.at(-500, 0, 0), sky.at(500, 0, 0), ref -> !ref.equals(star)), "star left out");
            sky.check(!spatial.blocked(sky.at(-500, 100, 0), sky.at(500, 100, 0), ref -> true), "it only grazes");
            sky.check(!spatial.blocked(sky.at(0, 100, 0), sky.at(0, 900, 0), ref -> true), "zenith of the ground");
            sky.check(spatial.blocked(sky.at(-5, 1040, 0), sky.at(5, 1040, 0), wall::equals), "through the wall");
            sky.check(!spatial.blocked(sky.at(-5, 1060, 0), sky.at(5, 1060, 0), ref -> true), "over the wall");
            sky.check(!spatial.blocked(sky.at(-5, 2000, 0), sky.at(5, 2000, 0), ref -> true), "a point hides nothing");
            sky.check(!spatial.blocked(sky.origin, SpacePos.origin(StarSystem.DEFAULT), ref -> true), "two systems");
        }
        helper.succeed();
    }

    // Ce qui bouge

    /** Rien n'est écrit : le temps passe, au rythme de mille secondes par seconde, puis d'un bond. */
    @GameTest(template = "empty", batch = "spatialTime", timeoutTicks = 300)
    public static void anOrbitingThingIsFoundWhereItIsNow(GameTestHelper helper) {
        Sky sky = new Sky(helper, "orbit");
        double rate = sky.space.timeRate();
        Ref star = sky.star(100);
        Ref planet = sky.body("planet", Body.builder(sky.id("planet")).system(sky.system).parent(sky.id("star"))
                .radius(10)
                .motion(Motion.kepler(new OrbitElements(1e7, 0.1, 0.2, 0, 0, 0, 40_000))));
        Ref moon = sky.ball(new Anchor(planet, Motion.kepler(new OrbitElements(1e5, 0.05, 0, 0, 0, 1, 5000))), 5);
        Ref base = sky.point(0, 0, 0);
        SpacePos before = sky.space.poseOf(moon).orElseThrow().position();
        double start = sky.space.time();
        sky.same(List.of(moon), sky.within(before, 100), "at the start");
        sky.space.setTimeRate(1000);
        // Le ménage passe même si l'essai tombe en route.
        helper.runAfterDelay(80, () -> {
            try (sky) {
                double passed = sky.space.time() - start;
                sky.check(passed >= 3600, "only " + passed + " s went by");
                SpacePos now = sky.space.poseOf(moon).orElseThrow().position();
                sky.check(now.distanceTo(before) > 1e5, "it did not move");
                sky.same(List.of(moon), sky.within(now, 100), "an hour later");
                sky.same(List.of(), sky.within(before, 100), "where it was");
                sky.space.setTime(sky.space.time() + 7777);
                SpacePos later = sky.space.poseOf(moon).orElseThrow().position();
                sky.check(later.distanceTo(now) > 1e5, "the jump did not move it");
                sky.same(List.of(moon), sky.within(later, 100), "after a jump");
                sky.same(List.of(), sky.within(now, 100), "where it was before the jump");
                sky.same(List.of(planet), sky.within(sky.space.poseOf(planet).orElseThrow().position(), 100), "its planet");
                sky.same(List.of(star, base), sky.within(sky.origin, 100), "what does not move");
                sky.space.setTime(start);
                sky.same(List.of(moon), sky.within(before, 100), "back in time");
            } finally {
                SpaceApi.require(helper.getLevel().getServer()).setTimeRate(rate);
            }
            helper.succeed();
        });
    }

    /** L'engin bouge pendant le tick, après une recherche : ce qu'il porte, et ce que cela porte, est à sa nouvelle place. */
    @GameTest(template = "empty", batch = "spatialFlight")
    public static void whatAFlyingCraftCarriesIsFoundWhereItJustWent(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "flight")) {
            Ref home = Ref.body(HOME);
            Ref ship = sky.ship(Destination.orbit(HOME));
            Vec3d first = new Vec3d(0, 90_000, 0);
            Vec3d second = new Vec3d(0, 90_000, 40_000);
            sky.space.vessels().fly(id(ship), home, first);
            Ref towed = sky.object(TestDeclarations.PROBE, new Anchor(ship, Motion.fixed(30, 0, 0)), new CompoundTag());
            Ref next = sky.object(TestDeclarations.PROBE, new Anchor(towed, Motion.fixed(0, 30, 0)), new CompoundTag());
            SpacePos centre = sky.space.poseOf(home).orElseThrow().position();
            Set<Ref> convoy = Set.of(ship, towed, next);
            sky.same(convoy, Set.copyOf(sky.within(centre.plus(first), 100)), "where it flies");
            for (int i = 0; i < 3; i++) {
                sky.space.vessels().fly(id(ship), home, second);
                sky.same(convoy, Set.copyOf(sky.within(centre.plus(second), 100)), "where it just went");
                sky.same(List.of(), sky.within(centre.plus(first), 100), "where it was");
                sky.space.vessels().fly(id(ship), home, first);
                sky.same(convoy, Set.copyOf(sky.within(centre.plus(first), 100)), "back");
                sky.same(List.of(), sky.within(centre.plus(second), 100), "where it was, back");
            }
            sky.space.vessels().park(id(ship), Destination.orbit(HOME));
            sky.space.vessels().drive(id(ship), Pose.at(sky.at(7, 0, 0)));
            sky.same(convoy, Set.copyOf(sky.within(sky.origin, 100)), "driven to another system");
            sky.space.vessels().park(id(ship), Destination.orbit(HOME));
            sky.same(List.of(), sky.within(sky.origin, 100), "gone back");
            sky.check(sky.within(sky.space.poseOf(ship).orElseThrow().position(), 100).containsAll(convoy), "parked");
        }
        helper.succeed();
    }

    /** Un corps de mod et une loi sans vitesse connue bougent sans que rien ne l'écrive. */
    @GameTest(template = "empty", batch = "spatialWild")
    public static void whatMovesWithoutTellingIsFoundWhereItIs(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "wild")) {
            Ref ship = sky.wanderer();
            Ref towed = sky.object(TestDeclarations.PROBE, new Anchor(ship, Motion.fixed(0, 5, 0)), new CompoundTag());
            jump = 5e6;
            Ref jumper = sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system), new Motion(JUMPING, "{}")),
                    new CompoundTag());
            for (int i = 1; i <= 3; i++) {
                SpacePos there = sky.at(0, i * 1e6, 0);
                WHERE.put(id(ship), there);
                sky.same(List.of(ship, towed), sky.within(there, 10), "where its body says");
                sky.same(List.of(), sky.within(sky.at(0, (i - 1) * 1e6 + 500, 0), 501), "where it was");
                sky.same(List.of(jumper), sky.within(sky.at(5e6, 0, 0), 10), "the other one");
            }
            jump = 0;
        }
        helper.succeed();
    }

    /** Une loi ne dit qu'une place par instant ; seul un corps de mod peut bouger d'une recherche à l'autre. */
    @GameTest(template = "empty", batch = "spatialWild")
    public static void onlyACraftThatPlacesItselfIsAskedAtEachSearch(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "asked_again")) {
            Ref ship = sky.wanderer();
            WHERE.put(id(ship), sky.origin);
            jump = 5e6;
            for (int i = 0; i < 20; i++) {
                sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system), new Motion(JUMPING, "{}")),
                        new CompoundTag());
            }
            sky.same(List.of(ship), sky.within(sky.origin, 10), "at first");
            int before = jumps;
            long work = SpaceServer.get().spatialWork();
            for (int i = 1; i <= 10; i++) {
                SpacePos there = sky.at(0, i * 1e6, 0);
                WHERE.put(id(ship), there);
                sky.same(List.of(ship), sky.within(there, 10), "where its body says");
            }
            sky.same(before, jumps, "laws read by searches elsewhere in the same tick");
            work = SpaceServer.get().spatialWork() - work;
            sky.check(work <= 50, "ten searches of one ship asked " + work + " things");
        } finally {
            jump = 0;
        }
        helper.succeed();
    }

    /** En vol, le moteur sait où est un engin : son corps, même celui d'un mod, n'est pas redemandé à chaque recherche. */
    @GameTest(template = "empty", batch = "spatialFlying", timeoutTicks = 800)
    public static void aFlyingCraftIsNotAskedAgain(GameTestHelper helper) {
        FlightGameTests.Sky zone = new FlightGameTests.Sky(helper, 22);
        UUID id = zone.craft(TestDrone.TYPE);
        helper.startSequence()
                .thenExecute(() -> zone.fly(id, zone.offset(0)))
                .thenWaitUntil(() -> {
                    zone.force(id);
                    helper.assertTrue(zone.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> {
                    try (Sky sky = new Sky(helper, "flying")) {
                        sky.point(0, 0, 0);
                        sky.check(!AxionBridge.placedByEngine(zone.vessels.bodyOf(id).orElseThrow()), "not the body of a mod");
                        SpacePos there = sky.space.poseOf(Ref.vessel(id)).orElseThrow().position();
                        sky.check(sky.within(there, 1).contains(Ref.vessel(id)), "lost in flight");
                        sky.within(sky.at(1e6, 0, 0), 10);
                        long work = SpaceServer.get().spatialWork();
                        sky.within(sky.at(1e6, 0, 0), 10);
                        sky.same(1L, SpaceServer.get().spatialWork() - work, "asked by a search elsewhere: its system only");
                    } finally {
                        zone.close();
                    }
                })
                .thenSucceed();
    }

    /** L'habillage d'un mod ne change rien à qui place un engin d'AxionEngine, sauf s'il donne lui-même sa place. */
    @GameTest(template = "empty", batch = "spatialBodies", timeoutTicks = 800)
    public static void aDressedCraftOfTheEngineIsPlacedByTheEngine(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        AxionBodyGameTests.Site site = new AxionBodyGameTests.Site(helper, 41);
        List<Ref> ships = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    site.floor();
                    for (String dress : List.of("Dressed", "Astray")) {
                        CompoundTag data = new CompoundTag();
                        data.putBoolean(dress, true);
                        Vessel ship = site.vessels.request(TestDeclarations.CRAFT).at(Destination.orbit(HOME)).data(data)
                                .create();
                        ships.add(ship.ref());
                        site.vessels.land(ship.id(), HOME, Surface.MAIN, site.at(15 * (ships.size() - 1)));
                    }
                })
                .thenWaitUntil(() -> ships.forEach(ship -> helper.assertTrue(site.vessels.bodyOf(id(ship))
                        .filter(body -> body instanceof PilotableBody craft && !craft.seats().isEmpty()).isPresent(),
                        "no craft yet")))
                .thenExecute(() -> {
                    try (Sky sky = new Sky(helper, "dressed")) {
                        List<VesselBody> bodies = ships.stream().map(ship -> site.vessels.bodyOf(id(ship)).orElseThrow())
                                .toList();
                        sky.check(bodies.stream().allMatch(ForwardingPilotableBody.class::isInstance), "not dressed");
                        sky.check(AxionBridge.placedByEngine(bodies.get(0)), "a plain dress places its craft");
                        sky.check(!AxionBridge.placedByEngine(bodies.get(1)), "a dress that gives a place is not asked");
                        SpacePos ground = sky.space.poseOf(ships.get(0)).orElseThrow().position();
                        sky.check(sky.within(ground, 10).containsAll(ships), "where both landed");
                        astray = sky.at(3, 0, 0);
                        sky.same(List.of(ships.get(1)), sky.within(sky.origin, 10), "where its dress says");
                        sky.check(!sky.within(ground, 10).contains(ships.get(1)), "found where it landed");
                    } finally {
                        astray = null;
                        ships.forEach(ship -> site.vessels.remove(id(ship)));
                        site.close();
                    }
                })
                .thenSucceed();
    }

    /** Un vaisseau fait demi-tour : ce qu'une loi de mod boulonne à sa coque est de l'autre côté. */
    @GameTest(template = "empty", batch = "spatial")
    public static void whatALawBoltsToACraftTurnsWithIt(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "bolted")) {
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(0, 0, 0)).create());
            Ref silent = sky.object(TestDeclarations.PROBE, new Anchor(ship, new Motion(BOLTED, "{}")), new CompoundTag());
            Ref telling = sky.object(TestDeclarations.PROBE, new Anchor(ship, new Motion(BOLTED, "{\"told\":1}")),
                    new CompoundTag());
            Ref next = sky.object(TestDeclarations.PROBE, new Anchor(silent, new Motion(BOLTED, "{\"told\":1}")),
                    new CompoundTag());
            Set<Ref> both = Set.of(silent, telling);
            for (int i = 0; i < 4; i++) {
                double side = i % 2 == 0 ? 1 : -1;
                sky.space.vessels().drive(id(ship), new Pose(sky.origin, Quat.axisAngle(new Vec3d(0, 1, 0), i * Math.PI),
                        Vec3d.ZERO, Vec3d.ZERO));
                sky.near(side * 100, sky.space.poseOf(silent).orElseThrow().position().relativeTo(sky.origin).x(), "its law");
                sky.same(both, Set.copyOf(sky.within(sky.at(side * 100, 0, 0), 1)), "after turn " + i);
                sky.same(List.of(next), sky.within(sky.at(side * 200, 0, 0), 1), "what the first one carries, turn " + i);
                sky.same(List.of(), sky.within(sky.at(side * -100, 0, 0), 1), "where they were, turn " + i);
            }
        }
        helper.succeed();
    }

    /** Une étape d'un essai qui change le jeu entier : s'il échoue, tout est remis avant qu'un autre ne commence. */
    private static Runnable step(Runnable clean, Runnable work) {
        return () -> {
            try {
                work.run();
            } catch (RuntimeException e) {
                clean.run();
                throw e;
            }
        };
    }

    /**
     * Le temps de l'univers est arrêté, et rien n'est écrit : un engin dont le corps vient d'un mod tourne sur place. Ce
     * qui le suit par la loi d'un mod, et ce qui est garé à une destination de mod accrochée à lui, tourne avec lui.
     */
    @GameTest(template = "empty", batch = "spatialFrozen", timeoutTicks = 200)
    public static void whatFollowsACraftOfAModIsFoundWhileTimeStands(GameTestHelper helper) {
        Sky sky = new Sky(helper, "frozen");
        double rate = sky.space.timeRate();
        Runnable clean = () -> {
            sky.space.setTimeRate(rate);
            sky.close();
        };
        List<Ref> bolted = new ArrayList<>();
        Ref[] ships = new Ref[2];
        double[] stopped = {0};
        GameTestSequence sequence = helper.startSequence().thenExecute(step(clean, () -> {
            sky.space.setTimeRate(0);
            stopped[0] = sky.space.time();
            ships[0] = sky.wanderer();
            WHERE.put(id(ships[0]), sky.origin);
            Anchor hull = new Anchor(ships[0], new Motion(BOLTED, "{}"));
            bolted.add(sky.object(TestDeclarations.PROBE, hull, new CompoundTag()));
            bolted.add(sky.zone(hull, 5));
            ships[1] = sky.ship(new Destination(BERTH, ships[0].key()));
            sky.same(Set.copyOf(bolted), Set.copyOf(sky.within(sky.at(100, 0, 0), 1)), "at the start");
            sky.same(List.of(ships[1]), sky.within(sky.at(50, 0, 0), 1), "parked, at the start");
        }));
        for (int turn = 1; turn <= 6; turn++) {
            int now = turn;
            sequence.thenIdle(3).thenExecute(step(clean, () -> FACING.put(id(ships[0]),
                    Quat.axisAngle(new Vec3d(0, 1, 0), now * Math.PI / 2)))).thenIdle(1).thenExecute(step(clean, () -> {
                        SpacePos far = sky.space.poseOf(bolted.get(0)).orElseThrow().position();
                        SpacePos near = sky.space.poseOf(ships[1]).orElseThrow().position();
                        sky.near(100, far.distanceTo(sky.origin), "how far the bolted one is");
                        sky.near(50, near.distanceTo(far), "how far the parked one is from it");
                        sky.same(Set.copyOf(bolted), Set.copyOf(sky.within(far, 1)), "after turn " + now);
                        sky.same(List.of(ships[1]), sky.within(near, 1), "parked, after turn " + now);
                        SpacePos before = sky.at(-far.relativeTo(sky.origin).x(), 0, -far.relativeTo(sky.origin).z());
                        sky.same(List.of(), sky.within(before, 1), "across, after turn " + now);
                    }));
        }
        sequence.thenExecute(step(clean, () -> sky.same(stopped[0], sky.space.time(), "the time of the universe")))
                .thenExecute(clean).thenSucceed();
    }

    /** Une loi qui lève une seule fois ne perd sa chose que pour ce tick, même quand le temps de l'univers est arrêté. */
    @GameTest(template = "empty", batch = "spatialFrozenOnce", timeoutTicks = 200)
    public static void aLawThatThrowsOnceIsBackAtTheNextTickWhileTimeStands(GameTestHelper helper) {
        Sky sky = new Sky(helper, "frozen_once");
        double rate = sky.space.timeRate();
        Runnable clean = () -> {
            stumbles = 0;
            jump = 0;
            sky.space.setTimeRate(rate);
            sky.close();
        };
        Ref[] jumper = new Ref[1];
        helper.startSequence()
                .thenExecute(step(clean, () -> {
                    sky.space.setTimeRate(0);
                    jump = 700;
                    jumper[0] = sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system),
                            new Motion(JUMPING, "{}")), new CompoundTag());
                    stumbles = 1;
                    sky.same(List.of(), sky.within(sky.at(700, 0, 0), 1), "when its law throws");
                    sky.same(0, stumbles, "how often it still has to throw");
                }))
                .thenIdle(1)
                .thenExecute(step(clean, () -> sky.same(List.of(jumper[0]), sky.within(sky.at(700, 0, 0), 1),
                        "at the next tick")))
                .thenExecute(clean).thenSucceed();
    }

    /** Un profil qui déplace sa chose chaque fois qu'on le demande : la recherche ne recommence pas vingt fois. */
    @GameTest(template = "empty", batch = "spatialRestless")
    public static void aThingThatMovesWhenAskedDoesNotMakeASearchStartOver(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "restless")) {
            Ref still = sky.point(5000, 0, 0);
            Ref restless = sky.ball(sky.fixed(300, 0, 0), 1);
            Ref carried = sky.object(TestDeclarations.PROBE, new Anchor(restless, Motion.fixed(0, 0, 70)),
                    new CompoundTag());
            int[] asked = {0};
            ASKED.put(id(restless), object -> {
                asked[0]++;
                sky.space.objects().move(object.id(), sky.fixed(300, asked[0], 0));
            });
            sky.spatial.refresh(restless);
            sky.check(sky.spatial.nearest(sky.origin, Double.POSITIVE_INFINITY, ref -> false).isEmpty(), "refused");
            sky.check(asked[0] > 0 && asked[0] <= 20, "the nearest thing asked the same one " + asked[0] + " times");
            for (Ref one : List.of(still, restless, carried)) {
                asked[0] = 0;
                sky.same(one, sky.spatial.nearest(sky.origin, Double.POSITIVE_INFINITY, one::equals).orElseThrow().ref(),
                        "the only one wanted");
                sky.check(asked[0] <= 20, "looking for " + one + " asked " + asked[0] + " times");
            }
        }
        helper.succeed();
    }

    /** La loi change d'avis d'un tick à l'autre : elle est redemandée à chaque instant. */
    @GameTest(template = "empty", batch = "spatialJump")
    public static void aLawWithoutASpeedIsAskedAtEachInstant(GameTestHelper helper) {
        Sky sky = new Sky(helper, "jump");
        jump = 0;
        Ref jumper = sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system), new Motion(JUMPING, "{}")),
                new CompoundTag());
        sky.same(List.of(jumper), sky.within(sky.origin, 10), "at the start");
        jump = 1e6;
        helper.runAfterDelay(2, () -> {
            try (sky) {
                sky.same(List.of(jumper), sky.within(sky.at(1e6, 0, 0), 10), "after its jump");
                sky.same(List.of(), sky.within(sky.origin, 10), "where it was");
            } finally {
                jump = 0;
            }
            helper.succeed();
        });
    }

    /** Zéro : aucune marge d'avance, tout ce qui bouge est rangé de nouveau à chaque tick où l'on cherche. */
    @GameTest(template = "empty", batch = "spatialRefresh", timeoutTicks = 200)
    public static void withoutRefreshTicksNothingIsLate(GameTestHelper helper) {
        Sky sky = new Sky(helper, "refresh");
        double rate = sky.space.timeRate();
        sky.star(100);
        Ref moon = sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system),
                Motion.kepler(new OrbitElements(1e8, 0.05, 0, 0, 0, 1, 50_000))), new CompoundTag());
        Settings.reset();
        Settings.hold(SpaceConfig.SPATIAL_REFRESH_TICKS, 0);
        sky.space.setTimeRate(100);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecuteFor(20, () -> {
                    SpacePos now = sky.space.poseOf(moon).orElseThrow().position();
                    sky.same(List.of(moon), sky.within(now, 1), "at tick " + helper.getTick());
                })
                .thenExecute(() -> {
                    sky.space.setTimeRate(rate);
                    Settings.reset();
                    sky.close();
                })
                .thenSucceed();
    }

    /** Un astre change : ce qui en dépend est à sa nouvelle place, et l'on ne redemande pas de quoi le reste est fait. */
    @GameTest(template = "empty", batch = "spatial")
    public static void aChangedBodyMovesWhatDependsOnIt(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "changed")) {
            Ref star = sky.star(100);
            Ref ship = sky.ship(Destination.orbit(sky.id("star")));
            Body.Builder planet = Body.builder(sky.id("planet")).system(sky.system).parent(sky.id("star")).radius(10);
            Ref world = sky.body("planet", planet.motion(Motion.fixed(1e6, 0, 0)));
            Ref moored = sky.ball(new Anchor(world, Motion.fixed(1000, 0, 0)), 1);
            List<Ref> asked = new ArrayList<>();
            ASKED.put(id(moored), object -> asked.add(object.ref()));
            SpacePos parked = sky.space.poseOf(ship).orElseThrow().position();
            sky.same(List.of(ship), sky.within(parked, 10), "the ship in its orbit");
            sky.same(List.of(moored), sky.within(sky.at(1e6 + 1000, 0, 0), 10), "around the planet");
            sky.same(List.of(moored), asked, "asked once what it is made of");
            sky.space.bodies().put(Body.builder(sky.id("star")).system(sky.system).radius(50_000).build());
            SpacePos higher = sky.space.poseOf(ship).orElseThrow().position();
            sky.check(higher.distanceTo(parked) > 1000, "its orbit does not depend on the star");
            sky.same(List.of(ship, star), sky.within(higher, 10_000_000).subList(0, 2), "the star and its new orbit");
            sky.same(List.of(ship), sky.found(SpatialQuery.sphere(higher, 10).except(star)), "in its new orbit");
            sky.same(List.of(), sky.found(SpatialQuery.sphere(parked, 10).except(star)), "in its former orbit");
            sky.same(List.of(moored), sky.within(sky.at(1e6 + 1000, 0, 0), 10), "around a planet that did not change");
            // La planète suit la loi d'un mod, qui la tourne d'un quart de tour ; puis elle retrouve la sienne.
            jump = 2e6;
            turn = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2);
            sky.space.bodies().put(planet.motion(new Motion(JUMPING, "{}")).build());
            sky.same(List.of(moored), sky.within(sky.at(2e6, 0, -1000), 10), "around the turned planet");
            sky.space.bodies().put(planet.motion(Motion.fixed(1e6, 0, 0)).build());
            sky.same(List.of(moored), sky.within(sky.at(1e6 + 1000, 0, 0), 10), "around the planet, back");
            sky.same(List.of(), sky.within(sky.at(2e6, 0, -1000), 10), "where it was turned");
            // Une loi qui dit ne pas bouger, mais qui regarde l'univers.
            speed = 0;
            jump = 500;
            Ref looking = sky.object(TestDeclarations.PROBE, new Anchor(world, new Motion(JUMPING, "{}")), new CompoundTag());
            sky.same(List.of(looking), sky.within(sky.at(1e6 + 500, 0, 0), 10), "a law that says it does not move");
            jump = 3e6;
            sky.space.bodies().put(Body.builder(sky.id("star")).system(sky.system).radius(100).build());
            sky.same(List.of(looking), sky.within(sky.at(4e6, 0, 0), 10), "asked again with the universe");
        } finally {
            jump = 0;
            turn = Quat.IDENTITY;
            speed = Double.POSITIVE_INFINITY;
        }
        helper.succeed();
    }

    /** Un changement sans rapport avec elles ne fait rien redemander des choses déjà rangées. */
    @GameTest(template = "empty", batch = "spatial")
    public static void aChangedBodyDoesNotAskEverythingAgain(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "unrelated")) {
            sky.star(100);
            Ref ball = sky.ball(sky.fixed(5000, 0, 0), 1);
            List<Ref> asked = new ArrayList<>();
            ASKED.put(id(ball), object -> asked.add(object.ref()));
            for (int radius = 200; radius < 210; radius++) {
                sky.same(List.of(ball), sky.within(sky.at(5000, 0, 0), 10), "radius " + radius);
                sky.space.bodies().put(Body.builder(sky.id("star")).system(sky.system).radius(radius).build());
                sky.near(radius, 5000 - sky.spatial.nearest(sky.at(5000, 0, 0), 1e4, ref -> !ref.equals(ball))
                        .orElseThrow().distance(), "the new radius of the star");
            }
            sky.same(List.of(ball), asked, "asked once, whatever the star becomes");
        }
        helper.succeed();
    }

    /** Des plus proches seulement : ce que le filtre rapproche en route passe devant, comme dans une recherche entière. */
    @GameTest(template = "empty", batch = "spatial")
    public static void whatAFilterBringsCloserComesFirst(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "closer")) {
            Ref first = sky.point(900, 0, 0);
            Ref second = sky.point(5000, 0, 0);
            List<Hit> hits = sky.spatial.find(SpatialQuery.sphere(sky.origin, 1e6).limit(2).filter(ref -> {
                if (ref.equals(first)) {
                    sky.space.objects().move(id(second), sky.fixed(100, 0, 0));
                }
                return true;
            }));
            sky.same(List.of(second, first), refs(hits), "from the nearest to the furthest");
            sky.near(100, hits.get(0).distance(), "its new distance");
        }
        helper.succeed();
    }

    /** Un moteur qui sert à tout sauf à chercher ne range rien ; une zone ou deux n'y changent rien. */
    @GameTest(template = "empty", batch = "spatialAwake", timeoutTicks = 200)
    public static void anAwakeEngineSortsNothingUntilAsked(GameTestHelper helper) {
        SpaceServer.get().restartSpatial();
        Sky sky = new Sky(helper, "awake");
        sky.star(100);
        sky.point(500, 0, 0);
        sky.ship(Destination.orbit(sky.id("star")));
        helper.startSequence()
                .thenIdle(40)
                .thenExecute(() -> {
                    sky.check(!SpaceServer.dormant(), "the engine sleeps");
                    sky.same(0, SpaceServer.spatialSize(), "things sorted while nobody asks");
                    sky.zone(sky.fixed(0, 0, 0), 1e6);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    sky.same(0, SpaceServer.spatialSize(), "things sorted for one zone");
                    sky.space.spatial().within(sky.origin, 1, ref -> true);
                    sky.check(SpaceServer.spatialSize() >= 4, "a search sorted " + SpaceServer.spatialSize() + " things");
                    sky.close();
                })
                .thenSucceed();
    }

    // Les lots abandonnés

    private static void abandoned(Sky sky, Runnable work) {
        try {
            sky.space.storage().batch(Durability.IMMEDIATE, batch -> {
                work.run();
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            sky.same("not paid", expected.getMessage(), "what the batch threw");
        }
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aRolledBackSpawnIsNotFound(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "rolled_spawn")) {
            Ref before = sky.point(1, 0, 0);
            sky.same(List.of(before), sky.within(sky.origin, 100), "at the start");
            abandoned(sky, () -> {
                sky.space.objects().spawn(TestDeclarations.PROBE, sky.fixed(2, 0, 0), new CompoundTag(), 1e9);
                sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(3, 0, 0)).create();
                sky.space.regions().request(RegionGameTests.PLAIN).inSpace(CELLS, 1, 1).anchor(sky.fixed(4, 0, 0)).create();
                sky.space.zones().create(ZoneGameTests.COUNTING, sky.fixed(50, 0, 0), ZoneShapes.sphere(1), new CompoundTag());
                sky.space.bodies().put(Body.builder(sky.id("ghost")).system(sky.system).radius(3)
                        .motion(Motion.fixed(60, 0, 0)).build());
                sky.same(6, sky.within(sky.origin, 100).size(), "things inside the batch");
            });
            sky.same(List.of(before), sky.within(sky.origin, 100), "after the batch was abandoned");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aRolledBackMoveIsFoundAtItsOldPlace(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "rolled_move")) {
            Ref object = sky.point(1, 0, 0);
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(2, 0, 0)).create());
            Ref region = sky.region(sky.fixed(3, 0, 0));
            Ref zone = sky.zone(sky.fixed(50, 0, 0), 1);
            List<Ref> all = List.of(object, ship, region, zone);
            sky.same(all, sky.within(sky.origin, 100), "at the start");
            SpacePos there = sky.at(0, 9000, 0);
            abandoned(sky, () -> {
                sky.space.objects().move(id(object), sky.fixed(1, 9000, 0));
                sky.space.vessels().drive(id(ship), Pose.at(sky.at(2, 9000, 0)));
                sky.space.regions().setAnchor(id(region), sky.fixed(3, 9000, 0));
                sky.space.zones().move(id(zone), sky.fixed(50, 9000, 0));
                sky.same(all, sky.within(there, 100), "inside the batch");
                sky.same(List.of(), sky.within(sky.origin, 100), "the old place, inside the batch");
            });
            sky.same(all, sky.within(sky.origin, 100), "after the batch was abandoned");
            sky.same(List.of(), sky.within(there, 100), "the new place, after the batch was abandoned");
        }
        helper.succeed();
    }

    // Les mods

    @GameTest(template = "empty", batch = "spatialMissing")
    public static void aMissingModKeepsItsThingsAsPoints(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "missing")) {
            Ref ball = sky.ball(sky.fixed(100, 0, 0), 30);
            sky.near(70, sky.spatial.nearest(sky.origin, 1000, ref -> true).orElseThrow().distance(), "with its mod");
            // Le type s'en va comme si son mod n'était plus là ; rien ne le voit que cet essai, dans ce tick.
            Map<Id, Object> declared = declaredObjectTypes();
            Object type = declared.remove(SHAPED);
            try {
                sky.spatial.refresh(ball);
                Hit alone = sky.spatial.nearest(sky.origin, 1000, ref -> true).orElseThrow();
                sky.same(ball, alone.ref(), "without its mod");
                sky.near(100, alone.distance(), "a point");
                sky.check(sky.spatial.profile(ball) == PhysicalProfile.NONE, "a profile without a mod");
                sky.same(List.of(ball), sky.found(SpatialQuery.sphere(sky.origin, 1000).types(SHAPED::equals)), "by type");
            } finally {
                declared.put(SHAPED, type);
            }
        }
        helper.succeed();
    }

    @SuppressWarnings("unchecked")
    private static Map<Id, Object> declaredObjectTypes() {
        try {
            Field types = Registrations.class.getDeclaredField("objectTypes");
            types.setAccessible(true);
            Field entries = Registry.class.getDeclaredField("entries");
            entries.setAccessible(true);
            return (Map<Id, Object>) entries.get(types.get(EriniumSpace.registrations()));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Les règles passent de la plus petite priorité à la plus grande, sur n'importe quelle chose. */
    @GameTest(template = "empty", batch = "spatial")
    public static void aRuleChangesTheProfileOfAnything(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "rules")) {
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(1000, 0, 0)).create());
            sky.check(sky.spatial.profile(ship) == PhysicalProfile.NONE, "a type that says nothing");
            FIRST.put(ship, current -> current.toBuilder().mass(7).shape(SpaceShapes.sphere(100)).build());
            LAST.put(ship, current -> current.toBuilder().mass(current.mass() * 2).layers(SHAPED).build());
            sky.check(sky.spatial.profile(ship).mass() == 0, "asked again without a reason");
            sky.spatial.refresh(ship);
            PhysicalProfile profile = sky.spatial.profile(ship);
            sky.check(profile.mass() == 14 && profile.layers().equals(Set.of(SHAPED)) && profile.shape().isPresent(),
                    "the rules did not pass in their order: " + profile.mass() + " " + profile.layers());
            sky.near(900, sky.spatial.nearest(sky.origin, 5000, ref -> true).orElseThrow().distance(), "its new shape");
            FIRST.clear();
            sky.space.vessels().setData(id(ship), new CompoundTag());
            sky.check(sky.spatial.profile(ship).mass() == 0 && sky.spatial.profile(ship).shape().isEmpty(),
                    "a write did not ask again");
            sky.spatial.refresh(Ref.vessel(UUID.randomUUID()));
            sky.check(sky.spatial.profile(Ref.vessel(UUID.randomUUID())) == PhysicalProfile.NONE, "nothing has a profile");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aRuleThatThrowsKeepsTheProfile(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "broken_rule")) {
            Ref box = sky.box(sky.fixed(100, 0, 0), 10, 1, 1);
            FIRST.put(box, current -> {
                throw new IllegalStateException("this rule is broken on purpose");
            });
            LAST.put(box, current -> null);
            sky.spatial.refresh(box);
            sky.near(500, sky.spatial.profile(box).mass(), "its mass");
            sky.near(90, sky.spatial.nearest(sky.origin, 1000, ref -> true).orElseThrow().distance(), "its shape");
            // Une forme inutilisable : la chose redevient la boule de son type, ici un point.
            LAST.put(box, current -> current.toBuilder().shape(new SpaceShape() {
                @Override
                public double radius() {
                    return 40;
                }

                @Override
                public List<Part> parts() {
                    return List.of(new Part(Vec3d.ZERO, Quat.IDENTITY, new Convex() {
                        @Override
                        public Vec3d support(Vec3d direction) {
                            // Lisible sur ses axes, donc au premier regard, et nulle part ailleurs.
                            boolean axis = Math.abs(direction.x()) + Math.abs(direction.y()) + Math.abs(direction.z()) == 1;
                            return axis ? direction.scale(40) : new Vec3d(Double.NaN, 0, 0);
                        }

                        @Override
                        public double margin() {
                            return 0;
                        }
                    }));
                }
            }).build());
            sky.spatial.refresh(box);
            sky.same(List.of(box), sky.within(sky.at(0, 100, 0), 150), "a shape that breaks does not hide the thing");
        }
        helper.succeed();
    }

    /** Une forme n'est lue qu'une fois par profil : son rayon qui lève ensuite ne fait pas oublier la chose. */
    @GameTest(template = "empty", batch = "spatial")
    public static void aShapeThatThrowsLaterDoesNotHideItsThing(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "once")) {
            Ref box = sky.box(sky.fixed(100, 0, 0), 10, 1, 1);
            int[] asked = {0};
            SpaceShape real = SpaceShapes.box(new Vec3d(10, 1, 1));
            LAST.put(box, current -> current.toBuilder().shape(new SpaceShape() {
                @Override
                public double radius() {
                    if (asked[0]++ > 0) {
                        throw new IllegalStateException("this shape is broken on purpose");
                    }
                    return real.radius();
                }

                @Override
                public List<Part> parts() {
                    return real.parts();
                }
            }).build());
            sky.spatial.refresh(box);
            sky.same(List.of(box), sky.within(sky.at(100, 0, 0), 5), "at its place");
        }
        helper.succeed();
    }

    /** Une règle qui ne sait pas dire sa place ou son nom est écartée une fois ; le reste est rangé, les autres passent. */
    @GameTest(template = "empty", batch = "spatialRules")
    public static void aRuleWithoutAPlaceIsLeftAside(GameTestHelper helper) {
        for (String what : List.of("priority", "id")) {
            failing = what;
            // Les règles sont mises en ordre au démarrage : c'est là que la fautive se fait dire.
            try (Logs logs = new Logs()) {
                SpaceServer.get().restartSpatial();
                aRuleWithoutItsPlace(helper, what);
                helper.assertTrue(logs.count("this rule has no " + what + " on purpose") == 1,
                        "said " + logs.count("this rule has no " + what + " on purpose") + " times instead of once");
            } finally {
                failing = "";
                SpaceServer.get().restartSpatial();
            }
        }
        helper.succeed();
    }

    private static void aRuleWithoutItsPlace(GameTestHelper helper, String what) {
        try (Sky sky = new Sky(helper, "no_" + what)) {
            List<Ref> balls = new ArrayList<>();
            for (int i = 1; i <= 20; i++) {
                balls.add(sky.ball(sky.fixed(10 * i, 0, 0), 1));
            }
            FIRST.put(balls.get(0), current -> current.toBuilder().mass(7).build());
            LAST.put(balls.get(0), current -> current.toBuilder().mass(current.mass() * 2).build());
            sky.same(balls, sky.within(sky.origin, 1000), "without its " + what);
            sky.near(14, sky.spatial.profile(balls.get(0)).mass(), "what the other rules say");
        }
    }

    /** Un mod dont la règle, le profil, la taille ou la forme lève pour chacune de ses choses : c'est dit une fois. */
    @GameTest(template = "empty", batch = "spatialRules")
    public static void whatFailsForEachThingIsSaidOnce(GameTestHelper helper) {
        SpaceServer.get().restartSpatial();
        try (Logs logs = new Logs(); Sky sky = new Sky(helper, "said_once")) {
            List<Ref> all = new ArrayList<>();
            for (int i = 1; i <= 30; i++) {
                CompoundTag data = new CompoundTag();
                data.putBoolean("Unsized", true);
                Ref ref = sky.object(SHAPED, sky.fixed(10 * i, 0, 0), data);
                all.add(ref);
                ASKED.put(id(ref), object -> {
                    throw new IllegalStateException("this type is broken on purpose");
                });
                FIRST.put(ref, current -> {
                    throw new IllegalStateException("this rule is broken on purpose");
                });
                LAST.put(ref, current -> current.toBuilder().shape(new SpaceShape() {
                    @Override
                    public double radius() {
                        return 1;
                    }

                    @Override
                    public List<Part> parts() {
                        throw new IllegalStateException("this shape is broken on purpose");
                    }
                }).build());
            }
            sky.same(all, sky.within(sky.origin, 1000), "points, for want of better");
            for (String broken : List.of("type", "rule", "shape", "size")) {
                sky.same(1, logs.count("this " + broken + " is broken on purpose"), "times its " + broken + " was said");
            }
        }
        helper.succeed();
    }

    /** Des choses dont le mod ne sait pas toujours répondre, et l'heure que l'essai donne au moteur. */
    private static final class Moody {
        final Sky sky;
        final Ref typed;
        final Ref ruled;
        final Ref shaped;
        final Ref sized;
        final Ref cloud;
        /** À neuf mètres de leur centre : rien n'y est tant qu'elles ne sont que des points. */
        final Map<Ref, SpacePos> edges;
        long millis;
        boolean mute;
        /** Combien de fois le type de {@link #typed} a été interrogé. */
        int asked;

        Moody(GameTestHelper helper, String name) {
            SpaceServer.get().restartSpatial(() -> millis);
            sky = new Sky(helper, name);
            typed = sky.box(sky.fixed(1000, 0, 0), 10, 1, 1);
            ruled = sky.point(2000, 0, 0);
            shaped = sky.point(3000, 0, 0);
            sized = sky.ball(sky.fixed(4000, 0, 0), 30);
            UUID zone = sky.space.zones().create(ZoneGameTests.COUNTING, sky.fixed(5000, 0, 0), new Cloud(),
                    new CompoundTag()).id();
            sky.left.add(() -> sky.space.zones().remove(zone));
            cloud = Ref.zone(zone);
            edges = Map.of(typed, sky.at(1009, 0, 0), ruled, sky.at(2009, 0, 0), shaped, sky.at(3009, 0, 0), sized,
                    sky.at(4009, 0, 0), cloud, sky.at(5009, 0, 0));
            SpaceShape box = SpaceShapes.box(new Vec3d(10, 1, 1));
            ASKED.put(id(typed), object -> {
                asked++;
                answer("type");
            });
            FIRST.put(ruled, current -> {
                answer("rule");
                return current.toBuilder().shape(box).build();
            });
            LAST.put(shaped, current -> {
                // Une forme donnée pendant la panne ne marche pas ; celle d'avant marche encore.
                boolean broken = mute;
                return current.toBuilder().shape(new SpaceShape() {
                    @Override
                    public double radius() {
                        return box.radius();
                    }

                    @Override
                    public List<Part> parts() {
                        if (broken) {
                            throw new IllegalStateException("this shape is broken on purpose");
                        }
                        return box.parts();
                    }
                }).build();
            });
        }

        private void answer(String what) {
            if (mute) {
                throw new IllegalStateException("this " + what + " is broken on purpose");
            }
        }

        void mute(boolean now) {
            mute = now;
            unsized = now;
        }

        void seen(boolean expected, String when, Ref... which) {
            for (Ref ref : which) {
                sky.same(expected ? List.of(ref) : List.of(), sky.within(edges.get(ref), 1), ref + " " + when);
            }
        }

        void close() {
            unsized = false;
            sky.close();
            SpaceServer.get().restartSpatial();
        }
    }

    /** Ce qu'un mod n'a pas su dire lui est redemandé une minute plus tard, sans que rien ne soit écrit. */
    @GameTest(template = "empty", batch = "spatialRetry", timeoutTicks = 200)
    public static void whatFailedIsAskedAgainAMinuteLater(GameTestHelper helper) {
        Moody mod = new Moody(helper, "retry");
        Sky sky = mod.sky;
        Ref[] all = {mod.typed, mod.ruled, mod.shaped, mod.sized, mod.cloud};
        helper.startSequence()
                .thenExecute(step(mod::close, () -> {
                    mod.mute(true);
                    mod.seen(false, "while its mod fails", all);
                    sky.same(List.of(mod.typed), sky.within(sky.at(1000, 0, 0), 1), "as a point");
                    sky.same(1, mod.asked, "how often the type was asked");
                    mod.mute(false);
                    mod.millis = MINUTE - 1;
                }))
                .thenIdle(10)
                .thenExecute(step(mod::close, () -> {
                    mod.seen(false, "just before a minute has passed", all);
                    sky.same(1, mod.asked, "how often the type was asked in that minute");
                    mod.millis = MINUTE;
                }))
                .thenIdle(10)
                .thenExecute(step(mod::close, () -> {
                    mod.seen(true, "once asked again", all);
                    sky.near(500, sky.spatial.profile(mod.typed).mass(), "the mass its type gives");
                    sky.same(2, mod.asked, "how often the type was asked once it answers");
                    mod.millis = 5 * MINUTE;
                }))
                .thenIdle(10)
                .thenExecute(step(mod::close, () -> {
                    mod.seen(true, "later", all);
                    sky.same(2, mod.asked, "how often the type was asked later: it had answered");
                }))
                .thenExecute(mod::close).thenSucceed();
    }

    /** Ce qu'un mod a su dire est gardé tant qu'il ne répond plus, même si la chose change ; une règle ne change rien. */
    @GameTest(template = "empty", batch = "spatialKept", timeoutTicks = 200)
    public static void whatAModSaidIsKeptWhileItFails(GameTestHelper helper) {
        Moody mod = new Moody(helper, "kept");
        Sky sky = mod.sky;
        Ref[] kept = {mod.typed, mod.shaped, mod.sized, mod.cloud};
        helper.startSequence()
                .thenExecute(step(mod::close, () -> {
                    mod.seen(true, "at first", kept);
                    mod.seen(true, "at first", mod.ruled);
                    mod.mute(true);
                    for (Ref ref : List.of(mod.typed, mod.ruled, mod.shaped, mod.sized)) {
                        sky.space.objects().setData(id(ref), sky.space.objects().get(id(ref)).orElseThrow().data());
                    }
                    sky.space.zones().setPriority(id(mod.cloud), 1);
                    mod.seen(true, "written while its mod fails", kept);
                    mod.seen(false, "written while its rule fails", mod.ruled);
                    sky.near(500, sky.spatial.profile(mod.typed).mass(), "the mass its type gave");
                    sky.same(2, mod.asked, "how often the type was asked after a write");
                    mod.millis = MINUTE;
                }))
                .thenIdle(10)
                .thenExecute(step(mod::close, () -> {
                    mod.seen(true, "asked again in vain", kept);
                    sky.near(500, sky.spatial.profile(mod.typed).mass(), "the mass its type gave, asked in vain");
                    sky.same(3, mod.asked, "how often the type was asked in vain");
                    mod.mute(false);
                    mod.millis = 2 * MINUTE;
                }))
                .thenIdle(10)
                .thenExecute(step(mod::close, () -> mod.seen(true, "once its rule answers", mod.ruled)))
                .thenExecute(mod::close).thenSucceed();
    }

    /** Le rayon d'une zone sert aussi à savoir qui est dedans : redemandé et gardé de même. */
    @GameTest(template = "empty", batch = "spatialCloud", timeoutTicks = 200)
    public static void aZoneThatCannotSayItsSizeIsAskedAgain(GameTestHelper helper) {
        Moody mod = new Moody(helper, "cloud");
        Sky sky = mod.sky;
        SpacePos inside = mod.edges.get(mod.cloud);
        List<UUID> found = List.of(id(mod.cloud));
        helper.startSequence()
                .thenExecute(step(mod::close, () -> {
                    mod.mute(true);
                    sky.same(List.of(), zones(sky, inside), "while its shape fails");
                    mod.mute(false);
                    mod.millis = MINUTE - 1;
                    sky.same(List.of(), zones(sky, inside), "just before a minute has passed");
                    mod.millis = MINUTE;
                    sky.same(found, zones(sky, inside), "once asked again");
                    mod.mute(true);
                    sky.space.zones().setPriority(id(mod.cloud), 1);
                    sky.same(found, zones(sky, inside), "written while its shape fails");
                    // Le même, par l'index des recherches cette fois.
                    sky.within(sky.origin, 1);
                    sky.same(found, zones(sky, inside), "found by the index");
                }))
                .thenExecute(mod::close).thenSucceed();
    }

    /** Un type qui lève pour toutes ses choses : une minute plus tard, elles ne sont pas toutes relues au même tick. */
    @GameTest(template = "empty", batch = "spatialMany", timeoutTicks = 400)
    public static void whatFailedForManyThingsIsAskedAgainLittleByLittle(GameTestHelper helper) {
        Moody mod = new Moody(helper, "many");
        Sky sky = mod.sky;
        int[] asked = {0};
        helper.startSequence()
                .thenExecute(step(mod::close, () -> {
                    for (int i = 0; i < 50; i++) {
                        ASKED.put(id(sky.ball(sky.fixed(0, 100 * i, 0), 1)), object -> {
                            asked[0]++;
                            throw new IllegalStateException("this type is broken on purpose");
                        });
                    }
                    sky.within(sky.origin, 1);
                    sky.same(50, asked[0], "how often they were asked at first");
                    mod.millis = MINUTE;
                }))
                .thenIdle(5)
                .thenExecute(step(mod::close, () -> {
                    sky.within(sky.origin, 1);
                    sky.check(asked[0] > 50 && asked[0] <= 60, "asked " + (asked[0] - 50) + " of 50 again in five ticks");
                }))
                .thenIdle(80)
                .thenExecute(step(mod::close, () -> {
                    sky.within(sky.origin, 1);
                    sky.same(100, asked[0], "how often they were asked in all");
                }))
                .thenExecute(mod::close).thenSucceed();
    }

    /** Le même au-delà de deux cents choses : la dernière est relue deux cents ticks plus tard au plus. */
    @GameTest(template = "empty", batch = "spatialCrowd", timeoutTicks = 400)
    public static void aCrowdIsAskedAgainWithinItsTicks(GameTestHelper helper) {
        Moody mod = new Moody(helper, "crowd");
        Sky sky = mod.sky;
        int[] asked = {0};
        helper.startSequence()
                .thenExecute(step(mod::close, () -> {
                    for (int i = 0; i < 401; i++) {
                        ASKED.put(id(sky.ball(sky.fixed(0, 100 * i, 0), 1)), object -> {
                            asked[0]++;
                            mod.answer("type");
                        });
                    }
                    mod.mute = true;
                    sky.within(sky.origin, 1);
                    sky.same(401, asked[0], "how often they were asked at first");
                    mod.mute = false;
                    mod.millis = MINUTE;
                }))
                .thenIdle(160)
                .thenExecute(step(mod::close, () -> {
                    // Trois par tick du début à la fin, et non de moins en moins : cent trente-quatre ticks.
                    sky.within(sky.origin, 1);
                    sky.same(802, asked[0], "how often they were asked in all");
                }))
                .thenExecute(mod::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aBodyStaysABall(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "round")) {
            Ref star = sky.star(100);
            LAST.put(star, current -> current.toBuilder().shape(SpaceShapes.box(new Vec3d(900, 1, 1))).mass(5).build());
            sky.spatial.refresh(star);
            sky.near(900, sky.spatial.nearest(sky.at(1000, 0, 0), 5000, ref -> true).orElseThrow().distance(), "a box");
            sky.near(5, sky.spatial.profile(star).mass(), "the rest of the profile");
            LAST.put(star, current -> PhysicalProfile.builder().shape(SpaceShapes.sphere(300)).build());
            sky.spatial.refresh(star);
            sky.near(700, sky.spatial.nearest(sky.at(1000, 0, 0), 5000, ref -> true).orElseThrow().distance(), "a ball");
        }
        helper.succeed();
    }

    /** Une boîte pour un astre est un refus, pas une panne : il reprend sa propre boule, et rien n'est redemandé. */
    @GameTest(template = "empty", batch = "spatialBox", timeoutTicks = 200)
    public static void aBodyGivenABoxTakesItsOwnBallBack(GameTestHelper helper) {
        long[] millis = {0};
        SpaceServer.get().restartSpatial(() -> millis[0]);
        Sky sky = new Sky(helper, "boxed");
        Logs logs = new Logs();
        int[] asked = {0};
        Runnable clean = () -> {
            logs.close();
            sky.close();
            SpaceServer.get().restartSpatial();
        };
        helper.startSequence()
                .thenExecute(step(clean, () -> {
                    Ref star = sky.star(100);
                    LAST.put(star, current -> current.toBuilder().shape(SpaceShapes.sphere(300)).build());
                    sky.near(700, sky.spatial.nearest(sky.at(1000, 0, 0), 5000, ref -> true).orElseThrow().distance(),
                            "the ball of a rule");
                    LAST.put(star, current -> {
                        asked[0]++;
                        return current.toBuilder().shape(SpaceShapes.box(new Vec3d(900, 1, 1))).build();
                    });
                    sky.spatial.refresh(star);
                    sky.near(900, sky.spatial.nearest(sky.at(1000, 0, 0), 5000, ref -> true).orElseThrow().distance(),
                            "its own ball");
                    sky.same(1, asked[0], "how often the rule was asked");
                    millis[0] = MINUTE;
                }))
                .thenIdle(10)
                .thenExecute(step(clean, () -> {
                    sky.within(sky.origin, 1);
                    sky.same(1, asked[0], "how often the rule was asked a minute later");
                    sky.same(1, logs.count("a body is always a ball around its centre"), "times it was said");
                }))
                .thenExecute(clean).thenSucceed();
    }

    /** La loi, ou la destination, d'un mod qui lève : une place demandée cent fois n'écrit qu'une ligne par minute. */
    @GameTest(template = "empty", batch = "spatialTrip")
    public static void aPlaceThatThrowsIsSaidOnceAMinute(GameTestHelper helper) {
        long[] millis = {0};
        SpaceServer.get().restartSpatial(() -> millis[0]);
        try (Logs logs = new Logs(); Sky sky = new Sky(helper, "trip")) {
            Ref led = sky.object(TestDeclarations.PROBE, new Anchor(Ref.system(sky.system), new Motion(TRIP, "{}")),
                    new CompoundTag());
            Ref moored = sky.ship(new Destination(TRIP, sky.system.toString()));
            tripping = true;
            for (int minute = 1; minute <= 2; minute++) {
                for (int i = 0; i < 100; i++) {
                    sky.check(sky.space.poseOf(led).isEmpty() && sky.space.poseOf(moored).isEmpty(), "still a place");
                }
                sky.same(minute, logs.count("this led law is broken on purpose"), "times its law was said");
                sky.same(minute, logs.count("this berth is broken on purpose"), "times its destination was said");
                millis[0] += MINUTE;
            }
        } finally {
            tripping = false;
            SpaceServer.get().restartSpatial();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatialIndex", timeoutTicks = 200)
    public static void anIndexThatThrowsFallsBackToLinear(GameTestHelper helper) {
        Settings.reset();
        Settings.hold(SpaceConfig.SPATIAL_INDEX, BRITTLE.toString());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    for (String what : List.of("search", "nothing")) {
                        SpaceServer.get().restartSpatial();
                        try (Sky sky = new Sky(helper, "brittle_" + what)) {
                            Ref point = sky.point(1, 0, 0);
                            sky.same(List.of(point), sky.within(sky.origin, 10), "with the index of a mod");
                            brittle = what;
                            sky.same(List.of(point), sky.within(sky.origin, 10), "after it broke: " + what);
                            Ref next = sky.point(2, 0, 0);
                            sky.same(List.of(point, next), sky.within(sky.origin, 10), "from then on: " + what);
                            sky.same(List.of(point), sky.found(SpatialQuery.sphere(sky.origin, 10).limit(1)),
                                    "the nearest: " + what);
                        } catch (IllegalStateException | NullPointerException e) {
                            helper.fail("the " + what + " of an index went through the engine: " + e);
                        } finally {
                            brittle = "";
                        }
                    }
                    Settings.hold(SpaceConfig.SPATIAL_INDEX, "nothing:here");
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    SpaceServer.get().restartSpatial();
                    helper.assertTrue(SpaceServer.spatialSize() == 0, "sorted before anyone asked");
                    try (Sky sky = new Sky(helper, "unknown_index")) {
                        Ref point = sky.point(1, 0, 0);
                        sky.same(List.of(point), sky.within(sky.origin, 10), "with an index nobody declared");
                    }
                    Settings.reset();
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenExecute(() -> SpaceServer.get().restartSpatial())
                .thenSucceed();
    }

    // Le code d'un mod pendant une recherche

    @GameTest(template = "empty", batch = "spatial")
    public static void aFilterMaySearchAgain(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "nested")) {
            List<Ref> points = new ArrayList<>();
            for (int i = 1; i <= 5; i++) {
                points.add(sky.point(i * 10, 0, 0));
            }
            // Ceux qui ont exactement deux voisins à onze mètres, eux-mêmes non compris.
            SpatialQuery query = SpatialQuery.sphere(sky.origin, 100).types(type -> !sky.within(sky.origin, 15).isEmpty())
                    .filter(ref -> sky.found(SpatialQuery.sphere(sky.space.poseOf(ref).orElseThrow().position(), 11)
                            .except(ref)).size() == 2);
            sky.same(points.subList(1, 4), sky.found(query), "a search inside a search");
            sky.same(points.subList(1, 2), sky.found(query.limit(1)), "the same, one only");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void whatAFilterRemovesIsLeftOut(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "removing")) {
            List<Ref> points = new ArrayList<>();
            for (int i = 1; i <= 6; i++) {
                points.add(sky.point(i * 10, 0, 0));
            }
            List<Ref> asked = new ArrayList<>();
            List<Ref> found = sky.found(SpatialQuery.sphere(sky.origin, 100).filter(ref -> {
                asked.add(ref);
                if (ref.equals(points.get(1))) {
                    // Elle-même, une déjà acceptée, une à venir ; et une nouvelle, qui n'était pas là.
                    sky.space.objects().remove(id(points.get(0)));
                    sky.space.objects().remove(id(points.get(1)));
                    sky.space.objects().remove(id(points.get(3)));
                    sky.point(55, 0, 0);
                }
                return true;
            }));
            sky.same(List.of(points.get(2), points.get(4), points.get(5)), found, "what is left");
            sky.same(List.of(points.get(0), points.get(1), points.get(2), points.get(4), points.get(5)), asked,
                    "what the filter saw");
            sky.same(4, sky.within(sky.origin, 100).size(), "the next search");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void aProfileCannotSearch(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "asking")) {
            Ref ball = sky.ball(sky.fixed(10, 0, 0), 1);
            List<Boolean> refused = new ArrayList<>();
            List<Object> answers = new ArrayList<>();
            ASKED.put(id(ball), object -> {
                refused.add(throwsA(IllegalStateException.class, () -> sky.within(sky.origin, 100)));
                refused.add(throwsA(IllegalStateException.class, () -> sky.spatial.raycast(sky.origin, new Vec3d(1, 0, 0),
                        100, ref -> true)));
                answers.add(sky.spatial.profile(object.ref()) == PhysicalProfile.NONE);
                // Les anciens services, eux, répondent toujours.
                answers.add(sky.space.objects().within(sky.origin, 100, type -> true).size());
                answers.add(sky.space.zones().at(sky.origin).size());
            });
            Ref zone = sky.zone(sky.fixed(0, 0, 0), 5);
            sky.spatial.refresh(ball);
            sky.same(List.of(zone, ball), sky.within(sky.origin, 100), "around the question");
            sky.same(List.of(true, true), refused, "a search from a profile was refused");
            sky.same(List.of(true, 1, 1), answers, "what may be asked from a profile");
        }
        helper.succeed();
    }

    // Les recherches d'avant

    @GameTest(template = "empty", batch = "spatial")
    public static void anInfiniteRadiusDoesNotFreeze(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "infinite")) {
            Ref near = sky.point(0, 0, 0);
            Ref far = sky.point(9e17, -9e17, 9e17);
            Ref endless = sky.ball(sky.fixed(-9e17, 0, 0), Double.POSITIVE_INFINITY);
            // Ce que coûte une recherche se compte : une durée dépend de ce que fait la machine à côté.
            sky.within(sky.origin, 1);
            long work = SpaceServer.get().spatialWork();
            for (double radius : new double[] {Double.POSITIVE_INFINITY, Double.MAX_VALUE, 1e100}) {
                Set<UUID> all = Set.copyOf(sky.space.objects().within(sky.origin, radius, type -> true).stream()
                        .map(SpaceObject::id).toList());
                sky.same(Set.of(id(near), id(far), id(endless)), all, "radius " + radius);
                sky.same(Set.of(near, far, endless), Set.copyOf(sky.within(sky.origin, radius)), "within " + radius);
            }
            sky.same(Set.of(near, endless), Set.copyOf(sky.within(sky.origin, 1)), "what fills space is everywhere");
            Hit met = sky.spatial.raycast(sky.at(50, 0, 0), new Vec3d(0, 1, 0), Double.POSITIVE_INFINITY, ref -> true)
                    .orElseThrow();
            sky.same(endless, met.ref(), "a ray through what fills space");
            sky.near(0, met.distance(), "it starts inside");
            sky.same(Set.of(near, endless), Set.copyOf(sky.found(SpatialQuery.box(Pose.at(sky.origin),
                    new Vec3d(1, 1, 1)))), "a box inside what fills space");
            sky.near(0, sky.spatial.distance(near, endless).orElseThrow(), "distance to what fills space");
            sky.check(sky.spatial.nearest(sky.origin, Double.POSITIVE_INFINITY, ref -> false).isEmpty(), "the filter refused");
            work = SpaceServer.get().spatialWork() - work;
            sky.check(work <= 100, "twelve searches among three things asked " + work);
            sky.check(throwsA(IllegalArgumentException.class, () -> sky.space.objects().within(sky.origin, -1, type -> true))
                    && throwsA(IllegalArgumentException.class, () -> sky.space.objects().within(sky.origin, Double.NaN,
                    type -> true)), "a radius that is not one");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "spatial")
    public static void objectsWithinAndZonesAtAreUnchanged(GameTestHelper helper) {
        try (Sky sky = new Sky(helper, "unchanged")) {
            Ref star = sky.star(500);
            Anchor orbit = new Anchor(star, Motion.kepler(new OrbitElements(1e6, 0, 0, 0, 0, 1, 1e5)));
            // Un objet se cherche avec le rayon de son type, sa forme n'y change rien.
            CompoundTag data = half(1, 1, 1);
            data.putDouble("Radius", 20);
            Ref shaped = sky.object(SHAPED, orbit, data);
            Ref point = sky.object(TestDeclarations.PROBE, orbit, new CompoundTag());
            SpacePos there = sky.space.poseOf(orbit, sky.space.time()).orElseThrow().position();
            SpacePos aside = there.plus(new Vec3d(0, 0, 25));
            sky.same(List.of(id(shaped)), objects(sky, aside, 6, type -> true), "by the radius of its type");
            sky.same(Set.of(id(shaped), id(point)), Set.copyOf(objects(sky, aside, 25, type -> true)), "both");
            sky.same(List.of(id(point)), objects(sky, aside, 25, TestDeclarations.PROBE::equals), "by type");
            sky.same(List.of(), objects(sky, aside, 4, type -> true), "too far");
            // Immobile, aucune marge ne l'élargit : l'index doit connaître le rayon de son type.
            Ref fixed = sky.object(SHAPED, sky.fixed(0, -5000, 0), data);
            sky.same(List.of(id(fixed)), objects(sky, sky.at(0, -5025, 0), 6, type -> true), "a fixed one, by its type");
            Ref around = sky.zone(orbit, 100);
            Ref inner = sky.zone(orbit, 30);
            Ref still = sky.zone(sky.fixed(0, 5000, 0), 100);
            sky.same(List.of(id(inner), id(around)), zones(sky, aside), "the smallest first");
            sky.same(List.of(id(around)), zones(sky, there.plus(new Vec3d(0, 0, 31))), "the large one only");
            sky.same(List.of(id(still)), zones(sky, sky.at(0, 5100, 0)), "on the edge");
            sky.same(List.of(), zones(sky, sky.at(0, 5100.1, 0)), "over the edge");
            sky.space.zones().setShape(id(still), ZoneShapes.sphere(200));
            sky.same(List.of(id(still)), zones(sky, sky.at(0, 5100.1, 0)), "after it grew");
        }
        helper.succeed();
    }

    /** Quelques zones sont regardées une à une, sans ranger tout l'univers pour elles ; au-delà, l'index sert. */
    @GameTest(template = "empty", batch = "spatialFewZones")
    public static void aFewZonesSortNothing(GameTestHelper helper) {
        SpaceServer.get().restartSpatial();
        try (Sky sky = new Sky(helper, "few_zones")) {
            sky.star(100);
            sky.point(500, 0, 0);
            Ref zone = sky.zone(sky.fixed(0, 0, 0), 50);
            sky.same(List.of(id(zone)), zones(sky, sky.at(0, 0, 49)), "inside");
            sky.same(List.of(), zones(sky, sky.at(0, 0, 51)), "outside");
            sky.same(0, SpaceServer.spatialSize(), "things sorted for one zone");
            sky.space.storage().batch(Durability.IMMEDIATE, batch -> {
                for (int i = 1; i <= 200; i++) {
                    sky.zone(sky.fixed(1000 * i, 0, 0), 50);
                }
            });
            sky.same(List.of(id(zone)), zones(sky, sky.at(0, 0, 49)), "inside, among many");
            long examined = SpaceServer.get().zonesExamined();
            sky.same(List.of(id(zone)), zones(sky, sky.at(0, 0, 49)), "inside, again");
            examined = SpaceServer.get().zonesExamined() - examined;
            sky.check(examined <= 3, examined + " of 201 zones looked at");
        }
        helper.succeed();
    }

    /** Les zones regardées une à une et celles que trouve l'index sont les mêmes, autour d'un repère qui tourne aussi. */
    @GameTest(template = "empty", batch = "spatialZonePaths")
    public static void zonesAreTheSameWithOrWithoutTheIndex(GameTestHelper helper) {
        SpaceServer.get().restartSpatial();
        try (Sky sky = new Sky(helper, "zone_paths")) {
            Ref star = sky.star(100);
            Ref ship = sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(0, 5000, 0)).create());
            Ref towed = sky.object(TestDeclarations.PROBE, new Anchor(ship, Motion.fixed(300, 0, 40)), new CompoundTag());
            Motion orbit = Motion.kepler(new OrbitElements(2000, 0.1, 0.3, 0, 0, 1, 1e5));
            List<Anchor> anchors = List.of(sky.fixed(0, 0, 0), sky.fixed(150, 0, 0), new Anchor(star, orbit),
                    new Anchor(ship, Motion.fixed(200, 0, 0)), new Anchor(ship, Motion.fixed(0, 0, -260)),
                    new Anchor(ship, orbit), new Anchor(ship, new Motion(BOLTED, "{}")),
                    new Anchor(ship, new Motion(BOLTED, "{\"told\":1}")), new Anchor(towed, Motion.fixed(90, 0, 0)),
                    new Anchor(towed, new Motion(BOLTED, "{}")));
            List<Ref> all = new ArrayList<>();
            for (int i = 0; i < anchors.size(); i++) {
                all.add(sky.zone(anchors.get(i), 60 + 7 * i));
            }
            // Quelqu'un cherche : tout est rangé avant que le vaisseau ne tourne, et entretenu ensuite.
            sky.space.spatial().within(sky.origin, 1, ref -> true);
            for (int turn = 0; turn < 8; turn++) {
                sky.space.vessels().drive(id(ship), new Pose(sky.at(0, 5000 + 10 * turn, 0),
                        Quat.axisAngle(new Vec3d(0.6, 0.8, 0), turn * Math.PI / 4), Vec3d.ZERO, Vec3d.ZERO));
                List<SpacePos> places = new ArrayList<>();
                for (int i = 0; i < all.size(); i++) {
                    SpacePos centre = sky.space.poseOf(all.get(i)).orElseThrow().position();
                    for (double far : new double[] {0, 40, 59 + 7 * i, 61 + 7 * i}) {
                        places.add(centre.plus(new Vec3d(far, 0, 0)));
                        places.add(centre.plus(new Vec3d(0, 0, -far)));
                    }
                }
                List<List<UUID>> sorted = places.stream().map(place -> zones(sky, place)).toList();
                sky.check(SpaceServer.spatialSize() > 0, "the index sleeps");
                for (int i = 0; i < all.size(); i++) {
                    sky.check(sorted.get(8 * i).contains(id(all.get(i))), "zone " + i + " is lost, turn " + turn);
                }
                SpaceServer.get().restartSpatial();
                List<List<UUID>> looked = places.stream().map(place -> zones(sky, place)).toList();
                sky.same(0, SpaceServer.spatialSize(), "things sorted for ten zones");
                sky.same(sorted, looked, "zones, turn " + turn);
                sky.space.spatial().within(sky.origin, 1, ref -> true);
            }
        }
        helper.succeed();
    }

    /** Une zone dont la loi lève : un relevé de plusieurs véhicules la calcule une fois, et le dit une fois au plus. */
    @GameTest(template = "empty", batch = "spatialBrokenLaw")
    public static void aZoneWhoseLawThrowsIsAskedOnceASurvey(GameTestHelper helper) {
        SpaceServer.get().restartSpatial();
        try (Logs logs = new Logs(); Sky sky = new Sky(helper, "broken_law")) {
            for (int i = 0; i < 6; i++) {
                sky.track(sky.space.vessels().request(TestDeclarations.SHIP).free(sky.fixed(100 * i, 0, 0)).create());
            }
            sky.zone(new Anchor(Ref.system(sky.system), new Motion(JUMPING, "{}")), 50);
            stumbles = Integer.MAX_VALUE;
            for (int survey = 1; survey <= 3; survey++) {
                int before = jumps;
                SpaceServer.get().sampleZones();
                sky.same(0, SpaceServer.spatialSize(), "things sorted for one zone");
                sky.same(1, jumps - before, "how often its law was asked by survey " + survey);
                sky.same(1, logs.count("this law is broken on purpose"), "times it was said after survey " + survey);
            }
        } finally {
            stumbles = 0;
        }
        helper.succeed();
    }

    private static List<UUID> objects(Sky sky, SpacePos centre, double radius, java.util.function.Predicate<Id> types) {
        return sky.space.objects().within(centre, radius, types).stream().map(SpaceObject::id).toList();
    }

    private static List<UUID> zones(Sky sky, SpacePos at) {
        return sky.space.zones().at(at).stream().map(Zone::id).toList();
    }
}
