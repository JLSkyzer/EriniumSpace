package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SurfaceStates;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les mondes de surface, côté entrailles du serveur (M22, tâche 10) : l'approche d'un véhicule en vol qui fait préparer le
 * monde, la zone qu'un travail de pose verrouille, l'état qui reste dans le magasin. Essayés dans le paquet du serveur,
 * dont {@link SpaceServer#surfaces()}, {@code VesselServiceImpl.setState} et les verrous de pose ne sont pas publics. Ne
 * lèvent que des assertions de l'essai : une autre exception arrêterait tout le serveur d'essai.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SurfaceInternalsGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id TEMPLATE = new Id(EriniumSpace.ID, "seed_probe");
    private static final Id ZONE = new Id(EriniumSpace.ID, "test_zone");

    private SurfaceInternalsGameTests() {
    }

    /** Oublie l'état écrit de la surface principale d'un astre d'essai : les essais des autres classes s'en servent pour finir proprement. */
    public static void forget(Id body) {
        SpaceServer.get().surfaces().forget(body, Surface.MAIN);
    }

    /**
     * Ce qui retient le monde de la surface principale d'un astre d'essai, ou « nothing » : pour que l'échec d'un essai qui attend un
     * déchargement dise pourquoi il n'a pas eu lieu.
     */
    public static String holding(Id body) {
        SpaceServer space = SpaceServer.get();
        Surface surface = space.universe().universe().body(body).flatMap(found -> found.surface(Surface.MAIN)).orElse(null);
        if (surface == null) {
            return "no such surface";
        }
        ServerLevel level = space.server().getLevel(ResourceKey.create(Registries.DIMENSION,
                new ResourceLocation(surface.dimension().namespace(), surface.dimension().path())));
        if (level == null) {
            return "not loaded";
        }
        String reason = space.surfaces().blocker(surface, level);
        return (reason == null ? "nothing" : reason) + " (idle since tick "
                + space.surfaces().lastBusy(surface.dimension()).map(String::valueOf).orElse("?") + ", now "
                + space.server().getTickCount() + ")";
    }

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

    private static Id rock(String name) {
        return new Id(EriniumSpace.ID, "test_rock_" + name);
    }

    private static Id world(String name) {
        return new Id(EriniumSpace.ID, "surf_" + name);
    }

    private static ResourceKey<Level> key(String name) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation(EriniumSpace.ID, "surf_" + name));
    }

    /** Deux astres d'essai ne sont jamais au même endroit : « far » est à cent kilomètres de « near » (sinon un engin proche de l'un l'est de l'autre). */
    private static Body body(String name) {
        return Body.builder(rock(name)).radius(1000).parent(HOME)
                .motion(name.equals("far") ? Motion.fixed(100_000, 0, 0) : Motion.still())
                .surface(Surface.builder(Surface.MAIN, world(name)).box(new Box(-200, 0, -200, 200, 255, 200))
                        .heights(120, 200).template(TEMPLATE).build())
                .build();
    }

    private static void clean(SpaceService service, String name) {
        service.vessels().all().stream().filter(vessel -> vessel.state() instanceof VesselState.Flying flying
                && flying.around().equals(Ref.body(rock(name)))).forEach(vessel -> service.vessels().remove(vessel.id()));
        service.bodies().remove(rock(name), RemovalPolicy.REATTACH_TO_PARENT);
        service.dimensions().remove(key(name));
        forget(rock(name));
    }

    private static Vessel flyingAt(SpaceService service, String name, double metres) {
        Vessel vessel = service.vessels().request(new Id(EriniumSpace.ID, "test_ship")).at(Destination.orbit(HOME)).create();
        SpaceServer.get().vessels().setState(vessel.id(), new VesselState.Flying(Ref.body(rock(name)),
                new Vec3d(0, metres, 0), Quat.IDENTITY, Vec3d.ZERO, new WorldPos(ZONE, Vec3d.ZERO, Quat.IDENTITY)));
        return vessel;
    }

    /**
     * Un véhicule en vol à moins de {@code surfaces.prepareFactor} rayons d'un astre dont la surface n'a pas son monde le fait
     * créer ; un autre, plus loin, non.
     */
    @GameTest(template = "empty", batch = "surfaceApproach", timeoutTicks = 800)
    public static void aVesselApproachingPreparesTheSurface(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        long[] before = new long[1];
        Vessel[] ships = new Vessel[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    // Le facteur d'essai est celui du réglage par défaut : l'essai ne le change pas.
                    check(SpaceConfig.SURFACE_PREPARE_FACTOR.getDefault() == 3d, "the default factor changed");
                    service.bodies().put(List.of(body("near"), body("far")));
                    ships[0] = flyingAt(service, "near", 2500);
                    ships[1] = flyingAt(service, "far", 3600);
                    check(helper.getLevel().getServer().getLevel(key("near")) == null, "the world exists already");
                }))
                .thenWaitUntil(guard(() -> check(helper.getLevel().getServer().getLevel(key("near")) != null,
                        "the world of the near body is not made yet")))
                .thenExecute(guard(() -> {
                    check(helper.getLevel().getServer().getLevel(key("far")) == null,
                            "a vehicle far from the body made its world");
                    check(service.surfaces().state(rock("near"), Surface.MAIN).lifecycle() == SurfaceLifecycle.GENERATED,
                            "the surface is not generated");
                    check(service.surfaces().state(rock("far"), Surface.MAIN).lifecycle() == SurfaceLifecycle.GENERABLE,
                            "the far surface is not generable");
                    before[0] = helper.getLevel().getServer().getTickCount();
                }))
                // Encore une seconde et demie : le véhicule lointain n'a toujours rien fait venir.
                .thenIdle(30)
                .thenExecute(guard(() -> {
                    check(helper.getLevel().getServer().getLevel(key("far")) == null,
                            "the far vehicle made its world after " + (helper.getLevel().getServer().getTickCount() - before[0])
                                    + " ticks");
                    // Le moteur rattache un véhicule en vol à l'astre le plus proche ; la fin de l'essai le retire par son
                    // identifiant : à 2,5 km d'un astre il resterait sinon, et tiendrait ouverts tous les mondes des essais suivants.
                    for (Vessel ship : ships) {
                        service.vessels().remove(ship.id());
                    }
                    clean(service, "near");
                    clean(service, "far");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Un travail de pose qui verrouille une zone du monde le retient : ni déchargeable, ni déchargé. */
    @GameTest(template = "empty", batch = "surfaceLocks", timeoutTicks = 600)
    public static void aConstructionLockKeepsTheWorld(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        UUID job = UUID.randomUUID();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("lock")));
                    made[0] = service.surfaces().prepare(rock("lock"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> check(made[0].isDone(), "the preparation is not done")))
                .thenExecute(guard(() -> {
                    check(service.surfaces().state(rock("lock"), Surface.MAIN).unloadable(), "an idle world is not unloadable");
                    SpaceServer.get().structureLocks().lock(job, world("lock"), new Box(0, 0, 0, 10, 10, 10), true);
                    check(!service.surfaces().state(rock("lock"), Surface.MAIN).unloadable(),
                            "a world with a locked zone is unloadable");
                    asked[0] = service.surfaces().unload(rock("lock"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> check(asked[0].isDone(), "the unload is not done")))
                .thenExecute(guard(() -> {
                    check(!asked[0].join() && helper.getLevel().getServer().getLevel(key("lock")) != null,
                            "a world with a locked zone was unloaded");
                    SpaceServer.get().structureLocks().unlock(job);
                    check(service.surfaces().state(rock("lock"), Surface.MAIN).unloadable(),
                            "the world is not free once the zone is released");
                    clean(service, "lock");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** L'état d'une surface est écrit au magasin du moteur : un nouveau lecteur le retrouve, comme après un redémarrage. */
    @GameTest(template = "empty", batch = "surfaceStates", timeoutTicks = 200)
    public static void theStateIsKeptInTheStore(GameTestHelper helper) {
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        helper.startSequence()
                .thenExecute(guard(() -> {
                    forget(rock("kept_state"));
                    service.bodies().put(List.of(body("kept_state")));
                    SurfaceStates fresh = new SurfaceStates(SpaceServer.get().simulation().store());
                    check(fresh.get(rock("kept_state"), Surface.MAIN).isEmpty(), "a state exists before anything happened");
                    service.surfaces().markModified(rock("kept_state"), Surface.MAIN);
                    SurfaceStates reread = new SurfaceStates(SpaceServer.get().simulation().store());
                    check(reread.get(rock("kept_state"), Surface.MAIN).orElse(null) == SurfaceStates.Stage.MODIFIED,
                            "the reader sees " + reread.get(rock("kept_state"), Surface.MAIN));
                    check(reread.problems().isEmpty(), "problems: " + reread.problems());
                    clean(service, "kept_state");
                }))
                .thenSucceed();
    }
}
