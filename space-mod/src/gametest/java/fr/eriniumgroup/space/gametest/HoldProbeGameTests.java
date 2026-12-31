package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.config.TrajectoryLoading;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce qui arrive à un engin en vol dont le chunk suivant n'est pas prêt, tick par tick : dix ticks avant l'arrêt et dix
 * après, avec la vitesse lue, la poussée donnée et ce que le monde dit de l'entité (lignes {@code hold …} du journal).
 * Joué seulement avec {@code -Pmeasure=<n'importe quoi>} : une mesure, pas une vérification. La pesanteur du moteur est
 * coupée : la seule poussée est celle de la mesure, connue au tick près.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class HoldProbeGameTests {
    /** La poussée de la mesure, à angle droit de la course : en mètres par seconde ajoutés par tick. */
    private static final double PUSH = 0.5;
    private static final int AROUND = 10;

    private HoldProbeGameTests() {
    }

    /**
     * Une mesure.
     *
     * @param seated  un joueur assis aux commandes
     * @param loading pour qui le moteur demande le chargement de la course
     * @param paced   au plus vingt ticks par seconde, comme un vrai serveur ; sinon aussi vite que possible
     * @param preload les secondes de chunks demandées d'avance par le moteur, 0 : le réglage d'origine
     */
    private record Case(String name, boolean seated, TrajectoryLoading loading, double speed, int ticks, boolean paced,
            double preload) {
    }

    // L'engin d'essai n'est pas un véhicule pour AxionEngine : même occupé, il est sans conducteur. Le serveur d'essai
    // enchaîne ses ticks, les chunks arrivent en retard et les arrêts sont sûrs.

    @GameTest(template = "empty", batch = "holdRider", timeoutTicks = 4000)
    public static void aRiderWithoutLoading(GameTestHelper helper) {
        play(helper, 40, new Case("1500 m/s, not loaded", true, TrajectoryLoading.OFF, 1500, 800, false, 0));
    }

    @GameTest(template = "empty", batch = "holdRiderLoaded", timeoutTicks = 4000)
    public static void aRiderWithLoading(GameTestHelper helper) {
        play(helper, 41, new Case("1500 m/s, loaded", true, TrajectoryLoading.UNDRIVEN, 1500, 800, false, 0));
    }

    // Personne à bord ni près, le moteur ne le retenant pas, à vingt ticks par seconde.

    @GameTest(template = "empty", batch = "holdEmpty", timeoutTicks = 4000)
    public static void anEmptyCraftWithoutLoading(GameTestHelper helper) {
        play(helper, 44, new Case("empty 270 m/s, not loaded", false, TrajectoryLoading.OFF, 270, 400, true, 0));
    }

    @GameTest(template = "empty", batch = "holdEmptyLoaded", timeoutTicks = 4000)
    public static void anEmptyCraftWithLoading(GameTestHelper helper) {
        play(helper, 45, new Case("empty 270 m/s, loaded", false, TrajectoryLoading.UNDRIVEN, 270, 400, true, 0));
    }

    // Trois minutes avec un passager : ce que coûte la course chargée, et si les chunks laissés derrière sont rendus.

    @GameTest(template = "empty", batch = "holdLong", timeoutTicks = 8000)
    public static void aLongFlightWithoutLoading(GameTestHelper helper) {
        play(helper, 42, new Case("3 min at 270 m/s, not loaded", true, TrajectoryLoading.OFF, 270, 3600, true, 0));
    }

    @GameTest(template = "empty", batch = "holdLongLoaded", timeoutTicks = 8000)
    public static void aLongFlightWithLoading(GameTestHelper helper) {
        play(helper, 48, new Case("3 min at 270 m/s, loaded", true, TrajectoryLoading.UNDRIVEN, 270, 3600, true, 0));
    }

    // La garde d'AxionEngine regarde devant un engin chargé comme devant un véhicule conduit : 0,1 s de sa vitesse.

    @GameTest(template = "empty", batch = "holdFast", timeoutTicks = 4000)
    public static void aFastRiderWithLoading(GameTestHelper helper) {
        play(helper, 46, new Case("2000 m/s at 20 t/s, loaded", true, TrajectoryLoading.UNDRIVEN, 2000, 400, true, 0));
    }

    @GameTest(template = "empty", batch = "holdFastOff", timeoutTicks = 4000)
    public static void aFastRiderWithoutLoading(GameTestHelper helper) {
        play(helper, 43, new Case("2000 m/s at 20 t/s, not loaded", true, TrajectoryLoading.OFF, 2000, 400, true, 0));
    }

    @GameTest(template = "empty", batch = "holdFastLate", timeoutTicks = 4000)
    public static void aFastRiderAskingNoFurtherThanTheGuard(GameTestHelper helper) {
        play(helper, 47, new Case("2000 m/s at 20 t/s, loaded, nothing asked past the guard", true,
                TrajectoryLoading.UNDRIVEN, 2000, 400, true, 0.001));
    }

    private static void play(GameTestHelper helper, int slot, Case one) {
        if (System.getProperty("eriniumspace.measure") == null || AxionBodyGameTests.skipped(helper)) {
            helper.succeed();
            return;
        }
        FlightGameTests.Sky sky = new FlightGameTests.Sky(helper, slot);
        var players = sky.server.getPlayerList();
        int view = players.getViewDistance();
        players.setViewDistance(2);
        Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
        Settings.hold(SpaceConfig.RECENTER_RADIUS, 4600d);
        Settings.hold(SpaceConfig.HOLD_UNMANNED, false);
        Settings.hold(SpaceConfig.TRAJECTORY_LOADING, one.loading());
        if (one.preload() > 0) {
            Settings.hold(SpaceConfig.PRELOAD_SECONDS, one.preload());
        }
        UUID id = sky.craft(TestDeclarations.TWO_SEATS);
        Recorder[] recorder = new Recorder[1];
        // Chacun part de son côté : les chunks d'une mesure ne servent pas à la suivante.
        double angle = Math.toRadians(45 * (slot - 40));
        Vec3 along = new Vec3(Math.cos(angle), 0, Math.sin(angle));
        helper.startSequence()
                .thenExecute(() -> sky.fly(id, sky.offset(0)))
                .thenWaitUntil(() -> {
                    helper.assertTrue(Settings.settled(), "settings");
                    sky.ready(id);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    ServerPlayer pilot = null;
                    if (one.seated()) {
                        pilot = sky.pilot(id, GameType.CREATIVE);
                    }
                    Assembly craft = AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.of(3000));
                    craft.forceMaxSpeed("eriniumspace:probe", 3000);
                    recorder[0] = new Recorder(one, along, sky.level, craft, pilot);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    sky.unforce();
                    recorder[0].start();
                    sky.body(id).setMotion(new Vec3d(along.x, 0, along.z).scale(one.speed()), Vec3d.ZERO);
                })
                .thenWaitUntil(() -> {
                    if (recorder[0].rows.size() < one.ticks()) {
                        throw new GameTestAssertException("still measuring " + one.name());
                    }
                })
                .thenExecute(() -> {
                    recorder[0].stop();
                    recorder[0].report();
                    AxionApi.get().physics().setDimensionSpeedCap(sky.level.dimension(), OptionalDouble.empty());
                    players.setViewDistance(view);
                    Settings.reset();
                    sky.close();
                })
                .thenSucceed();
    }

    /** Un tick : où est l'engin après le pas de la physique, ce qu'il dit de sa vitesse, ce que le monde dit de lui. */
    private record Row(double millis, Vec3 at, Vec3 velocity, double push, boolean followed, String here, String ahead,
            String events, double held, double stopped, int chunks) {
    }

    /** Relève un engin à chaque tick, après la physique d'AxionEngine : inscrit après elle, au dernier rang. */
    private static final class Recorder {
        private final Case one;
        private final Vec3 along;
        private final Vec3 side;
        private final ServerLevel level;
        private final Assembly craft;
        private final ServerPlayer pilot;
        private final Entity entity;
        private final List<Row> rows = new ArrayList<>();
        private final List<Double> work = new ArrayList<>();
        private String events = "";
        private double push;
        private boolean running;
        private long tickStart;
        private long lastEnd;
        private double mostHeld;

        Recorder(Case one, Vec3 along, ServerLevel level, Assembly craft, ServerPlayer pilot) {
            this.one = one;
            this.along = along;
            this.side = new Vec3(-along.z, 0, along.x);
            this.level = level;
            this.craft = craft;
            this.pilot = pilot;
            this.entity = craft.entity();
            MinecraftForge.EVENT_BUS.register(this);
        }

        void start() {
            running = true;
        }

        void stop() {
            running = false;
            MinecraftForge.EVENT_BUS.unregister(this);
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void tick(TickEvent.ServerTickEvent event) {
            if (event.phase == TickEvent.Phase.START) {
                tickStart = System.nanoTime();
                push = 0;
                if (running) {
                    craft.massProperties().ifPresent(mass -> {
                        craft.applyForce(side.scale(PUSH * mass.mass() * 20), null);
                        push = PUSH;
                    });
                }
                return;
            }
            long now = System.nanoTime();
            if (running) {
                if (pilot != null) {
                    // Comme le paquet de regard d'un client : le monde suit la place du passager.
                    level.getChunkSource().move(pilot);
                }
                work.add((now - tickStart) / 1e6);
                Vec3 at = craft.transform().position();
                Vec3 velocity = craft.linearVelocity();
                mostHeld = Math.max(mostHeld, metric("chunks_held"));
                rows.add(new Row(lastEnd == 0 ? 0 : (now - lastEnd) / 1e6, at, velocity, push,
                        level.getEntity(entity.getId()) == entity, state(at),
                        state(at.add(velocity.scale(0.1)).add(along)), events,
                        metric("follow_hold_ticks"), metric("unready_stops"),
                        level.getChunkSource().getLoadedChunksCount()));
                events = "";
            }
            if (one.paced()) {
                while (System.nanoTime() - lastEnd < 50_000_000L) {
                    if (!level.getChunkSource().pollTask()) {
                        LockSupport.parkNanos(200_000);
                    }
                }
            }
            lastEnd = System.nanoTime();
        }

        @SubscribeEvent
        public void leave(EntityLeaveLevelEvent event) {
            if (event.getEntity() == entity) {
                events += "LEAVES ";
            }
        }

        @SubscribeEvent
        public void join(EntityJoinLevelEvent event) {
            if (event.getEntity() == entity) {
                events += "JOINS ";
            }
        }

        /** Le chunk de cette place : complet, ses entités chargées, il fait tourner ses entités. */
        private String state(Vec3 at) {
            int x = Mth.floor(at.x) >> 4;
            int z = Mth.floor(at.z) >> 4;
            return (level.getChunkSource().getChunkNow(x, z) != null ? "F" : "-")
                    + (level.areEntitiesLoaded(ChunkPos.asLong(x, z)) ? "E" : "-")
                    + (level.isPositionEntityTicking(BlockPos.containing(at)) ? "T" : "-");
        }

        private static double metric(String name) {
            return AxionApi.get().diagnostics().metric("axion.world.trajectory." + name)
                    .map(reading -> (double) reading.value()).orElse(Double.NaN);
        }

        private boolean still(int i) {
            return i > 0 && rows.get(i).at().distanceTo(rows.get(i - 1).at()) < 0.05 * one.speed() * 0.05 / 20;
        }

        void report() {
            int stops = 0;
            int still = 0;
            int longest = 0;
            int run = 0;
            int left = 0;
            List<Integer> starts = new ArrayList<>();
            for (int i = 1; i < rows.size(); i++) {
                left += rows.get(i).events().contains("LEAVES") ? 1 : 0;
                if (still(i)) {
                    still++;
                    if (run++ == 0) {
                        stops++;
                        starts.add(i);
                    }
                    longest = Math.max(longest, run);
                } else {
                    run = 0;
                }
            }
            Row first = rows.get(0);
            Row last = rows.get(rows.size() - 1);
            List<Double> sorted = work.stream().sorted().toList();
            say("%d ticks: %.0f blocks flown for %.0f at that speed, %d stops, %d still ticks, longest %d, left the world"
                            + " %d times; speed along %.2f m/s, sideways %.2f for %.2f pushed; follow_hold_ticks +%.0f,"
                            + " unready_stops +%.0f",
                    rows.size(), last.at().distanceTo(first.at()), rows.size() * one.speed() * 0.05 / 20, stops, still,
                    longest, left, last.velocity().dot(along), last.velocity().dot(side),
                    rows.stream().mapToDouble(Row::push).sum(), last.held() - first.held(),
                    last.stopped() - first.stopped());
            say("cost: work of a tick p50 %.2f ms, p95 %.2f ms, max %.1f ms; chunks loaded in the world %d at the start,"
                            + " %d at most; trajectory chunks held at most %.0f",
                    sorted.get(sorted.size() / 2), sorted.get(sorted.size() * 95 / 100), sorted.get(sorted.size() - 1),
                    first.chunks(), rows.stream().mapToInt(Row::chunks).max().orElse(0), mostHeld);
            say("chunks loaded, ten times along the way: %s", IntStream.rangeClosed(0, 9)
                    .mapToObj(i -> rows.get(i * (rows.size() - 1) / 9).chunks()).toList());
            // Le premier arrêt et un du milieu : le démarrage à froid n'est pas toujours celui des autres.
            List<Integer> shown = starts.isEmpty() ? List.of()
                    : starts.size() == 1 ? starts : List.of(starts.get(0), starts.get(starts.size() / 2));
            for (int start : shown) {
                int end = start;
                while (end < rows.size() && still(end)) {
                    end++;
                }
                say("stop at tick %d, %d ticks long", start, end - start);
                for (int i = Math.max(1, start - AROUND); i < Math.min(rows.size(), end + AROUND); i++) {
                    if (i == start + 4 && end - start > 9) {
                        say("  ... %d ticks", end - start - 8);
                        i = end - 4;
                    }
                    Row row = rows.get(i);
                    say("  t%+4d %5.1f ms x %.3f z %.3f moved %.4f | v along %.3f side %.3f | push %.1f | %s here %s ahead"
                                    + " %s | hold %.0f stop %.0f %s", i - start, row.millis(), row.at().x, row.at().z,
                            row.at().distanceTo(rows.get(i - 1).at()), row.velocity().dot(along),
                            row.velocity().dot(side), row.push(), row.followed() ? "followed" : "HIDDEN", row.here(),
                            row.ahead(), row.held() - first.held(), row.stopped() - first.stopped(), row.events());
                }
            }
        }

        private void say(String format, Object... values) {
            EriniumSpace.LOGGER.info("hold [" + one.name() + "] " + String.format(Locale.ROOT, format, values));
        }
    }
}
