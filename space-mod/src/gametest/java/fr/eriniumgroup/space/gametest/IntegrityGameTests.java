package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.VisibilityFilter;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.client.ObjectView;
import fr.eriniumgroup.space.api.client.RegionView;
import fr.eriniumgroup.space.api.client.VesselView;
import fr.eriniumgroup.space.api.damage.ComponentBrokenEvent;
import fr.eriniumgroup.space.api.damage.DamageContext;
import fr.eriniumgroup.space.api.damage.DamageReport;
import fr.eriniumgroup.space.api.damage.DamageReport.Status;
import fr.eriniumgroup.space.api.damage.DamageRequest;
import fr.eriniumgroup.space.api.damage.DamageRule;
import fr.eriniumgroup.space.api.damage.Debris;
import fr.eriniumgroup.space.api.damage.Destruction;
import fr.eriniumgroup.space.api.damage.DestructionContext;
import fr.eriniumgroup.space.api.damage.DestructionRule;
import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.api.damage.IntegrityLayout;
import fr.eriniumgroup.space.api.damage.IntegrityService;
import fr.eriniumgroup.space.api.damage.SpaceDamageEvent;
import fr.eriniumgroup.space.api.damage.SpaceDestructionEvent;
import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.event.ObjectRemoveEvent;
import fr.eriniumgroup.space.api.event.ObjectRemovedEvent;
import fr.eriniumgroup.space.api.event.VesselBodyLostEvent;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.settings.BodySettings;
import fr.eriniumgroup.space.api.spatial.CollisionResponse;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.PhysicalProfileRule;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.view.ViewSync;
import fr.eriniumgroup.space.server.SpaceServer;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les points des choses, les coups, la destruction et ce qu'en sait un client, par la seule API des mods. Les réglages, les
 * règles et les écouteurs valent pour tout le serveur : chaque essai a son lot à lui, et son système vide.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class IntegrityGameTests {
    /** Deux sortes de dégât qu'un mod inventerait : le moteur n'en connaît aucune. */
    private static final Id BLAST = new Id(EriniumSpace.ID, "test_blast");
    private static final Id ACID = new Id(EriniumSpace.ID, "test_acid");

    /** Le plan que la règle d'essai donne à une chose. */
    private static final Map<Ref, PhysicalProfile> PROFILES = new HashMap<>();
    /** Ce que font d'un coup reçu par une chose les deux règles d'essai, dans cet ordre. */
    private static final Map<Ref, UnaryOperator<DamageContext>> FIRST = new HashMap<>();
    private static final Map<Ref, UnaryOperator<DamageContext>> LAST = new HashMap<>();
    /** Ce que répondent, dans cet ordre, les deux règles d'essai sur la destruction d'une chose. */
    private static final Map<Ref, Function<DestructionContext, Destruction>> DECIDES = new HashMap<>();
    private static final Map<Ref, Function<DestructionContext, Destruction>> ELSE = new HashMap<>();
    /** Ce que répond la règle d'essai au choc d'une chose. */
    private static final Map<Ref, Function<CollisionEvent, CollisionResponse>> MEETS = new HashMap<>();
    /** Les choses que le filtre d'essai cache, et celles dont il cache les points. */
    private static final Set<Ref> HIDDEN = new HashSet<>();
    private static final Set<Ref> SEALED = new HashSet<>();
    private static int sites;
    /** Celui de l'essai en cours : un essai qui n'a pas fini à temps n'a rien rendu. */
    private static Site current;

    private IntegrityGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.physicalProfile(new PhysicalProfileRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_integrity_profile");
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
        // Déclarées à l'envers : c'est le rang qui compte.
        event.damageRule(rule("test_last_hit", 10, LAST));
        event.damageRule(rule("test_first_hit", -10, FIRST));
        event.destructionRule(decision("test_else", -10, ELSE));
        event.destructionRule(decision("test_decides", 10, DECIDES));
        event.collisionRule(new CollisionRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_hurting");
            }

            @Override
            public int priority() {
                return 0;
            }

            @Override
            public Optional<CollisionResponse> respond(CollisionEvent hit) {
                return Optional.ofNullable(MEETS.getOrDefault(hit.first(), MEETS.get(hit.second())))
                        .map(answer -> answer.apply(hit));
            }
        });
        event.visibilityFilter(new VisibilityFilter() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_integrity_filter");
            }

            @Override
            public boolean thing(ServerPlayer player, Ref thing) {
                return !HIDDEN.contains(thing);
            }

            @Override
            public boolean thingField(ServerPlayer player, Ref thing, Id field) {
                return !field.equals(INTEGRITY) || !SEALED.contains(thing);
            }
        });
    }

    private static DamageRule rule(String name, int priority, Map<Ref, UnaryOperator<DamageContext>> answers) {
        return new DamageRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, name);
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public DamageContext adjust(DamageContext hit) {
                return answers.getOrDefault(hit.target(), UnaryOperator.identity()).apply(hit);
            }
        };
    }

    private static DestructionRule decision(String name, int priority,
            Map<Ref, Function<DestructionContext, Destruction>> answers) {
        return new DestructionRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, name);
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public Optional<Destruction> decide(DestructionContext hit) {
                return Optional.ofNullable(answers.get(hit.target())).map(answer -> answer.apply(hit));
            }
        };
    }

    /** Donne des points à cette chose, pour l'essai d'une autre classe ; {@code null} les lui reprend. */
    static void dress(SpaceService space, Ref ref, IntegrityLayout layout) {
        if (layout == null) {
            PROFILES.remove(ref);
        } else {
            PROFILES.put(ref, PhysicalProfile.builder().integrity(layout).build());
        }
        space.spatial().refresh(ref);
    }

    /** Un système vide, ce que l'essai y pose, et ce qu'on lui en dit. */
    private static final class Site {
        final GameTestHelper helper;
        final SpaceService space;
        final Id system;
        final SpacePos origin;
        final List<Runnable> left = new ArrayList<>();
        private final Set<UUID> before;
        private boolean closed;

        Site(GameTestHelper helper, String name) {
            if (current != null) {
                current.close();
            }
            current = this;
            Settings.reset();
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.system = new Id(EriniumSpace.ID, "integrity_" + name + "_" + ++sites);
            this.origin = SpacePos.origin(system);
            space.bodies().putSystems(List.of(StarSystem.builder(system).build()));
            left.add(() -> space.bodies().removeSystem(system));
            this.before = objects();
            left.add(() -> debris().forEach(object -> space.objects().remove(object.id())));
        }

        IntegrityService integrity() {
            return space.integrity();
        }

        private Set<UUID> objects() {
            Set<UUID> all = new HashSet<>();
            space.objects().all().forEach(object -> all.add(object.id()));
            return all;
        }

        /** Les objets de ce système que l'essai n'a pas posés lui-même, dans l'ordre de leur numéro. */
        List<SpaceObject> debris() {
            return space.objects().all().stream().filter(object -> !before.contains(object.id()))
                    .filter(object -> space.poseOf(Ref.object(object.id()))
                            .filter(pose -> pose.position().system().equals(system)).isPresent())
                    .sorted(Comparator.comparingInt(object -> object.data().getInt("N"))).toList();
        }

        <T extends Event> void listen(Class<T> type, Consumer<T> listener) {
            Consumer<T> registered = listener::accept;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, registered);
            left.add(() -> MinecraftForge.EVENT_BUS.unregister(registered));
        }

        // Ce qu'on pose

        Anchor fixed(double x, double y, double z) {
            return new Anchor(Ref.system(system), Motion.fixed(x, y, z));
        }

        Ref object(double x, double y, double z) {
            UUID id = space.objects().spawn(TestDeclarations.PROBE, fixed(x, y, z), new CompoundTag(),
                    Double.POSITIVE_INFINITY).id();
            before.add(id);
            left.add(() -> space.objects().remove(id));
            return Ref.object(id);
        }

        /** Un objet de cent points, tous vitaux. */
        Ref target(double x) {
            Ref ref = object(x, 0, 0);
            dress(ref, plain(100));
            return ref;
        }

        /** Un véhicule libre dont un trajet dure autant de secondes. */
        Ref ship(double x, int trip) {
            return ship(TestDeclarations.SHIP, x, trip);
        }

        Ref ship(Id type, double x, int trip) {
            CompoundTag data = new CompoundTag();
            data.putInt("Mass", trip);
            UUID id = space.vessels().request(type).data(data).free(fixed(x, 0, 0)).create().id();
            left.add(() -> space.vessels().remove(id));
            return Ref.vessel(id);
        }

        Ref region(double x) {
            UUID id = space.regions().request(RegionGameTests.PLAIN).inSpace(new Id(EriniumSpace.ID, "test"), 1, 1)
                    .anchor(fixed(x, 0, 0)).create().id();
            left.add(() -> space.regions().remove(id));
            return Ref.region(id);
        }

        Ref zone(double x) {
            UUID id = space.zones().create(ZoneGameTests.COUNTING, fixed(x, 0, 0), ZoneShapes.sphere(3),
                    new CompoundTag()).id();
            left.add(() -> space.zones().remove(id));
            return Ref.zone(id);
        }

        /** Un astre qui attire, à cette place, avec ses propres réglages. */
        Ref body(String name, double x, Map<String, Object> settings) {
            Id id = new Id(EriniumSpace.ID, system.path() + "_" + name);
            Body.Builder body = Body.builder(id).system(system).radius(1000).gravity(5).sphereOfInfluence(100_000)
                    .motion(Motion.fixed(x, 0, 0));
            space.bodies().put(settings.isEmpty() ? body.build()
                    : BodySettings.KEY.set(body, new BodySettings(settings)).build());
            left.add(() -> space.bodies().remove(id, RemovalPolicy.REFUSE));
            return Ref.body(id);
        }

        void dress(Ref ref, IntegrityLayout layout) {
            IntegrityGameTests.dress(space, ref, layout);
        }

        /** L'heure de l'univers ne dépend plus que de l'essai. */
        void stopTime() {
            double rate = space.timeRate();
            double time = space.time();
            left.add(() -> {
                space.setTime(Math.max(time, space.time()));
                space.setTimeRate(rate);
            });
            space.setTimeRate(0);
        }

        // Ce qu'on en fait

        DamageReport hit(Ref ref, double points) {
            return integrity().damage(DamageRequest.builder(ref, BLAST).points(points).build());
        }

        DamageReport hit(Ref ref, double points, String component) {
            return integrity().damage(DamageRequest.builder(ref, BLAST).points(points).component(component).build());
        }

        double points(Ref ref, String component) {
            return integrity().of(ref).flatMap(now -> now.component(component)).map(Integrity.Component::points)
                    .orElse(Double.NaN);
        }

        /** Ce qui est écrit de cette chose dans la sauvegarde. */
        boolean written(Ref ref) {
            CachedStore store = SpaceServer.get().simulation().store();
            return store.shards("integrity").stream()
                    .anyMatch(shard -> store.readShard("integrity", shard).containsKey(ref.kind() + " " + ref.key()));
        }

        boolean exists(Ref ref) {
            UUID id = UUID.fromString(ref.key());
            return ref.kind().equals(Ref.VESSEL) ? space.vessels().get(id).isPresent() : space.objects().get(id).isPresent();
        }

        void check(boolean right, String wrong) {
            helper.assertTrue(right, wrong);
        }

        void same(Object expected, Object found, String what) {
            helper.assertTrue(expected.equals(found), what + ": " + found + " instead of " + expected);
        }

        void near(double expected, double found, String what) {
            helper.assertTrue(Math.abs(expected - found) <= 1e-6, what + ": " + found + " instead of " + expected);
        }

        void near(Vec3d expected, Vec3d found, String what) {
            helper.assertTrue(expected.minus(found).length() <= 1e-3, what + ": " + found + " instead of " + expected);
        }

        /** Une étape ; si elle échoue, tout est rendu avant qu'un autre essai ne commence. */
        Runnable step(Runnable work) {
            return () -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    close();
                    throw e;
                }
            };
        }

        void close() {
            if (closed) {
                return;
            }
            closed = true;
            FIRST.clear();
            LAST.clear();
            DECIDES.clear();
            ELSE.clear();
            MEETS.clear();
            HIDDEN.clear();
            SEALED.clear();
            for (int i = left.size() - 1; i >= 0; i--) {
                try {
                    left.get(i).run();
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.debug("already gone", e);
                }
            }
            PROFILES.clear();
            Settings.reset();
        }
    }

    /** Un essai d'un seul tenant : tout est rendu à la fin, réussi ou non. */
    private static void on(GameTestHelper helper, String name, Consumer<Site> test) {
        Site site = new Site(helper, name);
        try {
            test.accept(site);
        } finally {
            site.close();
        }
        helper.succeed();
    }

    /** Une seule coque, vitale. */
    private static IntegrityLayout plain(double points) {
        return IntegrityLayout.builder().component("hull", points).vital().build();
    }

    private static Debris scrap(int number, Vec3d offset, Vec3d velocity, double lifetime) {
        CompoundTag data = new CompoundTag();
        data.putInt("N", number);
        return new Debris(TestDeclarations.PROBE, offset, velocity, data, lifetime);
    }

    private static List<Debris> scraps(int count) {
        List<Debris> scraps = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            scraps.add(scrap(i, new Vec3d(i, 1, 0), Vec3d.ZERO, 0));
        }
        return scraps;
    }

    // Les coups

    @GameTest(template = "empty", batch = "integrity_undeclared")
    public static void anUndeclaredVesselCannotBeHurt(GameTestHelper helper) {
        on(helper, "undeclared", site -> {
            Ref ship = site.ship(0, 30);
            long before = SpaceServer.integrityWork();
            DamageReport report = site.hit(ship, 1e9);
            site.same(Status.NO_INTEGRITY, report.status(), "a hit on a vessel without points");
            site.check(site.integrity().of(ship).isEmpty() && site.integrity().repair(ship, "hull", 5) == 0
                    && !site.integrity().set(ship, "hull", 5) && !site.integrity().reset(ship), "it has points");
            site.check(!site.written(ship) && SpaceServer.integrityWork() == before, "something was done for it");
            site.check(!site.space.vessels().get(UUID.fromString(ship.key())).orElseThrow().wrecked(), "it is a wreck");
            for (Ref nothing : List.of(Ref.vessel(UUID.randomUUID()), Ref.system(site.system), new Ref(Ref.OBJECT, "?"))) {
                site.same(Status.UNKNOWN_TARGET, site.hit(nothing, 5).status(), "a hit on " + nothing);
            }
        });
    }

    /** Ce que dit le cahier d'où vont les points, du coup jusqu'au rapport. */
    @GameTest(template = "empty", batch = "integrity_where")
    public static void theReportSaysWhereThePointsWent(GameTestHelper helper) {
        on(helper, "where", site -> {
            Ref ship = site.ship(0, 30);
            site.dress(ship, IntegrityLayout.builder().component("hull", 100).vital().component("engine", 50)
                    .component("shield", 30).absorbsFirst().component("seal", 20).absorbsFirst(ACID).build());
            DamageReport report = site.hit(ship, 45, "engine");
            site.same(Status.APPLIED, report.status(), "the status");
            site.same(List.of(new DamageReport.Component("shield", 30, 0, true),
                    new DamageReport.Component("engine", 15, 35, false)), report.components(), "who took the first one");
            report = site.hit(ship, 60, "engine");
            site.same(List.of(new DamageReport.Component("shield", 0, 0, false),
                    new DamageReport.Component("engine", 35, 0, true)), report.components(),
                    "what is more than the engine has is lost");
            site.same(35.0, report.dealt(), "dealt");
            report = site.integrity().damage(DamageRequest.builder(ship, ACID).points(25).build());
            site.same(List.of(new DamageReport.Component("shield", 0, 0, false),
                    new DamageReport.Component("seal", 20, 0, true), new DamageReport.Component("hull", 5, 95, false)),
                    report.components(), "who took the acid");
            site.same(60.0, site.hit(ship, 60).component("hull").orElseThrow().dealt(), "the next one that is not broken");
        });
    }

    @GameTest(template = "empty", batch = "integrity_rules")
    public static void rulesRunInPriorityOrder(GameTestHelper helper) {
        on(helper, "rules", site -> {
            Ref target = site.target(0);
            FIRST.put(target, hit -> hit.withPoints(hit.points() + 5));
            LAST.put(target, hit -> hit.scaled(2));
            List<Double> heard = new ArrayList<>();
            site.listen(SpaceDamageEvent.class, hit -> heard.add(hit.hit().points()));
            DamageReport report = site.hit(target, 10);
            site.same(List.of(10.0, 30.0, 30.0), List.of(report.requested(), report.retained(), report.dealt()),
                    "asked, kept and dealt");
            site.same(List.of(30.0), heard, "what the event says");
            Settings.hold(SpaceConfig.DAMAGE_MULTIPLIER, 0.5);
            site.same(15.0, site.hit(target, 10).dealt(), "halved once the rules have spoken");
            site.near(55, site.points(target, "hull"), "what is left");
        });
    }

    @GameTest(template = "empty", batch = "integrity_cancelled")
    public static void aCancelledHitChangesNothing(GameTestHelper helper) {
        on(helper, "cancelled", site -> {
            SpaceServer.get().restartSpatial();
            Ref target = site.target(0);
            Consumer<SpaceDamageEvent>[] answer = consumers(hit -> hit.setCanceled(true));
            site.listen(SpaceDamageEvent.class, hit -> answer[0].accept(hit));
            DamageReport report = site.hit(target, 500);
            site.same(Status.CANCELLED, report.status(), "a cancelled hit");
            site.same(List.of(), report.components(), "components it reached");
            try (Logs logs = new Logs()) {
                answer[0] = hit -> {
                    throw new IllegalStateException("a listener that breaks");
                };
                for (int i = 0; i < 3; i++) {
                    site.same(Status.CANCELLED, site.hit(target, 500).status(), "a hit its listener breaks");
                }
                site.same(1, logs.count("a listener that breaks"), "times it was said");
            }
            site.check(site.points(target, "hull") == 100 && !site.written(target) && site.exists(target), "it was hurt");
            answer[0] = hit -> {
            };
            site.same(Status.DESTROYED, site.hit(target, 500).status(), "nobody cancels it any more");
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> Consumer<T>[] consumers(Consumer<T> first) {
        return new Consumer[] {first};
    }

    @GameTest(template = "empty", batch = "integrity_nan")
    public static void aRuleReturningNaNIsIgnored(GameTestHelper helper) {
        on(helper, "nan", site -> {
            SpaceServer.get().restartSpatial();
            Ref target = site.target(0);
            Ref other = site.target(100);
            LAST.put(target, hit -> hit.withPoints(hit.points() * 2));
            List<UnaryOperator<DamageContext>> broken = List.of(hit -> hit.withPoints(Double.NaN),
                    hit -> hit.scaled(Double.POSITIVE_INFINITY),
                    hit -> new DamageContext(hit.request(), hit.integrity(), Double.NaN),
                    hit -> new DamageContext(DamageRequest.builder(other, BLAST).points(1).build(), hit.integrity(), 50),
                    hit -> null);
            try (Logs logs = new Logs()) {
                for (UnaryOperator<DamageContext> rule : broken) {
                    FIRST.put(target, rule);
                    site.same(6.0, site.hit(target, 3).dealt(), "the other rule, alone");
                }
                site.same(1, logs.said("test_first_hit"), "times it was said");
            }
            site.near(70, site.points(target, "hull"), "what is left");
            site.near(100, site.points(other, "hull"), "the thing it speaks of instead");
        });
    }

    @GameTest(template = "empty", batch = "integrity_armour")
    public static void anArmourStrongerThanTheHitTakesItAll(GameTestHelper helper) {
        on(helper, "armour", site -> {
            Ref target = site.target(0);
            FIRST.put(target, hit -> hit.withPoints(hit.points() - 50));
            int[] heard = new int[1];
            site.listen(SpaceDamageEvent.class, hit -> heard[0]++);
            DamageReport report = site.hit(target, 20);
            site.same(Status.APPLIED, report.status(), "a hit its armour takes");
            site.check(report.retained() == 0 && report.components().isEmpty() && heard[0] == 0, "something was left: " + report);
            site.near(100, site.points(target, "hull"), "never more than it had");
            site.same(20.0, site.hit(target, 70).dealt(), "what goes through");
        });
    }

    /** Une règle qui frappe elle-même la chose, puis la retire : le coup du dehors relit ce qui en reste. */
    @GameTest(template = "empty", batch = "integrity_nested")
    public static void aHitReadsWhatItsRulesLeft(GameTestHelper helper) {
        on(helper, "nested", site -> {
            Ref target = site.target(0);
            List<Status> inner = new ArrayList<>();
            boolean[] once = new boolean[1];
            FIRST.put(target, hit -> {
                if (!once[0]) {
                    once[0] = true;
                    inner.add(site.hit(target, 30).status());
                }
                return hit;
            });
            List<Double> seen = new ArrayList<>();
            site.listen(SpaceDamageEvent.class, hit -> {
                if (hit.target().equals(target)) {
                    seen.add(hit.hit().integrity().component("hull").orElseThrow().points());
                }
            });
            DamageReport report = site.hit(target, 60);
            site.same(List.of(Status.APPLIED), inner, "the hit of the rule");
            site.same(List.of(100.0, 70.0), seen, "what the thing had, told with each hit");
            site.near(10, report.component("hull").orElseThrow().left(), "both are taken");
            // Le second l'achève : le premier apprend qu'il n'y a plus rien à frapper.
            once[0] = false;
            report = site.hit(target, 5);
            site.same(List.of(Status.APPLIED, Status.DESTROYED), inner, "the one that ends it");
            site.same(Status.UNKNOWN_TARGET, report.status(), "the one it came from");
            Ref gone = site.target(10);
            FIRST.put(gone, hit -> {
                site.space.objects().remove(UUID.fromString(gone.key()));
                return hit;
            });
            site.same(Status.UNKNOWN_TARGET, site.hit(gone, 5).status(), "a rule that removes its target");
            Ref heard = site.target(20);
            site.listen(SpaceDamageEvent.class, hit -> {
                if (hit.target().equals(heard)) {
                    site.space.objects().remove(UUID.fromString(heard.key()));
                }
            });
            site.same(Status.UNKNOWN_TARGET, site.hit(heard, 5).status(), "a listener that removes its target");
            site.check(!site.written(gone) && !site.written(heard), "something is written of what is gone");
        });
    }

    /** Deux choses qui se rendent leurs coups sans fin, et une qui en répand beaucoup d'un coup. */
    @GameTest(template = "empty", batch = "integrity_chain")
    public static void hitsThatSetOffHitsEnd(GameTestHelper helper) {
        on(helper, "chain", site -> {
            SpaceServer.get().restartSpatial();
            Ref one = site.object(0, 0, 0);
            Ref other = site.object(10, 0, 0);
            site.dress(one, plain(1e6));
            site.dress(other, plain(1e6));
            FIRST.put(one, hit -> {
                site.hit(other, 1);
                return hit;
            });
            FIRST.put(other, hit -> {
                site.hit(one, 1);
                return hit;
            });
            try (Logs logs = new Logs()) {
                site.same(Status.APPLIED, site.hit(one, 1).status(), "the first hit");
                site.near(257, 2e6 - site.points(one, "hull") - site.points(other, "hull"), "one hit, and the 256 it set off");
                site.hit(one, 1);
                site.same(1, logs.said("damage.maxChain"), "times it was said");
            }
            Settings.hold(SpaceConfig.DAMAGE_MAX_CHAIN, 3);
            site.integrity().reset(one);
            site.integrity().reset(other);
            site.hit(one, 1);
            site.near(4, 2e6 - site.points(one, "hull") - site.points(other, "hull"), "three at most");
        });
    }

    @GameTest(template = "empty", batch = "integrity_no_chain_limit")
    public static void zeroLetsAHitSetOffAnyNumber(GameTestHelper helper) {
        on(helper, "no_chain_limit", site -> {
            Ref one = site.target(0);
            Ref other = site.object(10, 0, 0);
            site.dress(other, plain(1e6));
            FIRST.put(one, hit -> {
                for (int i = 0; i < 400; i++) {
                    site.hit(other, 1);
                }
                return hit;
            });
            Settings.hold(SpaceConfig.DAMAGE_MAX_CHAIN, 300);
            site.hit(one, 1);
            site.near(1e6 - 300, site.points(other, "hull"), "no more than the limit");
            Settings.hold(SpaceConfig.DAMAGE_MAX_CHAIN, 0);
            site.hit(one, 1);
            site.near(1e6 - 700, site.points(other, "hull"), "zero is no limit");
        });
    }

    // Les réglages

    @GameTest(template = "empty", batch = "integrity_energy")
    public static void anEnergyIsWorthWhatTheServerSays(GameTestHelper helper) {
        on(helper, "energy", site -> {
            Ref target = site.target(0);
            Function<Double, DamageReport> burn = joules -> site.integrity().damage(
                    DamageRequest.builder(target, BLAST).joules(joules).build());
            site.same(10.0, burn.apply(1e7).dealt(), "a point per megajoule");
            Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 2.5);
            site.same(25.0, burn.apply(1e7).requested(), "two and a half");
            Settings.hold(SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, 0);
            DamageReport nothing = burn.apply(1e30);
            site.check(nothing.status() == Status.APPLIED && nothing.requested() == 0 && nothing.dealt() == 0,
                    "zero takes points: " + nothing);
            site.same(5.0, site.hit(target, 5).dealt(), "points are points");
            site.near(60, site.points(target, "hull"), "what is left");
        });
    }

    @GameTest(template = "empty", batch = "integrity_multiplier")
    public static void aZeroMultiplierHurtsNothing(GameTestHelper helper) {
        on(helper, "multiplier", site -> {
            Ref target = site.target(0);
            Settings.hold(SpaceConfig.DAMAGE_MULTIPLIER, 0);
            DamageReport report = site.hit(target, 1e9);
            site.check(report.status() == Status.APPLIED && report.requested() == 1e9 && report.retained() == 0,
                    "zero takes points: " + report);
            site.check(!site.written(target), "it was hurt");
            Settings.hold(SpaceConfig.DAMAGE_MULTIPLIER, 3);
            site.same(30.0, site.hit(target, 10).dealt(), "three times");
        });
    }

    /** Un astre, puis un monde, disent pour eux seuls si l'on y est blessé, et combien. */
    @GameTest(template = "empty", batch = "integrity_places")
    public static void aPlaceSaysWhetherItHurts(GameTestHelper helper) {
        on(helper, "places", site -> {
            site.body("calm", 0, Map.of("damage.enabled", false));
            site.body("harsh", 1e6, Map.of("damage.multiplier", 2.0));
            Ref calm = site.target(5000);
            Ref harsh = site.target(1e6 + 5000);
            Ref away = site.target(5e5);
            site.same(Status.CANCELLED, site.hit(calm, 10).status(), "a hit where nothing hurts");
            site.near(100, site.points(calm, "hull"), "its points");
            site.same(20.0, site.hit(harsh, 10).dealt(), "near the one that doubles");
            site.same(10.0, site.hit(away, 10).dealt(), "far from both");
            // Les soins passent encore.
            site.check(site.integrity().set(calm, "hull", 10) && site.integrity().repair(calm, "hull", 5) == 5, "no repair");
            Ref region = site.region(4e5);
            site.dress(region, plain(100));
            Id world = site.space.regions().get(UUID.fromString(region.key())).orElseThrow().dimension();
            site.space.settings().set("damage.enabled", world, false);
            site.same(Status.CANCELLED, site.hit(region, 10).status(), "a hit in the world that says no");
            site.same(10.0, site.hit(away, 10).dealt(), "elsewhere");
            site.space.settings().set("damage.enabled", world, true);
            site.same(10.0, site.hit(region, 10).dealt(), "the same world once it says yes");
        });
    }

    // La destruction

    @GameTest(template = "empty", batch = "integrity_wreck")
    public static void aBrokenVitalComponentWrecksTheVessel(GameTestHelper helper) {
        on(helper, "wreck", site -> {
            Ref ship = site.ship(0, 30);
            UUID id = UUID.fromString(ship.key());
            site.dress(ship, IntegrityLayout.builder().component("hull", 100).vital().component("core", 20).vital()
                    .component("engine", 50).build());
            List<String> broken = new ArrayList<>();
            List<UUID> lost = new ArrayList<>();
            site.listen(ComponentBrokenEvent.class, event -> broken.add(event.component()));
            site.listen(VesselBodyLostEvent.class, event -> lost.add(event.vessel().id()));
            site.same(Status.APPLIED, site.hit(ship, 50, "engine").status(), "a component that is not vital");
            site.same(Status.APPLIED, site.hit(ship, 20, "core").status(), "one of the two vital ones");
            site.check(!site.space.vessels().get(id).orElseThrow().wrecked(), "a wreck too soon");
            DamageReport report = site.hit(ship, 100, "hull");
            site.same(Status.DESTROYED, report.status(), "the last vital one");
            site.same(Optional.of(Destruction.WRECK), report.destruction(), "what became of it");
            site.same(List.of("engine", "core", "hull"), broken, "the components that broke");
            site.same(List.of(id), lost, "wrecks that were said");
            site.check(site.space.vessels().get(id).orElseThrow().wrecked(), "it is not a wreck");
            // Une épave se frappe encore, mais n'est pas détruite deux fois.
            report = site.hit(ship, 5);
            site.check(report.status() == Status.APPLIED && report.destruction().isEmpty() && lost.size() == 1,
                    "destroyed again: " + report);
            SpaceServer.get().restartIntegrity();
            site.near(0, site.points(ship, "hull"), "its hull after a restart");
        });
    }

    @GameTest(template = "empty", batch = "integrity_wreck_repaired")
    public static void aRepairedWreckIsNotDestroyedByTheNextScratch(GameTestHelper helper) {
        on(helper, "wreck_repaired", site -> {
            Ref ship = site.ship(0, 30);
            UUID id = UUID.fromString(ship.key());
            site.dress(ship, IntegrityLayout.builder().component("hull", 100).vital().component("engine", 50).build());
            site.hit(ship, 30, "engine");
            site.hit(ship, 100, "hull");
            site.same(40.0, site.integrity().repair(ship, "hull", 40), "points given back");
            site.check(site.space.vessels().get(id).orElseThrow().wrecked(), "points alone raised the wreck");
            site.hit(ship, 40, "hull");
            site.space.vessels().repair(id);
            site.check(!site.space.vessels().get(id).orElseThrow().wrecked(), "still a wreck");
            site.near(100, site.points(ship, "hull"), "its vital component");
            site.near(20, site.points(ship, "engine"), "the other one, as it was");
            site.same(Status.APPLIED, site.hit(ship, 1).status(), "a scratch");
            site.check(!site.space.vessels().get(id).orElseThrow().wrecked(), "a wreck again");
            site.integrity().set(ship, "hull", 0);
            site.space.vessels().repair(id);
            site.near(100, site.points(ship, "hull"), "a vessel at zero that was no wreck");
        });
    }

    /** Une épave en trajet n'arrive pas : elle dérive d'où elle est. Une épave sans corps en est une aussi par l'API. */
    @GameTest(template = "empty", batch = "integrity_wreck_trip", timeoutTicks = 200)
    public static void aVesselWreckedOnItsWayDrifts(GameTestHelper helper) {
        Site site = new Site(helper, "wreck_trip");
        Ref goal = site.target(1_000_000);
        Ref ship = site.ship(0, 10_000);
        UUID id = UUID.fromString(ship.key());
        Vec3d[] at = new Vec3d[1];
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    site.dress(ship, plain(100));
                    site.space.vessels().travel(id, Destination.object(UUID.fromString(goal.key())));
                }))
                .thenIdle(20)
                .thenExecute(site.step(() -> {
                    at[0] = site.space.poseOf(ship).orElseThrow().position().relativeTo(site.origin);
                    site.check(at[0].x() > 0, "it did not leave");
                    site.same(Status.DESTROYED, site.hit(ship, 100).status(), "the hit");
                    site.check(site.space.vessels().get(id).orElseThrow().state() instanceof VesselState.Free,
                            "still on its way: " + site.space.vessels().get(id).orElseThrow().state());
                    site.near(at[0], site.space.poseOf(ship).orElseThrow().position().relativeTo(site.origin), "where it is");
                    Ref other = site.ship(50, 30);
                    site.check(site.space.vessels().wreck(UUID.fromString(other.key())).wrecked(),
                            "a vessel without a body cannot be a wreck");
                    site.check(!site.space.vessels().repair(UUID.fromString(other.key())).wrecked(), "nor be repaired");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "integrity_debris")
    public static void aDestroyedObjectLeavesItsDebris(GameTestHelper helper) {
        on(helper, "debris", site -> {
            Ref target = site.target(100);
            site.check(site.space.spatial().setVelocity(target, new Vec3d(10, 0, 0)), "it does not move");
            List<Debris> scraps = List.of(scrap(1, new Vec3d(1, 0, 0), new Vec3d(0, 5, 0), 60),
                    scrap(2, new Vec3d(0, 2, 0), new Vec3d(0, 0, -3), 0), scrap(3, Vec3d.ZERO, Vec3d.ZERO, 0));
            DECIDES.put(target, hit -> hit.usual().map(usual -> usual.leaving(scraps)).orElse(null));
            List<Ref> gone = new ArrayList<>();
            site.listen(ObjectRemovedEvent.class, event -> gone.add(Ref.object(event.object().id())));
            site.same(Status.APPLIED, site.hit(target, 99).status(), "almost");
            site.same(0, site.debris().size(), "debris of what still stands");
            Vec3d at = site.space.poseOf(target).orElseThrow().position().relativeTo(site.origin);
            DamageReport report = site.hit(target, 99);
            site.same(Status.DESTROYED, report.status(), "the last hit");
            site.same(Destruction.Fate.REMOVE, report.destruction().orElseThrow().fate(), "what became of it");
            site.check(!site.exists(target) && !site.written(target), "it is still there");
            site.same(List.of(target), gone, "what was said gone");
            List<SpaceObject> debris = site.debris();
            site.same(3, debris.size(), "debris");
            for (int i = 0; i < 3; i++) {
                Pose pose = site.space.poseOf(Ref.object(debris.get(i).id())).orElseThrow();
                site.near(at.plus(scraps.get(i).offset()), pose.position().relativeTo(site.origin), "where debris " + i + " is");
                site.near(new Vec3d(10, 0, 0).plus(scraps.get(i).velocity()), pose.velocity(), "the velocity of debris " + i);
            }
            site.near(site.space.time() + 60, debris.get(0).expiresAt(), "when the first one goes");
            site.same(Double.POSITIVE_INFINITY, debris.get(1).expiresAt(), "zero lasts for ever");
        });
    }

    /** Ce qu'on dit d'un débris est dans les axes de la chose ; près d'un astre, il part sur une orbite. */
    @GameTest(template = "empty", batch = "integrity_debris_axes")
    public static void debrisFollowTheAxesOfTheThing(GameTestHelper helper) {
        on(helper, "debris_axes", site -> {
            site.body("planet", 0, Map.of());
            Ref ship = site.ship(0, 30);
            site.dress(ship, plain(10));
            Quat turned = Quat.axisAngle(new Vec3d(0, 1, 0), Math.PI / 2);
            Vec3d at = new Vec3d(0, 0, 9000);
            Vec3d moving = new Vec3d(0, 20, 0);
            site.space.vessels().drive(UUID.fromString(ship.key()),
                    new Pose(site.origin.plus(at), turned, moving, Vec3d.ZERO));
            Vec3d offset = new Vec3d(30, 0, 0);
            Vec3d away = new Vec3d(4, 0, 0);
            DECIDES.put(ship, hit -> Destruction.WRECK.leaving(scrap(1, offset, away, 0)));
            site.hit(ship, 10);
            site.same(1, site.debris().size(), "debris");
            SpaceObject debris = site.debris().get(0);
            Pose pose = site.space.poseOf(Ref.object(debris.id())).orElseThrow();
            site.near(at.plus(turned.rotate(offset)), pose.position().relativeTo(site.origin), "where it is");
            site.near(moving.plus(turned.rotate(away)), pose.velocity(), "its velocity");
            site.same(Ref.BODY, debris.anchor().around().kind(), "what it goes around");
        });
    }

    @GameTest(template = "empty", batch = "integrity_debris_limit")
    public static void debrisStopAtTheLimitOfTheServer(GameTestHelper helper) {
        on(helper, "debris_limit", site -> {
            SpaceServer.get().restartSpatial();
            Settings.hold(SpaceConfig.DAMAGE_MAX_DEBRIS, 2);
            Ref target = site.target(0);
            List<Debris> mixed = new ArrayList<>(scraps(4));
            mixed.add(0, new Debris(new Id(EriniumSpace.ID, "nobody_declares_this"), Vec3d.ZERO, Vec3d.ZERO));
            DECIDES.put(target, hit -> Destruction.REMOVE.leaving(mixed));
            try (Logs logs = new Logs()) {
                site.same(Status.DESTROYED, site.hit(target, 100).status(), "a type nobody declares");
                site.same(1, logs.said("nobody_declares_this"), "times the unknown type was said");
                site.check(logs.said("3 debris") == 1, "how many were left out was not said");
            }
            site.same(1, site.debris().size(), "the first two, of which one is unknown");
            Settings.hold(SpaceConfig.DAMAGE_MAX_DEBRIS, 0);
            Ref next = site.target(10);
            DECIDES.put(next, hit -> Destruction.REMOVE.leaving(scraps(100)));
            site.hit(next, 100);
            site.same(101, site.debris().size(), "zero is no limit");
        });
    }

    /** La chose est frappée encore à chaque moment de sa destruction, par une règle et par des écouteurs. */
    @GameTest(template = "empty", batch = "integrity_twice")
    public static void aRuleThatDestroysTwiceDestroysOnce(GameTestHelper helper) {
        on(helper, "twice", site -> {
            Ref target = site.target(0);
            List<Status> inner = new ArrayList<>();
            int[] said = new int[2];
            Runnable again = () -> inner.add(site.hit(target, 1000).status());
            DECIDES.put(target, hit -> {
                again.run();
                return Destruction.REMOVE.leaving(scraps(1));
            });
            site.listen(SpaceDestructionEvent.class, event -> {
                said[0]++;
                again.run();
            });
            site.listen(ObjectRemoveEvent.class, event -> again.run());
            site.listen(ObjectRemovedEvent.class, event -> {
                said[1]++;
                again.run();
            });
            DamageReport report = site.hit(target, 5);
            site.same(Status.DESTROYED, report.status(), "the hit");
            site.same(List.of(Status.APPLIED, Status.DESTROYED, Status.DESTROYED, Status.DESTROYED), inner,
                    "the hits on what is being destroyed");
            site.check(said[0] == 1 && said[1] == 1, "said " + said[0] + " and " + said[1] + " times");
            site.same(1, site.debris().size(), "debris");
            site.same(Status.UNKNOWN_TARGET, site.hit(target, 5).status(), "a hit on what is gone");
            // Une règle qui la retire elle-même : rien de plus n'est fait.
            Ref other = site.target(10);
            DECIDES.put(other, hit -> {
                site.space.objects().remove(UUID.fromString(other.key()));
                return Destruction.REMOVE.leaving(scraps(1));
            });
            report = site.hit(other, 5);
            site.check(report.status() == Status.DESTROYED && report.destruction().isEmpty(), "what it became: " + report);
            site.check(said[0] == 1 && site.debris().size() == 1, "it was destroyed once more");
        });
    }

    @GameTest(template = "empty", batch = "integrity_one_batch")
    public static void destructionAndDebrisAreOneBatch(GameTestHelper helper) {
        on(helper, "one_batch", site -> {
            SpaceServer.get().restartSpatial();
            Ref target = site.target(0);
            DECIDES.put(target, hit -> hit.usual().map(usual -> usual.leaving(scraps(3))).orElse(null));
            Consumer<ObjectRemoveEvent>[] answer = consumers(event -> {
                throw new IllegalStateException("a listener that breaks");
            });
            int[] gone = new int[1];
            List<Integer> debris = new ArrayList<>();
            site.listen(ObjectRemoveEvent.class, event -> answer[0].accept(event));
            site.listen(ObjectRemovedEvent.class, event -> {
                gone[0]++;
                debris.add(site.debris().size());
            });
            DamageReport report = site.hit(target, 100);
            site.check(report.status() == Status.APPLIED && report.destruction().isEmpty(), "what it became: " + report);
            site.check(site.exists(target) && site.debris().isEmpty() && gone[0] == 0, "half of it was done");
            site.near(0, site.points(target, "hull"), "what the hit took");
            answer[0] = event -> {
            };
            // Le lot d'un mod, qu'il abandonne une fois tout fait.
            site.integrity().set(target, "hull", 50);
            try {
                site.space.storage().batch(Durability.DEFERRED, batch -> {
                    site.same(Status.DESTROYED, site.hit(target, 100).status(), "inside the batch");
                    site.check(!site.exists(target) && site.debris().size() == 3, "not done inside the batch");
                    throw new IllegalStateException("given up");
                });
            } catch (IllegalStateException expected) {
                site.same("given up", expected.getMessage(), "why");
            }
            site.check(site.exists(target) && site.debris().isEmpty() && gone[0] == 0, "half of it is left");
            site.near(50, site.points(target, "hull"), "its points");
            site.check(site.written(target), "nothing is written of it any more");
            site.same(Status.DESTROYED, site.hit(target, 100).status(), "once more");
            site.check(!site.exists(target) && site.debris().size() == 3 && gone[0] == 1, "it was not done");
            site.same(List.of(3), debris, "debris already there when its removal is told");
        });
    }

    /** Annulée, la question ne revient qu'au coup suivant. */
    @GameTest(template = "empty", batch = "integrity_kept", timeoutTicks = 200)
    public static void aCancelledDestructionWaitsForTheNextHit(GameTestHelper helper) {
        Site site = new Site(helper, "kept");
        Ref target = site.target(0);
        int[] asked = new int[1];
        boolean[] stop = {true};
        site.listen(SpaceDestructionEvent.class, event -> {
            asked[0]++;
            event.setCanceled(stop[0]);
        });
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    DamageReport report = site.hit(target, 100);
                    site.check(report.status() == Status.APPLIED && report.destruction().isEmpty(), "what it became: " + report);
                    site.near(0, site.points(target, "hull"), "what is left");
                }))
                .thenIdle(10)
                .thenExecute(site.step(() -> {
                    site.check(site.exists(target) && asked[0] == 1, "asked " + asked[0] + " times");
                    stop[0] = false;
                    site.same(Status.DESTROYED, site.hit(target, 1).status(), "the next hit");
                    site.check(!site.exists(target), "it is still there");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    /** La question est posée à chaque coup : une règle peut détruire une chose qui n'a rien de vital, ou la garder. */
    @GameTest(template = "empty", batch = "integrity_decides")
    public static void theGreatestRuleDecides(GameTestHelper helper) {
        on(helper, "decides", site -> {
            Ref target = site.object(0, 0, 0);
            site.dress(target, IntegrityLayout.builder().component("hull", 100).build());
            List<Optional<Destruction>> usual = new ArrayList<>();
            List<Destruction> said = new ArrayList<>();
            site.listen(SpaceDestructionEvent.class, event -> said.add(event.destruction()));
            ELSE.put(target, hit -> Destruction.REMOVE);
            DECIDES.put(target, hit -> {
                usual.add(hit.usual());
                return hit.integrity().component("hull").orElseThrow().broken() ? null : Destruction.KEEP;
            });
            DamageReport report = site.hit(target, 10);
            site.check(site.exists(target) && report.status() == Status.APPLIED, "the other rule was obeyed: " + report);
            report = site.hit(target, 100);
            site.check(!site.exists(target) && report.status() == Status.DESTROYED, "the next rule was not asked: " + report);
            site.same(List.of(Optional.empty(), Optional.empty()), usual, "without a vital component, nothing is usual");
            site.same(List.of(Destruction.REMOVE), said, "what was said: nothing when there was nothing to destroy");
        });
    }

    @GameTest(template = "empty", batch = "integrity_region")
    public static void aRegionKeepsItsBlocks(GameTestHelper helper) {
        on(helper, "region", site -> {
            Ref region = site.region(0);
            UUID id = UUID.fromString(region.key());
            site.dress(region, plain(100));
            Box box = site.space.regions().get(id).orElseThrow().boxes().get(0);
            BlockPos at = new BlockPos((box.minX() + box.maxX()) / 2, 100, (box.minZ() + box.maxZ()) / 2);
            Id dimension = site.space.regions().get(id).orElseThrow().dimension();
            ServerLevel level = helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path())));
            level.getChunkAt(at);
            level.setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
            List<Destruction> said = new ArrayList<>();
            site.listen(SpaceDestructionEvent.class, event -> said.add(event.destruction()));
            DamageReport report = site.hit(region, 1000);
            site.same(Status.APPLIED, report.status(), "a region at zero");
            site.same(Optional.of(Destruction.KEEP), report.destruction(), "what became of it");
            site.same(List.of(Destruction.KEEP), said, "what was said");
            site.check(site.space.regions().get(id).isPresent() && level.getBlockState(at).is(Blocks.GOLD_BLOCK),
                    "the region or its block is gone");
            site.near(0, site.points(region, "hull"), "what is left");
            site.hit(region, 1);
            site.same(2, said.size(), "times it was said, one more hit later");
        });
    }

    // Ce qui est écrit

    @GameTest(template = "empty", batch = "integrity_removed")
    public static void removingAThingRemovesItsRecord(GameTestHelper helper) {
        on(helper, "removed", site -> {
            Ref object = site.target(0);
            Ref ship = site.ship(10, 30);
            Ref region = site.region(20);
            Ref zone = site.zone(30);
            Ref body = site.body("moon", 1e6, Map.of());
            Ref made = site.body("made", 2e6, Map.of());
            Ref expiring = site.target(40);
            List<Ref> all = List.of(object, ship, region, zone, body, made, expiring);
            for (Ref ref : all) {
                site.dress(ref, plain(100));
                site.same(10.0, site.hit(ref, 10).dealt(), "a hit on " + ref);
                site.check(site.written(ref), "nothing is written of " + ref);
            }
            site.space.objects().remove(UUID.fromString(object.key()));
            site.space.vessels().remove(UUID.fromString(ship.key()));
            site.space.regions().remove(UUID.fromString(region.key()));
            site.space.zones().remove(UUID.fromString(zone.key()));
            site.space.bodies().remove(Id.parse(body.key()), RemovalPolicy.REFUSE);
            // Annuler ce qui l'a fait naître le retire aussi.
            site.space.bodies().reset(Id.parse(made.key()));
            try {
                site.space.storage().batch(Durability.DEFERRED, batch -> {
                    site.space.objects().remove(UUID.fromString(expiring.key()));
                    throw new IllegalStateException("given up");
                });
            } catch (IllegalStateException expected) {
                site.near(90, site.points(expiring, "hull"), "the points of what stayed");
            }
            site.space.objects().remove(UUID.fromString(expiring.key()));
            for (Ref ref : all) {
                site.check(!site.written(ref), "something is left of " + ref);
                site.check(site.integrity().of(ref).isEmpty(), "it still has points: " + ref);
            }
        });
    }

    @GameTest(template = "empty", batch = "integrity_restart")
    public static void damageSurvivesARestart(GameTestHelper helper) {
        on(helper, "restart", site -> {
            site.stopTime();
            Ref target = site.object(0, 0, 0);
            site.dress(target, IntegrityLayout.builder().component("hull", 100).vital().component("shield", 50)
                    .regenerates(10, 5).build());
            site.hit(target, 30, "hull");
            site.hit(target, 40, "shield");
            Integrity before = site.integrity().of(target).orElseThrow();
            SpaceServer.get().restartIntegrity();
            site.same(before, site.integrity().of(target).orElseThrow(), "its points after a restart");
            site.near(70, site.points(target, "hull"), "its hull");
            site.space.setTime(site.space.time() + 6);
            SpaceServer.get().restartIntegrity();
            site.near(20, site.points(target, "shield"), "what came back, six seconds after the hit");
            site.check(site.integrity().reset(target) && !site.written(target), "a thing made intact is still written");
        });
    }

    /** La recharge suit l'heure de l'univers : arrêtée, avancée, reculée. Rien n'est écrit pour elle. */
    @GameTest(template = "empty", batch = "integrity_time", timeoutTicks = 200)
    public static void pointsComeBackInUniverseTime(GameTestHelper helper) {
        Site site = new Site(helper, "time");
        Ref target = site.object(0, 0, 0);
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    site.stopTime();
                    site.dress(target, IntegrityLayout.builder().component("shield", 100).vital().regenerates(10, 5).build());
                    site.hit(target, 80);
                }))
                .thenIdle(30)
                .thenExecute(site.step(() -> {
                    site.near(20, site.points(target, "shield"), "while the time is stopped");
                    double hit = site.space.time();
                    long written = SpaceServer.get().simulation().store().written();
                    site.space.setTime(hit + 5);
                    site.near(20, site.points(target, "shield"), "after the delay");
                    site.space.setTime(hit + 7);
                    site.near(40, site.points(target, "shield"), "two seconds later");
                    // Seule l'heure elle-même a été écrite.
                    site.check(SpaceServer.get().simulation().store().written() - written <= 2, "the recharge is written");
                    site.space.setTime(hit - 1000);
                    site.near(40, site.points(target, "shield"), "once the clock is set back");
                    site.space.setTime(hit - 999);
                    site.near(50, site.points(target, "shield"), "one second later");
                    SpaceServer.get().restartIntegrity();
                    site.near(50, site.points(target, "shield"), "after a restart");
                    site.hit(target, 10);
                    site.space.setTime(hit - 995);
                    site.near(40, site.points(target, "shield"), "a hit starts the delay again");
                    site.space.setTime(hit);
                    site.near(100, site.points(target, "shield"), "never more than its maximum");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    @GameTest(template = "empty", batch = "integrity_missing_mod")
    public static void aMissingModKeepsTheRecord(GameTestHelper helper) {
        on(helper, "missing_mod", site -> {
            Ref target = site.object(0, 0, 0);
            IntegrityLayout both = IntegrityLayout.builder().component("hull", 100).vital().component("engine", 50).build();
            site.dress(target, both);
            site.hit(target, 30, "hull");
            site.hit(target, 20, "engine");
            site.dress(target, null);
            site.same(Status.NO_INTEGRITY, site.hit(target, 1000).status(), "a hit while its mod is missing");
            SpaceServer.get().restartIntegrity();
            site.check(site.written(target) && site.integrity().of(target).isEmpty(), "its record while the mod is missing");
            // Une autre version du mod, sans moteur : ce qui en est écrit attend.
            site.dress(target, plain(200));
            site.near(140, site.points(target, "hull"), "the same share of a new maximum");
            site.hit(target, 10);
            site.integrity().reset(target);
            site.dress(target, both);
            site.near(100, site.points(target, "hull"), "what was made intact");
            site.near(30, site.points(target, "engine"), "the component that was missing");
        });
    }

    @GameTest(template = "empty", batch = "integrity_collision", timeoutTicks = 200)
    public static void aCollisionRuleCanHurt(GameTestHelper helper) {
        Site site = new Site(helper, "collision");
        Ref wall = site.object(0, 0, 0);
        Ref shot = site.object(-500, 0, 0);
        double[] energy = new double[1];
        List<Ref> gone = new ArrayList<>();
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    Settings.hold(SpaceConfig.COLLISIONS_IDLE_TICKS, 1);
                    Settings.hold(SpaceConfig.SECTOR_NANOS_PER_TICK, 0);
                    PROFILES.put(wall, PhysicalProfile.builder().shape(SpaceShapes.sphere(10)).mass(1e9)
                            .integrity(plain(100)).build());
                    PROFILES.put(shot, PhysicalProfile.builder().shape(SpaceShapes.sphere(1)).mass(1000).hits(Ref.OBJECT)
                            .integrity(plain(10)).build());
                    site.space.spatial().refresh(wall);
                    site.space.spatial().refresh(shot);
                    MEETS.put(shot, hit -> {
                        energy[0] = hit.energy().orElseThrow();
                        return CollisionResponse.builder()
                                .damage(DamageRequest.builder(wall, BLAST).joules(energy[0]).source(shot).impact(hit.position()).build())
                                .damage(DamageRequest.builder(shot, BLAST).points(10).build()).build();
                    });
                    site.listen(ObjectRemovedEvent.class, event -> gone.add(Ref.object(event.object().id())));
                    site.check(site.space.spatial().setVelocity(shot, new Vec3d(400, 0, 0)), "it does not fly");
                }))
                .thenIdle(60)
                .thenExecute(site.step(() -> {
                    site.check(energy[0] > 1e7, "they did not meet: " + energy[0]);
                    site.near(100 - energy[0] / 1e6, site.points(wall, "hull"), "the wall, a point per megajoule");
                    site.same(List.of(shot), gone, "what the answer destroyed");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    // Ce qu'en sait un client

    /** Ce que le client d'un joueur a reçu, lu par le code du client. */
    private static final class Screen {
        final ServerPlayer player;
        final ClientView client;

        Screen(Site site) {
            this.player = TestPlayers.connected(site.helper);
            this.client = new ClientView(bytes -> {
            }, site.space::time);
            site.left.add(() -> player.server.getPlayerList().remove(player));
        }

        /** Une mise à jour, telle qu'elle est partie. */
        SyncGameTests.Received sync() {
            SyncGameTests.sync(player);
            SyncGameTests.Received received = SyncGameTests.received(player);
            received.views().forEach(client::receive);
            return received;
        }

        Optional<Integrity> shown(Ref ref) {
            UUID id = UUID.fromString(ref.key());
            return ref.kind().equals(Ref.VESSEL)
                    ? client.vessels().stream().filter(view -> view.id().equals(id)).findFirst().flatMap(VesselView::integrity)
                    : ref.kind().equals(Ref.OBJECT)
                    ? client.objects().stream().filter(view -> view.id().equals(id)).findFirst().flatMap(ObjectView::integrity)
                    : client.regions().stream().filter(view -> view.id().equals(id)).findFirst().flatMap(RegionView::integrity);
        }
    }

    private static List<String> integrities(SyncGameTests.Received received) {
        return received.changes().stream().map(ViewSync.Change::entry)
                .filter(entry -> entry.kind() == ViewSync.Kind.INTEGRITY).map(ViewSync.Entry::id).toList();
    }

    @GameTest(template = "empty", batch = "integrity_sync_owner")
    public static void theOwnerSeesTheIntegrity(GameTestHelper helper) {
        on(helper, "sync_owner", site -> {
            site.stopTime();
            Screen screen = new Screen(site);
            Ref ship = site.ship(0, 30);
            Ref object = site.target(10);
            Ref region = site.region(20);
            Ref bare = site.object(30, 0, 0);
            site.space.vessels().transfer(UUID.fromString(ship.key()), Owner.player(screen.player.getUUID()));
            site.dress(ship, IntegrityLayout.builder().component("hull", 100).vital().component("shield", 50)
                    .regenerates(10, 2).absorbsFirst().build());
            site.dress(region, plain(300));
            site.hit(ship, 80);
            site.hit(region, 40);
            screen.sync();
            site.near(70, screen.shown(ship).flatMap(now -> now.component("hull")).orElseThrow(
                    () -> new net.minecraft.gametest.framework.GameTestAssertException("the client knows no hull")).points(),
                    "the hull on the client");
            for (Ref ref : List.of(ship, object, region)) {
                site.same(site.integrity().of(ref), screen.shown(ref), "what the client knows of " + ref);
            }
            site.same(Optional.empty(), screen.shown(bare), "the points of what has none");
            site.space.setTime(site.space.time() + 4);
            site.near(20, screen.shown(ship).orElseThrow().component("shield").orElseThrow().points(), "computed by the client");
            site.same(site.integrity().of(ship), screen.shown(ship), "what the client knows, later");
            site.dress(object, null);
            screen.sync();
            site.same(Optional.empty(), screen.shown(object), "its points once its mod gives it none");
        });
    }

    @GameTest(template = "empty", batch = "integrity_sync_hidden")
    public static void aHiddenThingNeverReachesTheClient(GameTestHelper helper) {
        on(helper, "sync_hidden", site -> {
            site.stopTime();
            Screen screen = new Screen(site);
            double left = 61.2345678;
            Map<Ref, ViewSync.Kind> things = Map.of(site.ship(0, 30), ViewSync.Kind.VESSEL, site.object(10, 0, 0),
                    ViewSync.Kind.OBJECT, site.region(20), ViewSync.Kind.REGION, site.zone(30), ViewSync.Kind.ZONE);
            things.keySet().forEach(ref -> {
                site.dress(ref, plain(100));
                site.integrity().set(ref, "hull", left);
            });
            // Les points seuls sont cachés.
            SEALED.addAll(things.keySet());
            HIDDEN.addAll(things.keySet());
            SyncGameTests.Received received = screen.sync();
            site.check(!received.views().isEmpty(), "nothing was sent");
            things.keySet().forEach(ref -> site.check(!mentions(received, ref) && !holds(received, left),
                    "a hidden thing was sent: " + ref));
            HIDDEN.clear();
            SyncGameTests.Received bare = screen.sync();
            things.forEach((ref, kind) -> site.check(bare.change(kind, ref.key()).isPresent(), "not shown: " + ref));
            site.check(integrities(bare).isEmpty() && !holds(bare, left), "sealed points were sent");
            SEALED.clear();
            SyncGameTests.Received open = screen.sync();
            site.same(3, integrities(open).size(), "things whose points are sent");
            site.check(holds(open, left), "the points are not in what was sent: the search above proves nothing");
            // Cachée après coup : retirée, points compris, puis plus rien.
            HIDDEN.addAll(things.keySet());
            SyncGameTests.Received withdrawn = screen.sync();
            things.forEach((ref, kind) -> site.check(withdrawn.change(kind, ref.key()).filter(c -> c.value() == null)
                    .isPresent(), "not withdrawn: " + ref));
            site.same(3, integrities(withdrawn).size(), "points that are withdrawn");
            site.check(withdrawn.changes().stream().allMatch(c -> c.value() == null), "something was sent of them");
            things.keySet().forEach(ref -> site.hit(ref, 5));
            site.same(0, screen.sync().changes().size(), "changes sent of what is hidden");
        });
    }

    /** Vrai si ces octets nomment cette chose, en toutes lettres ou en seize octets. */
    private static boolean mentions(SyncGameTests.Received received, Ref ref) {
        UUID id = UUID.fromString(ref.key());
        byte[] raw = ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
        return received.views().stream().anyMatch(bytes -> contains(bytes, raw)
                || contains(bytes, ref.key().getBytes(StandardCharsets.UTF_8)));
    }

    private static boolean holds(SyncGameTests.Received received, double value) {
        byte[] raw = ByteBuffer.allocate(8).putDouble(value).array();
        return received.views().stream().anyMatch(bytes -> contains(bytes, raw));
    }

    private static boolean contains(byte[] bytes, byte[] wanted) {
        for (int at = 0; at + wanted.length <= bytes.length; at++) {
            int same = 0;
            while (same < wanted.length && bytes[at + same] == wanted[same]) {
                same++;
            }
            if (same == wanted.length) {
                return true;
            }
        }
        return false;
    }

    @GameTest(template = "empty", batch = "integrity_sync_changes", timeoutTicks = 200)
    public static void onlyChangesAreSent(GameTestHelper helper) {
        Site site = new Site(helper, "sync_changes");
        Screen[] screen = new Screen[1];
        Ref one = site.object(0, 0, 0);
        Ref other = site.target(10);
        Ref bare = site.object(20, 0, 0);
        Set<String> mine = Set.of(ViewSync.Entry.integrity(one).id(), ViewSync.Entry.integrity(other).id(),
                ViewSync.Entry.integrity(bare).id());
        Function<SyncGameTests.Received, List<String>> sent = received -> integrities(received).stream().filter(mine::contains)
                .toList();
        helper.startSequence()
                .thenExecute(site.step(() -> {
                    site.dress(one, IntegrityLayout.builder().component("shield", 100).vital().regenerates(1, 0).build());
                    site.hit(one, 90);
                    screen[0] = new Screen(site);
                    site.same(2, sent.apply(screen[0].sync()).size(), "things that have points");
                }))
                .thenIdle(30)
                .thenExecute(site.step(() -> {
                    double now = site.points(one, "shield");
                    site.check(now > 10, "nothing came back: " + now);
                    site.same(List.of(), sent.apply(screen[0].sync()), "sent while the points come back");
                    site.same(site.integrity().of(one), screen[0].shown(one), "what the client knows");
                    site.hit(other, 1);
                    SyncGameTests.Received received = screen[0].sync();
                    site.same(List.of(ViewSync.Entry.integrity(other).id()), sent.apply(received), "sent after a hit");
                    site.check(received.change(ViewSync.Kind.OBJECT, other.key()).isEmpty(), "the object itself was sent again");
                    site.integrity().reset(other);
                    site.same(1, sent.apply(screen[0].sync()).size(), "sent once it is intact");
                    site.same(List.of(), sent.apply(screen[0].sync()), "sent when nothing changes");
                }))
                .thenExecute(site::close).thenSucceed();
    }

    // La commande

    @GameTest(template = "empty", batch = "integrity_command")
    public static void operatorsReadHurtAndRepair(GameTestHelper helper) {
        on(helper, "command", site -> {
            Ref target = site.target(0);
            String about = "space integrity object " + target.key();
            DockingGameTests.Said low = new DockingGameTests.Said(helper.getLevel().getServer(), 2);
            low.run(about + " damage 10 " + BLAST);
            site.near(100, site.points(target, "hull"), "what someone without the level took");
            DockingGameTests.Said operator = new DockingGameTests.Said(helper.getLevel().getServer(), 3);
            site.same(1, operator.run(about + " damage 30 " + BLAST), "a hit by command");
            site.near(70, site.points(target, "hull"), "its points");
            operator.said.clear();
            site.same(1, operator.run(about), "asked");
            site.check(operator.said.stream().anyMatch(line -> line.contains("hull") && line.contains("70")
                    && line.contains("100")), "what was said: " + operator.said);
            operator.run(about + " repair hull 10");
            site.near(80, site.points(target, "hull"), "once repaired");
            operator.run(about + " reset");
            site.near(100, site.points(target, "hull"), "once reset");
            site.same(0, operator.run("space integrity object " + site.object(10, 0, 0).key()), "a thing without points");
            operator.run(about + " damage 100 " + BLAST + " hull");
            site.check(!site.exists(target), "the command did not destroy it");
        });
    }
}
