package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.physics.DimensionEnvironment;
import dev.axion.api.physics.EnvironmentSample;
import dev.axion.api.physics.EnvironmentZone;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.dimensions.WeatherLaws;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Lot 4, tâche 9 : la météo spatiale et planétaire. Chaque essai a son lot : il change l'activité des étoiles ou ce que
 * tous les mondes reçoivent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SpaceWeatherGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id SUN = new Id(EriniumSpace.ID, "sun");
    private static final Id SOLAR_LAYER = new Id(EriniumSpace.ID, "solar");
    static final Id MOD_LAW = new Id(EriniumSpace.ID, "test_solar");
    private static final Id BROKEN_LAW = new Id(EriniumSpace.ID, "test_solar_broken");
    private static final Id CLOCK_LINKED = new Id(EriniumSpace.ID, "clock_linked");
    private static final ResourceKey<Level> SKY = Worlds.key("test_sky");
    private static final ResourceKey<Level> FLIGHT = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_zone"));
    private static final Id FLIGHT_ID = new Id(EriniumSpace.ID, "test_zone");
    /** De quoi laisser passer deux rafraîchissements d'AxionEngine (environment.sampleTicks, 10). */
    private static final int REFRESH = 22;
    /** Une dose à un mètre telle que Terra reçoive de l'ordre du sievert par heure. */
    private static final double DOSE = 4e12;

    /** Ce que la loi d'essai répond, et la dernière graine qu'elle a reçue. */
    static double modActivity;
    private static long modSeed;

    private SpaceWeatherGameTests() {
    }

    static void declare(RegisterSpaceEvent event) {
        event.solarLaw(MOD_LAW, (star, seconds, seed) -> {
            modSeed = seed;
            return modActivity;
        });
        event.solarLaw(BROKEN_LAW, (star, seconds, seed) -> {
            throw new IllegalStateException("test solar law that fails");
        });
    }

    // Aides

    private static SpaceService start(GameTestHelper helper) {
        Settings.reset();
        EnvironmentGameTests.low = null;
        EnvironmentGameTests.inSpace = null;
        EnvironmentGameTests.near = null;
        EnvironmentGameTests.wide = null;
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        space.bodies().reset(HOME);
        space.zones().all().stream().filter(zone -> zone.type().equals(EnvironmentOverride.TYPE)).map(Zone::id).toList()
                .forEach(space.zones()::remove);
        SpaceServer.get().restartWeather();
        return space;
    }

    /** Ce qu'un essai a posé, retiré. */
    private static void end(SpaceService space) {
        EnvironmentGameTests.wide = null;
        space.bodies().reset(HOME);
        Settings.reset();
        space.environment().invalidate();
    }

    /** Terra avec un air et un fond de rayonnement nul. */
    private static void declareAir(SpaceService space) {
        Body home = space.universe().body(HOME).orElseThrow();
        space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(101.325, 8500, 40_000, Map.of(), 288)).build()).build());
    }

    private static Environment ground(GameTestHelper helper, SpaceService space) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        return space.environment().at(level, new BlockPos(0, level.getSeaLevel(), 0));
    }

    private static boolean solar(GameTestHelper helper, SpaceService space) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        return space.environment().explain(level, new BlockPos(0, level.getSeaLevel(), 0)).stream()
                .map(Contribution::source).anyMatch(SOLAR_LAYER::equals);
    }

    private static GameTestSequence settled(GameTestSequence sequence, GameTestHelper helper) {
        return sequence.thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings")).thenIdle(2);
    }

    private static void near(GameTestHelper helper, double expected, double actual, double slack, String what) {
        helper.assertTrue(Math.abs(expected - actual) <= slack, what + ": expected " + expected + ", got " + actual);
    }

    /** Ce pas ; s'il tombe, rien n'est laissé aux essais suivants. */
    private static Runnable step(SpaceService space, Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                end(space);
                throw e;
            } catch (RuntimeException e) {
                // Levée telle quelle dans une suite, elle arrêterait le serveur d'essais et les autres essais avec lui.
                end(space);
                throw new GameTestAssertException(e.toString());
            }
        };
    }

    // L'activité des étoiles

    @GameTest(template = "empty", batch = "weatherCalm", timeoutTicks = 200)
    public static void aCalmStarChangesNothing(GameTestHelper helper) {
        SpaceService space = start(helper);
        Settings.hold(SpaceConfig.STAR_DOSE, DOSE);
        declareAir(space);
        settled(helper.startSequence(), helper)
                .thenExecute(step(space, () -> {
                    near(helper, 0, space.weather().solarActivity(SUN), 0, "activity");
                    helper.assertTrue(!solar(helper, space), "the solar layer spoke of a calm star");
                    helper.assertTrue(ground(helper, space).value(SpaceWeatherService.SOLAR_ACTIVITY).isEmpty(),
                            "a calm star has a value");
                    end(space);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "weatherRadiation", timeoutTicks = 300)
    public static void solarActivityRaisesTheRadiationFlux(GameTestHelper helper) {
        SpaceService space = start(helper);
        Settings.hold(SpaceConfig.STAR_DOSE, DOSE);
        declareAir(space);
        double[] quiet = new double[2];
        GameTestSequence sequence = settled(helper.startSequence(), helper)
                .thenExecute(step(space, () -> {
                    Environment calm = ground(helper, space);
                    quiet[0] = calm.radiation();
                    quiet[1] = calm.temperature();
                    helper.assertTrue(quiet[0] > 1e-3, "no radiation to raise: " + quiet[0]);
                    Settings.hold(SpaceConfig.SOLAR_ACTIVITY, 0.5);
                }));
        sequence = settled(sequence, helper).thenExecute(step(space, () -> {
            Environment storm = ground(helper, space);
            near(helper, 1.5, storm.radiation() / quiet[0], 1e-3, "radiation of a half storm");
            near(helper, quiet[1], storm.temperature(), 0.5, "temperature without a setting");
            near(helper, 0.5, storm.value(SpaceWeatherService.SOLAR_ACTIVITY).orElse(-1), 0, "the free value");
            helper.assertTrue(solar(helper, space), "explain does not name the solar layer");
            quiet[1] = storm.temperature();
            Settings.hold(SpaceConfig.SOLAR_RADIATION_GAIN, 4.0);
            Settings.hold(SpaceConfig.SOLAR_TEMPERATURE, 20.0);
        }));
        sequence = settled(sequence, helper).thenExecute(step(space, () -> {
            Environment storm = ground(helper, space);
            near(helper, 3, storm.radiation() / quiet[0], 1e-3, "radiation with a gain of 4");
            near(helper, quiet[1] + 10, storm.temperature(), 0.5, "temperature of a half storm");
            Settings.hold(SpaceConfig.ENVIRONMENT_DISABLED, List.of(SOLAR_LAYER.toString()));
        }));
        settled(sequence, helper).thenExecute(step(space, () -> {
            near(helper, 1, ground(helper, space).radiation() / quiet[0], 1e-3, "radiation with the layer disabled");
            end(space);
        })).thenSucceed();
    }

    @GameTest(template = "empty", batch = "weatherBoost", timeoutTicks = 500)
    public static void aBoostEndsByItself(GameTestHelper helper) {
        SpaceService space = start(helper);
        Settings.hold(SpaceConfig.STAR_DOSE, DOSE);
        Settings.hold(SpaceConfig.SOLAR_ACTIVITY, 0.2);
        declareAir(space);
        double[] before = new double[2];
        EventCondition stormy = EventConditions.solarActivityAtLeast(SUN, 0.6);
        EventContext context = context(helper.getLevel().getServer(), space);
        settled(helper.startSequence(), helper)
                .thenExecute(step(space, () -> {
                    SpaceWeatherService weather = space.weather();
                    near(helper, 0.2, weather.solarActivity(SUN), 0, "activity before");
                    helper.assertTrue(!stormy.test(context), "stormy before the storm");
                    before[0] = ground(helper, space).radiation();
                    before[1] = space.time();
                    for (Runnable bad : new Runnable[] {() -> weather.boost(new Id(EriniumSpace.ID, "nobody"), 0.5, 5),
                            () -> weather.boost(SUN, 0, 5), () -> weather.boost(SUN, 0.5, 0)}) {
                        try {
                            bad.run();
                            helper.fail("an impossible storm was taken");
                        } catch (IllegalArgumentException expected) {
                            // Refusé.
                        }
                    }
                    helper.assertTrue(weather.boost(SUN, 0.5, 5), "the storm was not taken");
                    near(helper, 0.7, weather.solarActivity(SUN), 1e-9, "activity during the storm");
                    helper.assertTrue(stormy.test(context), "not stormy during the storm");
                    near(helper, 1.7 / 1.2, ground(helper, space).radiation() / before[0], 1e-3,
                            "radiation at once");
                    near(helper, 0.7, weather.weatherAt(helper.getLevel().getServer().overworld()).custom()
                            .getOrDefault(SpaceWeatherService.SOLAR_ACTIVITY, -1.0), 1e-9, "weather of the world");
                    // L'orage survit à un redémarrage : il est relu de la sauvegarde.
                    SpaceServer.get().restartWeather();
                    near(helper, 0.7, space.weather().solarActivity(SUN), 1e-9, "activity after a restart");
                }))
                .thenWaitUntil(() -> helper.assertTrue(space.time() >= before[1] + 7, "waiting for the storm to end"))
                .thenExecute(step(space, () -> {
                    near(helper, 0.2, space.weather().solarActivity(SUN), 1e-9, "activity after the storm");
                    helper.assertTrue(!stormy.test(context), "still stormy");
                    near(helper, 1, ground(helper, space).radiation() / before[0], 1e-3, "radiation after the storm");
                    end(space);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "weatherStorms", timeoutTicks = 300)
    public static void aStormMayExceedOneAndBeCalledOff(GameTestHelper helper) {
        SpaceService space = start(helper);
        Settings.hold(SpaceConfig.STAR_DOSE, DOSE);
        Settings.hold(SpaceConfig.SOLAR_ACTIVITY, 0.2);
        declareAir(space);
        Id mine = new Id(EriniumSpace.ID, "test_storm_a");
        Id other = new Id(EriniumSpace.ID, "test_storm_b");
        double[] before = new double[1];
        settled(helper.startSequence(), helper)
                .thenExecute(step(space, () -> {
                    space.weather().calm(SUN);
                    before[0] = ground(helper, space).radiation();
                    helper.assertTrue(space.weather().boost(SUN, mine, 5, 600), "not taken");
                    near(helper, 5.2, space.weather().solarActivity(SUN), 1e-9, "a storm above 1");
                    near(helper, 6.2 / 1.2, ground(helper, space).radiation() / before[0], 1e-3, "its radiation");
                    // Le même nom : l'orage est réglé, pas empilé.
                    space.weather().boost(SUN, mine, 3, 600);
                    near(helper, 3.2, space.weather().solarActivity(SUN), 1e-9, "replaced");
                    space.weather().boost(SUN, other, 2, 600);
                    space.weather().boost(SUN, 1, 600);
                    helper.assertTrue(space.weather().boosts(SUN).stream().map(b -> b.amount()).toList()
                            .equals(List.of(3.0, 2.0, 1.0)), "running: " + space.weather().boosts(SUN));
                    SpaceServer.get().restartWeather();
                    near(helper, 3.2, space.weather().solarActivity(SUN), 1e-9, "after a restart");
                    helper.assertTrue(space.weather().cancelBoost(SUN, mine), "not called off");
                    helper.assertTrue(!space.weather().cancelBoost(SUN, mine), "called off twice");
                    near(helper, 2.2, space.weather().solarActivity(SUN), 1e-9, "the other storm stays");
                    helper.assertTrue(space.weather().calm(SUN), "nothing to calm");
                    near(helper, 0.2, space.weather().solarActivity(SUN), 1e-9, "calm");
                    near(helper, 1, ground(helper, space).radiation() / before[0], 1e-3, "radiation after calm");
                    helper.assertTrue(space.weather().boosts(SUN).isEmpty(), "storms stay");
                    end(space);
                }))
                .thenSucceed();
    }

    private static EventContext context(MinecraftServer server, SpaceService space) {
        return new EventContext() {
            @Override
            public MinecraftServer server() {
                return server;
            }

            @Override
            public Universe universe() {
                return space.universe();
            }

            @Override
            public double time() {
                return space.time();
            }

            @Override
            public Random random() {
                return new Random(1);
            }

            @Override
            public boolean catchUp() {
                return false;
            }

            @Override
            public Optional<Anchor> anchor() {
                return Optional.empty();
            }
        };
    }

    @GameTest(template = "empty", batch = "weatherModLaw", timeoutTicks = 300)
    public static void aSolarLawFromAModIsUsedAndOneThatThrowsFallsBackToFixed(GameTestHelper helper) {
        SpaceService space = start(helper);
        modActivity = 0.8;
        Settings.hold(SpaceConfig.SOLAR_ACTIVITY, 0.3);
        Settings.hold(SpaceConfig.SOLAR_STARS, List.of(SUN + " law=" + MOD_LAW));
        GameTestSequence sequence = settled(helper.startSequence(), helper).thenExecute(step(space, () -> {
            near(helper, 0.8, space.weather().solarActivity(SUN), 0, "the law of the mod");
            helper.assertTrue(modSeed == space.seed(), "the law got the seed " + modSeed);
            near(helper, 0.3, space.weather().solarActivity(HOME), 0, "another star keeps the usual law");
            modActivity = Double.NaN;
            space.environment().invalidate();
            near(helper, 0.3, space.weather().solarActivity(SUN), 0, "a law that gives no number");
            modActivity = 7;
            space.environment().invalidate();
            near(helper, 7, space.weather().solarActivity(SUN), 0, "a law that goes past 1");
            Settings.hold(SpaceConfig.SOLAR_STARS, List.of(SUN + " law=" + BROKEN_LAW + " activity=0.4"));
        }));
        settled(sequence, helper).thenExecute(step(space, () -> {
            near(helper, 0.4, space.weather().solarActivity(SUN), 0, "a law that throws");
            end(space);
        })).thenSucceed();
    }

    @GameTest(template = "empty", batch = "weatherRemovedLaw", timeoutTicks = 300)
    public static void aRemovedLawKeepsTheSetting(GameTestHelper helper) {
        SpaceService space = start(helper);
        Settings.hold(SpaceConfig.SOLAR_LAW, "gone:law");
        Settings.hold(SpaceConfig.SOLAR_ACTIVITY, 0.4);
        settled(helper.startSequence(), helper).thenExecute(step(space, () -> {
            near(helper, 0.4, space.weather().solarActivity(SUN), 0, "activity without the law");
            helper.assertTrue(SpaceConfig.SOLAR_LAW.get().equals("gone:law"), SpaceConfig.SOLAR_LAW.get());
            end(space);
        })).thenSucceed();
    }

    // La météo des mondes

    private static void clean(SpaceService space) {
        SpaceServer server = SpaceServer.get();
        server.dimensionRecords().remove(new Id(SKY.location().getNamespace(), SKY.location().getPath()));
        server.restartLevels();
        end(space);
    }

    private static CompoundTag linked(double rain, double period) {
        CompoundTag params = new CompoundTag();
        params.putString("body", HOME.toString());
        params.putDouble("period", period);
        params.putDouble("rain", rain);
        params.putDouble("thunder", 0);
        return params;
    }

    /** La chance de pluie suit la saison et l'heure de l'astre. */
    @GameTest(template = "empty", batch = "weatherClockLinked", timeoutTicks = 200)
    public static void rainOnABodyFollowsItsClockLaw(GameTestHelper helper) {
        SpaceService space = start(helper);
        ServerLevel sky = helper.getLevel().getServer().getLevel(SKY);
        helper.assertTrue(sky != null, "no test_sky world");
        try {
            // Une année si longue que sa part écoulée reste près de zéro : la saison est à son pic.
            CompoundTag season = linked(0.5, 10);
            season.putDouble("season", 10);
            season.putDouble("year", 1e12);
            season.putDouble("seasonPeak", 0);
            space.dimensions().setWeather(SKY, CLOCK_LINKED, season);
            helper.assertTrue(sky.getLevelData().isRaining(), "no rain at the peak of the season");
            season.putDouble("seasonPeak", 0.5);
            space.dimensions().setWeather(SKY, CLOCK_LINKED, season);
            helper.assertTrue(!sky.getLevelData().isRaining(), "rain half a year from the peak");
            // L'heure du jour de Terra (1200 s par tour), lue au début de la période.
            double start = Math.floor(space.time() / 10) * 10;
            double phase = start / 1200 - Math.floor(start / 1200);
            CompoundTag day = linked(0.5, 10);
            day.putDouble("daily", 10);
            day.putDouble("dayPeak", phase);
            space.dimensions().setWeather(SKY, CLOCK_LINKED, day);
            helper.assertTrue(sky.getLevelData().isRaining(), "no rain at the peak of the day, phase " + phase);
            day.putDouble("dayPeak", phase + 0.5);
            space.dimensions().setWeather(SKY, CLOCK_LINKED, day);
            helper.assertTrue(!sky.getLevelData().isRaining(), "rain half a day from the peak, phase " + phase);
        } finally {
            clean(space);
        }
        helper.succeed();
    }

    /** Même graine du monde, même temps, après un redémarrage des mondes. */
    @GameTest(template = "empty", batch = "weatherRestart", timeoutTicks = 300)
    public static void theWeatherIsTheSameAfterARestartForTheSameSeed(GameTestHelper helper) {
        SpaceService space = start(helper);
        ServerLevel sky = helper.getLevel().getServer().getLevel(SKY);
        helper.assertTrue(sky != null, "no test_sky world");
        // Une période bien plus longue que l'heure de l'univers : un seul tirage pour tout l'essai, pluie ou non selon
        // la graine de ce monde. L'essai attend ce tirage-là, quel qu'il soit.
        double period = 1e12;
        boolean rain = WeatherLaws.seededCycle(sky.getSeed(), space.time(), period, 0.5, 0).rain() >= 0.5f;
        CompoundTag params = linked(0.5, period);
        Settings.hold(SpaceConfig.WEATHER_TICKS, 5);
        settled(helper.startSequence(), helper)
                .thenExecute(step(space, () -> {
                    space.dimensions().setWeather(SKY, CLOCK_LINKED, params);
                    helper.assertTrue(sky.getLevelData().isRaining() == rain, "the world does not follow the draw " + rain);
                    // Le contraire du tirage, posé à la main : seule la loi relue après le redémarrage le défait.
                    sky.setWeatherParameters(rain ? 6000 : 0, rain ? 0 : 6000, !rain, false);
                    helper.assertTrue(sky.getLevelData().isRaining() != rain, "the weather could not be turned");
                    SpaceServer.get().restartLevels();
                }))
                .thenIdle(12)
                .thenExecute(step(space, () -> {
                    helper.assertTrue(sky.getLevelData().isRaining() == rain, "the weather changed with a restart");
                    clean(space);
                }))
                .thenSucceed();
    }

    // AxionEngine

    @GameTest(template = "empty", batch = "weatherAxion", timeoutTicks = 500)
    public static void windRainAndWetArePushedToAxionEngine(GameTestHelper helper) {
        SpaceService space = start(helper);
        MinecraftServer server = helper.getLevel().getServer();
        EnvironmentGameTests.wide = current -> current.toBuilder().value(SpaceWeatherService.WIND_X, 12)
                .value(SpaceWeatherService.RAIN, 0.5).value(SpaceWeatherService.WET, 0.25).build();
        space.environment().invalidate();
        if (!AxionBridge.ready()) {
            // Sans AxionEngine : les valeurs sont là pour les mods, rien n'est poussé ni ne lève.
            helper.startSequence()
                    .thenIdle(REFRESH)
                    .thenExecute(step(space, () -> {
                        near(helper, 0.5, space.weather().weatherAt(server.overworld()).custom()
                                .getOrDefault(SpaceWeatherService.RAIN, -1.0), 0, "rain of the world");
                        end(space);
                    }))
                    .thenSucceed();
            return;
        }
        Vec3 spot = new Vec3(270000.5, 200, 0.5);
        CompoundTag data = new CompoundTag();
        CompoundTag values = new CompoundTag();
        values.putDouble(SpaceWeatherService.WIND_Z.toString(), 3);
        values.putDouble(SpaceWeatherService.RAIN.toString(), 1);
        data.put("values", values);
        data.putBoolean("visible", true);
        space.zones().create(EnvironmentOverride.TYPE,
                new Anchor(Ref.level(FLIGHT_ID), Motion.fixed(spot.x, spot.y, spot.z)), ZoneShapes.sphere(20), data);
        GameTestSequence sequence = helper.startSequence()
                .thenIdle(REFRESH)
                .thenExecute(step(space, () -> {
                    DimensionEnvironment.Vector wind = new DimensionEnvironment.Vector(12, 0, 0);
                    helper.assertTrue(wind.equals(given(server, FLIGHT).wind()),
                            "wind of the flight world " + given(server, FLIGHT));
                    helper.assertTrue(wind.equals(given(server, Level.OVERWORLD).wind()),
                            "wind of the overworld " + given(server, Level.OVERWORLD));
                    EnvironmentSample away = sample(server, FLIGHT, spot.add(1000, 0, 0));
                    near(helper, 0.5, away.rain(), 0, "rain of the world");
                    near(helper, 0.25, away.wet(), 0, "wet ground of the world");
                    near(helper, 12, away.wind().x(), 1e-6, "wind away from the zone");
                    EnvironmentSample inside = sample(server, FLIGHT, spot);
                    near(helper, 1, inside.rain(), 0, "rain in the zone");
                    near(helper, 3, inside.wind().z(), 1e-6, "wind in the zone");
                    near(helper, 0, inside.wind().x(), 1e-6, "the zone replaces the wind of the world");
                    Settings.hold(SpaceConfig.WEATHER_AXION, false);
                }));
        settled(sequence, helper)
                .thenIdle(REFRESH)
                .thenExecute(step(space, () -> {
                    helper.assertTrue(DimensionEnvironment.Vector.ZERO.equals(given(server, FLIGHT).wind()),
                            "weather off, wind of the flight world " + given(server, FLIGHT));
                    helper.assertTrue(given(server, Level.OVERWORLD).wind() == null,
                            "weather off, wind of the overworld " + given(server, Level.OVERWORLD));
                    EnvironmentSample inside = sample(server, FLIGHT, spot);
                    near(helper, 0, inside.rain(), 0, "weather off, rain in the zone");
                    near(helper, 0, inside.wind().z(), 0, "weather off, wind in the zone");
                    Settings.release(SpaceConfig.WEATHER_AXION);
                    EnvironmentGameTests.wide = null;
                    space.zones().all().stream().filter(zone -> zone.type().equals(EnvironmentOverride.TYPE))
                            .map(Zone::id).toList().forEach(space.zones()::remove);
                    space.environment().invalidate();
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(REFRESH)
                .thenExecute(step(space, () -> {
                    helper.assertTrue(given(server, Level.OVERWORLD).wind() == null,
                            "once nothing is said, wind of the overworld " + given(server, Level.OVERWORLD));
                    List<String> left = AxionApi.get().physics().environmentZones(FLIGHT).zones().stream()
                            .map(EnvironmentZone::id).filter(id -> id.startsWith("eriniumspace:")).toList();
                    helper.assertTrue(left.isEmpty(), "zones left: " + left);
                    end(space);
                }))
                .thenSucceed();
    }

    private static DimensionEnvironment given(MinecraftServer server, ResourceKey<Level> world) {
        return AxionApi.get().physics().environment(server.getLevel(world)).environment();
    }

    private static EnvironmentSample sample(MinecraftServer server, ResourceKey<Level> world, Vec3 at) {
        return AxionApi.get().physics().environmentAt(server.getLevel(world), at);
    }
}
