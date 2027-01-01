package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.FlightStrayEvent;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.Fleets;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * La zone de vol : échelle, recentrage, rapprochement des véhicules, attente sans personne, repêchage. Par l'API des
 * mods ; chaque essai vole à sa propre altitude au-dessus de Terra, loin des autres.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class FlightGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final ResourceKey<Level> ZONE = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "test_zone"));
    private static final String DRIVER = "conducteur";

    @GameTest(template = "empty", batch = "flightDistance", timeoutTicks = 600)
    public static void aFlyingCraftMovesFartherThanItsBlocks(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 0);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        Vec3d[] start = new Vec3d[2];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> sky.pilot(id, GameType.CREATIVE))
                .thenIdle(10)
                .thenExecute(() -> sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO))
                .thenIdle(10)
                .thenExecute(() -> {
                    start[0] = sky.at(id);
                    start[1] = sky.space(id);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    double blocks = sky.at(id).x() - start[0].x();
                    double metres = sky.space(id).x() - start[1].x();
                    double velocity = sky.body(id).velocity().x();
                    double factor = sky.body(id).distanceFactor();
                    EriniumSpace.LOGGER.info("flight distance: {} blocks, {} metres, factor {}, velocity {}", blocks,
                            metres, factor, velocity);
                    helper.assertTrue(Math.abs(factor - 20) < 0.5, "factor " + factor);
                    // La vitesse est la vraie : deux secondes à 200 m/s font 400 m, en une vingtaine de blocs.
                    helper.assertTrue(metres > 320 && metres < 420, "two seconds at 200 m/s made " + metres + " m");
                    helper.assertTrue(Math.abs(metres - blocks * factor) < metres * 0.1,
                            metres + " m for " + blocks + " blocks of " + factor + " m");
                    double known = sky.state(id).velocity().x();
                    helper.assertTrue(Math.abs(known - velocity) < 5, "state velocity " + known + " for " + velocity);
                    sky.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "flightWeightless", timeoutTicks = 600)
    public static void itDoesNotFall(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 1);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        double[] y = new double[2];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> sky.pilot(id, GameType.CREATIVE))
                .thenIdle(10)
                .thenExecute(() -> {
                    y[0] = sky.at(id).y();
                    y[1] = sky.space(id).y();
                })
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(sky.at(id).y() - y[0]) < 0.5, "fell from " + y[0] + " to " + sky.at(id));
                    helper.assertTrue(Math.abs(sky.space(id).y() - y[1]) < 1, "space " + sky.space(id));
                    sky.close();
                })
                .thenSucceed();
    }

    /** Le recentrage, et le saut qu'un mod fait dans la zone, ne comptent pas comme du chemin. */
    @GameTest(template = "empty", batch = "flightRecentre", timeoutTicks = 800)
    public static void recentringKeepsTheUniversePosition(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 2);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ArmorStand[] standing = new ArmorStand[1];
        ServerPlayer[] pilot = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[2];
        double[] free = new double[1];
        helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, 200d);
                    sky.fly(id, sky.offset(0));
                })
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> pilot[0] = sky.pilot(id, GameType.CREATIVE))
                .thenIdle(10)
                .thenExecute(() -> {
                    Vec3d at = sky.at(id);
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sky.level);
                    stand.setPos(at.x(), at.y() + 2, at.z());
                    sky.level.addFreshEntity(stand);
                    standing[0] = stand;
                })
                .thenWaitUntil(() -> helper.assertTrue(sky.body(id).carried().contains(standing[0]),
                        "nothing stands on the craft: " + standing[0].position() + " over " + sky.at(id)))
                .thenExecute(() -> {
                    mark[0] = sky.space(id);
                    WorldPos now = sky.body(id).location();
                    sky.body(id).moveTo(new WorldPos(now.dimension(), now.position().plus(new Vec3d(300, 0, 0)),
                            now.orientation()), false);
                })
                // Jeté dans des chunks qui ne tournent pas encore, il n'est déplacé qu'une fois ceux-ci chargés.
                .thenWaitUntil(() -> {
                    double from = sky.at(id).minus(sky.origin(id)).length();
                    helper.assertTrue(from < 200, "still " + from + " blocks from the origin of its cell");
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    double moved = sky.space(id).minus(mark[0]).length();
                    helper.assertTrue(moved < 1, "recentring moved the craft " + moved + " m in space");
                    helper.assertTrue(pilot[0].getVehicle() != null, "the pilot got off");
                    helper.assertTrue(pilot[0].position().distanceTo(Sky.vec(sky.at(id))) < 8, "the pilot was left");
                    helper.assertTrue(standing[0].position().distanceTo(Sky.vec(sky.at(id))) < 8,
                            "the one standing on it was left at " + standing[0].position());
                    standing[0].discard();
                    // D'abord sans recentrage (quatre secondes à 200 m/s font une quarantaine de blocs, loin de 4096) :
                    // ce que la physique fait de toute façon.
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO);
                })
                .thenIdle(10)
                .thenExecute(() -> mark[1] = sky.space(id))
                .thenIdle(80)
                .thenExecute(() -> {
                    free[0] = sky.space(id).x() - mark[1].x();
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, 16d);
                    sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO);
                })
                .thenIdle(10)
                .thenExecute(() -> mark[1] = sky.space(id))
                .thenExecuteFor(80, () -> helper.assertTrue(sky.at(id).minus(sky.origin(id)).length() < 30,
                        "never recentred: " + sky.at(id)))
                .thenExecute(() -> {
                    double metres = sky.space(id).x() - mark[1].x();
                    EriniumSpace.LOGGER.info("flight recentre: {} m in 80 ticks across recentrings, {} m without",
                            metres, free[0]);
                    // La même physique, au recentrage près : un recentrage ne fait perdre ni chemin ni vitesse.
                    helper.assertTrue(free[0] > 600, "80 ticks at 200 m/s made only " + free[0] + " m by themselves");
                    helper.assertTrue(Math.abs(metres - free[0]) < free[0] * 0.05, "across recentrings "
                            + metres + " m, " + free[0] + " m without");
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.close();
                })
                .thenSucceed();
    }

    /**
     * Un engin plus rapide par tick que {@code flight.maxStep} fait du chemin, pas un saut : AxionEngine borne sa
     * vitesse bien au-dessus de ce que 64 blocs par tick laissent. Il est aussi recentré.
     */
    @GameTest(template = "empty", batch = "flightFast", timeoutTicks = 800)
    public static void aCraftFasterThanTheMaximumStepStillMakesItsWay(GameTestHelper helper) {
        Sky sky = new Sky(helper, 12);
        CompoundTag alone = new CompoundTag();
        alone.putBoolean("Alone", true);
        UUID id = sky.vessels.request(TestDrone.TYPE).at(Destination.orbit(HOME)).data(alone).create().id();
        sky.track(id);
        Vec3d[] mark = new Vec3d[1];
        // 80 blocs par tick : 16 000 m/s sous une échelle de 10, au-dessus des 64 de maxStep.
        Vec3d fast = new Vec3d(16_000, 0, 0);
        helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, 300d);
                    sky.fly(id, sky.offset(0));
                })
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> {
                    sky.runway(id, 1200);
                    sky.drone(id).velocity = fast;
                })
                .thenIdle(2)
                .thenExecute(() -> mark[0] = sky.space(id))
                .thenExecuteFor(14, () -> sky.drone(id).step())
                .thenIdle(2)
                .thenExecute(() -> {
                    double made = sky.space(id).x() - mark[0].x();
                    EriniumSpace.LOGGER.info("flight fast: {} m in 14 steps of 800 m, {} blocks from its cell origin",
                            made, sky.at(id).minus(sky.origin(id)).length());
                    helper.assertTrue(Math.abs(made - 14 * 800) < 14 * 800 * 0.1, "14 steps of 800 m made " + made);
                    helper.assertTrue(Math.abs(sky.state(id).velocity().x() - 16_000) < 1, "velocity not followed: "
                            + sky.state(id).velocity());
                })
                // Recentré, puis assez calme pour l'être de nouveau : il ne dérive pas sans fin.
                .thenExecuteFor(20, () -> sky.drone(id).step())
                .thenIdle(8)
                .thenExecute(() -> {
                    helper.assertTrue(sky.at(id).minus(sky.origin(id)).length() < 1100,
                            "never recentred: " + sky.at(id));
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.close();
                })
                .thenSucceed();
    }

    /**
     * Rien n'est forcé : les chunks où un engin vole sont ceux que le moteur tient et demande d'avance, pas ceux d'un
     * essai. Un engin qui va vite y entre sans les voir manquer.
     */
    @GameTest(template = "empty", batch = "flightUnforced", timeoutTicks = 900)
    public static void aCraftFliesInChunksNobodyForced(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 13);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ServerPlayer[] pilot = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[1];
        java.util.Set<Long> forcedBefore = new java.util.HashSet<>();
        Held flight = new Held();
        helper.startSequence()
                .thenExecute(() -> sky.vessels.fly(id, Ref.body(HOME), sky.offset(0)))
                .thenWaitUntil(() -> {
                    PilotableBody body = sky.vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                            .map(PilotableBody.class::cast).orElse(null);
                    helper.assertTrue(body != null && !body.seats().isEmpty(), "no craft yet");
                    helper.assertTrue(sky.level.isPositionEntityTicking(Sky.block(sky.at(id))),
                            "its chunk does not tick yet");
                })
                .thenExecute(() -> {
                    pilot[0] = sky.pilot(id, GameType.CREATIVE);
                    // D'autres essais de cette zone peuvent avoir laissé des chunks forcés : ceux-là ne comptent pas.
                    forcedBefore.addAll(sky.level.getForcedChunks());
                    helper.assertTrue(!forcedBefore.contains(ChunkPos.asLong(Sky.block(sky.at(id)))),
                            "its chunk is forced by another test");
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    mark[0] = sky.space(id);
                    sky.body(id).setMotion(new Vec3d(600, 0, 0), Vec3d.ZERO);
                    flight.since = System.nanoTime();
                    flight.firstTick = sky.level.getServer().getTickCount();
                })
                // AxionEngine arrête un engin devant un chunk qui n'est pas prêt et lui rend sa vitesse quand il
                // l'est. Un chunk met du temps réel à arriver et le serveur d'essais enchaîne ses ticks sans pause, ce
                // qui provoque justement la tenue : en vol les ticks s'enchaînent, à l'arrêt chacun dure un tick réel.
                // Figé pour de bon, l'engin ne fait que quelques dizaines de mètres et l'essai tombe à sa limite
                // (900 ticks, plus de 40 s réelles à l'arrêt).
                .thenWaitUntil(() -> {
                    double made = sky.space(id).x() - mark[0].x();
                    double speed = sky.body(id).velocity().length();
                    flight.saw(made, speed);
                    if (speed < 1) {
                        Chunks.pace(sky.level);
                    }
                    helper.assertTrue(made > 500 && speed > 150,
                            "made " + made + " m at " + speed + " m/s, " + flight + ": " + sky.seen(id));
                })
                .thenExecute(() -> {
                    double made = sky.space(id).x() - mark[0].x();
                    EriniumSpace.LOGGER.info("flight unforced: {} m, speed {}, {} ticks and {} ms after 600 m/s, {}",
                            made, sky.body(id).velocity().length(),
                            sky.level.getServer().getTickCount() - flight.firstTick,
                            (System.nanoTime() - flight.since) / 1_000_000, flight);
                    helper.assertTrue(sky.level.isPositionEntityTicking(Sky.block(sky.at(id))),
                            "it flew out of the ticking chunks: " + sky.seen(id));
                    helper.assertTrue(forcedBefore.equals(sky.level.getForcedChunks()), "chunks were forced");
                    helper.assertTrue(!sky.level.getForcedChunks().contains(ChunkPos.asLong(Sky.block(sky.at(id)))),
                            "the chunk it is in is forced");
                    helper.assertTrue(pilot[0].getVehicle() != null, "the pilot got off");
                    sky.close();
                })
                .thenSucceed();
    }

    /** Les arrêts d'un vol parti, devant des chunks pas prêts : combien, combien de temps réel, à quelle reprise. */
    private static final class Held {
        private long since;
        private int firstTick;
        private long stopped;
        private int holds;
        private long longest;
        private double resumed = Double.NaN;
        private double fastest;

        void saw(double made, double speed) {
            if (speed < 1 && made > 1 && stopped == 0) {
                stopped = System.nanoTime();
                holds++;
            } else if (speed >= 1 && stopped != 0) {
                longest = Math.max(longest, System.nanoTime() - stopped);
                stopped = 0;
                resumed = speed;
            }
            fastest = Math.max(fastest, speed);
        }

        @Override
        public String toString() {
            return "held " + holds + " time(s), longest " + longest / 1_000_000 + " ms"
                    + (Double.isNaN(resumed) ? "" : ", last resumed at " + Math.round(resumed) + " m/s")
                    + (stopped == 0 ? "" : ", still held after " + (System.nanoTime() - stopped) / 1_000_000 + " ms")
                    + ", top speed " + Math.round(fastest) + " m/s";
        }
    }

    /** Un engin qui plonge longtemps est remonté bien avant le vide de la dimension. */
    @GameTest(template = "empty", batch = "flightDive", timeoutTicks = 800)
    public static void aCraftDivingForALongTimeTakesNoVoidDamage(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 3);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ServerPlayer[] pilot = new ServerPlayer[1];
        double[] y = new double[1];
        helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.RECENTER_HEIGHT, 16d);
                    sky.fly(id, sky.offset(0));
                })
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> pilot[0] = sky.pilot(id, GameType.SURVIVAL))
                .thenIdle(10)
                .thenExecute(() -> {
                    y[0] = sky.space(id).y();
                    sky.body(id).setMotion(new Vec3d(0, -200, 0), Vec3d.ZERO);
                })
                // Il est remonté dès qu'il passe 16 blocs sous la hauteur de sa case : il n'en descend jamais de beaucoup
                // plus. Sa vitesse par bloc dépend de l'échelle que lui donne AxionEngine, et un recentrage attend
                // quelques ticks.
                .thenExecuteFor(200, () -> helper.assertTrue(sky.at(id).y() > 128 - 48,
                        "the craft keeps diving: " + sky.at(id)))
                .thenExecute(() -> {
                    double fallen = y[0] - sky.space(id).y();
                    EriniumSpace.LOGGER.info("flight dive: {} m down, craft at y {}", fallen, sky.at(id).y());
                    helper.assertTrue(fallen > 1300 && fallen < 2100, "200 ticks at 200 m/s went down " + fallen);
                    helper.assertTrue(pilot[0].getHealth() == pilot[0].getMaxHealth(), "the pilot was hurt");
                    helper.assertTrue(pilot[0].getVehicle() != null && pilot[0].level() == sky.level,
                            "the pilot got off");
                    Settings.release(SpaceConfig.RECENTER_HEIGHT);
                    sky.close();
                })
                .thenSucceed();
    }

    /**
     * Avec les réglages par défaut, un engin s'éloigne de 1400 blocs de l'origine de sa case en haut, en bas ou de côté
     * sans être déplacé ; au-delà de 1500, il y est ramené, et seule la direction qui dépasse bouge quand c'est la
     * hauteur. Sa place dans l'espace ne change jamais. Avec un corps de mod : avec ou sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "flightMargin", timeoutTicks = 1200)
    public static void aCraftDriftsAsFarUpOrDownAsSidewaysBeforeBeingBroughtBack(GameTestHelper helper) {
        Sky sky = new Sky(helper, 14);
        UUID id = sky.craft(TestDrone.TYPE);
        Vec3d[] mark = new Vec3d[1];
        var sequence = helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> sky.near(id, GameType.CREATIVE, 10))
                .thenIdle(10)
                .thenExecute(() -> mark[0] = sky.space(id));
        for (Vec3d within : List.of(new Vec3d(0, 1400, 0), new Vec3d(0, -1400, 0), new Vec3d(1400, 0, 0))) {
            sequence = sequence
                    .thenExecute(() -> sky.putDrone(id, within))
                    .thenIdle(30)
                    .thenExecute(() -> helper.assertTrue(sky.fromOrigin(id).minus(within).length() < 1e-6,
                            "moved although within 1500 blocks: " + within + " became " + sky.fromOrigin(id)));
        }
        Vec3d[][] beyond = {
                {new Vec3d(1600, 0, 0), Vec3d.ZERO},
                {new Vec3d(700, -1600, 300), new Vec3d(700, 0, 300)},
                {new Vec3d(700, 1600, 300), new Vec3d(700, 0, 300)}};
        for (Vec3d[] step : beyond) {
            sequence = sequence
                    .thenExecute(() -> sky.putDrone(id, step[0]))
                    .thenWaitUntil(() -> helper.assertTrue(sky.fromOrigin(id).minus(step[1]).length() < 1e-6,
                            "from " + step[0] + " expected " + step[1] + ", got " + sky.fromOrigin(id)));
        }
        sequence.thenIdle(3)
                .thenExecute(() -> {
                    double moved = sky.space(id).minus(mark[0]).length();
                    helper.assertTrue(moved < 1, "recentring moved the craft " + moved + " m in space");
                    sky.close();
                })
                .thenSucceed();
    }

    /** Très haut comme très bas, le pilote reste assis et ce qui est debout dessus le reste, recentrage compris. */
    @GameTest(template = "empty", batch = "flightFarCrew", timeoutTicks = 1200)
    public static void theCrewStaysAboardFarAboveAndFarBelow(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 15);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ArmorStand[] standing = new ArmorStand[1];
        ServerPlayer[] pilot = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[1];
        var sequence = helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> pilot[0] = sky.pilot(id, GameType.SURVIVAL))
                .thenIdle(10)
                .thenExecute(() -> {
                    Vec3d at = sky.at(id);
                    ArmorStand stand = EntityType.ARMOR_STAND.create(sky.level);
                    stand.setPos(at.x(), at.y() + 2, at.z());
                    sky.level.addFreshEntity(stand);
                    standing[0] = stand;
                })
                .thenWaitUntil(() -> helper.assertTrue(sky.body(id).carried().contains(standing[0]),
                        "nothing stands on the craft: " + standing[0].position() + " over " + sky.at(id)))
                .thenExecute(() -> mark[0] = sky.space(id));
        Runnable aboard = () -> {
            helper.assertTrue(pilot[0].getVehicle() != null, "the pilot got off at " + sky.at(id));
            helper.assertTrue(pilot[0].getHealth() == pilot[0].getMaxHealth(), "the pilot was hurt at " + sky.at(id));
            helper.assertTrue(standing[0].position().distanceTo(Sky.vec(sky.at(id))) < 8,
                    "the one standing on it was left at " + standing[0].position() + ", craft at " + sky.at(id));
        };
        for (double height : new double[] {1400, -1400}) {
            sequence = sequence
                    .thenExecute(() -> sky.moveBody(id, new Vec3d(0, height, 0)))
                    .thenIdle(30)
                    .thenExecute(() -> {
                        helper.assertTrue(Math.abs(sky.fromOrigin(id).y() - height) < 2,
                                "not left at " + height + ": " + sky.fromOrigin(id));
                        aboard.run();
                    });
        }
        sequence.thenExecute(() -> sky.moveBody(id, new Vec3d(0, -1600, 0)))
                .thenWaitUntil(() -> helper.assertTrue(Math.abs(sky.fromOrigin(id).y()) < 2,
                        "not brought back: " + sky.fromOrigin(id)))
                .thenIdle(20)
                .thenExecute(() -> {
                    aboard.run();
                    double moved = sky.space(id).minus(mark[0]).length();
                    helper.assertTrue(moved < 1, "recentring moved the craft " + moved + " m in space");
                    standing[0].discard();
                    sky.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "flightJoin", timeoutTicks = 800)
    public static void twoCraftShareACellWhenCloseAndSplitWhenTheyLeave(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 4);
        UUID first = sky.craft(TestDeclarations.CRAFT);
        UUID second = sky.craft(TestDeclarations.CRAFT);
        helper.startSequence()
                .thenExecute(() -> {
                    sky.fly(first, sky.offset(0));
                    sky.fly(second, sky.offset(20_000));
                })
                .thenWaitUntil(() -> {
                    sky.ready(first);
                    sky.ready(second);
                })
                .thenExecute(() -> {
                    sky.pilot(first, GameType.CREATIVE);
                    sky.pilot(second, GameType.CREATIVE);
                    sky.body(first).setMotion(new Vec3d(20, 0, 0), Vec3d.ZERO);
                    sky.body(second).setMotion(new Vec3d(20, 0, 0), Vec3d.ZERO);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sky.expectApart(first, second, true);
                    sky.fly(second, sky.relative(first, new Vec3d(500, 0, 0)));
                })
                .thenWaitUntil(() -> sky.expectTogether(first, second, 500))
                .thenIdle(5)
                .thenExecute(() -> {
                    // Les deux freinent de la même façon : celui qui a rejoint garde sa vitesse, quel que soit le temps pris.
                    double kept = sky.body(second).velocity().x();
                    double other = sky.body(first).velocity().x();
                    helper.assertTrue(other < 1 || kept > 0.5 * other, "lost its motion joining: " + kept + " m/s for "
                            + other + " m/s of the other");
                    sky.fly(second, sky.relative(first, new Vec3d(1300, 0, 0)));
                })
                // Entre les deux distances, ils restent ensemble.
                .thenWaitUntil(() -> sky.expectTogether(first, second, 1300))
                .thenIdle(5)
                .thenExecute(() -> {
                    sky.fly(second, sky.relative(first, new Vec3d(3000, 0, 0)));
                })
                .thenWaitUntil(() -> sky.expectApart(first, second, true))
                .thenExecute(() -> {
                    sky.close();
                })
                .thenSucceed();
    }

    /** Sans personne à bord ni près de lui, un engin attend ; il repart avec sa vitesse au retour de quelqu'un. */
    @GameTest(template = "empty", batch = "flightUnmanned", timeoutTicks = 800)
    public static void anUnmannedCraftWaits(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 5);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ServerPlayer[] player = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[2];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                // Derrière lui : devant, l'engin le percuterait.
                .thenExecute(() -> player[0] = sky.near(id, GameType.CREATIVE, -10))
                .thenIdle(5)
                .thenExecute(() -> sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO))
                .thenIdle(10)
                .thenExecute(() -> sky.away(player[0]))
                .thenIdle(10)
                .thenExecute(() -> {
                    mark[0] = sky.at(id);
                    mark[1] = sky.space(id);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(sky.at(id).minus(mark[0]).length() < 0.1, "it moved with nobody: " + sky.at(id));
                    helper.assertTrue(sky.space(id).minus(mark[1]).length() < 1, "it drifted in space");
                    double kept = sky.state(id).velocity().x();
                    helper.assertTrue(kept > 150, "its velocity was forgotten: " + kept);
                    sky.back(player[0], id, -10);
                })
                // Il repart quand ses chunks tournent de nouveau, ce que le serveur d'essais ne fait pas en un nombre de ticks.
                .thenWaitUntil(() -> {
                    helper.assertTrue(sky.body(id).velocity().x() > 150, "it did not get its velocity back: "
                            + sky.body(id).velocity());
                    helper.assertTrue(sky.space(id).x() - mark[1].x() > 50, "it did not fly again: "
                            + (sky.space(id).x() - mark[1].x()) + " m, " + sky.seen(id));
                })
                .thenExecute(sky::close)
                .thenSucceed();
    }

    /** L'équipage qui se déconnecte en vol retrouve son engin où il l'a laissé, et son siège. */
    @GameTest(template = "empty", batch = "flightRelog", timeoutTicks = 800)
    public static void aDisconnectedCrewFindsItsCraftWaiting(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 6);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ServerPlayer[] pilot = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> pilot[0] = sky.pilot(id, GameType.SURVIVAL))
                .thenIdle(5)
                .thenExecute(() -> sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO))
                .thenIdle(10)
                .thenExecute(() -> pilot[0].server.getPlayerList().remove(pilot[0]))
                .thenIdle(5)
                .thenExecute(() -> mark[0] = sky.space(id))
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(sky.space(id).minus(mark[0]).length() < 1, "it flew on without its crew");
                    pilot[0] = sky.rejoin(pilot[0].getUUID());
                })
                .thenWaitUntil(() -> helper.assertTrue(pilot[0].getVehicle() != null, "not seated again"))
                // L'engin repart quand ses chunks tournent de nouveau, sans qu'on puisse dire en combien de ticks.
                .thenWaitUntil(() -> helper.assertTrue(sky.body(id).velocity().x() > 150,
                        "velocity " + sky.body(id).velocity() + ", " + sky.seen(id)))
                .thenExecute(() -> {
                    helper.assertTrue(pilot[0].level() == sky.level, "sent away: " + pilot[0].level().dimension());
                    helper.assertTrue(sky.vessels.vesselOf(pilot[0].getUUID()).isPresent(), "out of the crew");
                    sky.close();
                })
                .thenSucceed();
    }

    /** Resté dans la zone sans siège : rassis s'il est de l'équipage, renvoyé sinon, laissé si un mod le dit. */
    @GameTest(template = "empty", batch = "flightStray", timeoutTicks = 800)
    public static void aStrayPlayerIsBroughtBack(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 7);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        ServerPlayer[] players = new ServerPlayer[3];
        int[] asked = new int[1];
        Consumer<FlightStrayEvent> keep = event -> {
            if (event.player() == players[2]) {
                asked[0]++;
                event.setCanceled(true);
            }
        };
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> {
                    sky.near(id, GameType.CREATIVE, 10);
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, FlightStrayEvent.class, keep);
                    players[0] = TestPlayers.connected(helper);
                    players[0].setGameMode(GameType.SURVIVAL);
                    helper.assertTrue(sky.vessels.board(id, players[0], CrewMember.PILOT), "not aboard");
                    sky.into(players[0], sky.at(id).plus(new Vec3d(30, 0, 0)));
                    players[1] = sky.near(id, GameType.SURVIVAL, -30);
                    players[2] = sky.near(id, GameType.SURVIVAL, -40);
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    helper.assertTrue(players[0].level() == sky.level && players[0].getVehicle() != null,
                            "the crew member was not put back aboard: " + players[0].position());
                    helper.assertTrue(players[1].level() != sky.level, "the stranger stayed in the zone");
                    helper.assertTrue(players[2].level() == sky.level, "a cancelled recall moved the player");
                    helper.assertTrue(asked[0] >= 2, "asked " + asked[0] + " times in five seconds");
                    MinecraftForge.EVENT_BUS.unregister(keep);
                    sky.close();
                })
                .thenSucceed();
    }

    /** Reparti de zéro, le moteur retrouve la zone et l'état, sans compter de chemin ni perdre la vitesse. */
    @GameTest(template = "empty", batch = "flightRestart", timeoutTicks = 800)
    public static void aSecondStartFindsTheSameZoneAndState(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 8);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        VesselState.Flying[] before = new VesselState.Flying[1];
        Vec3d[] mark = new Vec3d[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> sky.pilot(id, GameType.CREATIVE))
                // Le serveur d'essai enchaîne les ticks : les chunks du trajet sont chargés avant le départ.
                .thenExecute(() -> sky.runway(id, 300))
                .thenWaitUntil(() -> sky.ready(id))
                .thenExecute(() -> sky.body(id).setMotion(new Vec3d(200, 0, 0), Vec3d.ZERO))
                .thenIdle(10)
                .thenExecute(() -> {
                    before[0] = sky.state(id);
                    mark[0] = sky.space(id);
                    SpaceServer.get().restartFlights();
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    VesselState.Flying after = sky.state(id);
                    helper.assertTrue(after.around().equals(before[0].around()), "around " + after.around());
                    double made = sky.space(id).x() - mark[0].x();
                    helper.assertTrue(made > 50 && made < 110, "ten ticks at 200 m/s after a restart made " + made);
                    helper.assertTrue(sky.body(id).velocity().x() > 150, "velocity " + sky.body(id).velocity());
                    helper.assertTrue(Math.abs(sky.body(id).distanceFactor() - 20) < 0.5, "the zone lost its scale");
                    sky.close();
                })
                .thenSucceed();
    }

    /** Le corps d'un mod passe par la même logique que ceux d'AxionEngine : avec ou sans lui. */
    @GameTest(template = "empty", batch = "flightModBody", timeoutTicks = 800)
    public static void aModBodyFliesLikeOurs(GameTestHelper helper) {
        Sky sky = new Sky(helper, 9);
        UUID id = sky.craft(TestDrone.TYPE);
        UUID other = sky.craft(TestDrone.TYPE);
        ServerPlayer[] player = new ServerPlayer[1];
        Vec3d[] mark = new Vec3d[2];
        helper.startSequence()
                .thenExecute(() -> {
                    sky.fly(id, sky.offset(0));
                    sky.fly(other, sky.offset(20_000));
                })
                .thenWaitUntil(() -> {
                    sky.force(id);
                    sky.force(other);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent() && sky.vessels.bodyOf(other).isPresent(),
                            "no drone yet");
                })
                .thenExecute(() -> player[0] = sky.near(id, GameType.CREATIVE, 10))
                .thenIdle(5)
                .thenExecute(() -> {
                    sky.drone(id).velocity = new Vec3d(100, 0, 0);
                    mark[0] = sky.space(id);
                })
                .thenExecuteFor(40, () -> sky.drone(id).step())
                .thenExecute(() -> {
                    double made = sky.space(id).x() - mark[0].x();
                    helper.assertTrue(Math.abs(made - 200) < 15, "40 steps at 100 m/s made " + made + " m");
                    helper.assertTrue(Math.abs(sky.state(id).velocity().x() - 100) < 1e-6, "velocity not followed");
                    Settings.hold(SpaceConfig.RECENTER_RADIUS, 16d);
                    mark[0] = sky.space(id);
                })
                .thenExecuteFor(60, () -> sky.drone(id).step())
                .thenExecute(() -> {
                    double made = sky.space(id).x() - mark[0].x();
                    helper.assertTrue(Math.abs(made - 300) < 15, "across recentrings 60 steps made " + made + " m");
                    helper.assertTrue(sky.at(id).minus(sky.origin(id)).length() < 25, "not recentred " + sky.at(id));
                    Settings.release(SpaceConfig.RECENTER_RADIUS);
                    sky.away(player[0]);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(!sky.drone(id).holds.isEmpty(), "not held with nobody near");
                    // Un engin à l'arrêt ne sait plus sa vitesse : le moteur la lui rend.
                    sky.drone(id).velocity = Vec3d.ZERO;
                    sky.back(player[0], id, 10);
                })
                .thenIdle(10)
                .thenExecute(() -> {
                    helper.assertTrue(sky.drone(id).holds.isEmpty(), "still held: " + sky.drone(id).holds);
                    helper.assertTrue(Math.abs(sky.drone(id).velocity.x() - 100) < 1e-6,
                            "velocity not given back: " + sky.drone(id).velocity);
                    sky.fly(other, sky.relative(id, new Vec3d(500, 0, 0)));
                })
                // Le moteur attend les chunks de l'arrivée avant d'y déplacer l'engin.
                .thenWaitUntil(() -> {
                    double apart = sky.at(other).x() - sky.at(id).x();
                    helper.assertTrue(Math.abs(apart - 500) < 12, "in the same cell " + apart + " blocks apart");
                })
                .thenExecute(() -> {
                    sky.close();
                })
                .thenSucceed();
    }

    /** Sans AxionEngine, un véhicule en vol n'a pas de corps et garde sa place : rien ne se perd. */
    @GameTest(template = "empty", batch = "flightWithout", timeoutTicks = 200)
    public static void aFlyingVesselKeepsItsPoseWithoutAxion(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        Sky sky = new Sky(helper, 10);
        UUID id = sky.craft(TestDeclarations.CRAFT);
        helper.startSequence()
                .thenExecute(() -> {
                    sky.fly(id, sky.offset(7));
                    sky.force(id);
                })
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(sky.vessels.bodyOf(id).isEmpty(), "a body without AxionEngine");
                    helper.assertTrue(sky.space(id).minus(sky.offset(7)).length() < 1e-6, "moved: " + sky.space(id));
                    sky.close();
                })
                .thenSucceed();
    }

    /** Une valeur au journal, pas un objectif : ce que coûtent dix engins dans une case. */
    @GameTest(template = "empty", batch = "flightCost", timeoutTicks = 1200)
    public static void tenCraftTogether(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Sky sky = new Sky(helper, 11);
        List<UUID> crafts = new ArrayList<>();
        ServerPlayer[] player = new ServerPlayer[1];
        float[] before = new float[1];
        helper.startSequence()
                .thenIdle(100)
                .thenExecute(() -> {
                    before[0] = sky.server.getAverageTickTime();
                    for (int i = 0; i < 10; i++) {
                        UUID id = sky.craft(TestDeclarations.CRAFT);
                        crafts.add(id);
                        sky.fly(id, sky.offset(i * 60));
                    }
                })
                .thenWaitUntil(() -> {
                    crafts.forEach(sky::force);
                    crafts.forEach(sky::ready);
                })
                .thenExecute(() -> {
                    player[0] = sky.near(crafts.get(0), GameType.CREATIVE, 10);
                    crafts.forEach(id -> sky.body(id).setMotion(new Vec3d(0, 0, 50), Vec3d.ZERO));
                })
                .thenIdle(120)
                .thenExecute(() -> {
                    long cells = crafts.stream().map(id -> sky.origin(id)).distinct().count();
                    EriniumSpace.LOGGER.info("flight cost: ten craft in {} cell(s), server tick {} ms (before {} ms), "
                            + "flight service {} ms", cells, sky.server.getAverageTickTime(), before[0],
                            SpaceServer.get().flightTickMillis());
                    helper.assertTrue(cells == 1, "in " + cells + " cells");
                    // Mesuré le 18/12 à 0,56 et 0,63 ms avant d'écrire l'état moins souvent : une marge large pour un
                    // PC qui sert à d'autres, serrée pour une régression qui coûterait un tick entier.
                    helper.assertTrue(SpaceServer.get().flightTickMillis() < 5, "the flight service takes "
                            + SpaceServer.get().flightTickMillis() + " ms a tick for ten craft");
                    sky.close();
                })
                .thenSucceed();
    }

    /** Ce qu'un essai pose dans la zone, et comment il le lit. */
    static final class Sky {
        private final GameTestHelper helper;
        final MinecraftServer server;
        final ServerLevel level;
        final SpaceService space;
        final VesselService vessels;
        /** L'altitude au-dessus de Terra où cet essai vole. */
        private final double altitude;
        private final List<UUID> ids = new ArrayList<>();
        private final List<ServerPlayer> players = new ArrayList<>();
        private final List<ChunkPos> forced = new ArrayList<>();
        private final Chunks.Await wait;

        Sky(GameTestHelper helper, int slot) {
            this.helper = helper;
            this.wait = new Chunks.Await(helper);
            this.server = helper.getLevel().getServer();
            this.level = server.getLevel(ZONE);
            helper.assertTrue(level != null, "no test_zone dimension");
            this.space = SpaceApi.require(server);
            this.vessels = space.vessels();
            this.altitude = 20_000 + slot * 4000;
            // Un essai tombé ne laisse pas non plus ses réglages au suivant.
            Settings.reset();
            clear();
        }

        /** Un essai tombé ne laisse rien au suivant : ni véhicule en vol, ni joueur, ni entité dans la zone. */
        private void clear() {
            vessels.all().stream().filter(vessel -> vessel.state() instanceof VesselState.Flying)
                    .map(Vessel::id).toList().forEach(vessels::remove);
            TestDrone.CRAFTS.clear();
            List.copyOf(level.players()).forEach(player -> {
                player.stopRiding();
                server.getPlayerList().remove(player);
            });
            List<Entity> left = new ArrayList<>();
            level.getAllEntities().forEach(left::add);
            left.forEach(Entity::discard);
            // Ni les chunks qu'un essai tombé a laissés forcés.
            new ArrayList<>(level.getForcedChunks()).forEach(chunk -> level.setChunkForced(
                    ChunkPos.getX(chunk), ChunkPos.getZ(chunk), false));
        }

        /** Un véhicule créé par l'essai, retiré à sa fin. */
        void track(UUID id) {
            ids.add(id);
        }

        UUID craft(Id type) {
            UUID id = vessels.request(type).at(Destination.orbit(HOME)).create().id();
            ids.add(id);
            return id;
        }

        Vec3d offset(double east) {
            return new Vec3d(east, altitude, 0);
        }

        void fly(UUID id, Vec3d offset) {
            vessels.fly(id, Ref.body(HOME), offset);
            force(id);
        }

        VesselState.Flying state(UUID id) {
            VesselState state = vessels.get(id).orElseThrow().state();
            helper.assertTrue(state instanceof VesselState.Flying, "not flying: " + state);
            return (VesselState.Flying) state;
        }

        /** Sa place en mètres depuis le centre de Terra. */
        Vec3d space(UUID id) {
            return space.poseOf(Ref.vessel(id))
                    .orElseThrow(() -> new GameTestAssertException("no pose for " + id)).position()
                    .relativeTo(space.poseOf(Ref.body(HOME)).orElseThrow().position());
        }

        /** La place à donner à {@link #fly} pour être à {@code aside} mètres de ce véhicule. */
        Vec3d relative(UUID id, Vec3d aside) {
            return space(id).plus(aside);
        }

        void force(UUID id) {
            BlockPos at = block(state(id).at().position());
            ChunkPos middle = new ChunkPos(at);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(middle.x + x, middle.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        /** Force les chunks devant ce véhicule, vers l'est, sur autant de blocs. */
        void runway(UUID id, int blocks) {
            ChunkPos from = new ChunkPos(block(state(id).at().position()));
            for (int x = 0; x <= blocks >> 4; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(from.x + x, from.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        private static BlockPos block(Vec3d at) {
            return BlockPos.containing(at.x(), at.y(), at.z());
        }

        static Vec3 vec(Vec3d v) {
            return new Vec3(v.x(), v.y(), v.z());
        }

        PilotableBody body(UUID id) {
            return (PilotableBody) vessels.bodyOf(id)
                    .orElseThrow(() -> new GameTestAssertException("no body for " + id));
        }

        TestDrone drone(UUID id) {
            return TestDrone.CRAFTS.get(id);
        }

        /** Relâche les chunks forcés jusqu'ici : {@link #force} et {@link #ready} reforcent ceux d'après. */
        void unforce() {
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
        }

        /** Le corps est là, avec ses sièges. */
        void ready(UUID id) {
            force(id);
            PilotableBody body = vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                    .map(PilotableBody.class::cast).orElse(null);
            helper.assertTrue(body != null && !body.seats().isEmpty(), "no craft yet: " + body);
            // Le serveur d'essai ne s'endort pas entre deux ticks : les chunks arrivent bien après leur demande, on les
            // attend en temps réel.
            wait.until(level, forced.stream().map(chunk -> chunk.getWorldPosition().above(128)).toList());
        }

        Vec3d at(UUID id) {
            return body(id).location().position();
        }

        /** L'origine de la case où est ce véhicule. */
        Vec3d origin(UUID id) {
            Vec3d at = state(id).at().position();
            return new Vec3d(Math.round(at.x() / 16384) * 16384.0, 128, Math.round(at.z() / 16384) * 16384.0);
        }

        /** Sa place en blocs depuis l'origine de sa case. */
        Vec3d fromOrigin(UUID id) {
            return state(id).at().position().minus(origin(id));
        }

        /** Pose un drone à cette place depuis l'origine de sa case, et tient ses chunks. */
        void putDrone(UUID id, Vec3d fromOrigin) {
            WorldPos now = drone(id).location();
            drone(id).location = new WorldPos(now.dimension(), origin(id).plus(fromOrigin), now.orientation());
            ChunkPos chunk = new ChunkPos(block(drone(id).location().position()));
            if (level.setChunkForced(chunk.x, chunk.z, true)) {
                forced.add(chunk);
            }
        }

        /** Déplace un engin à cette place depuis l'origine de sa case, comme un mod : ce n'est pas du chemin. */
        void moveBody(UUID id, Vec3d fromOrigin) {
            WorldPos now = body(id).location();
            body(id).moveTo(new WorldPos(now.dimension(), origin(id).plus(fromOrigin), now.orientation()), false);
        }

        void into(ServerPlayer player, Vec3d at) {
            player.teleportTo(level, at.x(), at.y(), at.z(), 0, 0);
        }

        /** Un joueur à {@code aside} blocs à l'est de l'engin, qui le tient éveillé s'il est en créatif. */
        ServerPlayer near(UUID id, GameType mode, double aside) {
            ServerPlayer player = TestPlayers.connected(helper);
            players.add(player);
            player.setGameMode(mode);
            into(player, state(id).at().position().plus(new Vec3d(aside, 0, 0)));
            return player;
        }

        /** Un joueur assis aux commandes d'un véhicule qui lui est donné. */
        ServerPlayer pilot(UUID id, GameType mode) {
            vessels.get(id).orElseThrow();
            ServerPlayer player = near(id, mode, 2);
            vessels.transfer(id, Owner.player(player.getUUID()));
            helper.assertTrue(body(id).sit(DRIVER, player), "the pilot is not seated");
            return player;
        }

        ServerPlayer rejoin(UUID player) {
            ServerPlayer back = TestPlayers.connected(helper, player);
            players.add(back);
            return back;
        }

        void away(ServerPlayer player) {
            BlockPos spawn = server.overworld().getSharedSpawnPos();
            player.teleportTo(server.overworld(), spawn.getX(), 200, spawn.getZ(), 0, 0);
        }

        void back(ServerPlayer player, UUID id, double aside) {
            into(player, state(id).at().position().plus(new Vec3d(aside, 0, 0)));
        }

        void expectTogether(UUID first, UUID second, double apart) {
            Vec3d blocks = at(second).minus(at(first));
            Vec3d metres = space(second).minus(space(first));
            helper.assertTrue(origin(first).equals(origin(second)), "not in the same cell: " + at(second));
            // Les deux engins freinent à leur façon et l'un peut attendre ses chunks quelques ticks : au plus 40 m d'écart.
            helper.assertTrue(Math.abs(blocks.length() - apart) < 40 && blocks.minus(metres).length() < 2,
                    blocks + " blocks apart for " + metres + " m; " + seen(first) + "; " + seen(second));
            double one = body(first).distanceFactor();
            double other = body(second).distanceFactor();
            helper.assertTrue(one < 1.5 && other < 1.5, "scales " + one + " and " + other);
        }

        /** Ce qu'il faut pour comprendre un engin qui n'est pas où on l'attend. */
        String seen(UUID id) {
            return "craft at " + at(id) + " speed " + body(id).velocity().length() + " scale "
                    + body(id).distanceFactor() + " ticking " + level.isPositionEntityTicking(block(at(id)))
                    + " state speed " + state(id).velocity().length();
        }

        void expectApart(UUID first, UUID second, boolean scaled) {
            helper.assertTrue(!origin(first).equals(origin(second)), "still in the same cell: " + at(second));
            if (scaled) {
                double one = body(first).distanceFactor();
                double other = body(second).distanceFactor();
                helper.assertTrue(one > 19 && other > 19, "scales " + one + " and " + other);
            }
        }

        void close() {
            ids.forEach(id -> {
                if (vessels.get(id).isPresent()) {
                    vessels.remove(id);
                }
                TestDrone.CRAFTS.remove(id);
            });
            players.forEach(player -> {
                if (server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    player.stopRiding();
                    server.getPlayerList().remove(player);
                }
            });
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
            Fleets.zoneEmptied();
        }
    }
}
