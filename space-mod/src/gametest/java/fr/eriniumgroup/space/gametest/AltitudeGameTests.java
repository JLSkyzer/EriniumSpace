package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.LocalAltitude;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.client.ClientView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * L'échelle verticale d'un engin sur la surface d'un astre qui déclare une loi d'altitude, et ce que le client en lit.
 * Chaque essai a son lot : il change Terra, et un essai tombé ne laisse rien au suivant.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AltitudeGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id CAUSE = new Id(EriniumSpace.ID, "altitude");
    private static final Id FADE = new Id(EriniumSpace.ID, "exponential_fade");
    private static final Id TEN = new Id(EriniumSpace.ID, "test_ten");
    /** Le Y de l'altitude zéro : les sites sont à 200, soit à 50 blocs. */
    private static final int ZERO = 150;
    /** Un mètre par bloc jusqu'à 5 blocs, 4 à partir de 10. */
    private static final String SHORT = "{\"near\":5,\"far\":10,\"scale\":4}";

    private AltitudeGameTests() {
    }

    private static final class World {
        final GameTestHelper helper;
        final SpaceService space;
        final AxionBodyGameTests.Site site;
        final List<UUID> ids = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();

        World(GameTestHelper helper, int number) {
            this.helper = helper;
            this.site = new AxionBodyGameTests.Site(helper, 60 + number);
            this.space = SpaceApi.require(helper.getLevel().getServer());
            space.bodies().reset(HOME);
            Settings.reset();
        }

        /** Terra avec de l'air et cette loi, l'altitude zéro à {@link #ZERO}. */
        void law(Id law, String params) {
            declare(air().altitude(new LawRef(law, params)).zeroY(ZERO));
        }

        void declare(BodyEnvironment.Builder environment) {
            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), environment.build()).build());
        }

        UUID land(Id type) {
            UUID id = site.landAt(type, 0);
            ids.add(id);
            return id;
        }

        PilotableBody body(UUID id) {
            return (PilotableBody) space.vessels().bodyOf(id).orElseThrow(
                    () -> new net.minecraft.gametest.framework.GameTestAssertException("no body for " + id));
        }

        void height(UUID id, double y) {
            TestDrone drone = TestDrone.CRAFTS.get(id);
            WorldPos now = drone.location;
            drone.location = new WorldPos(now.dimension(),
                    new Vec3d(now.position().x(), y, now.position().z()), now.orientation());
        }

        void stretched(UUID id, double metres, double near, double far) {
            List<Double> told = TestDrone.CRAFTS.get(id).stretched.get(CAUSE);
            helper.assertTrue(told != null, "the craft is not stretched");
            helper.assertTrue(Math.abs(told.get(0) - metres) <= metres * 0.02 && told.get(1) == near
                    && told.get(2) == far, "stretched " + told + ", expected " + List.of(metres, near, far));
        }

        void notStretched(UUID id) {
            Map<Id, List<Double>> told = TestDrone.CRAFTS.get(id).stretched;
            helper.assertTrue(!told.containsKey(CAUSE), "still stretched: " + told);
        }

        /** Un joueur créatif à côté du site : sans personne, AxionEngine n'avance pas les engins. */
        void watcher() {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(GameType.CREATIVE);
            player.setNoGravity(true);
            WorldPos at = site.at(0);
            player.teleportTo(site.level, at.position().x(), at.position().y(), at.position().z() + 5, 0, 0);
        }

        /** Ce pas ; s'il tombe, rien n'est laissé aux essais suivants. */
        Runnable step(Runnable step) {
            return () -> {
                try {
                    step.run();
                } catch (RuntimeException | Error failed) {
                    close();
                    throw failed;
                }
            };
        }

        void close() {
            players.forEach(player -> {
                if (player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    player.server.getPlayerList().remove(player);
                }
            });
            ids.forEach(id -> {
                if (space.vessels().get(id).isPresent()) {
                    space.vessels().remove(id);
                }
                TestDrone.CRAFTS.remove(id);
            });
            site.unforce();
            space.bodies().reset(HOME);
            Settings.reset();
        }
    }

    private static BodyEnvironment.Builder air() {
        return BodyEnvironment.builder()
                .atmosphere(new AtmosphereProfile(101.325, 8500, 40_000, Map.of(), 288));
    }

    @GameTest(template = "empty", batch = "altitudeDrone", timeoutTicks = 400)
    public static void aCraftOnASurfaceIsStretchedByTheLawOfItsBody(GameTestHelper helper) {
        World world = new World(helper, 0);
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    world.law(FADE, SHORT);
                    id[0] = world.land(TestDrone.TYPE);
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.stretched(id[0], 4, 16, 64);
                    world.height(id[0], ZERO + 2);
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    // À mi-chemin de la transition : la racine de 4.
                    world.height(id[0], ZERO + 7.5);
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.stretched(id[0], 2, 16, 64);
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "altitudeSettings", timeoutTicks = 400)
    public static void theStretchFollowsItsSettings(GameTestHelper helper) {
        World world = new World(helper, 1);
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    Settings.hold(SpaceConfig.ALTITUDE_CLEARANCE_NEAR, 8.0);
                    Settings.hold(SpaceConfig.ALTITUDE_CLEARANCE_FAR, 32.0);
                    world.law(FADE, SHORT);
                    id[0] = world.land(TestDrone.TYPE);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(25)
                .thenExecute(world.step(() -> {
                    world.stretched(id[0], 4, 8, 32);
                    // Une distance « au-delà » sous la distance « en deçà » est relevée, pas refusée.
                    Settings.hold(SpaceConfig.ALTITUDE_CLEARANCE_NEAR, 40.0);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(25)
                .thenExecute(world.step(() -> {
                    world.stretched(id[0], 4, 40, 41);
                    Settings.hold(SpaceConfig.ALTITUDE_STRETCH, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "altitudeLeave", timeoutTicks = 600)
    public static void leavingTheSurfaceOrLosingTheLawRemovesTheStretch(GameTestHelper helper) {
        World world = new World(helper, 2);
        UUID[] id = new UUID[2];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    world.law(FADE, SHORT);
                    id[0] = world.land(TestDrone.TYPE);
                    id[1] = world.site.landAt(TestDrone.TYPE, 4);
                    world.ids.add(id[1]);
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.stretched(id[0], 4, 16, 64);
                    world.stretched(id[1], 4, 16, 64);
                    world.space.vessels().fly(id[0], Ref.body(HOME), new Vec3d(0, 90_000, 0));
                }))
                .thenWaitUntil(() -> helper.assertTrue(!TestDrone.CRAFTS.get(id[0]).location.dimension()
                        .equals(world.site.at(0).dimension()), "still on the surface"))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    world.stretched(id[1], 4, 16, 64);
                    world.space.bodies().reset(HOME);
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[1]);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Verte dès la coquille : elle garde ce que le moteur ne doit pas faire. */
    @GameTest(template = "empty", batch = "altitudeNone", timeoutTicks = 400)
    public static void nothingIsStretchedWithoutALawThatWorks(GameTestHelper helper) {
        World world = new World(helper, 3);
        UUID[] id = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> id[0] = world.land(TestDrone.TYPE)))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    world.declare(air().zeroY(ZERO));
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    world.law(TEN, "{\"broken\":true}");
                }))
                .thenIdle(3)
                .thenExecute(world.step(() -> {
                    world.notStretched(id[0]);
                    world.close();
                }))
                .thenSucceed();
    }

    /** Sur AxionEngine : la place en blocs avance au quart de la vitesse ; près du sol, à la vitesse entière. */
    @GameTest(template = "empty", batch = "altitudeAxion", timeoutTicks = 800)
    public static void anAxionCraftHighUpTravelsFewerBlocks(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper, 4);
        UUID[] id = new UUID[1];
        double[] from = new double[1];
        double[] fastest = new double[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    world.site.floor();
                    world.watcher();
                    world.law(FADE, SHORT);
                    id[0] = world.land(TestDeclarations.TWO_SEATS);
                }))
                .thenWaitUntil(() -> helper.assertTrue(world.space.vessels().bodyOf(id[0])
                        .filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                        .filter(body -> !body.seats().isEmpty()).isPresent(), "no craft yet"))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    // Posé sur le sol : la loi dit 4, la proximité du sol le tient à 1.
                    double near = world.body(id[0]).distanceFactor();
                    helper.assertTrue(Math.abs(near - 1) < 0.05, "scaled near the ground: " + near);
                    WorldPos now = world.body(id[0]).location();
                    world.body(id[0]).moveTo(new WorldPos(now.dimension(),
                            new Vec3d(now.position().x(), 300, now.position().z()), now.orientation()), false);
                }))
                .thenIdle(5)
                .thenExecute(world.step(() -> {
                    EriniumSpace.LOGGER.info("altitude probe: from {} speed {}", world.body(id[0]).location().position(),
                            world.body(id[0]).velocity());
                    from[0] = world.body(id[0]).location().position().x();
                    world.body(id[0]).setMotion(new Vec3d(20, 0, 0), Vec3d.ZERO);
                }))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    PilotableBody body = world.body(id[0]);
                    double blocks = body.location().position().x() - from[0];
                    double factor = body.distanceFactor();
                    EriniumSpace.LOGGER.info("altitude probe: {} blocks east in 20 ticks at 20 m/s, factor {}, "
                            + "speed {}", blocks, factor, body.velocity());
                    helper.assertTrue(Math.abs(factor - 4) < 0.2, "scale " + factor);
                    helper.assertTrue(blocks > 3.5 && blocks < 6.5, blocks + " blocks");
                    world.space.bodies().reset(HOME);
                }))
                .thenIdle(10)
                .thenExecute(world.step(() -> {
                    Optional<?> own = AxionApi.get().assemblies().byId(world.body(id[0]).key().orElseThrow())
                            .orElseThrow().ownDistanceScale();
                    helper.assertTrue(own.isEmpty(), "the stretch stays: " + own);
                    from[0] = world.body(id[0]).location().position().x();
                    world.body(id[0]).setMotion(new Vec3d(20, 0, 0), Vec3d.ZERO);
                }))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    double blocks = world.body(id[0]).location().position().x() - from[0];
                    double factor = world.body(id[0]).distanceFactor();
                    EriniumSpace.LOGGER.info("altitude probe: {} blocks east in 20 ticks once the law is gone, "
                            + "factor read {}", blocks, factor);
                    helper.assertTrue(blocks > 16 && blocks < 24, blocks + " blocks without any law");
                    // La dernière échelle propre retirée, la valeur lue doit retomber à 1 (D10 de
                    // docs/BESOINS-AXIONENGINE.md) : elle restait à 4 jusqu'à l'épingle 20261228.055857.
                    helper.assertTrue(Math.abs(factor - 1) < 0.05, "the factor read stays at " + factor);
                    // Une definition sans `max_speed` est bornée par AxionEngine à 300 m/s (R-180), quoi qu'on demande.
                    world.body(id[0]).setMotion(new Vec3d(650, 0, 0), Vec3d.ZERO);
                }))
                // À quinze blocs par tick, il sort aussitôt des chunks chargés, et AxionEngine le range avec eux.
                .thenExecuteFor(3, world.step(() -> fastest[0] = Math.max(fastest[0],
                        world.space.vessels().bodyOf(id[0]).map(PilotableBody.class::cast)
                                .map(body -> body.velocity().length()).orElse(0.0))))
                .thenExecute(world.step(() -> {
                    EriniumSpace.LOGGER.info("altitude probe: 650 m/s asked, {} m/s flown", fastest[0]);
                    helper.assertTrue(fastest[0] > 250 && fastest[0] < 301, "speed " + fastest[0]);
                    world.close();
                }))
                .thenSucceed();
    }

    /**
     * Sonde de l'atterrissage : lâché de haut, l'engin traverse le ciel étiré, puis se pose. Sous l'échelle il parcourt
     * les mètres de la loi, donc plus longtemps et plus vite à la fin : les deux chutes sont mesurées au journal.
     */
    @GameTest(template = "empty", batch = "altitudeLanding", timeoutTicks = 3000)
    public static void aCraftFallingThroughTheStretchedSkySettlesOnTheGround(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper, 6);
        ServerLevel level = helper.getLevel();
        UUID[] id = new UUID[1];
        Fall stretched = new Fall();
        Fall plain = new Fall();
        double[] rest = new double[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    // Un sol épais : à la fin d'une longue chute, un engin fait plusieurs blocs par tick.
                    WorldPos at = world.site.at(0);
                    for (BlockPos block : BlockPos.betweenClosed((int) at.position().x() - 8, 194,
                            (int) at.position().z() - 8, (int) at.position().x() + 8, 199,
                            (int) at.position().z() + 8)) {
                        level.setBlockAndUpdate(block, Blocks.STONE.defaultBlockState());
                    }
                    world.watcher();
                    id[0] = world.land(TestDeclarations.TWO_SEATS);
                }))
                .thenWaitUntil(() -> helper.assertTrue(world.space.vessels().bodyOf(id[0])
                        .filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                        .filter(body -> !body.seats().isEmpty()).isPresent(), "no craft yet"))
                .thenIdle(40)
                .thenExecute(world.step(() -> {
                    rest[0] = world.body(id[0]).location().position().y();
                    world.declare(air().altitude(new LawRef(FADE, "{\"near\":50,\"far\":150,\"scale\":20}"))
                            .zeroY(ZERO));
                    stretched.drop(world.body(id[0]), helper.getTick());
                }))
                .thenWaitUntil(() -> stretched.watch(helper, world.body(id[0]), rest[0]))
                .thenIdle(20)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(Math.abs(world.body(id[0]).location().position().y() - rest[0]) < 1,
                            "after the stretched fall it rests at " + world.body(id[0]).location().position());
                    world.space.bodies().reset(HOME);
                }))
                .thenIdle(5)
                .thenExecute(world.step(() -> plain.drop(world.body(id[0]), helper.getTick())))
                .thenWaitUntil(() -> plain.watch(helper, world.body(id[0]), rest[0]))
                .thenExecute(world.step(() -> {
                    EriniumSpace.LOGGER.info("altitude probe: a fall of {} blocks, stretched: {} ticks, {} m/s at most; "
                            + "plain: {} ticks, {} m/s at most", DROP - rest[0], stretched.ticks, stretched.fastest,
                            plain.ticks, plain.fastest);
                    helper.assertTrue(stretched.ticks > plain.ticks * 1.5, "the climb is not stretched: "
                            + stretched.ticks + " against " + plain.ticks + " ticks");
                    world.close();
                }))
                .thenSucceed();
    }

    private static final double DROP = 310;

    /** Une chute mesurée : sa durée en ticks et sa plus grande vitesse, en m/s. */
    private static final class Fall {
        long began;
        long ticks;
        double fastest;

        void drop(PilotableBody body, long now) {
            WorldPos at = body.location();
            body.moveTo(new WorldPos(at.dimension(), new Vec3d(at.position().x(), DROP, at.position().z()),
                    at.orientation()), false);
            began = now;
        }

        void watch(GameTestHelper helper, PilotableBody body, double rest) {
            fastest = Math.max(fastest, body.velocity().length());
            helper.assertTrue(body.location().position().y() < rest + 1, "still falling");
            ticks = helper.getTick() - began;
        }
    }

    /** Ce qu'un engin traîne est mis à la même échelle, sans quoi AxionEngine tiendrait l'ensemble à 1. */
    @GameTest(template = "empty", batch = "altitudeCargo", timeoutTicks = 800)
    public static void whatAStretchedCraftTowsIsStretchedWithIt(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        World world = new World(helper, 5);
        ServerLevel level = helper.getLevel();
        UUID[] id = new UUID[1];
        Assembly[] winch = new Assembly[1];
        helper.startSequence()
                .thenWaitUntil(world.site::loaded)
                .thenExecute(world.step(() -> {
                    world.site.floor();
                    world.watcher();
                    id[0] = world.land(TestDeclarations.CRAFT);
                }))
                .thenWaitUntil(() -> helper.assertTrue(world.space.vessels().bodyOf(id[0])
                        .filter(PilotableBody.class::isInstance).map(PilotableBody.class::cast)
                        .filter(body -> !body.seats().isEmpty()).isPresent(), "no craft yet"))
                .thenIdle(5)
                .thenExecute(world.step(() -> {
                    Vec3d at = world.site.at(4).position();
                    winch[0] = AxionApi.get().assemblies().spawn(level,
                            new DefinitionRef(new ResourceLocation("axion", "example/winch_rope")),
                            new Vec3(at.x(), at.y(), at.z()), new Quaternionf());
                }))
                .thenWaitUntil(() -> helper.assertTrue(winch[0].isValid() && winch[0].massProperties().isPresent(),
                        "the winch is not simulated yet"))
                .thenExecute(world.step(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(world.body(id[0]).key().orElseThrow())
                            .orElseThrow();
                    var result = craft.attachments().attach("attelage", winch[0], "sortie_cable", "rope");
                    helper.assertTrue(result.attached(), "not attached: " + result);
                    world.law(FADE, SHORT);
                }))
                .thenIdle(25)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(winch[0].ownDistanceScale().map(scale -> scale.scale() > 3).orElse(false),
                            "the winch is not stretched: " + winch[0].ownDistanceScale());
                    world.body(id[0]).undock("attelage");
                }))
                .thenIdle(25)
                .thenExecute(world.step(() -> {
                    helper.assertTrue(winch[0].ownDistanceScale().isEmpty(),
                            "the winch keeps its stretch: " + winch[0].ownDistanceScale());
                    winch[0].entity().discard();
                    world.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "altitudeClient")
    public static void aPlayerIsToldTheAltitudeOfTheirGround(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        space.bodies().reset(HOME);
        ServerPlayer player = TestPlayers.connected(helper);
        ClientView client = new ClientView(asked -> {
        }, space::time);
        Runnable sync = () -> {
            SpaceServer.get().forgetView(player);
            SyncGameTests.sync(player);
            SyncGameTests.received(player).views().forEach(client::receive);
        };
        try {
            sync.run();
            helper.assertTrue(client.localAltitude().isEmpty(), "an altitude nobody declared");

            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(),
                    air().altitude(new LawRef(FADE, SHORT)).zeroY(ZERO).build()).build());
            sync.run();
            Optional<LocalAltitude> here = client.localAltitude();
            helper.assertTrue(here.isPresent() && here.get().body().equals(HOME) && here.get().zeroY() == ZERO,
                    "altitude " + here);
            // 50 blocs au-dessus de l'altitude zéro : la loi en clair, 5 + 5·3/ln 4 + 4·40.
            double expected = 5 + 5 * 3 / Math.log(4) + 4 * 40;
            helper.assertTrue(Math.abs(here.get().metres(ZERO + 50) - expected) < 1e-6,
                    "metres " + here.get().metres(ZERO + 50));

            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), air().build()).build());
            sync.run();
            int sea = helper.getLevel().getServer().overworld().getSeaLevel();
            here = client.localAltitude();
            helper.assertTrue(here.isPresent() && here.get().zeroY() == sea && here.get().metres(sea + 50) == 50,
                    "altitude without a law " + here + ", sea level " + sea);
        } finally {
            space.bodies().reset(HOME);
            player.server.getPlayerList().remove(player);
        }
        helper.succeed();
    }
}
