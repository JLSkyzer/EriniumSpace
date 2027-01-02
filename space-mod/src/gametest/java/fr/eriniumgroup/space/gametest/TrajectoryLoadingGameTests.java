package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.config.TrajectoryLoading;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.List;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** La course des engins en vol, que le moteur fait charger devant eux ({@code flight.trajectoryLoading}). */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class TrajectoryLoadingGameTests {
    private static final int LASTS = 20;

    private TrajectoryLoadingGameTests() {
    }

    /**
     * Le réglage dit pour qui la course est demandée, une règle d'un mod a le dernier mot, et la demande est renouvelée
     * tant qu'elle sert, retirée dès qu'elle ne sert plus. Avec un corps de mod : avec ou sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "trajectoryAsked", timeoutTicks = 1200)
    public static void thePathIsAskedForTheCraftsTheSettingAndTheRulesSay(GameTestHelper helper) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 16);
        UUID id = sky.craft(TestDrone.TYPE);
        ServerPlayer[] near = new ServerPlayer[1];
        GameTestSequence sequence = helper.startSequence()
                .thenExecute(() -> {
                    Settings.hold(SpaceConfig.TRAJECTORY_TICKS, LASTS);
                    sky.fly(id, sky.offset(0));
                })
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(Settings.settled(), "settings");
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                // Personne près : le moteur l'immobilise, sa course ne sert à rien.
                .thenIdle(5)
                .thenExecute(() -> sky.drone(id).loads.clear())
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(sky.drone(id).loads.isEmpty(), "asked for a held craft: " + sky.drone(id).loads);
                    near[0] = sky.near(id, GameType.CREATIVE, 10);
                })
                .thenIdle(LASTS + 5)
                .thenExecute(() -> {
                    List<Integer> asked = sky.drone(id).loads;
                    // Une demande, puis une tous les demi-termes.
                    helper.assertTrue(asked.size() >= 3 && asked.size() <= 4
                            && asked.stream().allMatch(ticks -> ticks == LASTS), "asked " + asked);
                });
        sequence = expect(sequence, sky, id, "a craft that loads its own path", () -> sky.drone(id).loadsItself = true, 0);
        sequence = expect(sequence, sky, id, "ALL", () ->
                Settings.hold(SpaceConfig.TRAJECTORY_LOADING, TrajectoryLoading.ALL), LASTS);
        sequence = expect(sequence, sky, id, "a rule that refuses", () -> TestDeclarations.LOADED.put(id, false), 0);
        sequence = expect(sequence, sky, id, "a rule that asks although OFF", () -> {
            Settings.hold(SpaceConfig.TRAJECTORY_LOADING, TrajectoryLoading.OFF);
            TestDeclarations.LOADED.put(id, true);
        }, LASTS);
        sequence = expect(sequence, sky, id, "OFF", () -> TestDeclarations.LOADED.remove(id), 0);
        sequence = expect(sequence, sky, id, "UNDRIVEN again", () -> {
            sky.drone(id).loadsItself = false;
            Settings.release(SpaceConfig.TRAJECTORY_LOADING);
        }, LASTS);
        sequence = expect(sequence, sky, id, "a craft held again", () -> sky.away(near[0]), 0);
        sequence = expect(sequence, sky, id, "a craft let go", () -> sky.back(near[0], id, 10), LASTS);
        TestDrone[] gone = new TestDrone[1];
        sequence.thenExecute(() -> {
                    gone[0] = sky.drone(id);
                    gone[0].loads.clear();
                    sky.vessels.remove(id);
                })
                .thenIdle(3)
                .thenExecute(() -> {
                    helper.assertTrue(gone[0].loads.equals(List.of(0)), "a removed craft: " + gone[0].loads);
                    Settings.reset();
                    sky.close();
                })
                .thenSucceed();
    }

    /**
     * AxionEngine n'avance un engin que si le chunk où sa vitesse le mènerait en 0,1 s, à l'échelle du monde de vol, est
     * prêt : ce chunk-là aussi est demandé d'avance, et rien au-delà. Avec un corps de mod : avec ou sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "trajectoryAhead", timeoutTicks = 1200)
    public static void theChunksJudgedAheadOfAFastCraftAreAskedInAdvance(GameTestHelper helper) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 18);
        UUID id = sky.craft(TestDrone.TYPE);
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> {
                    sky.near(id, GameType.CREATIVE, 10);
                    // 10 m par bloc : 200 blocs en 2 s, et 10 que la garde regarde devant.
                    sky.drone(id).velocity = new Vec3d(0, 0, 1000);
                })
                .thenWaitUntil(() -> {
                    Vec3d at = sky.at(id);
                    helper.assertTrue(sky.level.isPositionEntityTicking(
                            BlockPos.containing(at.x(), at.y(), at.z() + 205)), "205 blocks ahead is not ready");
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    Vec3d at = sky.at(id);
                    helper.assertTrue(!sky.level.isPositionEntityTicking(
                            BlockPos.containing(at.x(), at.y(), at.z() + 295)), "295 blocks ahead was asked for too");
                })
                .thenExecute(sky::close)
                .thenSucceed();
    }

    /**
     * Tenu devant un chunk pas prêt, un engin dit une vitesse presque nulle : sa course reste demandée, sans quoi le chunk
     * qu'il attend ne viendrait jamais. Resté à l'arrêt une fois sa course prête, il s'est vraiment arrêté : ses chunks
     * sont rendus. Avec un corps de mod.
     */
    @GameTest(template = "empty", batch = "trajectoryHeld", timeoutTicks = 1200)
    public static void aCraftHeldBeforeAChunkKeepsAskingForIt(GameTestHelper helper) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 20);
        UUID id = sky.craft(TestDrone.TYPE);
        BlockPos[] awaited = new BlockPos[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> sky.near(id, GameType.CREATIVE, 10))
                .thenWaitUntil(() -> helper.assertTrue(Chunks.ready(sky.level, BlockPos.containing(sky.at(id).x(), 128,
                        sky.at(id).z())), "its own chunk is not ready"))
                .thenIdle(5)
                .thenExecute(() -> {
                    // Au bout des 512 blocs demandés au plus : bien trop loin pour être prêt avant que le billet expire.
                    awaited[0] = BlockPos.containing(sky.at(id).x(), 128, sky.at(id).z() + 500);
                    sky.drone(id).velocity = new Vec3d(0, 0, 10_000);
                })
                .thenWaitUntil(() -> helper.assertTrue(sky.state(id).velocity().z() > 9999, "its speed is not read"))
                // Ce que lit un engin tenu par AxionEngine : la poussée d'un tick, rien de sa course.
                .thenExecute(() -> sky.drone(id).velocity = new Vec3d(0, -0.2, 0))
                // À vingt ticks par seconde : 600 blocs de chunks se chargent en temps réel, le délai se compte en ticks.
                .thenWaitUntil(() -> {
                    if (!Chunks.ready(sky.level, awaited[0])) {
                        Chunks.pace(sky.level);
                        helper.fail("the chunk it waits for is not coming: " + Chunks.describe(sky.level, awaited[0]));
                    }
                })
                .thenWaitUntil(() -> {
                    if (sky.level.isPositionEntityTicking(awaited[0])) {
                        Chunks.pace(sky.level);
                        helper.fail("still asked for although it stays there; not ready on its way: " + late(sky, id));
                    }
                })
                .thenExecute(sky::close)
                .thenSucceed();
    }

    /**
     * Un engin rapide ramené au milieu de sa case y trouve sa course prête : les chunks devant son arrivée sont demandés
     * et attendus avant de le déplacer, sans quoi il s'arrêterait net à chaque recentrage. Avec un corps de mod.
     */
    @GameTest(template = "empty", batch = "trajectoryRecentred", timeoutTicks = 1200)
    public static void aFastCraftBroughtBackFindsItsPathReady(GameTestHelper helper) {
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 19);
        UUID id = sky.craft(TestDrone.TYPE);
        Vec3d[] away = new Vec3d[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    sky.force(id);
                    helper.assertTrue(sky.vessels.bodyOf(id).isPresent(), "no drone yet");
                })
                .thenExecute(() -> {
                    sky.near(id, GameType.CREATIVE, 10);
                    away[0] = sky.origin(id).plus(new Vec3d(1600, 0, 0));
                    sky.level.setChunkForced((int) away[0].x() >> 4, (int) away[0].z() >> 4, true);
                })
                .thenWaitUntil(() -> helper.assertTrue(Chunks.ready(sky.level,
                        BlockPos.containing(away[0].x(), 128, away[0].z())), "the chunk it leaves from is not ready"))
                .thenExecute(() -> {
                    // Au-delà des 1500 blocs où une case ramène ses engins.
                    sky.putDrone(id, new Vec3d(1600, 0, 0));
                    sky.drone(id).velocity = new Vec3d(0, 0, 1000);
                })
                .thenWaitUntil(() -> helper.assertTrue(sky.fromOrigin(id).length() > 1500, "not away yet"))
                .thenWaitUntil(() -> {
                    // L'attente du moteur est bornée en ticks : à vingt par seconde, comme un vrai serveur.
                    if (sky.fromOrigin(id).length() > 1e-6) {
                        Chunks.pace(sky.level);
                        helper.fail("not brought back yet");
                    }
                })
                .thenExecute(() -> {
                    Vec3d at = sky.at(id);
                    for (int ahead = 0; ahead <= 205; ahead += 16) {
                        helper.assertTrue(sky.level.isPositionEntityTicking(
                                BlockPos.containing(at.x(), at.y(), at.z() + ahead)), "brought back although the chunk "
                                + ahead + " blocks ahead is not ready");
                    }
                    sky.level.setChunkForced((int) away[0].x() >> 4, (int) away[0].z() >> 4, false);
                    sky.close();
                })
                .thenSucceed();
    }

    /** Les places de la course de 600 blocs d'un engin tenu, tous les 32 blocs, dont le chunk n'est pas prêt. */
    private static List<Integer> late(FlightGameTests.Sky sky, UUID id) {
        Vec3d at = sky.at(id);
        return IntStream.rangeClosed(1, 19).map(step -> step * 32).filter(ahead -> !Chunks.ready(sky.level,
                BlockPos.containing(at.x(), 128, at.z() + ahead))).boxed().toList();
    }

    /** Après ce changement, la dernière demande est celle-là : une durée, ou 0 pour un retrait que rien ne suit. */
    private static GameTestSequence expect(GameTestSequence sequence, FlightGameTests.Sky sky, UUID id, String what,
            Runnable change, int last) {
        return sequence.thenExecute(() -> {
                    sky.drone(id).loads.clear();
                    change.run();
                })
                .thenWaitUntil(() -> {
                    List<Integer> asked = sky.drone(id).loads;
                    if (!Settings.settled() || asked.isEmpty() || asked.get(asked.size() - 1) != last) {
                        throw new GameTestAssertException(what + ": " + asked);
                    }
                })
                .thenIdle(LASTS)
                .thenExecute(() -> {
                    List<Integer> asked = sky.drone(id).loads;
                    if (asked.get(asked.size() - 1) != last || last == 0 && asked.size() > 1) {
                        throw new GameTestAssertException(what + ", later: " + asked);
                    }
                });
    }

    /**
     * Un engin sans conducteur plus rapide que ses chunks : il attend ceux qui ne sont pas prêts sans jamais quitter le
     * monde, et repart avec toute sa vitesse, la poussée de l'instant d'avant comprise. Le serveur d'essai enchaîne ses
     * ticks : les chunks arrivent toujours en retard.
     */
    @GameTest(template = "empty", batch = "trajectoryKept", timeoutTicks = 4000)
    public static void aCraftNobodyDrivesNeverLeavesTheWorldAheadOfItsChunks(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 17);
        var players = sky.server.getPlayerList();
        int view = players.getViewDistance();
        players.setViewDistance(2);
        Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
        Settings.hold(SpaceConfig.RECENTER_RADIUS, 4600d);
        UUID id = sky.craft(TestDeclarations.TWO_SEATS);
        Watch[] watch = new Watch[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    sky.ready(id);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.of(3000));
                    craft.forceMaxSpeed("eriniumspace:probe", 3000);
                    watch[0] = new Watch(craft, sky.pilot(id, GameType.CREATIVE));
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sky.unforce();
                    MinecraftForge.EVENT_BUS.register(watch[0]);
                    sky.body(id).setMotion(new Vec3d(0, 0, 1500), Vec3d.ZERO);
                })
                .thenWaitUntil(() -> helper.assertTrue(watch[0].ticks >= 600, "still flying"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(watch[0]);
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.empty());
                    players.setViewDistance(view);
                    Settings.reset();
                    sky.close();
                    EriniumSpace.LOGGER.info("trajectory: {} still ticks, left the world {} times, slowest {} m/s",
                            watch[0].still, watch[0].left, watch[0].slowest);
                    helper.assertTrue(watch[0].still > 0, "its chunks were always ready: nothing was tried");
                    helper.assertTrue(watch[0].left == 0, "it left the world " + watch[0].left + " times");
                    helper.assertTrue(watch[0].slowest > 1499, "it went on at " + watch[0].slowest + " m/s");
                })
                .thenSucceed();
    }

    /**
     * Le même sans que sa course soit chargée, et poussé de côté à chaque tick : devant un chunk pas prêt il quitte le monde,
     * et revient avec la vitesse de son dernier tick, la dernière poussée comprise.
     */
    @GameTest(template = "empty", batch = "trajectoryStopped", timeoutTicks = 4000)
    public static void aCraftStoppedByAChunkKeepsItsLastPush(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, 49);
        var players = sky.server.getPlayerList();
        int view = players.getViewDistance();
        players.setViewDistance(2);
        Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
        Settings.hold(SpaceConfig.RECENTER_RADIUS, 4600d);
        Settings.hold(SpaceConfig.TRAJECTORY_LOADING, TrajectoryLoading.OFF);
        UUID id = sky.craft(TestDeclarations.TWO_SEATS);
        Watch[] watch = new Watch[1];
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    sky.ready(id);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    Assembly craft = AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.of(3000));
                    craft.forceMaxSpeed("eriniumspace:probe", 3000);
                    watch[0] = new Watch(craft, sky.pilot(id, GameType.CREATIVE));
                    watch[0].push = 0.5;
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sky.unforce();
                    MinecraftForge.EVENT_BUS.register(watch[0]);
                    sky.body(id).setMotion(new Vec3d(0, 0, 1500), Vec3d.ZERO);
                })
                .thenWaitUntil(() -> helper.assertTrue(watch[0].ticks >= 600, "still flying"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(watch[0]);
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.empty());
                    players.setViewDistance(view);
                    Settings.reset();
                    sky.close();
                    EriniumSpace.LOGGER.info("trajectory, not loaded: {} stops, left the world {} times, {} m/s lost at most",
                            watch[0].stops, watch[0].left, watch[0].lost);
                    helper.assertTrue(watch[0].stops > 0, "its chunks were always ready: nothing was tried");
                    helper.assertTrue(watch[0].lost < 0.01, "a stop took " + watch[0].lost + " m/s from it");
                })
                .thenSucceed();
    }

    /** Un engin suivi à chaque tick, après la physique d'AxionEngine. */
    private static final class Watch {
        private final Assembly craft;
        private final Entity entity;
        private final ServerPlayer pilot;
        private Vec3 last;
        private int ticks;
        private int still;
        private int left;
        /** La plus petite vitesse d'un tick où il avance. */
        private double slowest = Double.MAX_VALUE;
        /** Ce qui lui est donné de côté à chaque tick, en mètres par seconde. */
        private double push;
        private int stops;
        private boolean stopped;
        /** Sa vitesse de côté à la dernière lecture, {@code NaN} avant la première. */
        private double side = Double.NaN;
        /** Ce qui lui est donné à ce tick, et ce qu'il a reçu depuis cette lecture aux ticks où il a avancé. */
        private double asked;
        private double given;
        /** Le plus grand écart à ce qu'il devait avoir, d'une lecture à l'autre. */
        private double lost = Double.NEGATIVE_INFINITY;

        Watch(Assembly craft, ServerPlayer pilot) {
            this.craft = craft;
            this.entity = craft.entity();
            this.pilot = pilot;
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                asked = 0;
                if (push > 0) {
                    craft.massProperties().ifPresent(mass -> {
                        craft.applyForce(new Vec3(push * mass.mass() * 20, 0, 0), null);
                        asked = push;
                    });
                }
                return;
            }
            // Comme le paquet de regard d'un client : le monde suit la place du passager.
            pilot.serverLevel().getChunkSource().move(pilot);
            Vec3 at = craft.transform().position();
            if (last != null && ticks++ > 0) {
                if (at.distanceTo(last) < 0.05) {
                    still++;
                    stops += stopped ? 0 : 1;
                    stopped = true;
                } else {
                    stopped = false;
                    given += asked;
                    Vec3 now = craft.linearVelocity();
                    // Le tick où il sort du monde avec son chunk, et celui où il y revient, il avance mais dit zéro.
                    if (now.length() > 0) {
                        if (!Double.isNaN(side)) {
                            lost = Math.max(lost, Math.abs(side + given - now.x));
                        }
                        side = now.x;
                        given = 0;
                        slowest = Math.min(slowest, now.length());
                    }
                }
            }
            last = at;
        }

        @SubscribeEvent
        public void leave(EntityLeaveLevelEvent event) {
            if (event.getEntity() == entity) {
                left++;
            }
        }
    }
}
