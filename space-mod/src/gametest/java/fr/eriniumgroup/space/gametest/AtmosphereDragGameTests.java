package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.Modifier;
import dev.axion.api.assembly.Parameters;
import dev.axion.api.physics.EnvironmentZone;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.bridge.axion.EnvironmentPush;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Le frein de l'atmosphère d'un astre sur un engin en vol. Une luge à réaction d'exemple (Cd 0,8, 0,6 m²) est lancée à
 * 100 m/s et sa vitesse relue une seconde plus tard : la perte attendue vient de {@code ½·ρ·Cd·A·v²} avec la densité que
 * le moteur dit à sa place. Terra, rayon 10 000 m, reçoit un air qui finit à 5 000 m. Sans AxionEngine, ces essais
 * passent sans rien juger. Chaque essai a son lot : il change un astre et des réglages que tous partagent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AtmosphereDragGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final String AIR_ZONES = EnvironmentPush.ZONE_PREFIX + "air/";
    private static final String CAUSE = "eriniumspace:atmosphere";
    /** De quoi laisser passer deux rafraîchissements (environment.sampleTicks, 10). */
    private static final int REFRESH = 22;
    private static final double SPEED = 100;
    /** Ce que l'amortissement de la luge (0,02 /s) lui retire en une seconde, sans aucun air. */
    private static final double DAMPED = SPEED * (1 - Math.exp(-0.02));
    private static final double PER_KPA = 1.225 / 101.325;

    private AtmosphereDragGameTests() {
    }

    @GameTest(template = "empty", batch = "atmosphereDragCeiling", timeoutTicks = 900)
    public static void theAtmosphereBrakesACraftBelowItsCeilingAndNotAbove(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Run run = new Run(helper);
        UUID id = run.sled();
        var sequence = run.start(Map.of(id, new Vec3d(0, 13_000, 0)));
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(id, 1);
            double lost = run.lost(id);
            EriniumSpace.LOGGER.info("atmosphere drag: below the ceiling lost {} m/s in 1 s, expected {}", lost, expected);
            run.check(Math.abs(lost - expected) < 0.15 * expected, "below the ceiling lost " + lost + " for " + expected);
            double density = run.densityAt(id);
            double said = run.said(id);
            run.check(said > 0.6 && Math.abs(density - said) < 0.01 * said, "AxionEngine has " + density + " for " + said);
            run.check(!run.airZones().isEmpty(), "no air zone: " + run.zones());
            run.sky.fly(id, new Vec3d(0, 17_000, 0));
        });
        sequence = run.measure(sequence, () -> {
            double lost = run.lost(id);
            run.check(Math.abs(lost - DAMPED) < 0.5, "above the ceiling lost " + lost);
            run.check(run.densityAt(id) == 0 && run.airZones().isEmpty(), "air above the ceiling: " + run.zones());
            run.check(run.modifiers(id).isEmpty(), "a modifier above the atmosphere: " + run.modifiers(id));
            run.sky.fly(id, new Vec3d(0, 13_000, 0));
        });
        // Ce qu'un mod déclare par-dessus l'air garde le dernier mot.
        sequence = sequence.thenIdle(REFRESH).thenExecute(run.step(() -> {
            run.check(run.densityAt(id) > 0.6, "the air is not back: " + run.densityAt(id));
            Vec3d at = run.sky.body(id).location().position();
            CompoundTag vacuum = new CompoundTag();
            vacuum.putDouble("pressure", 0);
            vacuum.putBoolean("visible", true);
            Zone zone = run.space.zones().create(EnvironmentOverride.TYPE,
                    new Anchor(Ref.level(new Id(EriniumSpace.ID, "test_zone")), Motion.fixed(at.x(), at.y(), at.z())),
                    ZoneShapes.sphere(5000), vacuum);
            run.zones.add(zone.id());
        }))
                .thenIdle(REFRESH)
                .thenExecute(run.step(() -> run.check(run.densityAt(id) == 0, "the declared vacuum lost: "
                        + run.zones())));
        sequence.thenExecute(run.step(run::close)).thenSucceed();
    }

    @GameTest(template = "empty", batch = "atmosphereDragSetting", timeoutTicks = 900)
    public static void theSettingTurnsTheBrakeOff(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Run run = new Run(helper);
        UUID id = run.sled();
        var sequence = run.start(Map.of(id, new Vec3d(0, 13_000, 0))).thenExecute(run.step(() -> {
            TestDeclarations.DRAG.put(id, 2.0);
        }))
                .thenIdle(REFRESH)
                .thenExecute(run.step(() -> {
                    run.check(!run.modifiers(id).isEmpty(), "no modifier to begin with");
                    Settings.hold(SpaceConfig.AXION_ATMOSPHERE_DRAG, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"));
        sequence = run.measure(sequence, () -> {
            double lost = run.lost(id);
            run.check(Math.abs(lost - DAMPED) < 0.5, "braked with the setting off: " + lost);
            run.check(run.airZones().isEmpty(), "air zones with the setting off: " + run.zones());
            run.check(run.modifiers(id).isEmpty(), "our modifier stays: " + run.modifiers(id));
            TestDeclarations.DRAG.remove(id);
            Settings.release(SpaceConfig.AXION_ATMOSPHERE_DRAG);
        });
        sequence = sequence.thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"));
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(id, 1);
            run.check(Math.abs(run.lost(id) - expected) < 0.15 * expected, "not braked again: " + run.lost(id));
        });
        sequence.thenExecute(run.step(run::close)).thenSucceed();
    }

    /** Deux engins en deux cases, des deux côtés de Terra : la règle ne touche que le sien. */
    @GameTest(template = "empty", batch = "atmosphereDragRule", timeoutTicks = 1200)
    public static void aModDecidesTheBrakeOfItsOwnCraft(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Run run = new Run(helper);
        UUID mine = run.sled();
        UUID other = run.sled();
        Map<UUID, Vec3d> places = new LinkedHashMap<>();
        places.put(mine, new Vec3d(0, 13_000, 0));
        places.put(other, new Vec3d(0, 0, 13_000));
        var sequence = run.start(places).thenExecute(run.step(() -> TestDeclarations.DRAG.put(mine, 0.0)));
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(other, 1);
            run.check(Math.abs(run.lost(mine) - DAMPED) < 0.5, "factor 0 lost " + run.lost(mine));
            run.check(Math.abs(run.lost(other) - expected) < 0.15 * expected, "the other lost " + run.lost(other));
            run.check(run.modifiers(other).isEmpty(), "the other was touched: " + run.modifiers(other));
            TestDeclarations.DRAG.put(mine, 3.0);
        });
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(mine, 3);
            EriniumSpace.LOGGER.info("atmosphere drag: factor 3 lost {} m/s, expected {}", run.lost(mine), expected);
            run.check(Math.abs(run.lost(mine) - expected) < 0.15 * expected, "factor 3 lost " + run.lost(mine)
                    + " for " + expected);
            TestDeclarations.DRAG.put(mine, Double.NaN);
        });
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(mine, 1);
            run.check(Math.abs(run.lost(mine) - expected) < 0.15 * expected, "not a number lost " + run.lost(mine));
            run.check(run.modifiers(mine).isEmpty(), "our modifier stays: " + run.modifiers(mine));
            // Ce qu'un arrêt brutal aurait laissé sur l'engin sauvegardé.
            run.assembly(mine).parameters().modify(new Modifier(CAUSE, Parameters.AERO_DRAG,
                    Modifier.Operation.MULTIPLY_TOTAL, -1));
            TestDeclarations.DRAG.remove(mine);
            SpaceServer.get().restartAxionEnvironment();
        });
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(mine, 1);
            run.check(run.modifiers(mine).isEmpty(), "a modifier left behind: " + run.modifiers(mine));
            run.check(Math.abs(run.lost(mine) - expected) < 0.15 * expected, "after a restart lost " + run.lost(mine));
        });
        sequence.thenExecute(run.step(run::close)).thenSucceed();
    }

    /** Deux engins d'une même case, à des altitudes différentes : chacun a l'air de la sienne. */
    @GameTest(template = "empty", batch = "atmosphereDragCell", timeoutTicks = 1200)
    public static void craftSharingACellEachFeelTheirOwnAir(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Run run = new Run(helper);
        UUID low = run.sled();
        UUID high = run.sled();
        Map<UUID, Vec3d> places = new LinkedHashMap<>();
        places.put(low, new Vec3d(0, 14_950, 0));
        places.put(high, new Vec3d(0, 15_050, 0));
        var sequence = run.helper.startSequence().thenExecute(run.step(() -> {
            run.declare();
            // Deux engins qui tombent en se mesurant ne resteraient pas de part et d'autre du plafond.
            Settings.hold(SpaceConfig.AXION_RADIAL_GRAVITY, false);
            places.forEach(run.sky::fly);
        }))
                .thenWaitUntil(() -> places.keySet().forEach(run.sky::ready))
                .thenExecute(run.step(() -> places.keySet().forEach(id -> {
                    run.seat(id);
                    run.sky.runway(id, 600);
                })))
                .thenIdle(40)
                .thenWaitUntil(() -> helper.assertTrue(run.sky.origin(low).equals(run.sky.origin(high)),
                        "not in the same cell"));
        sequence = run.measure(sequence, () -> {
            double expected = run.expected(low, 1);
            run.check(Math.abs(run.lost(low) - expected) < 0.15 * expected, "the low one lost " + run.lost(low)
                    + " for " + expected);
            run.check(Math.abs(run.lost(high) - DAMPED) < 0.5, "above the ceiling, beside, lost " + run.lost(high));
            // 900 m au-dessus, sous le plafond : exp(-900 / 8500) de l'air d'en bas.
            run.sky.fly(low, new Vec3d(0, 13_000, 0));
            run.sky.fly(high, new Vec3d(0, 13_900, 0));
        });
        sequence = sequence.thenIdle(40)
                .thenExecute(run.step(() -> {
                    run.check(run.sky.origin(low).equals(run.sky.origin(high)), "not in the same cell any more");
                    double ratio = Math.exp(-(run.sky.space(high).length() - run.sky.space(low).length()) / 8500);
                    List<Parameters.Applied> ours = run.modifiers(high);
                    run.check(run.modifiers(low).isEmpty(), "the densest one was touched: " + run.modifiers(low));
                    run.check(ours.size() == 1 && Math.abs(1 + ours.get(0).modifier().amount() - ratio) < 0.015,
                            "the higher one has " + ours + " for a ratio of " + ratio);
                }));
        sequence.thenExecute(run.step(run::close)).thenSucceed();
    }

    /** Ce qu'un essai manie, et ce qu'il défait à sa fin. */
    private static final class Run {
        final GameTestHelper helper;
        final SpaceService space;
        final FlightGameTests.Sky sky;
        final List<UUID> zones = new ArrayList<>();
        private final List<UUID> measured = new ArrayList<>();
        private final Map<UUID, double[]> speeds = new LinkedHashMap<>();

        Run(GameTestHelper helper) {
            this.helper = helper;
            this.space = SpaceApi.require(helper.getLevel().getServer());
            this.sky = new FlightGameTests.Sky(helper, 0);
            TestDeclarations.DRAG.clear();
            space.bodies().reset(HOME);
            space.zones().all().stream().filter(zone -> zone.type().equals(EnvironmentOverride.TYPE))
                    .map(Zone::id).toList().forEach(space.zones()::remove);
        }

        /** Un joueur aux commandes : un engin que personne n'approche reste suspendu. */
        void seat(UUID id) {
            var player = sky.near(id, GameType.CREATIVE, 2);
            sky.vessels.transfer(id, Owner.player(player.getUUID()));
            check(sky.body(id).sit("pilote", player), "the pilot is not seated");
        }

        /** Une luge de plus, mesurée et retirée à la fin. */
        UUID sled() {
            UUID id = sky.craft(TestDeclarations.SLED);
            measured.add(id);
            return id;
        }

        void declare() {
            Body home = space.universe().body(HOME).orElseThrow();
            space.bodies().put(BodyEnvironment.KEY.set(home.toBuilder(), BodyEnvironment.builder()
                    .atmosphere(new AtmosphereProfile(101.325, 8500, 5000, Map.of(), 288)).build()).build());
        }

        /** L'air déclaré, chaque engin à sa place avec son pilote. */
        GameTestSequence start(Map<UUID, Vec3d> places) {
            return helper.startSequence()
                    .thenExecute(step(() -> {
                        declare();
                        places.forEach(sky::fly);
                    }))
                    .thenWaitUntil(() -> places.keySet().forEach(sky::ready))
                    .thenExecute(step(() -> places.keySet().forEach(id -> {
                        seat(id);
                        sky.runway(id, 200);
                    })))
                    .thenIdle(20);
        }

        /** Lance les engins vers l'est, lit leur vitesse, la relit une seconde plus tard, puis juge. */
        GameTestSequence measure(GameTestSequence sequence, Runnable judge) {
            return sequence.thenIdle(REFRESH)
                    .thenExecute(step(() -> flying().forEach(
                            id -> sky.body(id).setMotion(new Vec3d(SPEED, 0, 0), Vec3d.ZERO))))
                    .thenIdle(2)
                    .thenExecute(step(() -> flying().forEach(
                            id -> speeds.put(id, new double[] {sky.body(id).velocity().x(), 0, said(id)}))))
                    .thenIdle(20)
                    .thenExecute(step(() -> {
                        speeds.forEach((id, speed) -> speed[1] = sky.body(id).velocity().x());
                        judge.run();
                    }));
        }

        private List<UUID> flying() {
            return measured;
        }

        double lost(UUID id) {
            return speeds.get(id)[0] - speeds.get(id)[1];
        }

        /** La perte en une seconde que donnent la traînée de la luge, {@code factor} fois, et son amortissement. */
        double expected(UUID id, double factor) {
            double area = 0.8 * 0.6 * factor;
            double mass = assembly(id).massProperties().orElseThrow().mass();
            double density = speeds.get(id)[2];
            double start = speeds.get(id)[0];
            double speed = start;
            for (int i = 0; i < 1000; i++) {
                speed -= (0.5 * density * area * speed * speed / mass + 0.02 * speed) / 1000;
            }
            return start - speed;
        }

        /** La densité que le moteur dit à la place de l'engin, en kg/m³. */
        double said(UUID id) {
            return space.environment().at(space.poseOf(Ref.vessel(id)).orElseThrow()).pressure() * PER_KPA;
        }

        /** La densité qu'AxionEngine applique au bloc où est l'engin. */
        double densityAt(UUID id) {
            Vec3d at = sky.body(id).location().position();
            return AxionApi.get().physics().environmentAt(sky.level, new Vec3(at.x(), at.y(), at.z())).airDensity();
        }

        Assembly assembly(UUID id) {
            return AxionApi.get().assemblies().byId(sky.body(id).key().orElseThrow()).orElseThrow();
        }

        List<Parameters.Applied> modifiers(UUID id) {
            return assembly(id).parameters().modifiers().stream()
                    .filter(applied -> applied.modifier().cause().equals(CAUSE)).toList();
        }

        List<EnvironmentZone> zones() {
            return AxionApi.get().physics().environmentZones(sky.level.dimension()).zones();
        }

        List<EnvironmentZone> airZones() {
            return zones().stream().filter(zone -> zone.id().startsWith(AIR_ZONES)).toList();
        }

        void check(boolean right, String message) {
            helper.assertTrue(right, message);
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
                    EriniumSpace.LOGGER.error("atmosphere drag test step failed", failed);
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
            TestDeclarations.DRAG.clear();
            sky.close();
            space.bodies().reset(HOME);
            Settings.reset();
        }
    }
}
