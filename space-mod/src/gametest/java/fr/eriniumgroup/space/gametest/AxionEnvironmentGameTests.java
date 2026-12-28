package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.EnvironmentSample;
import dev.axion.api.physics.EnvironmentZone;
import dev.axion.api.physics.EnvironmentZones;
import dev.axion.api.physics.PhysicsService;
import fr.eriniumgroup.space.EriniumSpace;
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
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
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

/**
 * Lot 4, tâche 7 : ce que le moteur donne à AxionEngine de l'environnement (M5b). Sans AxionEngine, ces essais passent
 * sans rien juger, sauf {@link #withoutAxionEngineNothingIsPushedAndNothingThrows}. Chaque essai a son lot : il change
 * ce que tous les mondes reçoivent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionEnvironmentGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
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
                .thenExecute(world.step(() -> EnvironmentGameTests.low =
                        current -> current.toBuilder().gravity(2).pressure(50).temperature(250).build()))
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
                    for (int i = 0; i < 3; i++) {
                        world.zone(FLIGHT_ID, new Vec3(301000 + i * 1000, 300, 0), ZoneShapes.sphere(2),
                                said(1, Double.NaN, Double.NaN, true));
                    }
                    near[0] = world.zone(FLIGHT_ID, at.add(20, 0, 0), ZoneShapes.sphere(2),
                            said(1, Double.NaN, Double.NaN, true));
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

    /** Des cellules deviennent leur boîte ; une zone cachée aux joueurs n'est pas envoyée sans le réglage. */
    @GameTest(template = "empty", batch = "axionEnvironmentShapes", timeoutTicks = 400)
    public static void aFreeShapeIsApproximatedAndSaid(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper);
        Zone[] zone = new Zone[2];
        helper.startSequence()
                .thenExecute(world.step(() -> {
                    zone[0] = world.zone(FLIGHT_ID, new Vec3(340000, 200, 0), ZoneShapes.cells(List.of(new BlockPos(0, 0, 0),
                            new BlockPos(1, 0, 0), new BlockPos(2, 0, 0), new BlockPos(0, 1, 0), new BlockPos(0, 0, 3))),
                            said(1, Double.NaN, Double.NaN, true));
                    zone[1] = world.zone(FLIGHT_ID, new Vec3(340100, 200, 0), ZoneShapes.sphere(3),
                            said(1, Double.NaN, Double.NaN, false));
                }))
                .thenIdle(REFRESH)
                .thenExecute(world.step(() -> {
                    EnvironmentZone box = world.only(FLIGHT, id(zone[0]));
                    helper.assertTrue(box.min().x() == 339999.5 && box.max().x() == 340002.5 && box.min().y() == 199.5
                            && box.max().y() == 201.5 && box.max().z() == 3.5, "box " + box.min() + " " + box.max());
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
                .thenExecute(world.step(() -> sky.body(id).setMotion(Vec3d.ZERO, Vec3d.ZERO)))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    double drift = sky.body(id).velocity().length();
                    helper.assertTrue(drift < 0.5, "pulled outside the sphere of Terra: " + drift);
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

        World(GameTestHelper helper) {
            this.helper = helper;
            this.server = helper.getLevel().getServer();
            this.space = SpaceApi.require(server);
            Settings.reset();
            EnvironmentGameTests.low = null;
            EnvironmentGameTests.inSpace = null;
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
            crafts.forEach(AxionEnvironmentProbeGameTests.Craft::close);
            if (sky != null) {
                sky.close();
            }
            if (restore != null) {
                restore.run();
            }
            EnvironmentGameTests.low = null;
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

    private static String id(Zone zone) {
        return EnvironmentPush.ZONE_PREFIX + zone.id().toString().replace("-", "");
    }

    private static ResourceKey<Level> key(String path) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(EriniumSpace.ID, path));
    }
}
