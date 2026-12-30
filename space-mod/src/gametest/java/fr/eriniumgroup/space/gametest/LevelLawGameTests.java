package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.dimensions.DayLaws;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.dimensions.Law;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.Arrays;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import java.util.concurrent.CompletableFuture;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.level.SleepFinishedTimeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Le jour, la météo et l'état propres à un monde que Minecraft a créé au démarrage (lot 3, tâche 3). Chaque essai a son
 * lot : ils changent tous les données d'un monde que d'autres essais lisent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class LevelLawGameTests {
    static final Id CLOCK = new Id(EriniumSpace.ID, "test_clock");
    static final Id BROKEN_CLOCK = new Id(EriniumSpace.ID, "test_broken_clock");
    static final Id WEATHER = new Id(EriniumSpace.ID, "test_weather");
    static final Id BROKEN_WEATHER = new Id(EriniumSpace.ID, "test_broken_weather");
    private static final Id BODY_ROTATION = new Id(EriniumSpace.ID, "body_rotation");
    private static final Id FIXED = new Id(EriniumSpace.ID, "fixed");
    private static final Id FIXED_WEATHER = new Id(EriniumSpace.ID, "fixed_weather");
    private static final Id SEEDED_CYCLE = new Id(EriniumSpace.ID, "seeded_cycle");

    private static final ResourceKey<Level> SKY = Worlds.key("test_sky");
    private static final ResourceKey<Level> ZONE = Worlds.key("test_zone");
    private static final ResourceKey<Level> MOON = Worlds.key("moon");

    private LevelLawGameTests() {
    }

    // Les lois d'essai

    /** {@code {time: n}} : l'heure donnée. */
    static LevelClock clock() {
        return new LevelClock() {
            @Override
            public Id id() {
                return CLOCK;
            }

            @Override
            public long dayTime(ServerLevel level, double universeTime, CompoundTag params) {
                return params.getLong("time");
            }
        };
    }

    static LevelClock brokenClock() {
        return new LevelClock() {
            @Override
            public Id id() {
                return BROKEN_CLOCK;
            }

            @Override
            public long dayTime(ServerLevel level, double universeTime, CompoundTag params) {
                throw new IllegalStateException("test clock that fails");
            }
        };
    }

    /** {@code {rain: r, thunder: t}}. */
    static LevelWeather weather() {
        return new LevelWeather() {
            @Override
            public Id id() {
                return WEATHER;
            }

            @Override
            public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
                return new Conditions(params.getFloat("rain"), params.getFloat("thunder"));
            }
        };
    }

    static LevelWeather brokenWeather() {
        return new LevelWeather() {
            @Override
            public Id id() {
                return BROKEN_WEATHER;
            }

            @Override
            public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
                throw new IllegalStateException("test weather that fails");
            }
        };
    }

    // Aides

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    private static CompoundTag time(long value) {
        CompoundTag params = new CompoundTag();
        params.putLong("time", value);
        return params;
    }

    private static CompoundTag rain(float rain, float thunder) {
        CompoundTag params = new CompoundTag();
        params.putFloat("rain", rain);
        params.putFloat("thunder", thunder);
        return params;
    }

    private static Id id(ResourceKey<Level> key) {
        return new Id(key.location().getNamespace(), key.location().getPath());
    }

    /** Rend un monde à Minecraft : sans loi, sans enregistrement, avec les données que le jeu lui avait données. */
    @SafeVarargs
    private static void clean(MinecraftServer server, ResourceKey<Level>... keys) {
        SpaceServer space = SpaceServer.get();
        if (space == null) {
            return;
        }
        for (ResourceKey<Level> key : keys) {
            space.dimensionRecords().remove(id(key));
        }
        space.restartLevels();
        Settings.reset();
    }

    private static void check(GameTestHelper helper, boolean condition, String message) {
        helper.assertTrue(condition, message);
    }

    // Les essais

    /** Un monde reçoit une horloge : il a son heure, que l'Overworld n'a pas, et il la garde malgré Minecraft. */
    @GameTest(template = "empty", batch = "levelClock", timeoutTicks = 200)
    public static void aClockGivesAWorldItsOwnTime(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        ServerLevel overworld = server.overworld();
        service.dimensions().setClock(SKY, CLOCK, time(17_777));
        helper.startSequence()
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == 17_777, "the world reads " + sky.getDayTime());
                    check(helper, overworld.getDayTime() != 17_777, "the Overworld follows: " + overworld.getDayTime());
                    sky.setDayTime(1); // Ce que Minecraft ou une commande ferait.
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == 17_777, "Minecraft moved it: " + sky.getDayTime());
                    Optional<DimensionInfo> info = service.dimensions().info(SKY);
                    check(helper, info.isPresent() && info.get().clock().equals(Optional.of(CLOCK))
                            && info.get().origin() == DimensionInfo.Origin.DATAPACK
                            && info.get().phase() == DimensionInfo.Phase.LOADED && info.get().seed() == sky.getSeed(),
                            "info says " + info);
                    service.dimensions().setClock(SKY, CLOCK, time(5_555));
                    check(helper, sky.getDayTime() == 5_555, "a new setting waits for the tick: " + sky.getDayTime());
                    service.dimensions().setClock(SKY, null, new CompoundTag());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == overworld.getDayTime(),
                            "cleared, the world follows Minecraft again: " + sky.getDayTime() + " / "
                                    + overworld.getDayTime());
                    check(helper, service.dimensions().info(SKY).orElseThrow().clock().isEmpty(), "the name stays");
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /** Un monde a sa propre bordure, ses règles de jeu et sa difficulté ; le reste suit l'Overworld. */
    @GameTest(template = "empty", batch = "levelOwnSettings", timeoutTicks = 300)
    public static void aWorldHasItsOwnBorderRulesAndDifficulty(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel overworld = server.overworld();
        ServerLevel moon = server.getLevel(MOON);
        check(helper, moon != null, "no moon world");
        var shared = moon.getWorldBorder();
        double size = overworld.getWorldBorder().getSize();
        int random = overworld.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        boolean fire = overworld.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK);
        Difficulty difficulty = overworld.getDifficulty();
        Difficulty other = difficulty == Difficulty.PEACEFUL ? Difficulty.HARD : Difficulty.PEACEFUL;
        ServerPlayer[] player = new ServerPlayer[1];
        ResourceKey<Level> made = Worlds.key("own_settings_stem");
        CompletableFuture<?>[] future = new CompletableFuture<?>[1];
        Runnable restore = () -> {
            overworld.getWorldBorder().setSize(size);
            overworld.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(fire, server);
            service.dimensions().shareBorder(MOON);
            service.dimensions().setGameRule(MOON, GameRules.RULE_RANDOMTICKING, null);
            service.dimensions().setDifficulty(MOON, null);
        };
        helper.startSequence()
                .thenExecute(() -> {
                    var own = service.dimensions().ownBorder(MOON);
                    check(helper, own != shared && moon.getWorldBorder() == own, "the moon has no border of its own");
                    own.setCenter(10, 20);
                    own.setSize(100);
                    check(helper, overworld.getWorldBorder().getSize() == size, "the Overworld's border moved");
                    overworld.getWorldBorder().setSize(5_000);
                    check(helper, moon.getWorldBorder().getSize() == 100, "the moon followed the Overworld");
                    service.dimensions().setGameRule(MOON, GameRules.RULE_RANDOMTICKING, "7");
                    check(helper, moon.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == 7
                            && overworld.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == random, "the rule is not the moon's");
                    overworld.getGameRules().getRule(GameRules.RULE_DOFIRETICK).set(!fire, server);
                    check(helper, moon.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK) == !fire,
                            "a rule the moon does not set must follow the Overworld");
                    service.dimensions().setDifficulty(MOON, other);
                    check(helper, moon.getDifficulty() == other && overworld.getDifficulty() == difficulty, "difficulty");
                    boolean refused = false;
                    try {
                        service.dimensions().setGameRule(MOON, GameRules.RULE_RANDOMTICKING, "many");
                    } catch (IllegalArgumentException e) {
                        refused = true;
                    }
                    check(helper, refused, "a word was accepted for a number");
                    // Sauvegardé avec le monde.
                    SpaceServer.get().restartLevels();
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    check(helper, moon.getWorldBorder().getSize() == 100 && moon.getWorldBorder().getCenterX() == 10
                            && moon.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == 7 && moon.getDifficulty() == other,
                            "lost by a restart: border " + moon.getWorldBorder().getSize() + ", rule "
                                    + moon.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) + ", " + moon.getDifficulty());
                    player[0] = TestPlayers.connected(helper);
                    player[0].teleportTo(moon, 10, 200, 20, 0, 0);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, TestPlayers.drainBorders(player[0]).contains(100.0), "the player was not told the border");
                    moon.getWorldBorder().setSize(200);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, TestPlayers.drainBorders(player[0]).contains(200.0), "a change did not reach the player");
                    server.getPlayerList().remove(player[0]);
                    restore.run();
                    check(helper, moon.getWorldBorder() == shared && moon.getGameRules().getInt(GameRules.RULE_RANDOMTICKING) == random
                            && moon.getDifficulty() == difficulty, "the moon does not follow the Overworld again");
                    clean(server, MOON);
                    check(helper, service.dimensions().stem(MOON).isPresent(), "no stem for a data pack world");
                    check(helper, service.dimensions().stem(made).isEmpty(), "a stem for no world");
                    future[0] = service.dimensions().create(made, Worlds.stem(server, SKY.location()), 5L);
                })
                .thenWaitUntil(() -> check(helper, future[0].isDone(), "the world is not made"))
                .thenExecute(() -> {
                    var stem = service.dimensions().stem(made);
                    check(helper, stem.isPresent() && stem.get().type().is(Worlds.stem(server, SKY.location()).type().unwrapKey().orElseThrow()),
                            "no stem for a created world");
                    future[0] = service.dimensions().remove(made);
                })
                .thenWaitUntil(() -> check(helper, future[0].isDone(), "the world is not removed"))
                .thenSucceed();
    }

    /** {@code eriniumspace:body_rotation} : le jour suit la rotation de l'astre de ce monde, ou celui qu'on nomme. */
    @GameTest(template = "empty", batch = "levelRotation", timeoutTicks = 300)
    public static void rotationFollowsTheBody(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel moon = server.getLevel(MOON);
        check(helper, moon != null, "no moon world");
        SpaceServer space = SpaceServer.get();
        double rate = space.simulation().clock().rate();
        // Ce que la loi avance en un tick : le jour de la Lune dure 2400 s d'univers.
        double step = rate * 0.05 * 24_000 / 2400;
        long[] first = new long[1];
        service.dimensions().setClock(MOON, BODY_ROTATION, new CompoundTag());
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    double now = space.simulation().clock().time();
                    long expected = DayLaws.rotation(now, 2400, 0, 24_000);
                    // Un tick d'écart au plus : l'heure de l'univers avance de rate * 0,05 s par tick.
                    long slack = 2 + (long) Math.ceil(step * 2);
                    check(helper, Math.abs(moon.getDayTime() - expected) <= slack,
                            "moon day " + moon.getDayTime() + ", expected about " + expected + " at " + now);
                    first[0] = moon.getDayTime();
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    long gone = moon.getDayTime() - first[0];
                    long expected = Math.round(rate * 2.0 * 24_000 / 2400);
                    check(helper, Math.abs(gone - expected) <= 3 + 2 * step, "after 40 ticks the day moved " + gone
                            + ", expected about " + expected);
                    CompoundTag params = new CompoundTag();
                    params.putString("body", "eriniumspace:moon");
                    params.putInt("ticksPerDay", 1000);
                    params.putDouble("phase", 0.5);
                    service.dimensions().setClock(MOON, BODY_ROTATION, params);
                    long expectedNow = DayLaws.rotation(space.simulation().clock().time(), 2400, 0.5, 1000);
                    check(helper, Math.abs(moon.getDayTime() - expectedNow) <= 3,
                            "with parameters: " + moon.getDayTime() + " expected about " + expectedNow);
                    service.dimensions().setClock(MOON, FIXED, time(4_321));
                    check(helper, moon.getDayTime() == 4_321, "fixed: " + moon.getDayTime());
                    clean(server, MOON);
                })
                .thenSucceed();
    }

    /** La météo se règle monde par monde : l'Overworld et les autres mondes ne la partagent pas. */
    @GameTest(template = "empty", batch = "levelWeather", timeoutTicks = 300)
    public static void weatherIsPerWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        ServerLevel zone = server.getLevel(ZONE);
        check(helper, sky != null && zone != null, "test_sky or test_zone missing");
        boolean overworldRain = server.overworld().getLevelData().isRaining();
        service.dimensions().setWeather(SKY, WEATHER, rain(1, 1));
        service.dimensions().setWeather(ZONE, FIXED_WEATHER, rain(0, 0));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    check(helper, sky.getLevelData().isRaining() && sky.getLevelData().isThundering(),
                            "test_sky: rain " + sky.getLevelData().isRaining() + ", thunder "
                                    + sky.getLevelData().isThundering());
                    check(helper, !zone.getLevelData().isRaining() && !zone.getLevelData().isThundering(),
                            "test_zone should be dry");
                    check(helper, server.overworld().getLevelData().isRaining() == overworldRain,
                            "the Overworld weather moved");
                    service.dimensions().setWeather(SKY, null, new CompoundTag());
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getLevelData().isRaining() == server.overworld().getLevelData().isRaining(),
                            "cleared, test_sky follows the Overworld again");
                    clean(server, SKY, ZONE);
                })
                .thenSucceed();
    }

    private static boolean close(float value, float wanted) {
        return Math.abs(value - wanted) < 0.005f;
    }

    /** La pluie et l'orage ont la force que dit la loi, et les règles de Minecraft suivent cette force. */
    @GameTest(template = "empty", batch = "levelRainLevel", timeoutTicks = 800)
    public static void aWorldRainsAsHardAsItsLawSays(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        service.dimensions().setWeather(SKY, FIXED_WEATHER, rain(0.6f, 0.2f));
        helper.startSequence()
                .thenWaitUntil(() -> check(helper, close(sky.getRainLevel(1), 0.6f)
                        && close(sky.getThunderLevel(1), 0.2f * 0.6f),
                        "rain " + sky.getRainLevel(1) + ", thunder " + sky.getThunderLevel(1)))
                .thenIdle(20)
                .thenExecute(() -> {
                    check(helper, close(sky.getRainLevel(1), 0.6f), "it did not stay: " + sky.getRainLevel(1));
                    check(helper, sky.isRaining() && !sky.isThundering(), "rain 0.6 should rain without lightning");
                    service.dimensions().setWeather(SKY, FIXED_WEATHER, rain(1, 1));
                })
                .thenWaitUntil(() -> check(helper, sky.isThundering() && close(sky.getRainLevel(1), 1),
                        "no full storm: " + sky.getRainLevel(1) + ", " + sky.getThunderLevel(1)))
                .thenExecute(() -> service.dimensions().setWeather(SKY, FIXED_WEATHER, rain(0.1f, 0)))
                .thenWaitUntil(() -> check(helper, close(sky.getRainLevel(1), 0.1f),
                        "drizzle: " + sky.getRainLevel(1)))
                .thenIdle(5)
                .thenExecute(() -> {
                    check(helper, !sky.isRaining() && sky.getLevelData().isRaining(),
                            "a drizzle is seen but does nothing, as Minecraft rules");
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /** {@code seeded_cycle} : même graine et même heure, même temps ; et des mondes de graines différentes diffèrent. */
    @GameTest(template = "empty", batch = "levelSeededCycle", timeoutTicks = 300)
    public static void seededCycleIsAFunctionOfSeedAndTime(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        CompoundTag params = new CompoundTag();
        params.putDouble("period", 10);
        params.putDouble("rain", 0.5);
        params.putDouble("thunder", 0.5);
        service.dimensions().setWeather(SKY, SEEDED_CYCLE, params);
        SpaceServer space = SpaceServer.get();
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    double now = space.simulation().clock().time();
                    var expected = fr.eriniumgroup.space.core.dimensions.WeatherLaws.seededCycle(sky.getSeed(), now, 10,
                            0.5, 0.5);
                    // La loi est lue toutes les weatherTicks : on compare à l'heure du dernier passage, à une période près.
                    boolean raining = sky.getLevelData().isRaining();
                    var before = fr.eriniumgroup.space.core.dimensions.WeatherLaws.seededCycle(sky.getSeed(),
                            now - SpaceConfig.WEATHER_TICKS.get() * 0.05, 10, 0.5, 0.5);
                    check(helper, raining == (expected.rain() > 0) || raining == (before.rain() > 0),
                            "raining " + raining + " but the law says " + expected + " (before " + before + ")");
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /** Un monde sans ciel, où Minecraft ne calcule aucune météo, prend celle de sa loi et la rend ensuite. */
    @GameTest(template = "empty", batch = "levelNoSky", timeoutTicks = 600)
    public static void aWorldWithoutASkyTakesAWeather(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel nether = server.getLevel(Level.NETHER);
        check(helper, nether != null, "no Nether in this server");
        service.dimensions().setWeather(Level.NETHER, FIXED_WEATHER, rain(1, 1));
        service.dimensions().setClock(Level.NETHER, FIXED, time(1_000));
        helper.startSequence()
                .thenWaitUntil(() -> check(helper, close(nether.getRainLevel(1), 1) && nether.isThundering(),
                        "rain " + nether.getRainLevel(1) + ", thunder " + nether.getThunderLevel(1)))
                .thenExecute(() -> {
                    check(helper, nether.isRaining() && nether.getDayTime() == 1_000, "the Nether rain or clock");
                    service.dimensions().setWeather(Level.NETHER, null, new CompoundTag());
                })
                .thenWaitUntil(() -> check(helper, nether.getRainLevel(1) == 0 && !nether.isThundering()
                        && !nether.isRaining(), "the weather stayed: " + nether.getRainLevel(1)))
                .thenExecute(() -> clean(server, Level.NETHER))
                .thenSucceed();
    }

    /**
     * L'Overworld suit une loi qu'on lui demande : les mondes sans loi, que Minecraft dérive de lui, la suivent, ceux qui
     * ont la leur la gardent. Sans demande, il reste à Minecraft, et le redevient quand la loi est retirée.
     */
    @GameTest(template = "empty", batch = "levelOverworld", timeoutTicks = 300)
    public static void theOverworldFollowsALawOnRequest(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel overworld = server.overworld();
        ServerLevel sky = server.getLevel(SKY);
        ServerLevel zone = server.getLevel(ZONE);
        check(helper, sky != null && zone != null, "test_sky or test_zone missing");
        long before = overworld.getDayTime();
        service.dimensions().setClock(SKY, FIXED, time(2_222));
        service.dimensions().setClock(Level.OVERWORLD, FIXED, time(13_131));
        service.dimensions().setWeather(Level.OVERWORLD, FIXED_WEATHER, rain(1, 1));
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    check(helper, overworld.getDayTime() == 13_131, "the Overworld reads " + overworld.getDayTime());
                    check(helper, zone.getDayTime() == 13_131,
                            "a world without a law follows the Overworld: " + zone.getDayTime());
                    check(helper, sky.getDayTime() == 2_222, "a world with its law keeps it: " + sky.getDayTime());
                    check(helper, overworld.getLevelData().isRaining() && overworld.getLevelData().isThundering(),
                            "the Overworld weather: rain " + overworld.getLevelData().isRaining());
                    check(helper, service.dimensions().info(Level.OVERWORLD).orElseThrow().clock()
                            .equals(Optional.of(FIXED)), "info lacks the law of the Overworld");
                    overworld.setDayTime(1); // Ce que Minecraft ou une commande ferait.
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, overworld.getDayTime() == 13_131, "Minecraft moved it: " + overworld.getDayTime());
                    service.dimensions().setClock(Level.OVERWORLD, null, new CompoundTag());
                    service.dimensions().setWeather(Level.OVERWORLD, null, new CompoundTag());
                    overworld.setDayTime(before);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    check(helper, overworld.getDayTime() >= before && overworld.getDayTime() < before + 100
                            && overworld.getDayTime() != before,
                            "cleared, Minecraft moves the Overworld again: " + before + " -> " + overworld.getDayTime());
                    overworld.setWeatherParameters(12_000, 0, false, false);
                    clean(server, SKY, Level.OVERWORLD);
                })
                .thenSucceed();
    }

    /** Ce que l'API refuse : un monde absent, une loi non déclarée, et la graine de l'Overworld. */
    @GameTest(template = "empty", batch = "levelRefusals", timeoutTicks = 100)
    public static void badSettingsAreRefused(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        refused(helper, "Overworld seed", () -> SpaceServer.get().setDimensionSeed(Level.OVERWORLD, 1));
        refused(helper, "absent world", () -> service.dimensions().setClock(Worlds.key("nowhere"), FIXED, time(1)));
        refused(helper, "undeclared clock",
                () -> service.dimensions().setClock(SKY, new Id(EriniumSpace.ID, "nothing"), time(1)));
        refused(helper, "undeclared weather",
                () -> service.dimensions().setWeather(SKY, new Id(EriniumSpace.ID, "nothing"), rain(1, 0)));
        check(helper, service.dimensions().info(Worlds.key("nowhere")).isEmpty(), "an unknown world has no info");
        check(helper, service.dimensions().all().stream().anyMatch(info -> info.key().equals(Level.OVERWORLD)),
                "all() lacks the Overworld");
        check(helper, service.dimensions().all().stream().anyMatch(info -> info.key().equals(SKY)),
                "all() lacks test_sky");
        check(helper, server.getLevel(SKY).getDayTime() >= 0, "the world is still readable");
        clean(server, SKY);
        helper.succeed();
    }

    private static void refused(GameTestHelper helper, String what, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError(what + " was not refused");
    }

    /**
     * Une loi que personne ne déclare (mod retiré) ou écrite par un moteur plus récent : le monde suit Minecraft, le
     * réglage reste, même après une sauvegarde.
     */
    @GameTest(template = "empty", batch = "levelMissingLaw", timeoutTicks = 300)
    public static void aMissingLawKeepsTheSettingAndMinecraftTime(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ServerLevel zone = server.getLevel(ZONE);
        check(helper, zone != null, "no test_zone world");
        Id key = id(ZONE);
        Law gone = new Law(new Id("gone", "clock"), 0, new byte[0]);
        Law newerClock = new Law(CLOCK, 99, new byte[0]);
        Law newerWeather = new Law(WEATHER, 99, new byte[0]);
        DimensionRecord record = new DimensionRecord(key, Origin.DATAPACK, Phase.LOADED, zone.getSeed(), new byte[0],
                gone, newerWeather, new byte[0], "", 0);
        space.dimensionRecords().put(record);
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, zone.getDayTime() == server.overworld().getDayTime(),
                            "a missing law: the world has its own time " + zone.getDayTime());
                    Optional<DimensionInfo> info = service.dimensions().info(ZONE);
                    check(helper, info.isPresent() && info.get().clock().equals(Optional.of(gone.id())),
                            "info names the missing law: " + info);
                    MinecraftForge.EVENT_BUS.post(new LevelEvent.Save(zone));
                    DimensionRecord kept = space.dimensionRecords().get(key).orElseThrow();
                    check(helper, kept.clock().equals(gone) && kept.weather().equals(newerWeather),
                            "the setting was rewritten: " + kept);
                    space.dimensionRecords().put(record.withClock(newerClock).withWeather(null));
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, zone.getDayTime() == server.overworld().getDayTime(),
                            "a newer law: the world has its own time " + zone.getDayTime());
                    DimensionRecord kept = space.dimensionRecords().get(key).orElseThrow();
                    check(helper, kept.clock().equals(newerClock), "a newer law was rewritten");
                    clean(server, ZONE);
                })
                .thenSucceed();
    }

    /** Une loi qui lève ne casse pas le tick : le monde suit Minecraft, et une loi qui marche le reprend. */
    @GameTest(template = "empty", batch = "levelBrokenLaw", timeoutTicks = 300)
    public static void aLawThatThrowsNeverReachesTheTick(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        service.dimensions().setClock(SKY, BROKEN_CLOCK, new CompoundTag());
        service.dimensions().setWeather(SKY, BROKEN_WEATHER, new CompoundTag());
        helper.startSequence()
                .thenIdle(5)
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == server.overworld().getDayTime(),
                            "a clock that fails: " + sky.getDayTime());
                    check(helper, sky.getLevelData().isRaining() == server.overworld().getLevelData().isRaining(),
                            "a weather that fails");
                    service.dimensions().setClock(SKY, CLOCK, time(8_888));
                    service.dimensions().setWeather(SKY, WEATHER, rain(1, 0));
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == 8_888, "a working law takes over: " + sky.getDayTime());
                    check(helper, sky.getLevelData().isRaining(), "a working weather takes over");
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /** Dormir ne fait pas passer la nuit dans un monde que le moteur règle (il reposerait l'heure aussitôt). */
    @GameTest(template = "empty", batch = "levelSleep", timeoutTicks = 200)
    public static void sleepDoesNotSkipAClockedNight(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        ServerLevel sky = server.getLevel(SKY);
        ServerLevel zone = server.getLevel(ZONE);
        check(helper, sky != null && zone != null, "test_sky or test_zone missing");
        service.dimensions().setClock(SKY, CLOCK, time(15_000));
        try {
            SleepFinishedTimeEvent clocked = new SleepFinishedTimeEvent(sky, 24_000, sky.getDayTime());
            MinecraftForge.EVENT_BUS.post(clocked);
            check(helper, clocked.getNewTime() == sky.getDayTime(),
                    "a clocked world skips its night: " + clocked.getNewTime());
            SleepFinishedTimeEvent plain = new SleepFinishedTimeEvent(zone, 24_000, zone.getDayTime());
            MinecraftForge.EVENT_BUS.post(plain);
            check(helper, plain.getNewTime() == 24_000, "a world without clock must skip: " + plain.getNewTime());
            Settings.hold(SpaceConfig.SLEEP_SKIPS_CLOCKED_NIGHTS, true);
            SleepFinishedTimeEvent allowed = new SleepFinishedTimeEvent(sky, 24_000, sky.getDayTime());
            MinecraftForge.EVENT_BUS.post(allowed);
            check(helper, allowed.getNewTime() == 24_000, "the setting allows it: " + allowed.getNewTime());
        } finally {
            clean(server, SKY);
        }
        helper.succeed();
    }

    /** L'état d'un monde (point d'apparition, météo) se sauvegarde avec lui et revient après un redémarrage. */
    @GameTest(template = "empty", batch = "levelReload", timeoutTicks = 300)
    public static void stateSurvivesAReload(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        BlockPos home = new BlockPos(5, 70, 9);
        service.dimensions().setClock(SKY, CLOCK, time(3_000));
        service.dimensions().setWeather(SKY, WEATHER, rain(1, 0));
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    sky.setDefaultSpawnPos(home, 0);
                    check(helper, sky.getSharedSpawnPos().equals(home), "the spawn is its own: " + sky.getSharedSpawnPos());
                    check(helper, !server.overworld().getSharedSpawnPos().equals(home), "the Overworld spawn moved");
                    MinecraftForge.EVENT_BUS.post(new LevelEvent.Save(sky));
                    DimensionRecord saved = space.dimensionRecords().get(id(SKY)).orElseThrow();
                    check(helper, saved.levelData().length > 0, "nothing was written with the record");
                    space.restartLevels();
                    check(helper, !sky.serverLevelData.getClass().getSimpleName().equals("EngineLevelData"),
                            "the world still has its own data after the restart");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getSharedSpawnPos().equals(home), "the spawn was lost: " + sky.getSharedSpawnPos());
                    check(helper, sky.getDayTime() == 3_000, "the clock was lost: " + sky.getDayTime());
                    check(helper, sky.getLevelData().isRaining(), "the weather was lost");
                    Optional<DimensionInfo> info = service.dimensions().info(SKY);
                    check(helper, info.isPresent() && info.get().clock().equals(Optional.of(CLOCK))
                            && info.get().weather().equals(Optional.of(WEATHER)), "info after the restart: " + info);
                    sky.setDefaultSpawnPos(server.overworld().getSharedSpawnPos(), 0);
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /** Un lot abandonné rend le registre à ce qu'il était, et le monde suit l'enregistrement revenu. */
    @GameTest(template = "empty", batch = "levelBatch", timeoutTicks = 300)
    public static void anAbandonedBatchRestoresTheRegistry(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        Id key = id(SKY);
        service.dimensions().setClock(SKY, CLOCK, time(6_000));
        DimensionRegistry registry = space.dimensionRecords();
        DimensionRecord before = registry.get(key).orElseThrow();
        try {
            space.simulation().store().batch(true, () -> {
                registry.put(before.withClock(null).withAside("abandoned"));
                registry.remove(key);
                registry.put(before.withClock(new Law(CLOCK, 0, before.clock().params())).withSeed(1));
                throw new IllegalStateException("abandoned on purpose");
            });
            throw new AssertionError("the batch did not fail");
        } catch (IllegalStateException expected) {
            check(helper, expected.getMessage().equals("abandoned on purpose"), "another failure: " + expected);
        }
        check(helper, registry.get(key).orElseThrow().equals(before), "the registry was not restored: "
                + registry.get(key));
        helper.startSequence()
                .thenIdle(3)
                .thenExecute(() -> {
                    check(helper, sky.getDayTime() == 6_000, "the world left the restored law: " + sky.getDayTime());
                    check(helper, Arrays.equals(before.clock().params(),
                            registry.get(key).orElseThrow().clock().params()), "its parameters changed");
                    clean(server, SKY);
                })
                .thenSucceed();
    }

    /**
     * Mesure, pas un seuil : ce que dix mondes à horloge et à météo ajoutent au tick du serveur (valeur notée dans le
     * plan). L'essai vérifie seulement que les dix mondes suivent leur loi.
     */
    @GameTest(template = "empty", batch = "levelCost", timeoutTicks = 600)
    public static void tenClockedWorldsCost(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceService service = service(helper);
        SpaceServer space = SpaceServer.get();
        java.util.List<ServerLevel> worlds = new java.util.ArrayList<>();
        double[] micros = new double[2];
        helper.startSequence()
                .thenExecute(() -> {
                    for (int i = 0; i < 10; i++) {
                        worlds.add(Worlds.create(server, Worlds.key("cost_" + i),
                                new net.minecraft.resources.ResourceLocation(EriniumSpace.ID, "test_sky"), 100 + i));
                    }
                    space.takeLevelsMicros();
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    micros[0] = space.takeLevelsMicros();
                    for (ServerLevel world : worlds) {
                        service.dimensions().setClock(world.dimension(), CLOCK, time(1_000 + worlds.indexOf(world)));
                        service.dimensions().setWeather(world.dimension(), WEATHER, rain(1, 0));
                    }
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    micros[1] = space.takeLevelsMicros();
                    for (ServerLevel world : worlds) {
                        check(helper, world.getDayTime() == 1_000 + worlds.indexOf(world),
                                world.dimension().location() + " reads " + world.getDayTime());
                        check(helper, world.getLevelData().isRaining(), world.dimension().location() + " is dry");
                    }
                    EriniumSpace.LOGGER.info("MEASURE worlds tick: {} microseconds per server tick with ten loaded worlds "
                            + "without a law, {} with ten clocks and ten weathers", micros[0], micros[1]);
                    for (ServerLevel world : worlds) {
                        Worlds.close(server, world);
                    }
                    for (ServerLevel world : worlds) {
                        Worlds.erase(server, world.dimension());
                        space.dimensionRecords().remove(id(world.dimension()));
                    }
                    space.restartLevels();
                })
                .thenSucceed();
    }

    private static int command(MinecraftServer server, String text) {
        try {
            return server.getCommands().getDispatcher().execute(text, server.createCommandSourceStack());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new AssertionError("command not understood: " + text + ": " + e.getMessage());
        }
    }

    /** {@code /space dimension} règle, montre et refuse comme l'API ; la graine d'un monde sans terrain s'écrit. */
    @GameTest(template = "empty", batch = "levelCommands", timeoutTicks = 200)
    public static void theCommandsDriveTheSameSettings(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        SpaceServer space = SpaceServer.get();
        ServerLevel sky = server.getLevel(SKY);
        check(helper, sky != null, "no test_sky world");
        ResourceKey<Level> fresh = Worlds.key("command_seed");
        ServerLevel created = Worlds.create(server, fresh,
                new net.minecraft.resources.ResourceLocation(EriniumSpace.ID, "test_sky"), 5);
        try {
            check(helper, command(server, "space dimension clock eriniumspace:test_sky eriniumspace:test_clock {time:4242L}") == 1,
                    "the clock command failed");
            check(helper, sky.getDayTime() == 4242, "the clock command: " + sky.getDayTime());
            check(helper, command(server, "space dimension weather eriniumspace:test_sky eriniumspace:test_weather "
                    + "{rain:1f,thunder:0f}") == 1, "the weather command failed");
            check(helper, sky.getLevelData().isRaining(), "the weather command: dry");
            check(helper, command(server, "space dimension info eriniumspace:test_sky") == 1, "info failed");
            check(helper, command(server, "space dimension info eriniumspace:nowhere") == 0, "an unknown world has info");
            check(helper, command(server, "space dimension list") >= 2, "list shows too few worlds");
            check(helper, command(server, "space dimension weather minecraft:overworld eriniumspace:fixed_weather") == 1,
                    "the Overworld did not take a weather");
            check(helper, command(server, "space dimension weather minecraft:overworld clear") == 1,
                    "the Overworld kept its weather");
            check(helper, command(server, "space dimension clock eriniumspace:test_sky eriniumspace:nothing") == 0,
                    "an undeclared clock was taken");
            check(helper, command(server, "space dimension clock eriniumspace:test_sky clear") == 1, "clear failed");
            check(helper, command(server, "space dimension seed eriniumspace:command_seed 77") == 1, "seed failed");
            check(helper, space.dimensionRecords().get(id(fresh)).orElseThrow().seed() == 77, "the seed was not written");
            check(helper, created.getSeed() == 5, "the seed of a running world changed");
            check(helper, command(server, "space dimension seed eriniumspace:command_seed Mars") == 1, "a word seed failed");
            check(helper, space.dimensionRecords().get(id(fresh)).orElseThrow().seed() == 5316878342923708264L,
                    "the word was not hashed to the fixed value");
        } finally {
            Worlds.close(server, created);
            Worlds.erase(server, fresh);
            clean(server, SKY, fresh);
        }
        helper.succeed();
    }

    /** Les constantes de l'API sont celles du cœur, que l'API ne peut pas nommer. */
    @GameTest(template = "empty", batch = "levelEnums", timeoutTicks = 100)
    public static void apiEnumsMatchTheCore(GameTestHelper helper) {
        check(helper, Arrays.equals(
                Arrays.stream(DimensionInfo.Origin.values()).map(Enum::name).toArray(),
                Arrays.stream(Origin.values()).map(Enum::name).toArray()), "origins differ");
        check(helper, Arrays.equals(
                Arrays.stream(DimensionInfo.Phase.values()).map(Enum::name).toArray(),
                Arrays.stream(Phase.values()).map(Enum::name).toArray()), "phases differ");
        helper.succeed();
    }
}
