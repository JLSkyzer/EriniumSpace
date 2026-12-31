package fr.eriniumgroup.space.gametest;

import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.data;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.guard;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.leave;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.overworld;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.remove;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.server;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.space;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.spot;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.survivor;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.weighsAsOnTheMoon;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.weighsAsUsual;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.weight;
import static fr.eriniumgroup.space.gametest.EnvironmentApplyGameTests.zone;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.settings.BodySettings;
import fr.eriniumgroup.space.api.settings.SettingsService;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.config.ApplyMode;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les réglages qu'un mod pose : pour le serveur, un monde ou un astre. Chaque essai a son lot. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SettingsGameTests {
    private static final Id MOON_BODY = new Id(EriniumSpace.ID, "moon");
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id SUN = new Id(EriniumSpace.ID, "sun");
    /** Un monde que rien n'habite, réglé par la déclaration d'essai. */
    static final Id DECLARED_WORLD = new Id(EriniumSpace.ID, "nowhere_declared");
    private static final ResourceKey<Level> MOON = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "moon"));
    private static final String GRAVITY = "environment.apply.gravity";

    private static SettingsService settings(GameTestHelper helper) {
        return space(helper).settings();
    }

    private static void clear(GameTestHelper helper) {
        Settings.reset();
        SettingsService settings = settings(helper);
        settings.paths().forEach(settings::reset);
        Id moon = MOON_BODY;
        settings.paths().forEach(path -> settings.reset(path, moon));
        // Un essai tombé avant sa remise en place laisserait un astre réglé.
        space(helper).bodies().reset(MOON_BODY);
        space(helper).bodies().reset(SUN);
    }

    /**
     * Un réglage d'essai garde sa valeur tant qu'un essai ne la change pas, même au milieu d'un tick, et le fichier de
     * réglages du serveur n'est pas touché : Forge le relirait sur un autre fil et remettrait l'ancienne valeur.
     */
    @GameTest(template = "empty", batch = "settingsHeld")
    public static void aHeldSettingNeverChangesByItself(GameTestHelper helper) throws IOException {
        clear(helper);
        Path file = server(helper).getWorldPath(new LevelResource("serverconfig"))
                .resolve(EriniumSpace.ID + "-server.toml");
        String before = Files.readString(file);
        String lost = "";
        for (int i = 1; i <= 400 && lost.isEmpty(); i++) {
            Settings.hold(SpaceConfig.DOCK_REACH, i);
            for (long end = System.nanoTime() + 2_000_000; System.nanoTime() < end && lost.isEmpty(); ) {
                double read = SpaceConfig.DOCK_REACH.stored();
                lost = read == i ? "" : "held at " + i + ", the setting reads " + read;
            }
        }
        Settings.release(SpaceConfig.DOCK_REACH);
        helper.assertTrue(lost.isEmpty(), lost);
        helper.assertTrue(before.equals(Files.readString(file)), "the tests wrote the settings file of the server");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "settingsWorld", timeoutTicks = 300)
    public static void aSettingForOneWorldHoldsThereOnly(GameTestHelper helper) {
        clear(helper);
        Settings.hold(SpaceConfig.APPLY_GRAVITY, ApplyMode.OFF);
        ServerLevel moon = server(helper).getLevel(MOON);
        Vec3 at = spot(helper, 40);
        Id moonWorld = new Id(EriniumSpace.ID, "moon");
        ServerPlayer[] player = new ServerPlayer[2];
        Zone[] zone = new Zone[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("gravity", 1.62));
                    player[0] = survivor(helper, moon, new Vec3(0.5, moon.getSeaLevel(), 0.5));
                    player[1] = survivor(helper, overworld(helper), at);
                    settings(helper).set(GRAVITY, moonWorld, "on");
                    Object read = settings(helper).get(GRAVITY, moonWorld);
                    Object elsewhere = settings(helper).get(GRAVITY);
                    helper.assertTrue("ON".equals(read) && "OFF".equals(elsewhere),
                            "the moon reads " + read + ", the server " + elsewhere);
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsOnTheMoon(player[0]), "on the moon the player weighs "
                            + weight(player[0]));
                    helper.assertTrue(weighsAsUsual(player[1]), "elsewhere the player weighs " + weight(player[1]));
                    settings(helper).reset(GRAVITY, moonWorld);
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    double after = weight(player[0]);
                    boolean usual = weighsAsUsual(player[0]);
                    leave(player);
                    remove(helper, zone[0]);
                    Settings.reset();
                    helper.assertTrue(usual, "reset, the player on the moon still weighs " + after);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "settingsBody", timeoutTicks = 300)
    public static void aBodyCarriesItsOwnSettings(GameTestHelper helper) {
        clear(helper);
        SpaceService space = space(helper);
        ServerLevel moon = server(helper).getLevel(MOON);
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    Body body = space.universe().body(MOON_BODY).orElseThrow();
                    space.bodies().put(BodySettings.KEY.set(body.toBuilder(), new BodySettings(Map.of(
                            GRAVITY, "ON", "environment.deepSpaceKelvin", 42))).build());
                    player[0] = survivor(helper, moon, new Vec3(0.5, moon.getSeaLevel(), 0.5));
                    double nearMoon = space.environment().at(around(space, MOON_BODY, 3000)).temperature();
                    double nearHome = space.environment().at(around(space, HOME, 30_000)).temperature();
                    helper.assertTrue(nearMoon == 42 && nearHome != 42,
                            "near the moon " + nearMoon + " K, near home " + nearHome + " K");
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    double weighs = weight(player[0]);
                    boolean lunar = weighsAsOnTheMoon(player[0]);
                    space.bodies().reset(MOON_BODY);
                    helper.assertTrue(lunar, "the moon says ON, the player weighs " + weighs);
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    double after = weight(player[0]);
                    boolean usual = weighsAsUsual(player[0]);
                    leave(player[0]);
                    helper.assertTrue(usual, "the body reset, the player still weighs " + after);
                }))
                .thenSucceed();
    }

    private static Pose around(SpaceService space, Id body, double fromCentre) {
        SpacePos centre = space.poseOf(Ref.body(body)).orElseThrow().position();
        return Pose.at(centre.plus(new Vec3d(0, fromCentre, 0)));
    }

    @GameTest(template = "empty", batch = "settingsStar")
    public static void aStarCarriesItsSolarSettings(GameTestHelper helper) {
        clear(helper);
        SpaceService space = space(helper);
        double calm = space.weather().solarActivity(SUN);
        Body sun = space.universe().body(SUN).orElseThrow();
        space.bodies().put(BodySettings.KEY.set(sun.toBuilder(),
                new BodySettings(Map.of("weather.solar.activity", 0.5))).build());
        double active;
        try {
            active = space.weather().solarActivity(SUN);
        } finally {
            space.bodies().reset(SUN);
        }
        helper.assertTrue(calm == 0 && active == 0.5, "calm " + calm + ", with the star's setting " + active);
        helper.assertTrue(space.weather().solarActivity(SUN) == 0, "the body reset, the star stays active");
        // La loi aussi est à l'étoile : celle d'un mod, sans toucher aux réglages du serveur.
        double before = SpaceWeatherGameTests.modActivity;
        SpaceWeatherGameTests.modActivity = 0.3;
        space.bodies().put(BodySettings.KEY.set(sun.toBuilder(), new BodySettings(Map.of("weather.solar.law",
                SpaceWeatherGameTests.MOD_LAW.toString()))).build());
        double ruled;
        try {
            ruled = space.weather().solarActivity(SUN);
        } finally {
            space.bodies().reset(SUN);
            SpaceWeatherGameTests.modActivity = before;
        }
        helper.assertTrue(ruled == 0.3, "with the star's own law the activity is " + ruled);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "settingsRead")
    public static void settingsAreReadBackAndBadOnesRefused(GameTestHelper helper) {
        clear(helper);
        SettingsService settings = settings(helper);
        List<String> wrong = new java.util.ArrayList<>();
        check(wrong, settings.paths().contains(GRAVITY) && settings.paths().contains("storage.backend"),
                "paths: " + settings.paths().size());
        check(wrong, settings.byPlace(GRAVITY) && !settings.byPlace("storage.backend"), "byPlace");
        settings.set("environment.thermal.coldBelowKelvin", 100);
        check(wrong, Double.valueOf(100).equals(settings.get("environment.thermal.coldBelowKelvin"))
                && SpaceConfig.COLD_BELOW_KELVIN.get() == 100, "server: "
                + settings.get("environment.thermal.coldBelowKelvin"));
        settings.reset("environment.thermal.coldBelowKelvin");
        check(wrong, Double.valueOf(273.15).equals(settings.get("environment.thermal.coldBelowKelvin")), "reset");
        settings.set("environment.breath.gases", List.of("mymod:oxygen"));
        check(wrong, List.of("mymod:oxygen").equals(settings.get("environment.breath.gases")), "list");
        settings.reset("environment.breath.gases");
        refused(wrong, "unknown key", () -> settings.set("environment.nothing", 1));
        refused(wrong, "unknown key read", () -> settings.get("environment.nothing"));
        refused(wrong, "below the range", () -> settings.set("environment.thermal.coldBelowKelvin", -1));
        refused(wrong, "not a number", () -> settings.set("environment.thermal.coldBelowKelvin", "cold"));
        refused(wrong, "half an integer", () -> settings.set("environment.sampleTicks", 1.5));
        refused(wrong, "no such mode", () -> settings.set(GRAVITY, "SOMETIMES"));
        refused(wrong, "not by place", () -> settings.set("storage.flushSeconds", DECLARED_WORLD, 10));
        helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "settingsDeclared")
    public static void aDeclaredSettingHoldsFromTheStart(GameTestHelper helper) {
        clear(helper);
        SettingsService settings = settings(helper);
        Object there = settings.get("environment.thermal.coldBelowKelvin", DECLARED_WORLD);
        Object elsewhere = settings.get("environment.thermal.coldBelowKelvin");
        helper.assertTrue(Double.valueOf(1.5).equals(there) && Double.valueOf(273.15).equals(elsewhere),
                "declared " + there + ", server " + elsewhere);
        settings.set("environment.thermal.coldBelowKelvin", DECLARED_WORLD, 3);
        settings.reset("environment.thermal.coldBelowKelvin", DECLARED_WORLD);
        helper.assertTrue(Double.valueOf(1.5).equals(
                settings.get("environment.thermal.coldBelowKelvin", DECLARED_WORLD)), "the declaration is lost");
        helper.succeed();
    }

    private static void check(List<String> wrong, boolean right, String said) {
        if (!right) {
            wrong.add(said);
        }
    }

    private static void refused(List<String> wrong, String what, Runnable action) {
        try {
            action.run();
            wrong.add("accepted: " + what);
        } catch (IllegalArgumentException expected) {
            // Attendu.
        }
    }

    /** Les plafonds que l'on peut relever bien au-delà de leur valeur de départ. */
    @GameTest(template = "empty", batch = "settingsCaps")
    public static void theHardCapsAreOpen(GameTestHelper helper) {
        clear(helper);
        SettingsService settings = space(helper).settings();
        Map<String, Object> wanted = Map.of("meteors.maxSpeed", 1_000_000.0, "meteors.maxCraterRadius", 192,
                "meteors.maxActive", 5_000, "environment.volume.maxBlocks", 50_000_000, "flight.preloadSeconds", 600.0,
                "flight.preloadBlocks", 8_192);
        List<String> refused = new ArrayList<>();
        wanted.forEach((path, value) -> {
            try {
                settings.set(path, value);
                settings.reset(path);
            } catch (IllegalArgumentException e) {
                refused.add(e.getMessage());
            }
        });
        helper.assertTrue(refused.isEmpty(), "refused: " + refused);
        helper.succeed();
    }
}
