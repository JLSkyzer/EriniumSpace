package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.Contribution;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.environment.EnvironmentService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.AltitudeLaw;
import fr.eriniumgroup.space.core.environment.AltitudeLawType;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.ThermalModel;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.UnaryOperator;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les conditions en un point. La surface de Terra est l'Overworld ; les essais lui posent un air le temps d'un tick et
 * le retirent. Les fournisseurs d'essai ne disent rien tant qu'un essai ne leur donne pas de réponse.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id SUN = new Id(EriniumSpace.ID, "sun");
    private static final Id LOW = new Id(EriniumSpace.ID, "test_env_low");
    private static final Id HIGH = new Id(EriniumSpace.ID, "test_env_high");
    static final Id AIR_REGION = new Id(EriniumSpace.ID, "test_air");
    private static final Id TEN = new Id(EriniumSpace.ID, "test_ten");
    private static final Id OXYGEN = new Id(EriniumSpace.ID, "test_oxygen");
    private static final Id SMELL = new Id(EriniumSpace.ID, "test_smell");
    private static final Id BODY_LAYER = new Id(EriniumSpace.ID, "body");
    private static final Id REGION_LAYER = new Id(EriniumSpace.ID, "region");
    private static final double GRAVITY = 9.81;
    private static final double RADIUS = 10_000;
    private static final double PRESSURE = 101.325;
    private static final double LIMIT = 1e-9;
    /** Une hauteur qu'un monde permet, et la part de la gravité qui y reste. */
    private static final int HIGH_UP = 1000;
    private static final double UP = Math.pow(RADIUS / (RADIUS + HIGH_UP), 2);

    /** Ce que les fournisseurs d'essai répondent ; {@code null} : rien. */
    static UnaryOperator<Environment> low;
    private static UnaryOperator<Environment> high;
    static UnaryOperator<Environment> inSpace;
    /** Ce que le premier répond pour un bloc précis, et pour un monde entier. */
    static BiFunction<BlockPos, Environment, Environment> near;
    static UnaryOperator<Environment> wide;

    static void declare(RegisterSpaceEvent event) {
        event.environmentProvider(provider(LOW, 0));
        event.environmentProvider(provider(HIGH, 10));
        event.regionType(airRegion());
        event.altitudeLaw(tenTimes());
    }

    private static EnvironmentProvider provider(Id id, int priority) {
        return new EnvironmentProvider() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public int priority() {
                return priority;
            }

            @Override
            public Environment apply(ServerLevel level, BlockPos pos, Environment current) {
                if (priority == 0 && near != null) {
                    return near.apply(pos, current);
                }
                UnaryOperator<Environment> answer = priority == 0 ? low : high;
                return answer == null ? current : answer.apply(current);
            }

            public Environment applyToWorld(ServerLevel level, BlockPos pos, Environment current) {
                return priority == 0 && wide != null ? wide.apply(current) : current;
            }

            @Override
            public Environment apply(Pose pose, Environment current) {
                return priority == 0 && inSpace != null ? inSpace.apply(current) : current;
            }
        };
    }

    private static RegionType airRegion() {
        return new RegionType() {
            @Override
            public Id id() {
                return AIR_REGION;
            }

            @Override
            public Environment environment(Region region, ServerLevel level, BlockPos pos, Environment current) {
                Environment.Builder said = current.toBuilder().pressure(region.data().getDouble("pressure"))
                        .gas(OXYGEN, 1);
                return region.data().contains("gravity") ? said.gravity(region.data().getDouble("gravity")).build()
                        : said.build();
            }
        };
    }

    /** Dix mètres par bloc ; des paramètres {@code {"broken": true}} la font lever. */
    private static AltitudeLawType tenTimes() {
        return new AltitudeLawType() {
            @Override
            public Id id() {
                return TEN;
            }

            @Override
            public AltitudeLaw create(String paramsJson) {
                if (paramsJson.contains("broken")) {
                    throw new IllegalStateException("broken law");
                }
                return new AltitudeLaw() {
                    @Override
                    public double altitude(double height) {
                        return 10 * height;
                    }

                    @Override
                    public double height(double altitude) {
                        return altitude / 10;
                    }

                    @Override
                    public double metresPerBlock(double height) {
                        return 10;
                    }
                };
            }
        };
    }

    // Outils

    private record World(GameTestHelper helper, SpaceService space, ServerLevel level) {
        static World of(GameTestHelper helper) {
            Settings.reset();
            low = null;
            high = null;
            inSpace = null;
            MinecraftServer server = helper.getLevel().getServer();
            SpaceService space = SpaceApi.require(server);
            space.environment().invalidate();
            return new World(helper, space, server.overworld());
        }

        EnvironmentService environment() {
            return space.environment();
        }

        /** Le bloc à cette hauteur au-dessus du niveau de la mer de Terra. */
        BlockPos above(int height) {
            return new BlockPos(0, level.getSeaLevel() + height, 0);
        }

        double distanceToSun() {
            return space.poseOf(Ref.body(HOME)).orElseThrow().position()
                    .distanceTo(space.poseOf(Ref.body(SUN)).orElseThrow().position());
        }

        /** Les contrôles une fois les réglages en place, puis leur valeur d'origine. */
        void onceSet(Runnable checks) {
            helper.startSequence()
                    .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                    .thenIdle(2)
                    .thenExecute(() -> {
                        try {
                            checks.run();
                        } finally {
                            Settings.reset();
                        }
                    })
                    .thenSucceed();
        }

        Environment at(int height) {
            return environment().at(level, above(height));
        }

        List<Contribution> explain() {
            return environment().explain(level, above(0));
        }

        /** Terra avec cet environnement, le temps de ces contrôles. */
        void withAir(BodyEnvironment environment, Runnable checks) {
            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), environment).build());
            try {
                checks.run();
            } finally {
                space.bodies().reset(HOME);
                low = null;
                high = null;
            }
        }

        void near(double expected, double actual, double slack, String what) {
            helper.assertTrue(Math.abs(expected - actual) <= slack, what + ": expected " + expected + ", got " + actual);
        }
    }

    private static BodyEnvironment.Builder air() {
        return BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(PRESSURE, 8500, 40_000, Map.of(OXYGEN, 0.21), 288));
    }

    private static List<Id> sources(List<Contribution> contributions) {
        return contributions.stream().map(Contribution::source).toList();
    }

    private static Pose around(World world, Id body, double fromCentre) {
        SpacePos centre = world.space().poseOf(Ref.body(body)).orElseThrow().position();
        return Pose.at(centre.plus(new Vec3d(0, fromCentre, 0)));
    }

    // L'astre

    @GameTest(template = "empty")
    public static void aBodyWithoutDeclarationGivesNeutralValues(GameTestHelper helper) {
        World world = World.of(helper);
        Environment here = world.at(0);
        helper.assertTrue(here.pressure() == 0 && here.temperature() == 0 && here.radiation() == 0
                && here.composition().isEmpty(), "something was made up: " + here);
        List<Contribution> said = world.explain();
        helper.assertTrue(said.size() == 1 && said.get(0).source().equals(BODY_LAYER)
                && said.get(0).changed().equals(Set.of(Contribution.GRAVITY)), "only gravity is known: " + said);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void surfaceGravityOfTheBodyIsReturnedOnItsDimension(GameTestHelper helper) {
        World world = World.of(helper);
        world.near(GRAVITY, world.at(0).gravity(), LIMIT, "gravity on Terra");
        // Le Nether n'est la surface d'aucun astre : le moteur n'en dit rien.
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        helper.assertTrue(world.environment().explain(nether, BlockPos.ZERO).isEmpty(), "something said of the Nether");
        helper.assertTrue(world.environment().at(nether, BlockPos.ZERO).gravity() == 0, "gravity in the Nether");
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "environmentFalloff")
    public static void gravityFallsWithAltitude(GameTestHelper helper) {
        World world = World.of(helper);
        world.near(GRAVITY * UP, world.at(HIGH_UP).gravity(), LIMIT, "gravity high up");
        Settings.hold(SpaceConfig.GRAVITY_FALLOFF, false);
        world.onceSet(() -> world.near(GRAVITY, world.at(HIGH_UP).gravity(), LIMIT, "gravity without falloff"));
    }

    @GameTest(template = "empty")
    public static void theAirOfTheBodyThinsWithAltitude(GameTestHelper helper) {
        World world = World.of(helper);
        BodyEnvironment thin = BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(PRESSURE, 850, 1500, Map.of(OXYGEN, 0.21), 288))
                .backgroundRadiation(1e-7).build();
        world.withAir(thin, () -> {
            Environment ground = world.at(0);
            world.near(PRESSURE, ground.pressure(), LIMIT, "pressure at sea level");
            world.near(0.21, ground.composition().getOrDefault(OXYGEN, 0.0), LIMIT, "oxygen");
            world.near(PRESSURE * Math.exp(-1), world.at(850).pressure(), 1e-6, "pressure a scale height up");
            Environment over = world.at(1600);
            helper.assertTrue(over.pressure() == 0 && over.composition().isEmpty(), "air above the ceiling: " + over);
            world.near(1e-7, ground.radiation(), LIMIT, "background radiation");
        });
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "environmentThermal")
    public static void daySideIsWarmerThanTheNightSide(GameTestHelper helper) {
        World world = World.of(helper);
        // Un univers aux distances comprimées : la luminosité est réduite pour que Terra reçoive de quoi faire 255 K.
        double distance = world.distanceToSun();
        double watts = Math.pow(255, 4) * 16 * Math.PI * ThermalModel.STEFAN_BOLTZMANN * distance * distance;
        Settings.hold(SpaceConfig.LUMINOSITY_SCALE, watts / 3.828e26);
        BodyEnvironment derived = BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(PRESSURE, 8500, 40_000, Map.of(), Double.NaN)).build();
        long time = world.level().getDayTime();
        world.onceSet(() -> {
            try {
                world.withAir(derived, () -> {
                    world.level().setDayTime(6000);
                    world.environment().invalidate();
                    double noon = world.at(0).temperature();
                    world.level().setDayTime(18_000);
                    world.environment().invalidate();
                    double midnight = world.at(0).temperature();
                    // Terra avance entre la mise en place du réglage et la mesure : la marge couvre sa distance.
                    world.near(ThermalModel.local(255, 1, PRESSURE), noon, 1, "noon");
                    world.near(ThermalModel.local(255, 0, PRESSURE), midnight, 1, "midnight");
                    helper.assertTrue(noon > midnight, "noon " + noon + " against " + midnight);
                });
            } finally {
                world.level().setDayTime(time);
            }
        });
    }

    @GameTest(template = "empty", batch = "environmentRadiation")
    public static void radiationComesFromTheBodyAndItsStarBehindTheShield(GameTestHelper helper) {
        World world = World.of(helper);
        double distance = world.distanceToSun();
        double dose = 1e-3 * distance * distance;
        Settings.hold(SpaceConfig.STAR_DOSE, dose);
        world.onceSet(() -> world.withAir(air().backgroundRadiation(1e-7).magneticShield(0.5).build(), () -> {
            double now = world.distanceToSun();
            world.near(1e-7 + dose / (now * now) * 0.5, world.at(0).radiation(), 1e-9, "radiation");
        }));
    }

    @GameTest(template = "empty")
    public static void theLawOfAModTurnsHeightsIntoAltitudes(GameTestHelper helper) {
        World world = World.of(helper);
        world.withAir(air().altitude(new LawRef(TEN, "{}")).build(), () ->
                world.near(GRAVITY / 4, world.at((int) RADIUS / 10).gravity(), LIMIT, "gravity with ten metres a block"));
        // Une loi inconnue ou qui lève laisse l'altitude égale à la hauteur.
        for (LawRef bad : List.of(new LawRef(new Id("gone", "law"), "{}"), new LawRef(TEN, "{\"broken\": true}"))) {
            world.withAir(air().altitude(bad).build(), () ->
                    world.near(GRAVITY * UP, world.at(HIGH_UP).gravity(), LIMIT, "gravity with " + bad));
        }
        helper.succeed();
    }

    // L'espace

    @GameTest(template = "empty", batch = "environmentDeepSpace")
    public static void deepSpaceHasNoPressure(GameTestHelper helper) {
        World world = World.of(helper);
        // Au-delà de la sphère d'influence de l'étoile : aucun astre.
        Pose far = Pose.at(SpacePos.origin(StarSystem.DEFAULT).plus(new Vec3d(5e9, 0, 0)));
        Environment there = world.environment().at(far);
        world.near(2.7, there.temperature(), LIMIT, "temperature of deep space");
        helper.assertTrue(there.pressure() == 0 && there.gravity() == 0 && there.composition().isEmpty(),
                "not a vacuum: " + there);
        List<Contribution> said = world.environment().explain(far);
        helper.assertTrue(said.size() == 1 && said.get(0).changed().containsAll(Set.of(Contribution.PRESSURE,
                Contribution.GRAVITY, Contribution.TEMPERATURE)), "a vacuum is said, not left out: " + said);
        Settings.hold(SpaceConfig.DEEP_SPACE_KELVIN, 40.0);
        world.onceSet(() -> world.near(40, world.environment().at(far).temperature(), LIMIT, "temperature set"));
    }

    @GameTest(template = "empty")
    public static void aPointAroundABodyHasItsAirUpToTheCeiling(GameTestHelper helper) {
        World world = World.of(helper);
        world.withAir(air().build(), () -> {
            Environment low = world.environment().at(around(world, HOME, RADIUS + 8500));
            world.near(PRESSURE * Math.exp(-1), low.pressure(), 1e-3, "pressure in the air");
            helper.assertTrue(low.temperature() > 100, "temperature in the air " + low.temperature());
            Environment high = world.environment().at(around(world, HOME, RADIUS + 50_000));
            world.near(GRAVITY / 36, high.gravity(), 1e-3, "gravity in orbit");
            helper.assertTrue(high.pressure() == 0 && high.temperature() == 2.7, "not a vacuum: " + high);
        });
        inSpace = current -> current.toBuilder().value(SMELL, 4).build();
        world.environment().invalidate();
        double smell = world.environment().at(around(world, HOME, RADIUS + 50_000)).value(SMELL).orElse(0);
        inSpace = null;
        world.near(4, smell, 0, "a provider speaks of space too");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anAnchoredRegionIsInSpace(GameTestHelper helper) {
        World world = World.of(helper);
        BlockPos inside = new BlockPos(520_000, 70, 0);
        Region station = world.space().regions().request(RegionGameTests.PLAIN)
                .at(new Id("minecraft", "overworld"), List.of(box(inside)))
                .anchor(new Anchor(Ref.body(HOME), Motion.fixed(RADIUS + 50_000, 0, 0))).create();
        try {
            Environment there = world.environment().at(world.level(), inside);
            world.near(GRAVITY / 36, there.gravity(), 1e-3, "gravity where the station is");
            helper.assertTrue(there.pressure() == 0 && there.temperature() == 2.7, "not a vacuum: " + there);
        } finally {
            world.space().regions().remove(station.id());
        }
        helper.succeed();
    }

    /** Un bloc du monde de vol est là où est le véhicule qui occupe sa parcelle. */
    @GameTest(template = "empty", batch = "environmentFlight")
    public static void aBlockAboardACraftInFlightIsInSpace(GameTestHelper helper) {
        World world = World.of(helper);
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 30);
        try {
            java.util.UUID id = sky.craft(TestDrone.TYPE);
            sky.fly(id, sky.offset(0));
            Vec3d at = sky.state(id).at().position();
            BlockPos aboard = BlockPos.containing(at.x(), at.y(), at.z());
            world.environment().invalidate();
            Environment there = world.environment().at(sky.level, aboard);
            double fromCentre = sky.space(id).length();
            double expected = GRAVITY * Math.pow(RADIUS / fromCentre, 2);
            world.near(expected, there.gravity(), 1e-2, "gravity aboard at " + fromCentre + " m from the centre");
            helper.assertTrue(there.pressure() == 0 && there.temperature() == 2.7, "not a vacuum: " + there);
            helper.assertTrue(world.environment().explain(sky.level, aboard.offset(100_000, 0, 100_000)).isEmpty(),
                    "an empty cell of the flight world is nowhere");
        } finally {
            sky.close();
        }
        helper.succeed();
    }

    // Les fournisseurs

    @GameTest(template = "empty")
    public static void aProviderOverridesTheBodyAndLosesToAHigherPriority(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().gravity(1).value(SMELL, 2).build();
        world.environment().invalidate();
        world.near(1, world.at(0).gravity(), 0, "the provider beats the body");
        high = current -> current.toBuilder().gravity(current.gravity() + 1).build();
        world.environment().invalidate();
        Environment both = world.at(0);
        world.near(2, both.gravity(), 0, "the higher priority has the last word, and sees the lower");
        world.near(2, both.value(SMELL).orElse(0), 0, "the quantity of a mod stays");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderThatThrowsIsIgnoredAndLoggedOnce(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> {
            throw new IllegalStateException("broken provider");
        };
        for (int i = 0; i < 3; i++) {
            world.environment().invalidate();
            world.near(GRAVITY, world.at(0).gravity(), LIMIT, "the body still speaks");
        }
        int logged = SpaceServer.get().environmentReports(LOW);
        helper.assertTrue(logged == 1, "logged " + logged + " times");
        low = null;
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderThatKeepsAskingForTheEnvironmentIsStopped(GameTestHelper helper) {
        World world = World.of(helper);
        int[] calls = new int[1];
        // Le plafond de 50 est celui de l'essai : sans celui du moteur, la pile déborderait.
        low = current -> {
            if (++calls[0] < 50) {
                world.at(0);
            }
            return current;
        };
        world.environment().invalidate();
        world.near(GRAVITY, world.at(0).gravity(), LIMIT, "gravity");
        low = null;
        helper.assertTrue(calls[0] <= 10, "asked from inside itself " + calls[0] + " times");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderReturningNaNKeepsThePreviousValue(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().gravity(Double.NaN).pressure(-5).temperature(300).build();
        world.environment().invalidate();
        Environment here = world.at(0);
        world.near(GRAVITY, here.gravity(), LIMIT, "gravity kept");
        helper.assertTrue(here.pressure() == 0 && here.temperature() == 300, "wrong: " + here);
        List<Contribution> said = world.explain();
        helper.assertTrue(said.size() == 2 && said.get(1).changed().equals(Set.of(Contribution.TEMPERATURE)),
                "only the temperature was said: " + said);
        low = null;
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderThatChangesNothingSaysNothing(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().build();
        world.environment().invalidate();
        world.near(GRAVITY, world.at(0).gravity(), LIMIT, "gravity");
        List<Contribution> said = world.explain();
        helper.assertTrue(sources(said).equals(List.of(BODY_LAYER)), "a copy said something: " + said);
        low = null;
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void aProviderCanSayZeroWhereNothingWasSaid(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().pressure(0).build();
        world.environment().invalidate();
        ServerLevel nether = helper.getLevel().getServer().getLevel(Level.NETHER);
        List<Contribution> said = world.environment().explain(nether, BlockPos.ZERO);
        helper.assertTrue(said.size() == 1 && said.get(0).changed().equals(Set.of(Contribution.PRESSURE)),
                "a vacuum in the Nether is something said: " + said);
        low = null;
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "environmentDisabled")
    public static void aDisabledProviderIsSkipped(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().gravity(1).build();
        world.environment().invalidate();
        world.near(1, world.at(0).gravity(), 0, "enabled");
        Settings.hold(SpaceConfig.ENVIRONMENT_DISABLED, List.of(LOW.toString()));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    world.near(GRAVITY, world.at(0).gravity(), LIMIT, "the disabled provider spoke");
                    Settings.hold(SpaceConfig.ENVIRONMENT_DISABLED, List.of(LOW.toString(), BODY_LAYER.toString()));
                })
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    List<Contribution> said = world.explain();
                    low = null;
                    Settings.release(SpaceConfig.ENVIRONMENT_DISABLED);
                    helper.assertTrue(said.isEmpty(), "a disabled layer of the engine spoke: " + said);
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "environmentRemoved")
    public static void aRemovedModKeepsItsSettingAndDoesNotThrowInTheTick(GameTestHelper helper) {
        World world = World.of(helper);
        List<String> kept = List.of("gone:provider", "not an identifier", "");
        Settings.hold(SpaceConfig.ENVIRONMENT_DISABLED, kept);
        world.onceSet(() -> {
            world.near(GRAVITY, world.at(0).gravity(), LIMIT, "reading with unknown layers disabled");
            helper.assertTrue(SpaceConfig.ENVIRONMENT_DISABLED.get().equals(kept), "the setting was changed");
        });
    }

    // Les régions, le cache, le lot

    private static Box box(BlockPos middle) {
        return new Box(middle.getX() - 2, middle.getY() - 2, middle.getZ() - 2, middle.getX() + 2, middle.getY() + 2,
                middle.getZ() + 2);
    }

    private static Region pressurised(World world, BlockPos middle, double pressure) {
        CompoundTag data = new CompoundTag();
        data.putDouble("pressure", pressure);
        return world.space().regions().request(AIR_REGION).at(new Id("minecraft", "overworld"), List.of(box(middle)))
                .data(data).create();
    }

    @GameTest(template = "empty")
    public static void aRegionOverrideBeatsTheBody(GameTestHelper helper) {
        World world = World.of(helper);
        BlockPos inside = new BlockPos(500_000, world.level().getSeaLevel(), 0);
        world.withAir(air().build(), () -> {
            world.near(PRESSURE, world.environment().at(world.level(), inside).pressure(), LIMIT, "before the region");
            Region base = pressurised(world, inside, 55);
            try {
                Environment here = world.environment().at(world.level(), inside);
                world.near(55, here.pressure(), 0, "the region at once");
                world.near(1, here.composition().getOrDefault(OXYGEN, 0.0), 0, "its air");
                world.near(GRAVITY, here.gravity(), LIMIT, "the body still says the rest");
                low = current -> current.toBuilder().pressure(current.pressure() + 1).build();
                world.environment().invalidate();
                world.near(56, world.environment().at(world.level(), inside).pressure(), 0, "a provider comes after");
                low = null;
            } finally {
                world.space().regions().remove(base.id());
            }
            world.near(PRESSURE, world.environment().at(world.level(), inside).pressure(), LIMIT, "region removed");
        });
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theCacheIsForgottenWhenAModSaysItsAnswerChanged(GameTestHelper helper) {
        World world = World.of(helper);
        low = current -> current.toBuilder().gravity(1).build();
        world.environment().invalidate();
        world.near(1, world.at(0).gravity(), 0, "first answer");
        low = current -> current.toBuilder().gravity(3).build();
        world.near(1, world.at(0).gravity(), 0, "remembered");
        world.environment().invalidate();
        world.near(3, world.at(0).gravity(), 0, "forgotten when the mod says so");
        low = null;
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "environmentCache")
    public static void theCacheExpiresAfterSampleTicks(GameTestHelper helper) {
        World world = World.of(helper);
        Settings.hold(SpaceConfig.ENVIRONMENT_SAMPLE_TICKS, 5);
        low = current -> current.toBuilder().gravity(1).build();
        world.environment().invalidate();
        world.near(1, world.at(0).gravity(), 0, "first answer");
        low = current -> current.toBuilder().gravity(3).build();
        helper.startSequence()
                .thenIdle(6)
                .thenExecute(() -> {
                    double gravity = world.at(0).gravity();
                    low = null;
                    Settings.release(SpaceConfig.ENVIRONMENT_SAMPLE_TICKS);
                    world.near(3, gravity, 0, "read again after sampleTicks");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty")
    public static void aBatchAbandonedRestoresTheEnvironment(GameTestHelper helper) {
        World world = World.of(helper);
        BlockPos inside = new BlockPos(510_000, world.level().getSeaLevel(), 0);
        Region base = pressurised(world, inside, 55);
        try {
            world.near(55, world.environment().at(world.level(), inside).pressure(), 0, "with the region");
            try {
                world.space().storage().batch(Durability.IMMEDIATE, batch -> {
                    world.space().regions().remove(base.id());
                    world.near(0, world.environment().at(world.level(), inside).pressure(), 0, "removed in the batch");
                    throw new IllegalStateException("not paid");
                });
            } catch (IllegalStateException expected) {
                helper.assertTrue("not paid".equals(expected.getMessage()), expected.toString());
            }
            world.near(55, world.environment().at(world.level(), inside).pressure(), 0, "the batch was abandoned");
        } finally {
            world.space().regions().remove(base.id());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void explainNamesEveryContribution(GameTestHelper helper) {
        World world = World.of(helper);
        BlockPos inside = new BlockPos(530_000, world.level().getSeaLevel(), 0);
        Region base = pressurised(world, inside, 55);
        try {
            high = current -> current.toBuilder().value(SMELL, 7).build();
            world.environment().invalidate();
            List<Contribution> said = world.environment().explain(world.level(), inside);
            helper.assertTrue(sources(said).equals(List.of(BODY_LAYER, REGION_LAYER, HIGH)), "sources " + said);
            helper.assertTrue(said.get(1).changed().equals(Set.of(Contribution.PRESSURE, Contribution.COMPOSITION)),
                    "the region said " + said.get(1).changed());
            helper.assertTrue(said.get(2).changed().equals(Set.of(SMELL)), "the provider said " + said.get(2).changed());
            world.near(0, said.get(0).after().pressure(), 0, "as it was after the body");
            world.near(7, said.get(2).after().value(SMELL).orElse(0), 0, "as it is in the end");
        } finally {
            high = null;
            world.space().regions().remove(base.id());
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void theEngineKeepsItsLayerNames(GameTestHelper helper) {
        for (Id reserved : List.of(BODY_LAYER, REGION_LAYER)) {
            try {
                EriniumSpace.registrations().environmentProvider(provider(reserved, 0));
                helper.fail(reserved + " was taken");
            } catch (IllegalStateException expected) {
                helper.assertTrue(expected.getMessage().contains(reserved.toString()), expected.getMessage());
            }
        }
        helper.succeed();
    }

    // La commande

    /** Ce que la commande répond à une source de ce niveau de permission, posée au niveau de la mer de Terra. */
    private static final class Ear implements CommandSource {
        private final List<String> said = new ArrayList<>();
        private final MinecraftServer server;
        private final Vec3 at;

        Ear(World world) {
            this.server = world.helper().getLevel().getServer();
            this.at = Vec3.atCenterOf(world.above(0));
        }

        String ask(int permission, String command) {
            said.clear();
            server.getCommands().performPrefixedCommand(new CommandSourceStack(this, at, Vec2.ZERO, server.overworld(),
                    permission, "environment", Component.literal("environment"), server, null), command);
            return String.join("\n", said);
        }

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
    }

    /** Un bloc choisi, haut au-dessus de l'origine : la gravité qui y reste s'écrit 8.11. */
    private static String elsewhere(World world) {
        return "space environment 0 " + (world.level().getSeaLevel() + HIGH_UP) + " 0";
    }

    @GameTest(template = "empty")
    public static void theCommandPrintsTheLayers(GameTestHelper helper) {
        World world = World.of(helper);
        Ear ear = new Ear(world);
        // Sans aucune permission : chacun peut demander où il est.
        String here = ear.ask(0, "space environment");
        helper.assertTrue(here.contains("eriniumspace:body") && here.contains("9.81"), "printed: " + here);
        String there = ear.ask(2, elsewhere(world));
        helper.assertTrue(there.contains("8.11"), "printed: " + there);
        helper.succeed();
    }

    @GameTest(template = "empty")
    public static void anotherPlaceIsForOperatorsOnly(GameTestHelper helper) {
        World world = World.of(helper);
        Ear ear = new Ear(world);
        for (int permission : new int[] {0, 1}) {
            String there = ear.ask(permission, elsewhere(world));
            helper.assertTrue(!there.contains("8.11") && !there.contains("eriniumspace:body"),
                    "a source of level " + permission + " sounded another place: " + there);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "environmentOperator")
    public static void theLevelForAnotherPlaceFollowsTheOperatorLevel(GameTestHelper helper) {
        World world = World.of(helper);
        Ear ear = new Ear(world);
        Settings.hold(SpaceConfig.OPERATOR_LEVEL, 0);
        world.onceSet(() -> {
            String there = ear.ask(0, elsewhere(world));
            helper.assertTrue(there.contains("8.11"), "operator_level 0 does not open it: " + there);
        });
    }
}
