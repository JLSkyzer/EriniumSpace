package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.UniverseChangedEvent;
import fr.eriniumgroup.space.api.generation.Generated;
import fr.eriniumgroup.space.api.generation.ProceduralService;
import fr.eriniumgroup.space.api.generation.SystemGenerator;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import fr.eriniumgroup.space.core.generation.GalaxyGrid;
import fr.eriniumgroup.space.core.generation.GenerationContext;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.universe.RealizedCells;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * L'univers procédural (M21, tâche 9) : mêmes graines, mêmes astres ; un générateur qui lève saute sa cellule ; une
 * reconstruction par tick ; un astre dont quelqu'un se sert ne suit plus le générateur ; le redémarrage refait les mêmes
 * astres ; un générateur absent garde les cellules. Chaque essai a ses cellules, loin de celles des autres : la liste des
 * cellules réalisées est dans la sauvegarde du monde d'essai, que tous partagent.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ProceduralGameTests {
    static final Id STARS = new Id(EriniumSpace.ID, "test_stars");
    /** Un second générateur, qui ne sert que si on le nomme. */
    static final Id MOONS = new Id(EriniumSpace.ID, "test_moons");
    /** Un générateur qui sert de lui-même, le temps d'un essai. */
    static final Id COMETS = new Id(EriniumSpace.ID, "test_comets");
    static volatile boolean cometsServe;
    private static final Id GHOST = new Id("gone", "stars");
    /** Ajouté au rayon des planètes : changer cette valeur, c'est publier une nouvelle version du générateur. */
    static volatile int salt;
    /** Les cellules où le générateur lève. */
    static final Set<GalaxyCell> THROWING = ConcurrentHashMap.newKeySet();

    private ProceduralGameTests() {
    }

    /** Le générateur d'essai : une étoile et une planète par cellule, à une place tirée du hasard de la cellule. */
    static SystemGenerator generator() {
        return new SystemGenerator() {
            @Override
            public Id id() {
                return STARS;
            }

            @Override
            public int dataVersion() {
                return 1;
            }

            @Override
            public List<Generated> generate(GenerationContext context) {
                if (THROWING.contains(context.cell())) {
                    throw new IllegalStateException("the test generator is told to fail on " + context.cell().key());
                }
                SplittableRandom random = context.random();
                double side = context.cellLightYears();
                GalacticPos origin = context.origin();
                Id systemId = context.id("system");
                Id star = context.id("star");
                StarSystem system = StarSystem.builder(systemId).position(new GalacticPos(
                        origin.x() + random.nextDouble() * side, origin.y() + random.nextDouble() * side,
                        origin.z() + random.nextDouble() * side)).build();
                Body sun = Body.builder(star).system(systemId).radius(7e8).luminosity(1).build();
                Body planet = Body.builder(context.id("planet")).system(systemId).parent(star)
                        .radius(6e6 * (1 + random.nextDouble()) + salt).motion(Motion.fixed(1.5e11, 0, 0)).build();
                return List.of(new Generated(system, List.of(sun, planet)));
            }
        };
    }

    /** Un système d'un seul astre, sous sa propre racine d'identifiants. */
    private static SystemGenerator single(Id id, String root, java.util.function.BooleanSupplier automatic) {
        return new SystemGenerator() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public int dataVersion() {
                return 1;
            }

            @Override
            public boolean automatic() {
                return automatic.getAsBoolean();
            }

            @Override
            public String idRoot() {
                return root;
            }

            @Override
            public List<Generated> generate(GenerationContext context) {
                GalacticPos origin = context.origin();
                StarSystem system = StarSystem.builder(context.id("system")).position(new GalacticPos(
                        origin.x() + 1, origin.y() + 1, origin.z() + 1)).build();
                Body rock = Body.builder(context.id("rock")).system(system.id()).radius(1000).build();
                return List.of(new Generated(system, List.of(rock)));
            }
        };
    }

    static SystemGenerator moons() {
        return single(MOONS, "moons", () -> false);
    }

    static SystemGenerator comets() {
        return single(COMETS, "comets", () -> cometsServe);
    }

    private static Id rock(String root, GalaxyCell cell) {
        return new Id(EriniumSpace.ID, root + "/" + cell.key() + "/rock");
    }

    private static boolean has(GameTestHelper helper, Id body) {
        return service(helper).universe().body(body).isPresent();
    }

    // Aides

    private static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | AssertionError e) {
                throw new GameTestAssertException(e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        };
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new GameTestAssertException(message);
        }
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static ProceduralService procedural(GameTestHelper helper) {
        return service(helper).procedural();
    }

    /** Le milieu d'une cellule. */
    private static GalacticPos centre(GameTestHelper helper, GalaxyCell cell) {
        double side = procedural(helper).cellLightYears();
        return new GalacticPos((cell.x() + 0.5) * side, (cell.y() + 0.5) * side, (cell.z() + 0.5) * side);
    }

    private static Id planet(GalaxyCell cell) {
        return new Id(STARS.namespace(), "gen/" + cell.key() + "/planet");
    }

    private static Id star(GalaxyCell cell) {
        return new Id(STARS.namespace(), "gen/" + cell.key() + "/star");
    }

    private static Id system(GalaxyCell cell) {
        return new Id(STARS.namespace(), "gen/" + cell.key() + "/system");
    }

    /** Les réglages d'un essai : notre générateur, rien de réalisé tout seul, et le débit voulu. */
    private static GameTestSequence start(GameTestHelper helper, int cellsPerTick) {
        return helper.startSequence()
                .thenExecute(guard(() -> {
                    Settings.reset();
                    salt = 0;
                    THROWING.clear();
                    Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, STARS.toString());
                    Settings.hold(SpaceConfig.PROCEDURAL_AUTO_RADIUS, 0);
                    Settings.hold(SpaceConfig.PROCEDURAL_MAX_CELLS, 0);
                    Settings.hold(SpaceConfig.PROCEDURAL_CELLS_PER_TICK, cellsPerTick);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2);
    }

    private static void finish() {
        THROWING.clear();
        salt = 0;
        cometsServe = false;
        Settings.reset();
    }

    private static double radiusOf(GameTestHelper helper, Id body) {
        return service(helper).universe().body(body).orElseThrow(() -> new GameTestAssertException(body + " is missing"))
                .radius();
    }

    private static void done(CompletableFuture<Integer> future, String what) {
        check(future.isDone(), what + " is not done yet");
    }

    private static int count(CompletableFuture<Integer> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            throw new GameTestAssertException("realize failed: " + e.getCause());
        }
    }

    // Essais

    @GameTest(template = "empty", batch = "procedural_same", timeoutTicks = 200)
    public static void sameSeedSameUniverse(GameTestHelper helper) {
        GalaxyCell cell = new GalaxyCell(5000, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        start(helper, 4)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(centre(helper, cell), 0)))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    ProceduralService procedural = procedural(helper);
                    check(count(made[0]) == 1, "one cell should have been realized");
                    check(procedural.realized().contains(cell), "the cell is not in the realized list");
                    // Ce que le générateur donne, à la main, avec la graine de l'univers.
                    GenerationContext context = GenerationContext.of(STARS.namespace(), procedural.seed(),
                            new GalaxyGrid(procedural.cellLightYears()), cell);
                    Generated expected = generator().generate(context).get(0);
                    check(expected.bodies().get(1).radius() == radiusOf(helper, planet(cell)),
                            "the body of the universe is not what the generator gives");
                    // Deux fois la même cellule, deux fois la même chose.
                    Generated again = generator().generate(GenerationContext.of(STARS.namespace(), procedural.seed(),
                            new GalaxyGrid(procedural.cellLightYears()), cell)).get(0);
                    check(again.system().position().equals(expected.system().position()), "the system moved");
                    check(procedural.generated(planet(cell)), "a body nobody uses is not marked generated");
                    check(procedural.seed() == service(helper).seed(), "the seeds differ");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_throw", timeoutTicks = 200)
    public static void aGeneratorThatThrowsSkipsTheCell(GameTestHelper helper) {
        GalaxyCell bad = new GalaxyCell(5100, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        start(helper, 30)
                .thenExecute(guard(() -> {
                    THROWING.add(bad);
                    made[0] = procedural(helper).realize(centre(helper, bad), 1);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    ProceduralService procedural = procedural(helper);
                    check(count(made[0]) == 26, "26 of 27 cells should be made, not " + count(made[0]));
                    check(!procedural.realized().contains(bad), "the failed cell is kept as realized");
                    check(service(helper).universe().body(planet(bad)).isEmpty(), "a failed cell has bodies");
                    check(service(helper).universe().body(planet(new GalaxyCell(5101, 0, 0))).isPresent(),
                            "its neighbours are missing");
                    check(SpaceServer.get().proceduralFailures().contains(bad), "the failure is not remembered");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_rebuilds", timeoutTicks = 300)
    public static void realizationIsOneUniverseRebuildPerTick(GameTestHelper helper) {
        GalaxyCell centre = new GalaxyCell(5200, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        List<UniverseChangedEvent> heard = new ArrayList<>();
        Consumer<UniverseChangedEvent> listener = heard::add;
        start(helper, 9)
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, UniverseChangedEvent.class, listener);
                    made[0] = procedural(helper).realize(centre(helper, centre), 1);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    check(count(made[0]) == 27, "27 cells expected, got " + count(made[0]));
                    // 27 cellules à 9 par tick : trois ticks, donc au plus trois reconstructions, et pas vingt-sept.
                    check(!heard.isEmpty() && heard.size() <= 3, heard.size() + " universe changes for 27 cells at 9 per tick");
                    long added = heard.stream().mapToLong(event -> event.added().size()).sum();
                    check(added >= 27 * 3, "the changes tell of " + added + " additions");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_materialized", timeoutTicks = 400)
    public static void aMaterializedBodyDoesNotChangeWithTheGeneratorVersion(GameTestHelper helper) {
        GalaxyCell used = new GalaxyCell(5300, 0, 0);
        GalaxyCell free = new GalaxyCell(5301, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        double[] before = new double[2];
        Vessel[] ship = new Vessel[1];
        start(helper, 2)
                .thenExecute(guard(() -> {
                    ProceduralService procedural = procedural(helper);
                    made[0] = CompletableFuture.allOf(procedural.realize(centre(helper, used), 0),
                            procedural.realize(centre(helper, free), 0)).thenApply(ignored -> 2);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    before[0] = radiusOf(helper, planet(used));
                    before[1] = radiusOf(helper, planet(free));
                    ship[0] = service(helper).vessels().request(TestDeclarations.SHIP)
                            .at(Destination.orbit(planet(used))).create();
                }))
                // Le regard sur ce dont on se sert revient chaque seconde.
                .thenWaitUntil(guard(() -> check(!procedural(helper).generated(planet(used)),
                        "the planet of a vehicle is still the generator's")))
                .thenExecute(guard(() -> {
                    check(procedural(helper).generated(planet(free)), "an unused planet was kept");
                    salt = 5000;
                    SpaceServer.get().restartProcedural();
                    check(radiusOf(helper, planet(used)) == before[0], "a used planet followed the new version");
                    check(radiusOf(helper, planet(free)) == before[1] + 5000, "an unused planet did not follow the new version");
                    check(service(helper).universe().body(star(used)).isPresent(), "its star was lost");
                }))
                .thenExecute(guard(() -> {
                    service(helper).vessels().remove(ship[0].id());
                    for (GalaxyCell cell : List.of(used, free)) {
                        // Rendus au générateur : ce que le jeu avait posé disparaît, la version du générateur revient.
                        for (Id body : List.of(planet(cell), star(cell))) {
                            service(helper).bodies().reset(body);
                        }
                        service(helper).bodies().resetSystem(system(cell));
                    }
                    finish();
                    SpaceServer.get().restartProcedural();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_restart", timeoutTicks = 200)
    public static void restartRebuildsTheSameBodies(GameTestHelper helper) {
        GalaxyCell cell = new GalaxyCell(5400, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        double[] before = new double[1];
        GalacticPos[] position = new GalacticPos[1];
        start(helper, 4)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(centre(helper, cell), 0)))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    before[0] = radiusOf(helper, planet(cell));
                    position[0] = service(helper).universe().system(system(cell)).orElseThrow().position();
                    SpaceServer.get().restartProcedural();
                    check(procedural(helper).realized().contains(cell), "the cell was forgotten");
                    check(radiusOf(helper, planet(cell)) == before[0], "the planet is not the same after a restart");
                    check(service(helper).universe().system(system(cell)).orElseThrow().position().equals(position[0]),
                            "the system is elsewhere after a restart");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_absent", timeoutTicks = 200)
    public static void anAbsentGeneratorKeepsTheCells(GameTestHelper helper) {
        GalaxyCell ghost = new GalaxyCell(5500, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        start(helper, 4)
                .thenExecute(guard(() -> {
                    // Une cellule faite par le générateur d'un mod qu'on a retiré.
                    new RealizedCells(SpaceServer.get().simulation().store())
                            .add(new RealizedCells.Entry(ghost, GHOST, 3), 0);
                    SpaceServer.get().restartProcedural();
                    check(procedural(helper).realized().contains(ghost), "the cell of an absent generator was dropped");
                    check(service(helper).universe().body(planet(ghost)).isEmpty(), "bodies came from nowhere");
                    // Choisir un générateur que personne ne déclare : refus net, et rien n'est changé.
                    Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, GHOST.toString());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(centre(helper, ghost), 1)))
                .thenExecute(guard(() -> {
                    check(made[0].isCompletedExceptionally(), "an absent generator was accepted");
                    try {
                        made[0].join();
                    } catch (CompletionException e) {
                        check(e.getCause() instanceof SpaceRefusedException refused
                                && refused.reason().equals(SpaceRefusedException.UNREACHABLE),
                                "wrong refusal: " + e.getCause());
                    }
                    check(procedural(helper).realized().contains(ghost), "the cell went away");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_limit", timeoutTicks = 300)
    public static void maxCellsIsEnforced(GameTestHelper helper) {
        GalaxyCell centre = new GalaxyCell(5600, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        int[] before = new int[1];
        start(helper, 30)
                .thenExecute(guard(() -> {
                    before[0] = procedural(helper).realized().size();
                    Settings.hold(SpaceConfig.PROCEDURAL_MAX_CELLS, before[0] + 2);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(centre(helper, centre), 1)))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 2, "two cells were allowed, " + count(made[0]) + " were made");
                    check(procedural(helper).realized().size() == before[0] + 2, "the limit was passed");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_none", timeoutTicks = 100)
    public static void noGeneratorNothingHappens(GameTestHelper helper) {
        int[] before = new int[2];
        CompletableFuture<Integer>[] made = newFuture();
        helper.startSequence()
                .thenExecute(guard(Settings::reset))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = procedural(helper).realized().size();
                    before[1] = service(helper).universe().bodies().size();
                    made[0] = procedural(helper).realize(centre(helper, new GalaxyCell(5700, 0, 0)), 1);
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 0, "something was made without a generator");
                    check(procedural(helper).realized().size() == before[0], "cells appeared");
                    check(service(helper).universe().bodies().size() == before[1], "bodies appeared");
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_several", timeoutTicks = 300)
    public static void severalGeneratorsServeTogether(GameTestHelper helper) {
        GalaxyCell cell = new GalaxyCell(5800, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        start(helper, 1)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, STARS + ", " + MOONS)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    check(procedural(helper).generators().equals(List.of(STARS, MOONS)),
                            "serving generators: " + procedural(helper).generators());
                    made[0] = procedural(helper).realize(centre(helper, cell), 0);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 1, "one cell was filled, " + count(made[0]) + " counted");
                    check(has(helper, planet(cell)), "the stars of the first generator are missing");
                    check(has(helper, rock("moons", cell)), "the moons of the second generator are missing");
                    check(procedural(helper).realized(STARS).contains(cell), "the first is not recorded");
                    check(procedural(helper).realized(MOONS).contains(cell), "the second is not recorded");
                    SpaceServer.get().restartProcedural();
                    check(has(helper, planet(cell)) && has(helper, rock("moons", cell)), "a restart lost one");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_named", timeoutTicks = 300)
    public static void aModRealizesWithTheGeneratorItNames(GameTestHelper helper) {
        GalaxyCell cell = new GalaxyCell(5810, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        // Aucun réglage : le mod n'a besoin de rien pour se servir de son générateur.
        start(helper, 4)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, "")))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(MOONS, centre(helper, cell), 0)))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 1, "the named generator made " + count(made[0]) + " cell(s)");
                    check(has(helper, rock("moons", cell)), "its bodies are missing");
                    check(!has(helper, planet(cell)), "another generator ran");
                    made[0] = procedural(helper).realize(MOONS, centre(helper, cell), 0);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the second request")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 0, "the same cell was made twice");
                    // Ce qu'un mod a fait à la main n'empêche pas le générateur du réglage de remplir la cellule.
                    Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, STARS.toString());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> made[0] = procedural(helper).realize(centre(helper, cell), 0)))
                .thenWaitUntil(guard(() -> done(made[0], "the automatic request")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 1, "the setting's generator skipped a cell a mod had used");
                    check(has(helper, planet(cell)) && has(helper, rock("moons", cell)), "one of the two is missing");
                    CompletableFuture<Integer> absent = procedural(helper).realize(GHOST, centre(helper, cell), 0);
                    check(absent.isCompletedExceptionally(), "an absent generator was accepted by name");
                    finish();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "procedural_automatic", timeoutTicks = 300)
    public static void aGeneratorCanServeWithoutTheSettingAndBeExcluded(GameTestHelper helper) {
        GalaxyCell served = new GalaxyCell(5820, 0, 0);
        GalaxyCell excluded = new GalaxyCell(5821, 0, 0);
        CompletableFuture<Integer>[] made = newFuture();
        start(helper, 4)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.PROCEDURAL_GENERATOR, "")))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    cometsServe = true;
                    check(procedural(helper).generators().equals(List.of(COMETS)),
                            "serving generators: " + procedural(helper).generators());
                    made[0] = procedural(helper).realize(centre(helper, served), 0);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the realization")))
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 1 && has(helper, rock("comets", served)), "the automatic one did not serve");
                    Settings.hold(SpaceConfig.PROCEDURAL_EXCLUDED_GENERATORS, COMETS.toString());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    check(procedural(helper).generators().isEmpty(), "an excluded generator still serves");
                    made[0] = procedural(helper).realize(centre(helper, excluded), 0);
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    check(count(made[0]) == 0 && !has(helper, rock("comets", excluded)), "it made a cell all the same");
                    finish();
                }))
                .thenSucceed();
    }

    @SuppressWarnings("unchecked")
    private static CompletableFuture<Integer>[] newFuture() {
        return new CompletableFuture[1];
    }
}
