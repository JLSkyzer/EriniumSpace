package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.EnvironmentSample;
import dev.axion.api.physics.EnvironmentZone;
import dev.axion.api.physics.EnvironmentZones;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.bridge.axion.EnvironmentPush;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Lot 4, tâche 7 : ce que le moteur donne à AxionEngine de l'environnement (M5b). Sans AxionEngine, ces essais passent
 * sans rien juger, sauf {@link #withoutAxionEngineNothingIsPushedAndNothingThrows}. Chaque essai a son lot : il change
 * ce que tous les mondes reçoivent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionEnvironmentGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id SUN = new Id(EriniumSpace.ID, "sun");
    private static final Id BALL = new Id(EriniumSpace.ID, "test_ball");
    private static final Id FLIGHT_ID = new Id(EriniumSpace.ID, "test_zone");
    private static final ResourceKey<Level> FLIGHT = key("test_zone");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final DimensionEnvironment TODAY = new DimensionEnvironment(DimensionEnvironment.Vector.ZERO,
            DimensionEnvironment.Vector.ZERO, new DimensionEnvironment.Air(0, 63, 8500, 288.15));
    /** De quoi laisser passer deux rafraîchissements (environment.sampleTicks, 10). */
    private static final int REFRESH = 22;

    private AxionEnvironmentGameTests() {
    }

    // Les mondes

    @GameTest(template = "empty", batch = "axionEnvironmentDefault", timeoutTicks = 200)
    public static void withNothingDeclaredTheFlightEnvironmentIsExactlyTodaysHardcodedOne(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(FLIGHT);
                    helper.assertTrue(TODAY.gravity().equals(given.gravity()) && TODAY.wind().equals(given.wind())
                            && TODAY.air().equals(given.air()), "the flight world received " + given);
                    helper.assertTrue(world.given(Level.OVERWORLD).gravity() == null
                            && world.given(Level.OVERWORLD).air() == null, "the overworld received "
                            + world.given(Level.OVERWORLD));
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentProvider", timeoutTicks = 300)
    public static void aProviderGravityIsPushedToTheDimension(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    EnvironmentGameTests.low =
                            current -> current.toBuilder().gravity(2).pressure(50).temperature(250).build();
                    EnvironmentGameTests.wide = EnvironmentGameTests.low;
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(FLIGHT);
                    helper.assertTrue(given.gravity() != null && Math.abs(given.gravity().y() + 2) < 1e-9,
                            "gravity of the flight world " + given.gravity());
                    helper.assertTrue(given.air() != null
                            && Math.abs(given.air().density() - 50 * 1.225 / 101.325) < 1e-3
                            && given.air().temperature() == 250 && given.air().scaleHeight() > 1e8,
                            "air of the flight world " + given.air());
                    double overworld = world.given(Level.OVERWORLD).gravity().y();
                    helper.assertTrue(Math.abs(overworld + 2) < 1e-9, "gravity of the overworld " + overworld);
                    EnvironmentGameTests.low = null;
                    EnvironmentGameTests.wide = null;
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(TODAY.gravity().equals(world.given(FLIGHT).gravity())
                            && TODAY.air().equals(world.given(FLIGHT).air()), "not back: " + world.given(FLIGHT));
                    helper.assertTrue(world.given(Level.OVERWORLD).gravity() == null,
                            "the overworld keeps " + world.given(Level.OVERWORLD));
                    world.close();
                }))
                .thenSucceed();
    }

    /** La surface de Terra reçoit sa pesanteur et son air ; l'écart avec la loi d'altitude est écrit au journal. */
    @GameTest(template = "empty", batch = "axionEnvironmentSurface", timeoutTicks = 300)
    public static void aSurfaceWorldGetsTheGravityAndTheAirOfItsBody(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        ServerLevel level = helper.getLevel().getServer().overworld();
        int zero = level.getSeaLevel();
        helper.startSequence()
                .thenExecute(world.step(() -> world.declare(air().altitude(new LawRef(
                        BuiltinAltitudeLaws.EXPONENTIAL_FADE, "{\"near\":50,\"far\":150,\"scale\":20}")))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(Level.OVERWORLD);
                    helper.assertTrue(given.gravity() != null && Math.abs(given.gravity().y() + 9.81) < 1e-3,
                            "gravity " + given.gravity());
                    helper.assertTrue(given.air() != null && Math.abs(given.air().density() - 1.225) < 1e-3
                            && given.air().referenceY() == zero, "air " + given.air());
                    StringBuilder table = new StringBuilder("axion environment: air pushed to the overworld " + given.air());
                    double worst = 0;
                    for (int height : new int[] {0, 50, 100, 150, 200, 300, 400, 500 - zero}) {
                        double law = SpaceApi.require(level.getServer()).environment()
                                .at(level, new BlockPos(0, zero + height, 0)).pressure() * 1.225 / 101.325;
                        double pushed = AxionApi.get().physics()
                                .environmentAt(level, new Vec3(0.5, zero + height, 0.5)).airDensity();
                        worst = Math.max(worst, Math.abs(pushed - law));
                        table.append("\n  height ").append(height).append(": law ").append(law).append(" kg/m3, pushed ")
                                .append(pushed);
                    }
                    EriniumSpace.LOGGER.info("{}\n  worst gap {} kg/m3", table, worst);
                    // Une exponentielle ne fait pas mieux avec cette loi : au plus 11 % de l'air du sol.
                    helper.assertTrue(worst < 0.11 * 1.225, "worst gap " + worst);
                    world.space.bodies().reset(HOME);
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.given(Level.OVERWORLD).gravity() == null
                            && world.given(Level.OVERWORLD).air() == null, "the overworld keeps "
                            + world.given(Level.OVERWORLD));
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentSettings", timeoutTicks = 300)
    public static void theWorldsFollowTheSettings(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    EnvironmentGameTests.low = current -> current.toBuilder().gravity(2).pressure(50).build();
                    EnvironmentGameTests.wide = EnvironmentGameTests.low;
                    Settings.hold(SpaceConfig.AXION_PUSH, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(TODAY.gravity().equals(world.given(FLIGHT).gravity())
                            && TODAY.air().equals(world.given(FLIGHT).air()), "push off: " + world.given(FLIGHT));
                    helper.assertTrue(world.given(Level.OVERWORLD).gravity() == null,
                            "push off, the overworld received " + world.given(Level.OVERWORLD));
                    Settings.release(SpaceConfig.AXION_PUSH);
                    Settings.hold(SpaceConfig.APPLY_GRAVITY, fr.eriniumgroup.space.config.ApplyMode.OFF);
                    Settings.hold(SpaceConfig.AXION_DENSITY_PER_KPA, 0.1);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(FLIGHT);
                    helper.assertTrue(TODAY.gravity().equals(given.gravity()), "gravity off: " + given);
                    helper.assertTrue(given.air() != null && Math.abs(given.air().density() - 5) < 1e-9,
                            "density " + given.air());
                    world.close();
                }))
                .thenSucceed();
    }

    // Les zones

    /** Une sphère de pesanteur 1,6 dans un monde de vol : un engin libre y tombe à cette accélération. */
    @GameTest(template = "empty", batch = "axionEnvironmentSphere", timeoutTicks = 900)
    public static void aSphereZoneIsPushedAndAssemblyFallsAtItsGravity(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Vec3 at = new Vec3(260000.5, 300, 0.5);
        AxionEnvironmentProbeGameTests.Craft craft =
                new AxionEnvironmentProbeGameTests.Craft(helper, world.flight(), at, 1);
        world.crafts.add(craft);
        Zone[] zone = new Zone[1];
        double[] speed = new double[1];
        helper.startSequence()
                .thenExecute(world.step(() -> zone[0] = world.zone(FLIGHT_ID, at, ZoneShapes.sphere(100),
                        said(1.6, Double.NaN, Double.NaN, true))))
                .thenWaitUntil(craft::loaded)
                .thenExecute(world.step(craft::spawn))
                .thenWaitUntil(craft::ready)
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.pushed(FLIGHT).stream().anyMatch(z -> z.id().equals(id(zone[0]))),
                            "not pushed: " + world.pushed(FLIGHT));
                    speed[0] = craft.assembly.linearVelocity().y;
                }))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double acceleration = (craft.assembly.linearVelocity().y - speed[0]) / 2.0;
                    EriniumSpace.LOGGER.info("axion environment: a free craft in a pushed sphere of gravity 1.6 falls at {}"
                            + " m/s2", acceleration);
                    helper.assertTrue(acceleration < -1.2 && acceleration > -2.0, "acceleration " + acceleration);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Une zone d'un type de mod qui modifie les conditions est donnée à AxionEngine, avec ce qu'elle change. */
    @GameTest(template = "empty", batch = "axionEnvironmentTyped", timeoutTicks = 300)
    public static void aZoneTypeThatShapesTheEnvironmentReachesAxionEngine(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    CompoundTag data = new CompoundTag();
                    data.putDouble("Gravity", 1.6);
                    data.putBoolean("visible", true);
                    zone[0] = world.space.zones().create(ZoneGameTests.THICK,
                            new Anchor(Ref.level(FLIGHT_ID), Motion.fixed(268000, 200, 0)), ZoneShapes.sphere(20), data);
                    world.zones.add(zone[0].id());
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    EnvironmentZone there = world.pushed(FLIGHT).stream().filter(z -> z.id().equals(id(zone[0])))
                            .findFirst().orElseThrow(() -> new GameTestAssertException("not pushed"));
                    helper.assertTrue(there.gravity() != null && Math.abs(there.gravity().value().y() + 1.6) < 1e-9,
                            "effects " + there);
                    helper.assertTrue(there.airDensity() == null, "it says nothing of the air: " + there);
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentRemove", timeoutTicks = 300)
    public static void aZoneRemovedHereIsRemovedThere(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> zone[0] = world.zone(FLIGHT_ID, new Vec3(270000, 200, 0),
                        ZoneShapes.box(10, 6, 8), said(1.6, 40, 200, true))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    EnvironmentZone there = world.pushed(FLIGHT).stream().filter(z -> z.id().equals(id(zone[0])))
                            .findFirst().orElseThrow(() -> new GameTestAssertException("not pushed"));
                    helper.assertTrue(there.min().x() == 269995 && there.max().y() == 203 && there.max().z() == 4,
                            "box " + there.min() + " " + there.max());
                    helper.assertTrue(there.airDensity() != null && there.airTemperature() != null
                            && there.gravity() != null, "effects " + there);
                    EnvironmentSample inside = AxionApi.get().physics().environmentAt(world.flight(),
                            new Vec3(270000, 200, 0));
                    helper.assertTrue(Math.abs(inside.airDensity() - 40 * 1.225 / 101.325) < 1e-3
                            && Math.abs(inside.airTemperature() - 200) < 1e-9, "inside " + inside);
                    world.space.zones().remove(zone[0].id());
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.pushed(FLIGHT).stream().noneMatch(z -> z.id().equals(id(zone[0]))),
                            "still there: " + world.pushed(FLIGHT));
                    world.close();
                }))
                .thenSucceed();
    }

    /** Une zone d'un autre préfixe reste ; une orpheline du moteur, que rien ne demande, est retirée. */
    @GameTest(template = "empty", batch = "axionEnvironmentForeign", timeoutTicks = 300)
    public static void onlyOurZonesAreRemoved(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        String foreign = "othermod:zone/kept";
        String orphan = EnvironmentPush.ZONE_PREFIX + "0000";
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    world.put(FLIGHT, foreign, 280000);
                    world.put(FLIGHT, orphan, 280100);
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    List<String> ids = world.pushed(FLIGHT).stream().map(EnvironmentZone::id).toList();
                    helper.assertTrue(ids.contains(foreign) && !ids.contains(orphan), "zones " + ids);
                    world.zones(FLIGHT).remove(foreign);
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentEnvelope", timeoutTicks = 600)
    public static void theEnvelopeIsNeverExceeded(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    for (int i = 0; i < 100; i++) {
                        world.zone(FLIGHT_ID, new Vec3(290000 + i * 20, 200, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true));
                    }
                }))
                .thenIdle(80)
                .thenExecute(world.step(() -> {
                    long pushed = world.pushed(FLIGHT).stream()
                            .filter(z -> z.id().startsWith(EnvironmentPush.ZONE_PREFIX)).count();
                    EnvironmentPush.Status status = world.status(FLIGHT);
                    helper.assertTrue(pushed == 48 && status.pushed() == 48 && status.overLimit() == 52,
                            pushed + " pushed, said " + status);
                    String said = world.ask("space environment");
                    helper.assertTrue(said.contains("48") && said.contains("52"), "the command says: " + said);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Les zones proches d'un engin passent avant les autres. */
    @GameTest(template = "empty", batch = "axionEnvironmentClosest", timeoutTicks = 900)
    public static void theClosestZonesToACraftAreKept(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Vec3 at = new Vec3(300000.5, 300, 0.5);
        AxionEnvironmentProbeGameTests.Craft craft =
                new AxionEnvironmentProbeGameTests.Craft(helper, world.flight(), at, 1);
        world.crafts.add(craft);
        Zone[] near = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(craft::loaded)
                .thenExecute(world.step(craft::spawn))
                .thenWaitUntil(craft::ready)
                .thenExecute(world.step(() -> {
                    Settings.hold(SpaceConfig.AXION_MAX_ZONES, 1);
                    List<Zone> far = new ArrayList<>();
                    for (int i = 0; i < 4; i++) {
                        far.add(world.zone(FLIGHT_ID, new Vec3(301000 + i * 1000, 300, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true)));
                    }
                    // La proche est celle qu'un tri par identifiant laisserait : la plus grande, et pas la première créée.
                    near[0] = far.stream().max(java.util.Comparator.comparing(AxionEnvironmentGameTests::id))
                            .orElseThrow();
                    world.move(near[0], at.add(20, 0, 0));
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    List<String> ids = world.pushed(FLIGHT).stream().map(EnvironmentZone::id).toList();
                    helper.assertTrue(ids.equals(List.of(id(near[0]))), "kept " + ids + " instead of " + id(near[0]));
                    world.close();
                }))
                .thenSucceed();
    }

    /** Le plafond d'AxionEngine, atteint par les zones d'un autre : les refusées sont comptées, rien n'est jeté. */
    @GameTest(template = "empty", batch = "axionEnvironmentRefused", timeoutTicks = 300)
    public static void aRefusedZoneIsCountedNotThrown(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        List<String> foreign = new ArrayList<>();
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    for (int i = 0; i < 63; i++) {
                        foreign.add("othermod:zone/" + i);
                        world.put(FLIGHT, foreign.get(i), 310000 + i * 10);
                    }
                    for (int i = 0; i < 3; i++) {
                        world.zone(FLIGHT_ID, new Vec3(320000 + i * 20, 200, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true));
                    }
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    EnvironmentPush.Status status = world.status(FLIGHT);
                    foreign.forEach(world.zones(FLIGHT)::remove);
                    helper.assertTrue(status.pushed() == 1 && status.refused() == 2, "said " + status);
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.status(FLIGHT).pushed() == 3 && world.status(FLIGHT).refused() == 0,
                            "once there is room: " + world.status(FLIGHT));
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentMoving", timeoutTicks = 400)
    public static void aMovingZoneIsRepushed(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> zone[0] = world.zone(FLIGHT_ID, new Vec3(330000, 200, 0),
                        ZoneShapes.sphere(5), said(1, Double.NaN, Double.NaN, true))))
                .thenIdle(REFRESH)
                // Moins que environment.axion.moveThreshold (1 bloc) : pas renvoyée.
                .thenExecute(world.step(() -> world.move(zone[0], new Vec3(330000.5, 200, 0))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    double x = world.only(FLIGHT, id(zone[0])).min().x();
                    helper.assertTrue(x == 330000, "a small move was sent: " + x);
                    world.move(zone[0], new Vec3(330010, 200, 0));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    double x = world.only(FLIGHT, id(zone[0])).min().x();
                    helper.assertTrue(x == 330010, "not sent again: " + x);
                    world.close();
                }))
                .thenSucceed();
    }

    /** La forme d'un mod devient la sphère de son rayon ; une zone cachée aux joueurs n'est pas envoyée sans le réglage. */
    @GameTest(template = "empty", batch = "axionEnvironmentShapes", timeoutTicks = 400)
    public static void aFreeShapeIsApproximatedAndSaid(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[2];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    zone[0] = world.zone(FLIGHT_ID, new Vec3(340000, 200, 0), ball().read(""),
                            said(1, Double.NaN, Double.NaN, true));
                    zone[1] = world.zone(FLIGHT_ID, new Vec3(340100, 200, 0), ZoneShapes.sphere(3),
                            said(1, Double.NaN, Double.NaN, false));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    EnvironmentZone ball = world.only(FLIGHT, id(zone[0]));
                    helper.assertTrue(ball.shape() == EnvironmentZone.Shape.SPHERE && ball.min().x() == 340000
                            && ball.max().x() == 4, "ball " + ball.min() + " " + ball.max());
                    helper.assertTrue(world.pushed(FLIGHT).stream().noneMatch(z -> z.id().equals(id(zone[1]))),
                            "a hidden zone was sent");
                    EnvironmentPush.Status status = world.status(FLIGHT);
                    helper.assertTrue(status.approximated() == 1 && status.hidden() == 1, "said " + status);
                    Settings.hold(SpaceConfig.AXION_HIDDEN_ZONES, true);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.only(FLIGHT, id(zone[1])).max().x() == 3, "hidden zone not sent");
                    world.close();
                }))
                .thenSucceed();
    }

    /** Un monde créé puis fermé n'y laisse rien ; rouvert, il reçoit ses zones à nouveau. */
    @GameTest(template = "empty", batch = "axionEnvironmentReopen", timeoutTicks = 600)
    public static void zonesAreRepostedAfterAWorldReopens(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        MinecraftServer server = helper.getLevel().getServer();
        ResourceKey<Level> key = Worlds.key("axion_env_reopen");
        Id dimension = new Id(key.location().getNamespace(), key.location().getPath());
        ResourceLocation stem = new ResourceLocation(EriniumSpace.ID, "test_flight");
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    Worlds.create(server, key, stem, 41L);
                    zone[0] = world.zone(dimension, new Vec3(0, 200, 0), ZoneShapes.sphere(5),
                            said(1, Double.NaN, Double.NaN, true));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.only(key, id(zone[0]));
                    Worlds.close(server, server.getLevel(key));
                    Worlds.erase(server, key);
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    Worlds.create(server, key, stem, 41L);
                    helper.assertTrue(world.pushed(key).isEmpty(), "zones left by a closed world: " + world.pushed(key));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.only(key, id(zone[0]));
                    world.space.zones().remove(zone[0].id());
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    Worlds.close(server, server.getLevel(key));
                    Worlds.erase(server, key);
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentRestart", timeoutTicks = 400)
    public static void zonesAreRepostedAfterARestart(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        String orphan = EnvironmentPush.ZONE_PREFIX + "ffff";
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> zone[0] = world.zone(FLIGHT_ID, new Vec3(350000, 200, 0),
                        ZoneShapes.sphere(5), said(1, Double.NaN, Double.NaN, true))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    // Ce qu'un redémarrage laisse : la sauvegarde relue, la mémoire oubliée, AxionEngine sans la zone.
                    world.zones(FLIGHT).remove(id(zone[0]));
                    world.put(FLIGHT, orphan, 350100);
                    SpaceServer.get().restartZones();
                    SpaceServer.get().restartAxionEnvironment();
                    SpaceServer.get().restartFlights();
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.only(FLIGHT, id(zone[0]));
                    helper.assertTrue(world.pushed(FLIGHT).stream().noneMatch(z -> z.id().equals(orphan)),
                            "the orphan stays");
                    helper.assertTrue(TODAY.air().equals(world.given(FLIGHT).air()), "world " + world.given(FLIGHT));
                    world.close();
                }))
                .thenSucceed();
    }

    // La gravité radiale

    /** À 3 000 m au-dessus de Terra (au-dessus de travel.entryFactor) : 5,80 m/s² vers son centre, et pas le double. */
    @GameTest(template = "empty", batch = "axionEnvironmentRadial", timeoutTicks = 900)
    public static void radialGravityPullsAVesselToTheBody(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        double[] from = new double[2];
        helper.startSequence()
                .thenExecute(world.step(() -> sky.fly(id, new Vec3d(0, 13_000, 0))))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                .thenIdle(2)
                .thenExecute(world.step(() -> {
                    from[0] = sky.space(id).y();
                    from[1] = sky.body(id).velocity().y();
                }))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double fallen = from[0] - sky.space(id).y();
                    double gained = from[1] - sky.body(id).velocity().y();
                    double expected = 9.81 * Math.pow(10_000.0 / 13_000, 2);
                    // La vitesse du départ compte dans le chemin : ½·g·t² plus ce qu'il allait déjà.
                    double path = -from[1] * 2 + expected * 2;
                    EriniumSpace.LOGGER.info("axion environment: radial gravity, expected {} m/s2: speed gained {} m/s in 2 s,"
                            + " {} m fallen (expected {})", expected, gained, fallen, path);
                    helper.assertTrue(gained > expected * 2 * 0.85 && gained < expected * 2 * 1.1,
                            "speed gained " + gained);
                    helper.assertTrue(fallen > path * 0.8 && fallen < path * 1.2, "fallen " + fallen + " for " + path);
                    Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double drift = sky.body(id).velocity().length();
                    helper.assertTrue(drift < 0.5, "pulled with the setting off: " + drift);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Un astre de pesanteur négative repousse les engins : la même force, dans l'autre sens. */
    @GameTest(template = "empty", batch = "axionEnvironmentRepulsive", timeoutTicks = 900)
    public static void aBodyOfNegativeGravityPushesAVesselAway(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        var bodies = fr.eriniumgroup.space.api.SpaceApi.require(helper.getLevel().getServer()).bodies();
        UUID id = sky.craft(TestDeclarations.CRAFT);
        double[] from = new double[2];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    var home = fr.eriniumgroup.space.api.SpaceApi.require(helper.getLevel().getServer()).universe()
                            .body(HOME).orElseThrow();
                    bodies.put(home.toBuilder().gravity(-9.81).build());
                    sky.fly(id, new Vec3d(0, 13_000, 0));
                }))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                .thenIdle(2)
                .thenExecute(world.step(() -> from[0] = sky.body(id).velocity().y()))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double gained = sky.body(id).velocity().y() - from[0];
                    double expected = 9.81 * Math.pow(10_000.0 / 13_000, 2);
                    bodies.reset(HOME);
                    helper.assertTrue(gained > expected * 2 * 0.85 && gained < expected * 2 * 1.1,
                            "speed gained away from the body " + gained);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * La règle d'un mod décide engin par engin : le sien fait du vol stationnaire ou tombe à moitié, l'autre, du côté
     * opposé de Terra, tombe comme avant.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentRule", timeoutTicks = 900)
    public static void aModDecidesTheRadialPullOfItsOwnCraft(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID mine = sky.craft(TestDeclarations.CRAFT);
        UUID other = sky.craft(TestDeclarations.CRAFT);
        double[] from = new double[2];
        double full = 9.81 * Math.pow(10_000.0 / 13_000, 2) * 2;
        Runnable still = () -> {
            sky.body(mine).setMotion(Vec3d.ZERO, Vec3d.ZERO);
            sky.body(other).setMotion(Vec3d.ZERO, Vec3d.ZERO);
        };
        Runnable mark = () -> {
            from[0] = sky.body(mine).velocity().length();
            from[1] = sky.body(other).velocity().length();
        };
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    sky.fly(mine, new Vec3d(0, 13_000, 0));
                    sky.fly(other, new Vec3d(0, 0, 13_000));
                }))
                .thenWaitUntil(() -> {
                    sky.ready(mine);
                    sky.ready(other);
                })
                .thenExecute(world.step(() -> {
                    sky.pilot(mine, GameType.CREATIVE);
                    sky.pilot(other, GameType.CREATIVE);
                    TestDeclarations.PULL.put(mine, 0.0);
                }))
                .thenIdle(20)
                .thenExecute(world.step(still))
                .thenIdle(2)
                .thenExecute(world.step(mark))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double hovering = sky.body(mine).velocity().length() - from[0];
                    double falling = sky.body(other).velocity().length() - from[1];
                    EriniumSpace.LOGGER.info("axion environment: radial rule, hovering gained {} m/s, the other {} m/s",
                            hovering, falling);
                    helper.assertTrue(Math.abs(hovering) < 0.5 && SpaceServer.get().axionRadialPull(mine).isEmpty(),
                            "the hovering craft gained " + hovering);
                    helper.assertTrue(falling > full * 0.85 && falling < full * 1.1, "the other gained " + falling);
                    TestDeclarations.PULL.put(mine, 0.5);
                }))
                .thenIdle(8)
                .thenExecute(world.step(still))
                .thenIdle(2)
                .thenExecute(world.step(mark))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double half = sky.body(mine).velocity().length() - from[0];
                    helper.assertTrue(half > full * 0.5 * 0.85 && half < full * 0.5 * 1.1, "half the pull: " + half);
                    // Ce qui n'est pas un nombre compte pour 1.
                    TestDeclarations.PULL.put(mine, Double.NaN);
                }))
                .thenIdle(8)
                .thenExecute(world.step(still))
                .thenIdle(2)
                .thenExecute(world.step(mark))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double whole = sky.body(mine).velocity().length() - from[0];
                    helper.assertTrue(whole > full * 0.85 && whole < full * 1.1, "not a number: " + whole);
                    TestDeclarations.PULL.clear();
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentOutside", timeoutTicks = 900)
    public static void radialGravityStopsOutsideTheInfluence(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 1);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        helper.startSequence()
                .thenExecute(world.step(() -> sky.fly(id, new Vec3d(0, 300_000, 0))))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    // Au-delà de l'influence de Terra, c'est l'étoile qui domine : sa traction est trop faible pour se
                    // mesurer à la vitesse, on juge la décision et l'astre visé.
                    EnvironmentPush.Radial pull = SpaceServer.get().axionRadialPull(id).orElse(null);
                    helper.assertTrue(pull != null && pull.body().equals(SUN) && pull.acceleration().length() < 0.05,
                            "outside the sphere of Terra: " + pull);
                    sky.fly(id, new Vec3d(0, 13_000, 0));
                }))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    EnvironmentPush.Radial pull = SpaceServer.get().axionRadialPull(id).orElse(null);
                    double expected = 9.81 * Math.pow(10_000.0 / 13_000, 2);
                    helper.assertTrue(pull != null && pull.body().equals(HOME)
                            && Math.abs(pull.acceleration().length() - expected) < 0.05, "inside it: " + pull);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * La pesanteur qu'AxionEngine applique déjà en un point n'est pas doublée par la radiale, d'où qu'elle vienne : ici la
     * zone d'un autre mod.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentTwice", timeoutTicks = 900)
    public static void radialGravityDoesNotAddToAZoneOfAnotherMod(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        String foreign = "axiontest:twice";
        world.restore = () -> AxionApi.get().physics().environmentZones(FLIGHT).remove(foreign);
        double[] from = new double[1];
        helper.startSequence()
                .thenExecute(world.step(() -> sky.fly(id, new Vec3d(0, 13_000, 0))))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(SpaceServer.get().axionRadialPull(id).isPresent(), "no radial pull to begin with");
                    Vec3d at = sky.body(id).location().position();
                    AxionApi.get().physics().environmentZones(FLIGHT).put(EnvironmentZone
                            .sphere(foreign, new DimensionEnvironment.Vector(at.x(), at.y(), at.z()), 500)
                            .gravity(new DimensionEnvironment.Vector(0, -2, 0), EnvironmentZone.Operation.REPLACE));
                }))
                .thenIdle(10)
                .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                .thenIdle(2)
                .thenExecute(world.step(() -> from[0] = sky.body(id).velocity().y()))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double gained = from[0] - sky.body(id).velocity().y();
                    helper.assertTrue(SpaceServer.get().axionRadialPull(id).isEmpty() && gained < 4.6,
                            "in a zone of 2 m/s2 the craft gained " + gained + " m/s in 2 s, "
                                    + SpaceServer.get().axionRadialPull(id));
                    world.close();
                }))
                .thenSucceed();
    }

    // Ce qu'une relecture a demandé

    /** Des cellules (un volume, ou une zone de cellules) ne partent jamais : AxionEngine envoie ses zones aux clients. */
    @GameTest(template = "empty", batch = "axionEnvironmentCells", timeoutTicks = 400)
    public static void zonesOfCellsAreNeverSent(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[2];
        List<String> sent = new ArrayList<>();
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    List<BlockPos> room = List.of(new BlockPos(0, 0, 0), new BlockPos(1, 0, 0));
                    zone[0] = world.zone(FLIGHT_ID, new Vec3(375000, 200, 0), ZoneShapes.cells(room),
                            said(1, Double.NaN, Double.NaN, true));
                    zone[1] = world.zone(FLIGHT_ID, new Vec3(375100, 200, 0), ZoneShapes.cells(room),
                            said(1, Double.NaN, Double.NaN, false));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.note(sent, FLIGHT, zone[0], "a cells zone said visible");
                    world.space.zones().setData(zone[1].id(), said(1, Double.NaN, Double.NaN, true));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.note(sent, FLIGHT, zone[1], "a cells zone made visible by setData");
                    world.space.zones().setData(zone[1].id(), said(1, Double.NaN, Double.NaN, false));
                    Settings.hold(SpaceConfig.AXION_HIDDEN_ZONES, true);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.note(sent, FLIGHT, zone[1], "a hidden cells zone with hiddenZones");
                    helper.assertTrue(sent.isEmpty(), "sent to AxionEngine: " + sent);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * Plus de zones qui bougent que {@code maxChangesPerRefresh} n'en laisse envoyer : chacune passe à son tour, et une
     * nouvelle passe avant.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentBudget", timeoutTicks = 600)
    public static void movingZonesBeyondTheBudgetAreAllRefreshed(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        List<Zone> moving = new ArrayList<>();
        int[] ticks = new int[1];
        List<String> problems = new ArrayList<>();
        Runnable move = world.step(() -> {
            ticks[0]++;
            for (int i = 0; i < 5; i++) {
                world.move(moving.get(i), new Vec3(380000 + i * 100 + 2 * ticks[0], 200, 0));
            }
        });
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    Settings.hold(SpaceConfig.AXION_ZONE_CHANGES, 2);
                    for (int i = 0; i < 5; i++) {
                        moving.add(world.zone(FLIGHT_ID, new Vec3(380000 + i * 100, 200, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true)));
                    }
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(60)
                .thenExecuteFor(80, move)
                .thenExecute(world.step(() -> {
                    for (int i = 0; i < 5; i++) {
                        // Le min d'une sphère est son centre.
                        if (world.only(FLIGHT, id(moving.get(i))).min().x() == 380000 + i * 100) {
                            problems.add("zone " + i + " was never moved");
                        }
                    }
                    String said = world.ask("space environment");
                    if (!said.contains("waiting")) {
                        problems.add("the command does not say what waits: " + said);
                    }
                    // Celle que l'ordre des identifiants mettrait en dernier.
                    String last = moving.stream().map(AxionEnvironmentGameTests::id).max(String::compareTo).orElseThrow();
                    Zone added = world.zone(FLIGHT_ID, new Vec3(380900, 200, 0), ZoneShapes.sphere(2),
                            said(1, Double.NaN, Double.NaN, true));
                    while (id(added).compareTo(last) < 0) {
                        world.space.zones().remove(added.id());
                        added = world.zone(FLIGHT_ID, new Vec3(380900, 200, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true));
                    }
                    moving.add(added);
                }))
                .thenExecuteFor(12, move)
                .thenExecute(world.step(() -> {
                    if (world.pushed(FLIGHT).stream().noneMatch(z -> z.id().equals(id(moving.get(5))))) {
                        problems.add("a new zone waits behind the moving ones");
                    }
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                    world.close();
                }))
                .thenSucceed();
    }

    /** Une zone qu'AxionEngine refuse n'a rien envoyé : elle ne prend pas la place d'une autre dans le plafond. */
    @GameTest(template = "empty", batch = "axionEnvironmentBudgetRefused", timeoutTicks = 600)
    public static void aRefusedZoneTakesNoPlaceInTheBudget(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        List<String> foreign = new ArrayList<>();
        for (int i = 0; i < 63; i++) {
            foreign.add("axiontest:budget" + i);
        }
        world.restore = () -> foreign.forEach(one -> AxionApi.get().physics().environmentZones(FLIGHT).remove(one));
        Zone[] zone = new Zone[2];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    world.zones(FLIGHT).zones().forEach(left -> world.zones(FLIGHT).remove(left.id()));
                    for (int i = 0; i < foreign.size(); i++) {
                        world.put(FLIGHT, foreign.get(i), 390000 + i * 10);
                    }
                    Settings.hold(SpaceConfig.AXION_ZONE_CHANGES, 1);
                    zone[0] = world.zone(FLIGHT_ID, new Vec3(391000, 200, 0), ZoneShapes.sphere(2),
                            said(1, Double.NaN, Double.NaN, true));
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    world.only(FLIGHT, id(zone[0]));
                    // La nouvelle passe avant celle qui a bougé, et AxionEngine la refuse : il est plein.
                    zone[1] = world.zone(FLIGHT_ID, new Vec3(391100, 200, 0), ZoneShapes.sphere(2),
                            said(1, Double.NaN, Double.NaN, true));
                    world.move(zone[0], new Vec3(391010, 200, 0));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    double x = world.only(FLIGHT, id(zone[0])).min().x();
                    EnvironmentPush.Status status = world.status(FLIGHT);
                    helper.assertTrue(x == 391010 && status.refused() == 1, "moved to " + x + ", said " + status);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * La pesanteur radiale se tait où une zone dit la pesanteur, « 0 » compris : poussée, cachée aux joueurs, ou ancrée
     * dans l'espace. La zone propre à l'engin, qui ne tire pas sur sa coque, ne la coupe pas.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentZeroG", timeoutTicks = 900)
    public static void radialGravityLeavesToZonesTheGravityTheySay(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        String[] names = {"a zero gravity zone of the flight world", "a hidden zone", "a zone of space",
                "a region of the flight world", "a zone of the craft itself"};
        double[] gained = new double[names.length];
        double[] from = new double[1];
        Runnable[] remove = new Runnable[1];
        var sequence = helper.startSequence()
                .thenExecute(world.step(() -> sky.fly(id, new Vec3d(0, 13_000, 0))))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20);
        for (int i = 0; i < names.length; i++) {
            int kind = i;
            sequence = sequence.thenExecute(world.step(() -> {
                sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO);
                Vec3d blocks = sky.body(id).location().position();
                Vec3 at = new Vec3(blocks.x(), blocks.y(), blocks.z());
                Vec3d out = sky.space(id);
                if (kind == 3) {
                    CompoundTag data = new CompoundTag();
                    data.putDouble("gravity", 0);
                    UUID region = world.space.regions().request(EnvironmentGameTests.AIR_REGION)
                            .at(FLIGHT_ID, List.of(new Box((int) at.x - 100, (int) at.y - 100, (int) at.z - 100,
                                    (int) at.x + 100, (int) at.y + 100, (int) at.z + 100)))
                            .data(data).create().id();
                    remove[0] = () -> world.space.regions().remove(region);
                } else {
                    Zone zone = switch (kind) {
                        case 0 -> world.zone(FLIGHT_ID, at, ZoneShapes.sphere(500),
                                said(0, Double.NaN, Double.NaN, true));
                        case 1 -> world.zone(FLIGHT_ID, at, ZoneShapes.sphere(500),
                                said(0, Double.NaN, Double.NaN, false));
                        case 2 -> world.anchored(new Anchor(Ref.body(HOME), Motion.fixed(out.x(), out.y(), out.z())),
                                ZoneShapes.sphere(5000), said(0, Double.NaN, Double.NaN, false));
                        default -> world.anchored(new Anchor(Ref.vessel(id), Motion.still()), ZoneShapes.sphere(50),
                                said(1, Double.NaN, Double.NaN, false));
                    };
                    remove[0] = () -> world.space.zones().remove(zone.id());
                }
                world.restore = remove[0];
            }))
                    .thenIdle(REFRESH)
                    .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                    .thenIdle(2)
                    .thenExecute(world.step(() -> from[0] = sky.body(id).velocity().y()))
                    .thenIdle(40)
                    .thenExecute(world.step(() -> {
                        gained[kind] = from[0] - sky.body(id).velocity().y();
                        remove[0].run();
                        world.restore = null;
                    }));
        }
        sequence.thenExecute(world.step(() -> {
            double expected = 2 * 9.81 * Math.pow(10_000.0 / 13_000, 2);
            StringBuilder said = new StringBuilder();
            boolean right = true;
            for (int i = 0; i < names.length; i++) {
                said.append(names[i]).append(": ").append(gained[i]).append(" m/s in 2 s; ");
                right &= i < names.length - 1 ? Math.abs(gained[i]) < 1 : gained[i] > expected * 0.85;
            }
            EriniumSpace.LOGGER.info("axion environment: speed gained toward Terra ({} expected with the radial pull): {}",
                    expected, said);
            helper.assertTrue(right, said.toString());
            world.close();
        })).thenSucceed();
    }

    /**
     * La pesanteur locale demandée : ce qu'AxionEngine ne reçoit pas (région, zone d'un point de l'espace) est poussé
     * par le moteur, sur les véhicules comme sur les engins libres ; la zone propre à un engin ne le tire pas, et il
     * garde la pesanteur de l'astre.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentLocalGravity", timeoutTicks = 900)
    public static void localGravityPullsCraftAsTheEngineSays(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        String[] names = {"a region", "a zone of space", "a zone of the craft itself"};
        double[] gained = new double[names.length];
        double[] free = new double[1];
        double[] from = new double[2];
        Assembly[] loose = new Assembly[1];
        Runnable[] remove = new Runnable[1];
        var sequence = helper.startSequence()
                .thenExecute(world.step(() -> {
                    Settings.hold(SpaceConfig.AXION_LOCAL_GRAVITY, true);
                    sky.fly(id, new Vec3d(0, 13_000, 0));
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    Vec3d at = sky.body(id).location().position();
                    loose[0] = AxionApi.get().assemblies().spawn(sky.level,
                            new DefinitionRef(new ResourceLocation("axion", "example/winch_rope")),
                            new Vec3(at.x() + 8, at.y(), at.z()), new Quaternionf());
                    world.extras.add(loose[0]);
                }))
                .thenWaitUntil(() -> helper.assertTrue(loose[0].isValid() && loose[0].massProperties().isPresent(),
                        "the loose assembly is not simulated yet"));
        for (int i = 0; i < names.length; i++) {
            int kind = i;
            sequence = sequence.thenExecute(world.step(() -> {
                Vec3d blocks = sky.body(id).location().position();
                Vec3 at = new Vec3(blocks.x(), blocks.y(), blocks.z());
                Vec3d out = sky.space(id);
                if (kind == 0) {
                    CompoundTag data = new CompoundTag();
                    data.putDouble("gravity", 3);
                    UUID region = world.space.regions().request(EnvironmentGameTests.AIR_REGION)
                            .at(FLIGHT_ID, List.of(new Box((int) at.x - 200, (int) at.y - 200, (int) at.z - 200,
                                    (int) at.x + 200, (int) at.y + 200, (int) at.z + 200)))
                            .data(data).create().id();
                    remove[0] = () -> world.space.regions().remove(region);
                } else {
                    Zone zone = kind == 1
                            ? world.anchored(new Anchor(Ref.body(HOME), Motion.fixed(out.x(), out.y(), out.z())),
                                    ZoneShapes.sphere(5000), said(2, Double.NaN, Double.NaN, false))
                            : world.anchored(new Anchor(Ref.vessel(id), Motion.still()), ZoneShapes.sphere(50),
                                    said(1, Double.NaN, Double.NaN, false));
                    remove[0] = () -> world.space.zones().remove(zone.id());
                }
                world.restore = remove[0];
            }))
                    .thenIdle(REFRESH)
                    .thenExecute(world.step(() -> {
                        sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO);
                        loose[0].setLinearVelocity(Vec3.ZERO);
                    }))
                    .thenIdle(2)
                    .thenExecute(world.step(() -> {
                        from[0] = sky.body(id).velocity().y();
                        from[1] = loose[0].linearVelocity().y;
                    }))
                    .thenIdle(40)
                    .thenExecute(world.step(() -> {
                        gained[kind] = from[0] - sky.body(id).velocity().y();
                        if (kind == 0) {
                            free[0] = from[1] - loose[0].linearVelocity().y;
                        }
                        remove[0].run();
                        world.restore = null;
                    }));
        }
        sequence.thenExecute(world.step(() -> {
            double radial = 2 * 9.81 * Math.pow(10_000.0 / 13_000, 2);
            String said = "region " + gained[0] + " (6), loose assembly " + free[0] + " (6), zone of space "
                    + gained[1] + " (4), own zone " + gained[2] + " (" + radial + ")";
            EriniumSpace.LOGGER.info("axion environment: local gravity, speed gained in 2 s: {}", said);
            helper.assertTrue(Math.abs(gained[0] - 6) < 1 && Math.abs(free[0] - 6) < 1 && Math.abs(gained[1] - 4) < 1
                    && gained[2] > radial * 0.85 && gained[2] < radial * 1.15, said);
            world.close();
        })).thenSucceed();
    }

    /** Ce qu'un engin traîne sans être un véhicule du moteur est tiré comme lui, avec sa masse. */
    @GameTest(template = "empty", batch = "axionEnvironmentTowed", timeoutTicks = 900)
    public static void radialGravityPullsWhatTheCraftTows(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        UUID id = sky.craft(TestDeclarations.CRAFT);
        Assembly[] winch = new Assembly[1];
        double[] from = new double[2];
        helper.startSequence()
                .thenExecute(world.step(() -> sky.fly(id, new Vec3d(0, 13_000, 0))))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(world.step(() -> sky.pilot(id, GameType.CREATIVE)))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    Vec3d at = sky.body(id).location().position();
                    winch[0] = AxionApi.get().assemblies().spawn(sky.level,
                            new DefinitionRef(new ResourceLocation("axion", "example/winch_rope")),
                            new Vec3(at.x() + 4, at.y(), at.z()), new Quaternionf());
                    world.extras.add(winch[0]);
                }))
                .thenWaitUntil(() -> helper.assertTrue(winch[0].isValid() && winch[0].massProperties().isPresent(),
                        "the winch is not simulated yet"))
                .thenExecute(world.step(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
                    var result = craft.attachments().attach("attelage", winch[0], "sortie_cable", "rope");
                    helper.assertTrue(result.attached(), "not attached: " + result);
                }))
                .thenIdle(12)
                .thenExecute(world.step(() -> {
                    sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO);
                    winch[0].setLinearVelocity(Vec3.ZERO);
                    winch[0].setAngularVelocity(Vec3.ZERO);
                }))
                .thenIdle(2)
                .thenExecute(world.step(() -> {
                    from[0] = sky.body(id).velocity().y();
                    from[1] = winch[0].linearVelocity().y;
                }))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double craft = from[0] - sky.body(id).velocity().y();
                    double towed = from[1] - winch[0].linearVelocity().y;
                    double expected = 2 * 9.81 * Math.pow(10_000.0 / 13_000, 2);
                    EriniumSpace.LOGGER.info("axion environment: towed: craft gained {} m/s, winch {} m/s, expected {}",
                            craft, towed, expected);
                    helper.assertTrue(craft > expected * 0.85 && craft < expected * 1.1 && towed > expected * 0.85
                            && towed < expected * 1.1, "craft " + craft + ", towed " + towed + " for " + expected);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Ce qu'un fournisseur dit d'un bloc n'est pas donné au monde entier ; ce qu'il dit du monde, si. */
    @GameTest(template = "empty", batch = "axionEnvironmentLocal", timeoutTicks = 300)
    public static void aLocalProviderValueIsNotGivenToTheWholeWorld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        BlockPos spot = new BlockPos(0, helper.getLevel().getServer().overworld().getSeaLevel(), 0);
        helper.startSequence()
                .thenExecute(world.step(() -> EnvironmentGameTests.near = (pos, current) -> pos.distSqr(spot) < 10_000
                        ? current.toBuilder().gravity(2).build() : current))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.given(Level.OVERWORLD).gravity() == null,
                            "a local gravity was given to the overworld: " + world.given(Level.OVERWORLD));
                    helper.assertTrue(TODAY.gravity().equals(world.given(FLIGHT).gravity()),
                            "a local gravity was given to the flight world: " + world.given(FLIGHT));
                    EnvironmentGameTests.wide = current -> current.toBuilder().gravity(3).build();
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment overworld = world.given(Level.OVERWORLD);
                    helper.assertTrue(overworld.gravity() != null && overworld.gravity().y() == -3,
                            "what is said of a whole world is not given: " + overworld);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Un air qui disparaît dès le sol : la hauteur d'échelle la plus courte, jamais zéro. */
    @GameTest(template = "empty", batch = "axionEnvironmentThin", timeoutTicks = 300)
    public static void anAirThatVanishesAtOnceIsStillGiven(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenExecute(world.step(() -> world.declare(BodyEnvironment.builder()
                        .atmosphere(new AtmosphereProfile(101.325, 0.001, 40_000, Map.of(), 288)))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(Level.OVERWORLD);
                    helper.assertTrue(given.gravity() != null && given.air() != null && given.air().scaleHeight() == 0.1,
                            "the overworld received " + given);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * Le vent et les rafales qu'un autre mod a posés restent quand le moteur pousse ou retire les siens ; ce qu'un autre
     * a effacé du moteur en posant son vent est redonné.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentWind", timeoutTicks = 400)
    public static void windAndGustsOfAnotherModStayThroughOurPushes(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        DimensionEnvironment.Vector wind = new DimensionEnvironment.Vector(5, 0, 0);
        DimensionEnvironment.Gusts gusts = new DimensionEnvironment.Gusts(2, 10, 3, 0.5, 7);
        PhysicsService physics = AxionApi.get().physics();
        List<String> problems = new ArrayList<>();
        Runnable clear = () -> {
            physics.setEnvironment(Level.OVERWORLD, DimensionEnvironment.NONE);
            physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE);
            SpaceServer.get().restartAxionEnvironment();
        };
        world.restore = clear;
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    physics.setEnvironment(Level.OVERWORLD,
                            DimensionEnvironment.NONE.withWind(wind).withGusts(gusts));
                    EnvironmentGameTests.low = current -> current.toBuilder().gravity(2).build();
                    EnvironmentGameTests.wide = EnvironmentGameTests.low;
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(Level.OVERWORLD);
                    if (given.gravity() == null || given.gravity().y() != -2 || !wind.equals(given.wind())
                            || !gusts.equals(given.gusts())) {
                        problems.add("after our push the overworld has " + given);
                    }
                    EnvironmentGameTests.low = null;
                    EnvironmentGameTests.wide = null;
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(Level.OVERWORLD);
                    if (given.gravity() != null || !wind.equals(given.wind()) || !gusts.equals(given.gusts())) {
                        problems.add("once we have nothing to say the overworld has " + given);
                    }
                    // Un autre mod pose son seul vent : il efface du même coup la pesanteur et l'air du monde de vol.
                    physics.setEnvironment(FLIGHT, DimensionEnvironment.NONE.withWind(wind));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    DimensionEnvironment given = world.given(FLIGHT);
                    if (!TODAY.gravity().equals(given.gravity()) || !TODAY.air().equals(given.air())
                            || !wind.equals(given.wind())) {
                        problems.add("the flight world has " + given);
                    }
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                    world.close();
                }))
                .thenSucceed();
    }

    /** Un engin au repos s'endort ; la pesanteur qui change autour de lui le réveille. */
    @GameTest(template = "empty", batch = "axionEnvironmentSleep", timeoutTicks = 1200)
    public static void aSleepingCraftWakesWhenGravityChanges(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Vec3 at = new Vec3(385000.5, 300, 0.5);
        AxionEnvironmentProbeGameTests.Craft craft =
                new AxionEnvironmentProbeGameTests.Craft(helper, world.flight(), at, 1);
        world.crafts.add(craft);
        Zone[] zone = new Zone[1];
        double[] speed = new double[2];
        helper.startSequence()
                .thenWaitUntil(craft::loaded)
                .thenExecute(world.step(craft::spawn))
                .thenWaitUntil(craft::ready)
                .thenIdle(5)
                .thenExecute(world.step(() -> craft.assembly.setLinearVelocity(Vec3.ZERO)))
                .thenIdle(120)
                .thenExecute(world.step(() -> zone[0] = world.zone(FLIGHT_ID, at, ZoneShapes.sphere(100),
                        said(5, Double.NaN, Double.NaN, true))))
                .thenIdle(REFRESH + 20)
                .thenExecute(world.step(() -> {
                    speed[0] = craft.assembly.linearVelocity().y;
                    world.space.zones().remove(zone[0].id());
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> craft.assembly.setLinearVelocity(Vec3.ZERO)))
                .thenIdle(120)
                .thenExecute(world.step(() -> {
                    EnvironmentGameTests.low = current -> current.toBuilder().gravity(5).build();
                    EnvironmentGameTests.wide = EnvironmentGameTests.low;
                }))
                .thenIdle(REFRESH + 20)
                .thenExecute(world.step(() -> {
                    speed[1] = craft.assembly.linearVelocity().y;
                    EriniumSpace.LOGGER.info("axion environment: a resting craft after a zone of gravity 5 came: {} m/s;"
                            + " after its world got gravity 5: {} m/s", speed[0], speed[1]);
                    helper.assertTrue(speed[0] < -3 && speed[1] < -3, "after a zone " + speed[0]
                            + " m/s, after the gravity of the world " + speed[1] + " m/s");
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * Ce que coûte la pesanteur radiale par tick, écrit au journal : dix engins pilotés, dix figés, dix dont le corps n'est
     * pas un engin d'AxionEngine.
     */
    @GameTest(template = "empty", batch = "axionEnvironmentCost", timeoutTicks = 2000)
    public static void radialGravityCost(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 0);
        world.sky = sky;
        world.declare(air());
        List<UUID> piloted = new ArrayList<>();
        List<UUID> frozen = new ArrayList<>();
        List<UUID> drones = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            piloted.add(sky.craft(TestDeclarations.CRAFT));
            frozen.add(sky.craft(TestDeclarations.CRAFT));
            drones.add(sky.craft(TestDrone.TYPE));
        }
        long[] before = new long[3];
        GameTestSequence steps = helper.startSequence();
        // Trois par trois, chaque fois que les précédents ont rejoint la case du premier. Un véhicule qui part en vol reçoit
        // une case à lui et y tient 31 x 31 chunks, d'un monde haut de 2416 blocs : trente à la fois en tenaient 28 830,
        // 2,4 Gio avant même les joueurs, et la passe complète en mourait.
        for (int i = 0; i < 10; i++) {
            List<UUID> three = List.of(piloted.get(i), frozen.get(i), drones.get(i));
            int flown = i + 1;
            int east = i * 40;
            steps.thenExecute(world.step(() -> {
                        for (int j = 0; j < 3; j++) {
                            sky.fly(three.get(j), new Vec3d(east, 13_000, j * 40));
                        }
                    }))
                    .thenWaitUntil(() -> {
                        sky.ready(three.get(0));
                        sky.ready(three.get(1));
                        boolean drone = world.space.vessels().bodyOf(three.get(2)).isPresent();
                        boolean together = drone && three.stream()
                                .allMatch(one -> sky.origin(one).equals(sky.origin(piloted.get(0))));
                        if (!together) {
                            // Il rejoint la case quand ses chunks y sont prêts : du temps réel, et non des ticks.
                            Chunks.pace(sky.level);
                        }
                        helper.assertTrue(together, drone ? "not in the cell of the others yet" : "no drone");
                    })
                    .thenExecute(world.step(() -> {
                        sky.unforce();
                        List.of(piloted, frozen, drones).forEach(kind -> kind.subList(0, flown).forEach(sky::force));
                    }));
        }
        steps.thenExecute(world.step(() -> {
                    piloted.forEach(one -> sky.pilot(one, GameType.CREATIVE));
                    frozen.forEach(one -> sky.body(one).hold(new Id(EriniumSpace.ID, "test_cost")));
                }))
                .thenIdle(40)
                .thenExecute(world.step(() -> System.arraycopy(SpaceServer.get().axionRadialCost(), 0, before, 0, 3)))
                // Cent tics : les engins pilotés tombent, et chaque tick de plus charge des chunks sur leur route (400 tics
                // épuisaient la mémoire d'une passe complète).
                .thenIdle(100)
                .thenExecute(world.step(() -> {
                    long[] after = SpaceServer.get().axionRadialCost();
                    long ticks = after[0] - before[0];
                    long flying = java.util.stream.Stream.of(piloted, frozen, drones).flatMap(List::stream).filter(one ->
                            world.space.vessels().get(one).orElseThrow().state() instanceof VesselState.Flying).count();
                    EriniumSpace.LOGGER.info("axion environment: radial gravity cost with 10 piloted craft, 10 frozen and"
                            + " 10 drones ({} of them in flight) over {} ticks: {} us a tick, {} gravities computed a tick",
                            flying, ticks, (after[1] - before[1]) / 1000.0 / ticks,
                            (after[2] - before[2]) / (double) ticks);
                    world.close();
                }))
                .thenSucceed();
    }

    // Sans

    @GameTest(template = "empty", batch = "axionEnvironmentOld", timeoutTicks = 300)
    public static void anOldPinWithoutEnvironmentZonesIsNotAnError(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Runnable back = AxionBridge.withoutEnvironmentForTests();
        world.restore = back;
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    SpaceServer.get().restartFlights();
                    zone[0] = world.zone(FLIGHT_ID, new Vec3(360000, 200, 0), ZoneShapes.sphere(5),
                            said(1, Double.NaN, Double.NaN, true));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.pushed(FLIGHT).stream().noneMatch(z -> z.id().equals(id(zone[0]))),
                            "a zone was sent");
                    helper.assertTrue(TODAY.gravity().equals(world.given(FLIGHT).gravity()),
                            "the flight world " + world.given(FLIGHT));
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "axionEnvironmentAbsent", timeoutTicks = 200)
    public static void withoutAxionEngineNothingIsPushedAndNothingThrows(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        World world = new World(helper);
        helper.startSequence()
                .thenExecute(world.step(() -> world.zone(FLIGHT_ID, new Vec3(370000, 200, 0), ZoneShapes.sphere(5),
                        said(1, Double.NaN, Double.NaN, true))))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(world.status(FLIGHT).equals(EnvironmentPush.Status.NONE),
                            "said " + world.status(FLIGHT));
                    world.close();
                }))
                .thenSucceed();
    }

    // Outils

    private static final class World {
        final GameTestHelper helper;
        final SpaceService space;
        final MinecraftServer server;
        final List<UUID> zones = new ArrayList<>();
        final List<AxionEnvironmentProbeGameTests.Craft> crafts = new ArrayList<>();
        FlightGameTests.Sky sky;
        Runnable restore;
        final List<Assembly> extras = new ArrayList<>();

        World(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.space = SpaceApi.require(server);
            Settings.reset();
            EnvironmentGameTests.low = null;
            EnvironmentGameTests.inSpace = null;
            EnvironmentGameTests.near = null;
            EnvironmentGameTests.wide = null;
            space.bodies().reset(HOME);
            // Les zones qu'un essai tombé a laissées.
            space.zones().all().stream().filter(zone -> zone.type().equals(EnvironmentOverride.TYPE))
                    .map(Zone::id).toList().forEach(space.zones()::remove);
        }

        ServerLevel flight() {
            ServerLevel level = server.getLevel(FLIGHT);
            helper.assertTrue(level != null, "no test_zone dimension");
            return level;
        }

        void declare(BodyEnvironment.Builder environment) {
            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), environment.build()).build());
        }

        Zone zone(Id dimension, Vec3 at, ZoneShape shape, CompoundTag data) {
            Zone zone = space.zones().create(EnvironmentOverride.TYPE,
                    new Anchor(Ref.level(dimension), Motion.fixed(at.x, at.y, at.z)), shape, data);
            zones.add(zone.id());
            return zone;
        }

        Zone anchored(Anchor anchor, ZoneShape shape, CompoundTag data) {
            Zone zone = space.zones().create(EnvironmentOverride.TYPE, anchor, shape, data);
            zones.add(zone.id());
            return zone;
        }

        /** Note que cette zone est chez AxionEngine alors qu'elle ne le devrait pas. */
        void note(List<String> sent, ResourceKey<Level> world, Zone zone, String what) {
            if (pushed(world).stream().anyMatch(z -> z.id().equals(id(zone)))) {
                sent.add(what);
            }
        }

        void move(Zone zone, Vec3 to) {
            space.zones().move(zone.id(), new Anchor(Ref.level(FLIGHT_ID), Motion.fixed(to.x, to.y, to.z)));
        }

        DimensionEnvironment given(ResourceKey<Level> world) {
            return AxionApi.get().physics().environment(server.getLevel(world)).environment();
        }

        EnvironmentZones zones(ResourceKey<Level> world) {
            return AxionApi.get().physics().environmentZones(world);
        }

        List<EnvironmentZone> pushed(ResourceKey<Level> world) {
            return zones(world).zones();
        }

        EnvironmentZone only(ResourceKey<Level> world, String id) {
            return pushed(world).stream().filter(zone -> zone.id().equals(id)).findFirst()
                    .orElseThrow(() -> new GameTestAssertException("no zone " + id + " in " + pushed(world)));
        }

        /** Pose directement chez AxionEngine une zone d'une sphère de rayon 1. */
        void put(ResourceKey<Level> world, String id, double x) {
            PhysicsService physics = AxionApi.get().physics();
            physics.environmentZones(world).put(EnvironmentZone.sphere(id, new DimensionEnvironment.Vector(x, 200, 0), 1)
                    .airDensity(1, EnvironmentZone.Operation.REPLACE));
        }

        EnvironmentPush.Status status(ResourceKey<Level> world) {
            return SpaceServer.get().axionEnvironment(server.getLevel(world));
        }

        /** Ce que répond cette commande à quelqu'un qui est dans le monde de vol. */
        String ask(String command) {
            List<String> said = new ArrayList<>();
            CommandSource ear = new CommandSource() {
                @Override
                public void sendSystemMessage(Component message) {
                    said.add(message.getString());
                }

                @Override
                public boolean acceptsSuccess() {
                    return true;
                }

                @Override
                public boolean acceptsFailure() {
                    return true;
                }

                @Override
                public boolean shouldInformAdmins() {
                    return false;
                }
            };
            server.getCommands().performPrefixedCommand(new CommandSourceStack(ear, new Vec3(0, 200, 0), Vec2.ZERO,
                    flight(), 2, "environment", Component.literal("environment"), server, null), command);
            return String.join("\n", said);
        }

        /** Ce pas ; s'il tombe, rien n'est laissé aux essais suivants. */
        Runnable step(Runnable step) {
            return () -> {
                try {
                    step.run();
                } catch (GameTestAssertException failed) {
                    close();
                    throw failed;
                } catch (RuntimeException | Error failed) {
                    EriniumSpace.LOGGER.error("axion environment test step failed", failed);
                    close();
                    throw new GameTestAssertException("step failed: " + failed);
                }
            };
        }

        void close() {
            zones.forEach(id -> {
                if (space.zones().get(id).isPresent()) {
                    space.zones().remove(id);
                }
            });
            extras.stream().filter(Assembly::isValid).forEach(Assembly::remove);
            crafts.forEach(AxionEnvironmentProbeGameTests.Craft::close);
            if (sky != null) {
                sky.close();
            }
            if (restore != null) {
                restore.run();
            }
            EnvironmentGameTests.low = null;
            EnvironmentGameTests.near = null;
            EnvironmentGameTests.wide = null;
            space.bodies().reset(HOME);
            Settings.reset();
        }
    }

    private static BodyEnvironment.Builder air() {
        return BodyEnvironment.builder().atmosphere(new AtmosphereProfile(101.325, 8500, 40_000, Map.of(), 288));
    }

    private static CompoundTag said(double gravity, double pressure, double temperature, boolean visible) {
        CompoundTag data = new CompoundTag();
        if (!Double.isNaN(gravity)) {
            data.putDouble("gravity", gravity);
        }
        if (!Double.isNaN(pressure)) {
            data.putDouble("pressure", pressure);
        }
        if (!Double.isNaN(temperature)) {
            data.putDouble("temperature", temperature);
        }
        data.putBoolean("visible", visible);
        return data;
    }

    static void declare(RegisterSpaceEvent event) {
        event.zoneShape(ball());
    }

    /** Une forme d'un mod : une boule de quatre blocs de rayon. */
    private static ZoneShape.Factory ball() {
        return new ZoneShape.Factory() {
            @Override
            public Id type() {
                return BALL;
            }

            @Override
            public ZoneShape read(String params) {
                return new ZoneShape() {
                    @Override
                    public Id type() {
                        return BALL;
                    }

                    @Override
                    public String params() {
                        return "";
                    }

                    @Override
                    public boolean contains(Vec3d offset) {
                        return offset.length() <= 4;
                    }

                    @Override
                    public double boundingRadius() {
                        return 4;
                    }
                };
            }
        };
    }

    private static String id(Zone zone) {
        return EnvironmentPush.ZONE_PREFIX + zone.id().toString().replace("-", "");
    }

    private static ResourceKey<Level> key(String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(EriniumSpace.ID, path));
    }
}
