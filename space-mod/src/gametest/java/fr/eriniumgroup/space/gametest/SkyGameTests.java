package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.LocalSky;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.BuiltinSkyVisibility;
import fr.eriniumgroup.space.core.environment.SkyVisibility;
import fr.eriniumgroup.space.core.environment.SkyVisibilityType;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce que le client sait dire du ciel d'un sol ({@code ClientSpace.localSky()}), avec ce que le serveur lui envoie et ce
 * qu'il observe lui-même. Aucun rendu. Chaque essai change Terra : chacun a son lot.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SkyGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id MOD_SKY = new Id(EriniumSpace.ID, "test_sky");
    private static final Id NOBODYS_SKY = new Id(EriniumSpace.ID, "test_no_sky");
    /** Le Y de l'altitude zéro. */
    private static final int ZERO = 64;

    private SkyGameTests() {
    }

    /** La loi d'un mod : ce que disent ses paramètres, ou une panne. */
    static void declare(RegisterSpaceEvent event) {
        event.skyVisibility(new SkyVisibilityType() {
            @Override
            public Id id() {
                return MOD_SKY;
            }

            @Override
            public SkyVisibility create(String paramsJson) {
                com.google.gson.JsonObject params = com.google.gson.JsonParser.parseString(paramsJson)
                        .getAsJsonObject();
                if (params.has("fail")) {
                    return (elevation, pressure, rain, floor) -> {
                        throw new IllegalStateException("a law that fails");
                    };
                }
                if (params.has("conditions")) {
                    // Une loi qui se sert de ce que les quatre nombres ne disent pas.
                    return new SkyVisibility() {
                        @Override
                        public double visibility(double elevation, double pressure, double rain, double floor) {
                            return 0;
                        }

                        @Override
                        public double visibility(fr.eriniumgroup.space.core.environment.SkyConditions sky) {
                            boolean here = sky.body().equals(HOME) && Math.abs(sky.altitude() - 100) < 1e-6
                                    && sky.timeOfDay() == 0.25 && Double.isFinite(sky.time())
                                    && sky.universe().flatMap(universe -> universe.body(HOME)).isPresent();
                            return here ? 0.5 : 0.125;
                        }
                    };
                }
                double seen = params.get("seen").getAsDouble();
                return (elevation, pressure, rain, floor) -> seen;
            }
        });
    }

    private static final class Client {
        private final GameTestHelper helper;
        private final SpaceService space;
        private final ServerPlayer player;
        private final ClientView view;
        /** y, part de jour, pluie, plancher des planètes, plancher du reste. */
        private final double[] now = {ZERO, 0, 0, 0.25, 0};

        Client(GameTestHelper helper) {
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            space.bodies().reset(HOME);
            this.player = TestPlayers.connected(helper);
            this.view = new ClientView(asked -> {
            }, space::time);
        }

        void observe() {
            view.observe(() -> Optional.of(new ClientView.Observation(now[0], now[1], now[2], now[3], now[4])));
        }

        void sync() {
            SpaceServer.get().forgetView(player);
            SyncGameTests.sync(player);
            SyncGameTests.received(player).views().forEach(view::receive);
        }

        /** Terra avec un air d'une atmosphère et cela en plus. */
        void home(Consumer<BodyEnvironment.Builder> change) {
            BodyEnvironment.Builder environment = BodyEnvironment.builder()
                    .atmosphere(new AtmosphereProfile(101.325, 8500, 40_000, Map.of(), 288)).zeroY(ZERO);
            change.accept(environment);
            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), environment.build()).build());
            sync();
        }

        LocalSky sky() {
            return view.localSky().orElseThrow(() -> new GameTestAssertException("no local sky"));
        }

        void sees(double worlds, double objects, String when) {
            LocalSky sky = sky();
            helper.assertTrue(Math.abs(sky.worldVisibility() - worlds) < 1e-6
                    && Math.abs(sky.objectVisibility() - objects) < 1e-6, when + ": worlds " + sky.worldVisibility()
                    + ", objects " + sky.objectVisibility() + " (elevation " + sky.starElevation() + ", pressure "
                    + sky.pressureKpa() + ", rain " + sky.rain() + ")");
        }

        void close() {
            space.bodies().reset(HOME);
            player.server.getPlayerList().remove(player);
        }
    }

    @GameTest(template = "empty", batch = "skyClient")
    public static void aPlayerSeesTheSkyOfTheirGround(GameTestHelper helper) {
        Client client = new Client(helper);
        try {
            client.home(environment -> {
            });
            helper.assertTrue(client.view.localSky().isEmpty(), "a sky nobody looks at");
            client.observe();
            client.sees(0.25, 0, "noon");
            LocalSky noon = client.sky();
            helper.assertTrue(noon.body().equals(HOME) && Math.abs(noon.starElevation() - Math.PI / 2) < 1e-6
                    && Math.abs(noon.pressureKpa() - 101.325) < 1e-6, "noon " + noon);
            client.now[1] = 0.5;
            client.sees(1, 1, "midnight");
            client.now[2] = 1;
            client.sees(0, 0, "a rainy night");
            client.now[2] = 0;
            client.now[1] = 0;
            client.now[3] = 0.6;
            client.now[4] = 0.1;
            client.sees(0.6, 0.1, "the floors of the client");
            client.now[0] = ZERO + 60_000;
            client.sees(1, 1, "above the air");
            helper.assertTrue(client.sky().pressureKpa() == 0, "pressure above the ceiling " + client.sky());
            // Un astre qui ne dit rien : la visibilité vaut 1 partout.
            client.space.bodies().reset(HOME);
            client.sync();
            helper.assertTrue(client.view.localSky().isEmpty(), "a sky nobody declared");
        } finally {
            client.close();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "skyLaw")
    public static void aModsSkyLawIsTheOneTold(GameTestHelper helper) {
        Client client = new Client(helper);
        try {
            client.observe();
            client.home(environment -> environment.sky(new LawRef(MOD_SKY, "{\"seen\":0.375}")));
            client.sees(0.375, 0.375, "the law of a mod");
            client.now[0] = ZERO + 100;
            client.now[1] = 0.25;
            client.home(environment -> environment.sky(new LawRef(MOD_SKY, "{\"conditions\":true}")));
            client.sees(0.5, 0.5, "a law that knows the altitude, the time of day, the date and the bodies");
            client.now[0] = ZERO;
            client.now[1] = 0;
            client.home(environment -> environment.sky(new LawRef(MOD_SKY, "{\"fail\":true}")));
            client.sees(1, 1, "a law that throws");
            client.home(environment -> environment.sky(new LawRef(NOBODYS_SKY, "{}")));
            client.sees(0.25, 0, "a law nobody declares: the engine's");
            // Les paramètres de la loi du moteur : avec la nuit jusqu'à 80°, un soleil à 45° n'éclaire pas.
            client.now[1] = 0.125;
            client.home(environment -> environment.sky(new LawRef(BuiltinSkyVisibility.DAYLIGHT,
                    "{\"night_degrees\":80,\"day_degrees\":85}")));
            client.sees(1, 1, "the numbers of the body");
        } finally {
            client.close();
        }
        helper.succeed();
    }
}
