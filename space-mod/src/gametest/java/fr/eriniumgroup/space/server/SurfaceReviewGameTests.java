package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SurfaceStates;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.gametest.Logs;
import fr.eriniumgroup.space.gametest.Rescue;
import fr.eriniumgroup.space.gametest.Settings;
import fr.eriniumgroup.space.gametest.TestPlayers;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * La relecture indépendante de la tâche 10 (surfaces à la demande), côté entrailles du serveur : le joueur qui revient dans un
 * monde déchargé (I1), la pression des plafonds {@code dimensions.maxLoaded} / {@code dimensions.maxCreated} (I2), un
 * déchargement rejugé en fin de tick (I4), un véhicule qui tourne autour (M1), une création interrompue (M6), des lois
 * qu'un opérateur a retirées (M8), ce qui retient un monde (passage, trajet), le facteur d'approche, la descente qui attend son
 * monde, et la mesure des chemins chauds (I3). Essayés dans le paquet du serveur, dont {@link SpaceServer#surfaces()} et les
 * services ne sont pas publics. Ne lèvent que des assertions de l'essai : une autre exception arrêterait tout le serveur d'essai.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class SurfaceReviewGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id TEMPLATE = new Id(EriniumSpace.ID, "seed_probe");
    private static final Id ZONE = new Id(EriniumSpace.ID, "test_zone");
    private static final Id HULL = new Id(EriniumSpace.ID, "test_hull");
    private static final Id SHIP = new Id(EriniumSpace.ID, "test_ship");
    private static final Id FIXED = new Id(EriniumSpace.ID, "fixed");

    private SurfaceReviewGameTests() {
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

    private static <T> T get(CompletableFuture<T> future) {
        check(future.isDone(), "the request is not done");
        try {
            return future.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static void done(CompletableFuture<?> future, String what) {
        check(future.isDone(), what + " is not done yet");
    }

    /** La raison du refus d'une demande qui devait échouer. */
    private static Id refusal(CompletableFuture<?> future) {
        check(future.isDone(), "the request is not done");
        check(future.isCompletedExceptionally(), "the request did not fail");
        try {
            future.join();
        } catch (CompletionException e) {
            check(e.getCause() instanceof SpaceRefusedException, "the request failed with " + e.getCause());
            return ((SpaceRefusedException) e.getCause()).reason();
        } catch (java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request was cancelled");
        }
        throw new GameTestAssertException("a failed request returned");
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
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

    /** Un astre d'essai, fils de la maison, dont la surface demande son monde à un modèle. */
    private static Body body(String name, Consumer<Surface.Builder> more) {
        Surface.Builder surface = Surface.builder(Surface.MAIN, world(name)).box(new Box(-200, 0, -200, 200, 255, 200))
                .heights(120, 200).template(TEMPLATE);
        more.accept(surface);
        return Body.builder(rock(name)).radius(1000).parent(HOME).surface(surface.build()).build();
    }

    private static Body body(String name) {
        return body(name, surface -> {
        });
    }

    private static Surface main(String name) {
        return SpaceServer.get().universe().universe().body(rock(name)).orElseThrow().surface(Surface.MAIN).orElseThrow();
    }

    /** Remet l'astre, ses véhicules et son monde en l'état d'avant l'essai. */
    private static void clean(SpaceService service, String name) {
        try {
            service.vessels().all().stream().filter(vessel -> vessel.state() instanceof VesselState.Landed landed
                    && landed.body().equals(rock(name))
                    || vessel.state() instanceof VesselState.Flying flying && flying.around().equals(Ref.body(rock(name)))
                    || vessel.state() instanceof VesselState.Travelling leg && leg.to().asSurface()
                            .map(point -> point.body().equals(rock(name))).orElse(false))
                    .forEach(vessel -> service.vessels().remove(vessel.id()));
        } finally {
            service.bodies().remove(rock(name), RemovalPolicy.REATTACH_TO_PARENT);
            service.dimensions().remove(key(name));
            SpaceServer.get().surfaces().forget(rock(name), Surface.MAIN);
        }
    }

    /** Des réglages d'essai posés, attendus en place et deux ticks de plus (ne rien faire dans le tick où ils se posent). */
    private static GameTestSequence start(GameTestHelper helper, Runnable hold) {
        return helper.startSequence()
                .thenExecute(guard(() -> {
                    Settings.reset();
                    hold.run();
                }))
                .thenWaitUntil(guard(() -> check(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2);
    }

    private static GameTestSequence change(GameTestSequence sequence, Runnable hold) {
        return sequence.thenExecute(guard(hold))
                .thenWaitUntil(guard(() -> check(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2);
    }

    private static ChunkHold pin(SpaceService service, String name) {
        return service.chunks().request(world(name)).chunks(0, 0, 0, 0).owner(UUID.randomUUID()).hold();
    }

    private static Vessel flyingAt(SpaceService service, String name, double metres) {
        Vessel vessel = service.vessels().request(SHIP).at(Destination.orbit(HOME)).create();
        SpaceServer.get().vessels().setState(vessel.id(), new VesselState.Flying(Ref.body(rock(name)),
                new Vec3d(0, metres, 0), Quat.IDENTITY, Vec3d.ZERO, new WorldPos(ZONE, Vec3d.ZERO, Quat.IDENTITY)));
        return vessel;
    }

    private static Vessel landedOn(SpaceService service, String name) {
        return service.vessels().request(HULL).landed(rock(name), Surface.MAIN,
                new WorldPos(world(name), new Vec3d(5.5, 100, 5.5), Quat.IDENTITY)).create();
    }

    // I1 : un joueur qui revient dans un monde déchargé

    /**
     * Un joueur déconnecté dans le monde d'une surface que le moteur a ensuite déchargé (personne n'y est plus) revient dans ce
     * monde, rouvert à sa connexion, et non au point d'apparition de l'Overworld. Connexion réelle : Minecraft lit ses données,
     * Forge publie {@code LoadFromFile}, le moteur rouvre le monde avant que {@code placeNewPlayer} le cherche.
     */
    @GameTest(template = "empty", batch = "surfReviewLogin", timeoutTicks = 900)
    public static void aPlayerWhoLeftAnUnloadedSurfaceWorldComesBackToIt(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        UUID who = UUID.randomUUID();
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[1];
        ServerPlayer[] player = new ServerPlayer[2];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("login")));
                    made[0] = service.surfaces().prepare(rock("login"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    player[0] = TestPlayers.connected(helper, who);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].teleportTo(get(made[0]), 8.5, 150, 8.5, 90, 0);
                    check(player[0].level() == get(made[0]), "the player is not in the world of the surface");
                    // Il se déconnecte : ses données disent ce monde.
                    server.getPlayerList().remove(player[0]);
                    unloaded[0] = service.surfaces().unload(rock("login"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(unloaded[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(get(unloaded[0]) && server.getLevel(key("login")) == null, "the world with no one left was not unloaded");
                    player[1] = TestPlayers.connected(helper, who);
                    check(player[1].level().dimension().equals(key("login")), "the player came back in "
                            + player[1].level().dimension().location() + " and not in the world he left");
                    check(server.getLevel(key("login")) != null, "the world was not reopened");
                    server.getPlayerList().remove(player[1]);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    clean(service, "login");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Un joueur dont le lit est dans le monde d'une surface déchargé : à sa mort le moteur rouvre ce monde (avant que le
     * joueur clique « réapparaître »), et à la réapparition même, un monde déchargé entre-temps est rouvert à la volée ; le
     * joueur renaît à son lit, pas au point d'apparition.
     */
    @GameTest(template = "empty", batch = "surfReviewLogin", timeoutTicks = 900)
    public static void aBedInAnUnloadedSurfaceWorldIsReopenedForTheRespawn(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] unloaded = new CompletableFuture[2];
        ServerPlayer[] player = new ServerPlayer[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("bed")));
                    made[0] = service.surfaces().prepare(rock("bed"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].setRespawnPosition(key("bed"), new BlockPos(8, 250, 8), 0f, true, false);
                    unloaded[0] = service.surfaces().unload(rock("bed"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(unloaded[0], "the first unload")))
                .thenExecute(guard(() -> {
                    check(get(unloaded[0]) && server.getLevel(key("bed")) == null, "the world was not unloaded");
                    // Il meurt : l'écran de mort dure, le monde de son lit se rouvre à la fin du tick.
                    MinecraftForge.EVENT_BUS.post(new LivingDeathEvent(player[0], player[0].damageSources().generic()));
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("bed")) != null,
                        "the world of the bed was not reopened when the player died")))
                // Déchargé de nouveau avant le clic : la réapparition le rouvre elle-même.
                .thenExecute(guard(() -> unloaded[1] = service.surfaces().unload(rock("bed"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(unloaded[1], "the second unload")))
                .thenExecute(guard(() -> {
                    check(get(unloaded[1]) && server.getLevel(key("bed")) == null, "the world was not unloaded again");
                    Transits.toRespawn(player[0]);
                    check(player[0].level().dimension().equals(key("bed")), "the player respawned in "
                            + player[0].level().dimension().location() + ", not at his bed");
                    server.getPlayerList().remove(player[0]);
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    clean(service, "bed");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // I2 : la pression des plafonds

    /**
     * {@code dimensions.maxLoaded} atteint, demander un monde de surface de plus décharge le monde oisif depuis le plus longtemps
     * (jamais un monde retenu, ici par une prise de chunks) ; sans réglage {@code surfaces.evictWhenFull}, la demande est
     * refusée ({@code limit_reached}) ; réglage remis, elle passe.
     */
    @GameTest(template = "empty", batch = "surfReviewEvict", timeoutTicks = 1800)
    public static void anIdleWorldIsUnloadedToMakeRoomButNeverAHeldOne(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[5];
        ChunkHold[] hold = new ChunkHold[1];
        int[] room = new int[1];
        start(helper, () -> {
            room[0] = (int) SpaceServer.get().dimensions().loadedCount() + 2;
            Settings.hold(SpaceConfig.MAX_LOADED, room[0]);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("ev_a"), body("ev_b"), body("ev_c")));
                    made[0] = service.surfaces().prepare(rock("ev_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("ev_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenExecute(guard(() -> hold[0] = pin(service, "ev_a")))
                .thenIdle(30)
                // Le plafond est atteint : a est tenu, b est oisif. c fait partir b, jamais a.
                .thenExecute(guard(() -> {
                    check(SpaceServer.get().dimensions().loadedCount() == room[0], "the ceiling is not reached: "
                            + SpaceServer.get().dimensions().loadedCount() + " for " + room[0]);
                    made[2] = service.surfaces().prepare(rock("ev_c"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[2], "the third preparation")))
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("ev_a")) != null, "a world held by a chunk hold was evicted");
                    check(server.getLevel(key("ev_b")) == null, "the idle world was not unloaded to make room");
                    check(server.getLevel(key("ev_c")) == get(made[2]), "the new world is not the server's");
                    check(SpaceServer.get().dimensions().loadedCount() == room[0], "the ceiling was passed: "
                            + SpaceServer.get().dimensions().loadedCount());
                    check(service.surfaces().state(rock("ev_b"), Surface.MAIN).lifecycle()
                            == SurfaceLifecycle.GENERATED && !service.surfaces().state(rock("ev_b"), Surface.MAIN).loaded(),
                            "the evicted surface is " + service.surfaces().state(rock("ev_b"), Surface.MAIN));
                    check(SpaceServer.get().dimensionRecords().get(world("ev_b")).map(r -> r.phase() != Phase.REMOVED)
                            .orElse(false), "the evicted world was removed, not only unloaded");
                    service.chunks().release(hold[0].id());
                    clean(service, "ev_a");
                    clean(service, "ev_b");
                    clean(service, "ev_c");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Le réglage {@code surfaces.evictWhenFull} éteint : au plafond, un monde de plus est refusé ({@code limit_reached}) même si
     * un monde oisif pourrait partir ; rallumé, la même demande décharge le plus oisif et passe.
     */
    @GameTest(template = "empty", batch = "surfReviewEvictOff", timeoutTicks = 1800)
    public static void withoutTheSettingNothingIsEvictedAndWithItTheRoomIsMade(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[3];
        int[] room = new int[1];
        GameTestSequence sequence = start(helper, () -> {
            room[0] = (int) SpaceServer.get().dimensions().loadedCount() + 2;
            Settings.hold(SpaceConfig.MAX_LOADED, room[0]);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
            Settings.hold(SpaceConfig.SURFACE_EVICT_WHEN_FULL, false);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("off_a"), body("off_b"), body("off_c")));
                    made[0] = service.surfaces().prepare(rock("off_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("off_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenIdle(30)
                .thenExecute(guard(() -> made[2] = service.surfaces().prepare(rock("off_c"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[2], "the refused preparation")))
                .thenExecute(guard(() -> {
                    check(refusal(made[2]).equals(SpaceRefusedException.LIMIT_REACHED), "the refusal is " + refusal(made[2]));
                    check(server.getLevel(key("off_a")) != null && server.getLevel(key("off_b")) != null,
                            "a world was unloaded with the setting off");
                }));
        change(sequence, () -> Settings.hold(SpaceConfig.SURFACE_EVICT_WHEN_FULL, true))
                .thenExecute(guard(() -> made[2] = service.surfaces().prepare(rock("off_c"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[2], "the preparation with the setting on")))
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("off_c")) == get(made[2]), "the world was not made");
                    check(SpaceServer.get().dimensions().loadedCount() == room[0], "the ceiling is " + room[0] + " and "
                            + SpaceServer.get().dimensions().loadedCount() + " are loaded");
                    clean(service, "off_a");
                    clean(service, "off_b");
                    clean(service, "off_c");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Un monde oisif qui ne se ferme pas (une entité que Minecraft ne sait pas écrire) laisse partir le suivant, et n'est pas
     * redemandé à chaque regard : seulement après une autre période d'oisiveté.
     */
    @GameTest(template = "empty", batch = "surfReviewUnsavable", timeoutTicks = 2400)
    public static void anIdleWorldThatCannotCloseLetsTheNextOneGo(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[3];
        ArmorStand[] stuck = new ArmorStand[1];
        Rescue[] rescue = new Rescue[1];
        Logs[] logs = new Logs[1];
        GameTestSequence sequence = start(helper, () -> {
            Settings.hold(SpaceConfig.MAX_LOADED, (int) SpaceServer.get().dimensions().loadedCount() + 2);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("un_a"), body("un_b"), body("un_c")));
                    made[0] = service.surfaces().prepare(rock("un_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("un_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenExecute(guard(() -> {
                    ChunkPos far = new ChunkPos(1000, 1000);
                    stuck[0] = Rescue.strand(get(made[0]), far);
                    rescue[0] = new Rescue(get(made[0]), far);
                }))
                .thenIdle(30)
                // Oisifs depuis le même tic : c'est a, le premier par son nom, que le moteur choisit d'abord.
                .thenExecute(guard(() -> made[2] = service.surfaces().prepare(rock("un_c"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[2], "the third preparation")))
                .thenExecute(guard(() -> {
                    check(!rescue[0].needed(), "the server was stuck in the saving of the world");
                    check(server.getLevel(key("un_c")) == get(made[2]), "the new world is not the server's");
                    check(server.getLevel(key("un_a")) != null, "the world was closed over an entity it could not write");
                    check(server.getLevel(key("un_b")) == null, "the next idle world was not unloaded");
                    logs[0] = new Logs();
                }));
        change(sequence, () -> {
            Settings.hold(SpaceConfig.SURFACE_WATCH_TICKS, 1);
            Settings.hold(SpaceConfig.UNLOAD_IDLE_SECONDS, 5);
        })
                .thenIdle(350)
                .thenExecute(guard(() -> {
                    logs[0].close();
                    int said = logs[0].said(world("un_a") + " stays loaded");
                    check(said >= 1 && said <= 4, "asked to close " + said + " time(s) in 350 ticks, every 100 at most");
                    stuck[0].discard();
                    clean(service, "un_a");
                    clean(service, "un_b");
                    clean(service, "un_c");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    check(!rescue[0].needed(), "the server was stuck in the saving of the world");
                    rescue[0].close();
                }))
                .thenSucceed();
    }

    /**
     * Un écouteur de l'{@code Unload} d'un monde qui lève n'empêche pas sa fermeture : sa place est libre, et un second monde
     * oisif ne part pas pour la même demande.
     */
    @GameTest(template = "empty", batch = "surfReviewUnloadThrows", timeoutTicks = 2400)
    public static void aWorldClosedDespiteItsListenerIsARoomMade(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[3];
        Consumer<LevelEvent.Unload> failing = event -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(key("fa_a"))) {
                throw new IllegalStateException("a listener that fails");
            }
        };
        start(helper, () -> {
            Settings.hold(SpaceConfig.MAX_LOADED, (int) SpaceServer.get().dimensions().loadedCount() + 2);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("fa_a"), body("fa_b"), body("fa_c")));
                    made[0] = service.surfaces().prepare(rock("fa_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("fa_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenIdle(30)
                // Oisifs depuis le même tic : c'est a, le premier par son nom, que le moteur choisit d'abord.
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.addListener(failing);
                    made[2] = service.surfaces().prepare(rock("fa_c"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[2], "the third preparation")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(failing);
                    boolean first = server.getLevel(key("fa_a")) != null;
                    boolean second = server.getLevel(key("fa_b")) != null;
                    boolean third = server.getLevel(key("fa_c")) != null;
                    clean(service, "fa_a");
                    clean(service, "fa_b");
                    clean(service, "fa_c");
                    Settings.reset();
                    check(third, "the new world is not the server's");
                    check(!first, "the world whose listener failed is still there");
                    check(second, "two worlds were unloaded to make room for one");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Un monde oisif dont la sauvegarde lève reste ouvert ; il est redemandé après une autre période d'oisiveté, pas à chaque
     * regard, et le journal dit pourquoi. Une fois la cause passée, il part.
     */
    @GameTest(template = "empty", batch = "surfReviewSaveThrows", timeoutTicks = 2400)
    public static void anIdleWorldThatCannotBeSavedIsAskedAgainOnlyLater(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        Logs[] logs = new Logs[1];
        int[] asked = new int[1];
        Consumer<LevelEvent.Save> failing = event -> {
            // La sauvegarde de notre déchargement seulement : celle du serveur, elle, l'arrêterait.
            if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(key("sv_a")) && StackWalker
                    .getInstance().walk(calls -> calls.anyMatch(call -> call.getClassName().equals(Worlds.class.getName())))) {
                asked[0]++;
                throw new IllegalStateException("a full disk");
            }
        };
        GameTestSequence sequence = start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("sv_a")));
                    made[0] = service.surfaces().prepare(rock("sv_a"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    get(made[0]);
                    logs[0] = new Logs();
                    MinecraftForge.EVENT_BUS.addListener(failing);
                }));
        change(sequence, () -> {
            Settings.hold(SpaceConfig.SURFACE_WATCH_TICKS, 1);
            Settings.hold(SpaceConfig.UNLOAD_IDLE_SECONDS, 5);
        })
                .thenIdle(350)
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(failing);
                    logs[0].close();
                    check(server.getLevel(key("sv_a")) != null, "the world was closed without being saved");
                    check(asked[0] >= 1 && asked[0] <= 4, "asked to close " + asked[0] + " time(s) in 350 ticks, every 100 at most");
                    int said = logs[0].said("a full disk");
                    check(said == asked[0], "it failed " + asked[0] + " time(s), the log said it " + said);
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("sv_a")) == null, "not unloaded once it can be saved")))
                .thenExecute(guard(() -> {
                    clean(service, "sv_a");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * {@code dimensions.maxCreated} atteint, avec {@code surfaces.reclaimUnvisited} : un monde généré que personne n'a visité ni
     * modifié est retiré (sa surface redevient à générer) et le monde demandé est créé. Réglage éteint, ou monde visité, ou
     * modifié : rien n'est retiré, la demande est refusée. Les blocs d'un monde modifié ne sont jamais en jeu.
     */
    @GameTest(template = "empty", batch = "surfReviewReclaim", timeoutTicks = 2400)
    public static void anUnvisitedWorldIsReclaimedUnderTheCeilingButNeverAVisitedOrModifiedOne(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[6];
        ChunkHold[] hold = new ChunkHold[1];
        int[] ceiling = new int[1];
        GameTestSequence sequence = start(helper, () -> {
            ceiling[0] = (int) SpaceServer.get().dimensions().createdCount() + 3;
            Settings.hold(SpaceConfig.MAX_CREATED, ceiling[0]);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
            Settings.hold(SpaceConfig.SURFACE_RECLAIM_UNVISITED, true);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("rc_m"), body("rc_v"), body("rc_u"), body("rc_d"), body("rc_e")));
                    made[0] = service.surfaces().prepare(rock("rc_m"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("rc_v"), Surface.MAIN);
                    made[2] = service.surfaces().prepare(rock("rc_u"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                    done(made[2], "the third preparation");
                }))
                .thenExecute(guard(() -> {
                    // m est modifié ; v est visité (une prise le retient pendant une surveillance) ; u n'est rien de cela.
                    service.surfaces().markModified(rock("rc_m"), Surface.MAIN);
                    hold[0] = pin(service, "rc_v");
                }))
                .thenIdle(30)
                .thenExecute(guard(() -> {
                    service.chunks().release(hold[0].id());
                    check(SpaceServer.get().dimensions().createdCount() == ceiling[0], "the ceiling is not reached");
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> made[3] = service.surfaces().prepare(rock("rc_d"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[3], "the preparation under the ceiling")));
        sequence.thenExecute(guard(() -> {
            check(server.getLevel(key("rc_d")) == get(made[3]), "the new world is not there");
            check(SpaceServer.get().dimensionRecords().get(world("rc_u")).map(r -> r.phase() == Phase.REMOVED).orElse(true),
                    "the world nobody visited was not removed");
            check(service.surfaces().state(rock("rc_u"), Surface.MAIN).lifecycle() == SurfaceLifecycle.GENERABLE,
                    "its surface is " + service.surfaces().state(rock("rc_u"), Surface.MAIN));
            check(server.getLevel(key("rc_m")) != null && server.getLevel(key("rc_v")) != null,
                    "a modified or visited world was taken");
            check(service.surfaces().state(rock("rc_m"), Surface.MAIN).lifecycle() == SurfaceLifecycle.MODIFIED,
                    "the modified surface is " + service.surfaces().state(rock("rc_m"), Surface.MAIN));
        }));
        // Le plafond est de nouveau atteint (m, v, d) : d n'est pas visité, mais le réglage éteint ne retire rien.
        change(sequence, () -> Settings.hold(SpaceConfig.SURFACE_RECLAIM_UNVISITED, false))
                .thenExecute(guard(() -> made[4] = service.surfaces().prepare(rock("rc_e"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[4], "the refused preparation (setting off)")))
                .thenExecute(guard(() -> {
                    check(refusal(made[4]).equals(SpaceRefusedException.LIMIT_REACHED), "the refusal is " + refusal(made[4]));
                    check(server.getLevel(key("rc_d")) != null, "a world was removed with the setting off");
                    // Réglage allumé, mais d est modifié : rien à reprendre, rien n'est retiré.
                    service.surfaces().markModified(rock("rc_d"), Surface.MAIN);
                }));
        change(sequence, () -> Settings.hold(SpaceConfig.SURFACE_RECLAIM_UNVISITED, true))
                .thenExecute(guard(() -> made[5] = service.surfaces().prepare(rock("rc_e"), Surface.MAIN)))
                .thenWaitUntil(guard(() -> done(made[5], "the refused preparation (nothing to take)")))
                .thenExecute(guard(() -> {
                    check(refusal(made[5]).equals(SpaceRefusedException.LIMIT_REACHED), "the refusal is " + refusal(made[5]));
                    for (String name : List.of("rc_m", "rc_v", "rc_d")) {
                        Optional<DimensionRecord> record = SpaceServer.get().dimensionRecords().get(world(name));
                        check(record.isPresent() && record.get().phase() != Phase.REMOVED && server.getLevel(key(name)) != null,
                                "the world " + name + " was removed: " + record);
                    }
                    check(service.surfaces().state(rock("rc_d"), Surface.MAIN).lifecycle() == SurfaceLifecycle.MODIFIED,
                            "the modified surface fell back");
                    for (String name : List.of("rc_m", "rc_v", "rc_u", "rc_d", "rc_e")) {
                        clean(service, name);
                    }
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Le même écouteur qui lève, à la reprise d'un monde jamais visité : il est retiré pour de bon, sa place est libre, et un
     * second ne part pas pour la même demande.
     */
    @GameTest(template = "empty", batch = "surfReviewReclaimThrows", timeoutTicks = 2400)
    public static void aWorldReclaimedDespiteItsListenerIsARoomMade(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[3];
        Consumer<LevelEvent.Unload> failing = event -> {
            if (event.getLevel() instanceof ServerLevel level && level.dimension().equals(key("rt_a"))) {
                throw new IllegalStateException("a listener that fails");
            }
        };
        start(helper, () -> {
            Settings.hold(SpaceConfig.MAX_CREATED, (int) SpaceServer.get().dimensions().createdCount() + 2);
            Settings.hold(SpaceConfig.SURFACE_EVICT_GRACE_SECONDS, 0);
            Settings.hold(SpaceConfig.SURFACE_RECLAIM_UNVISITED, true);
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("rt_a"), body("rt_b"), body("rt_c")));
                    made[0] = service.surfaces().prepare(rock("rt_a"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("rt_b"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> {
                    done(made[0], "the first preparation");
                    done(made[1], "the second preparation");
                }))
                .thenIdle(30)
                // Oisifs depuis le même tic : c'est a, le premier par son nom, que le moteur choisit d'abord.
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.addListener(failing);
                    made[2] = service.surfaces().prepare(rock("rt_c"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[2], "the third preparation")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(failing);
                    Optional<Phase> first = SpaceServer.get().dimensionRecords().get(world("rt_a")).map(DimensionRecord::phase);
                    SurfaceLifecycle surface = service.surfaces().state(rock("rt_a"), Surface.MAIN).lifecycle();
                    boolean second = server.getLevel(key("rt_b")) != null;
                    boolean third = server.getLevel(key("rt_c")) != null;
                    clean(service, "rt_a");
                    clean(service, "rt_b");
                    clean(service, "rt_c");
                    Settings.reset();
                    check(first.equals(Optional.of(Phase.REMOVED)), "the world whose listener failed is " + first);
                    check(surface == SurfaceLifecycle.GENERABLE, "its surface is " + surface);
                    check(second, "two worlds were removed to make room for one");
                    check(third, "the new world is not the server's");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // I4 : un déchargement rejugé à son exécution

    /** Un véhicule posé dans le tick où le déchargement a été accepté : à la fin du tick le monde est rejugé, il reste. */
    @GameTest(template = "empty", batch = "surfReviewUnload", timeoutTicks = 600)
    public static void anUnloadIsJudgedAgainAtTheEndOfTheTick(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        ServerLevel[] level = new ServerLevel[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("late")));
                    made[0] = service.surfaces().prepare(rock("late"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    level[0] = get(made[0]);
                    asked[0] = service.surfaces().unload(rock("late"), Surface.MAIN);
                    landedOn(service, "late");
                }))
                .thenWaitUntil(guard(() -> done(asked[0], "the unload")))
                .thenExecute(guard(() -> {
                    check(!get(asked[0]), "a world a vehicle landed on in the same tick was unloaded");
                    check(server.getLevel(key("late")) == level[0], "the world was closed under the vehicle");
                    clean(service, "late");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** Préparer un monde dans le tick d'un déchargement accepté défait ce déchargement : le monde rendu n'est pas fermé dessous. */
    @GameTest(template = "empty", batch = "surfReviewUnload", timeoutTicks = 600)
    public static void aPrepareInTheSameTickCancelsAPendingUnload(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[2];
        CompletableFuture<Boolean>[] asked = new CompletableFuture[1];
        ServerLevel[] level = new ServerLevel[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("again")));
                    made[0] = service.surfaces().prepare(rock("again"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    level[0] = get(made[0]);
                    asked[0] = service.surfaces().unload(rock("again"), Surface.MAIN);
                    made[1] = service.surfaces().prepare(rock("again"), Surface.MAIN);
                    check(made[1].isDone() && get(made[1]) == level[0], "preparing a loaded world gave another");
                }))
                .thenWaitUntil(guard(() -> done(asked[0], "the unload")))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    check(!get(asked[0]), "the unload went through although the world was asked again in the same tick");
                    check(server.getLevel(key("again")) == level[0], "the world handed out was closed");
                    clean(service, "again");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // M1 : un véhicule qui tourne autour tient le monde ouvert

    /**
     * Un véhicule en vol à moins de {@code surfaces.prepareFactor} rayons de l'astre tient ouvert le monde de sa surface : sans
     * cela, le monde se déchargerait au repos sous lui et reviendrait une seconde plus tard, sans cesse. Parti, il se décharge.
     */
    @GameTest(template = "empty", batch = "surfReviewNear", timeoutTicks = 1500)
    public static void aVehicleFlyingNearKeepsTheWorldOfItsBodyOpen(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        ServerLevel[] level = new ServerLevel[1];
        start(helper, () -> Settings.hold(SpaceConfig.UNLOAD_IDLE_SECONDS, 1))
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("orbit")));
                    made[0] = service.surfaces().prepare(rock("orbit"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    level[0] = get(made[0]);
                    flyingAt(service, "orbit", 2500);
                }))
                .thenIdle(100)
                .thenExecute(guard(() -> {
                    check(server.getLevel(key("orbit")) == level[0], "the world of a body a vehicle flies around was closed "
                            + "and opened again");
                    service.vessels().all().stream().filter(v -> v.state() instanceof VesselState.Flying)
                            .forEach(v -> service.vessels().remove(v.id()));
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("orbit")) == null,
                        "the world stayed loaded after the vehicle left")))
                .thenExecute(guard(() -> {
                    clean(service, "orbit");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * {@code surfaces.prepareFactor} dit jusqu'où l'on est « proche » : à 1,5 rayon, un véhicule à 2,5 rayons ne fait rien
     * venir ; à 4 rayons il le fait.
     */
    @GameTest(template = "empty", batch = "surfReviewFactor", timeoutTicks = 900)
    public static void thePrepareFactorSetsHowNearIsNear(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        Vessel[] ship = new Vessel[1];
        start(helper, () -> Settings.hold(SpaceConfig.SURFACE_PREPARE_FACTOR, 1.5))
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("factor")));
                    ship[0] = flyingAt(service, "factor", 2500);
                }))
                .thenIdle(70)
                .thenExecute(guard(() -> check(server.getLevel(key("factor")) == null,
                        "a vehicle at 2.5 radii made the world with a factor of 1.5")))
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.SURFACE_PREPARE_FACTOR, 4.0)))
                .thenWaitUntil(guard(() -> check(Settings.settled(), "the settings are not in place yet")))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("factor")) != null,
                        "a vehicle at 2.5 radii did not make the world with a factor of 4")))
                .thenExecute(guard(() -> {
                    service.vessels().remove(ship[0].id());
                    clean(service, "factor");
                    Settings.reset();
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // M6, M8 : la mise en place d'un monde et ses lois

    /**
     * Un monde que l'arrêt a surpris entre son ouverture et son état (le moteur le rouvre, l'état manque) reçoit à la
     * surveillance suivante son point d'apparition, ses lois et son état.
     */
    @GameTest(template = "empty", batch = "surfReviewSetup", timeoutTicks = 600)
    public static void anInterruptedCreationIsFinishedAtTheNextWatch(GameTestHelper helper) {
        SpaceService service = service(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("setup", surface -> surface.arrival(12, -7)
                            .clock(new LawRef(FIXED, "{\"time\":4321}")))));
                    made[0] = service.surfaces().prepare(rock("setup"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[0]);
                    BlockPos spawn = level.getSharedSpawnPos();
                    check(spawn.getX() == 12 && spawn.getY() == 120 && spawn.getZ() == -7, "the spawn is " + spawn);
                    check(service.dimensions().info(key("setup")).orElseThrow().clock().equals(Optional.of(FIXED)),
                            "the clock is " + service.dimensions().info(key("setup")).orElseThrow().clock());
                    // L'arrêt a surpris la création : ni point d'apparition, ni lois, ni état.
                    level.setDefaultSpawnPos(BlockPos.ZERO, 0f);
                    service.dimensions().setClock(key("setup"), null, new CompoundTag());
                    SpaceServer.get().surfaces().forget(rock("setup"), Surface.MAIN);
                    check(SpaceServer.get().surfaces().stored(rock("setup"), Surface.MAIN).isEmpty(), "the state is still written");
                    SpaceServer.get().surfaces().watch();
                    BlockPos after = level.getSharedSpawnPos();
                    check(after.getX() == 12 && after.getY() == 120 && after.getZ() == -7, "the spawn is " + after
                            + " after the watch");
                    check(service.dimensions().info(key("setup")).orElseThrow().clock().equals(Optional.of(FIXED)),
                            "the clock is " + service.dimensions().info(key("setup")).orElseThrow().clock() + " after the watch");
                    check(SpaceServer.get().surfaces().stored(rock("setup"), Surface.MAIN).orElse(null)
                            == SurfaceStates.Stage.GENERATED, "the state is "
                                    + SpaceServer.get().surfaces().stored(rock("setup"), Surface.MAIN));
                    clean(service, "setup");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /**
     * Une loi qu'un opérateur a retirée d'un monde n'est pas reposée par un rechargement des définitions tant que la déclaration
     * de la surface n'a pas changé ; changée, elle l'est.
     */
    @GameTest(template = "empty", batch = "surfReviewLaws", timeoutTicks = 600)
    public static void aLawAnOperatorRemovedIsNotLaidAgainUnlessTheDeclarationChanges(GameTestHelper helper) {
        SpaceService service = service(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("laws", surface -> surface.clock(new LawRef(FIXED, "{\"time\":4321}")))));
                    made[0] = service.surfaces().prepare(rock("laws"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    check(service.dimensions().info(key("laws")).orElseThrow().clock().equals(Optional.of(FIXED)),
                            "the declared law was not laid");
                    service.dimensions().setClock(key("laws"), null, new CompoundTag());
                    check(service.dimensions().info(key("laws")).orElseThrow().clock().isEmpty(), "the law was not removed");
                    SpaceServer.get().surfaces().dataReloaded();
                    SpaceServer.get().surfaces().watch();
                    check(service.dimensions().info(key("laws")).orElseThrow().clock().isEmpty(),
                            "a law an operator removed was laid again");
                    // La déclaration change : la nouvelle est posée.
                    service.bodies().put(List.of(body("laws", surface -> surface.clock(new LawRef(FIXED, "{\"time\":5000}")))));
                    SpaceServer.get().surfaces().dataReloaded();
                    SpaceServer.get().surfaces().watch();
                    check(service.dimensions().info(key("laws")).orElseThrow().clock().equals(Optional.of(FIXED)),
                            "a changed declaration was not laid");
                    clean(service, "laws");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // Ce qui retient un monde, jugé par le moteur de surfaces

    /**
     * Un passage en cours vers le monde, puis un véhicule en route vers sa surface, le retiennent : la raison est celle de
     * {@code Surfaces.blocker}, que le déchargement au repos, l'éviction et le retrait jugent tous.
     */
    @GameTest(template = "empty", batch = "surfReviewBlock", timeoutTicks = 900)
    public static void aPassageAndAVehicleOnItsWayAreReasonsToKeepTheWorld(GameTestHelper helper) {
        SpaceService service = service(helper);
        CompletableFuture<ServerLevel>[] made = new CompletableFuture[1];
        boolean[] stays = {true};
        ArmorStand[] stand = new ArmorStand[1];
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    service.bodies().put(List.of(body("reasons")));
                    made[0] = service.surfaces().prepare(rock("reasons"), Surface.MAIN);
                }))
                .thenWaitUntil(guard(() -> done(made[0], "the preparation")))
                .thenExecute(guard(() -> {
                    ServerLevel level = get(made[0]);
                    check(SpaceServer.get().surfaces().blocker(main("reasons"), level) == null, "an idle world is held: "
                            + SpaceServer.get().surfaces().blocker(main("reasons"), level));
                    BlockPos from = helper.absolutePos(new BlockPos(2, 2, 2));
                    stand[0] = new ArmorStand(helper.getLevel(), from.getX() + 0.5, from.getY(), from.getZ() + 0.5);
                    stand[0].setNoGravity(true);
                    helper.getLevel().addFreshEntity(stand[0]);
                    service.transits().request(level, new BlockPos(8, 150, 8)).passengers(List.of(stand[0]))
                            .validIf(entity -> stays[0]).mover(who -> {
                            }).start();
                    check(service.transits().pending(stand[0].getUUID()), "no passage started");
                    String why = SpaceServer.get().surfaces().blocker(main("reasons"), level);
                    check(why != null && why.contains("passage"), "a passage under way to the world is not a reason: " + why);
                    stays[0] = false;
                }))
                .thenWaitUntil(guard(() -> check(!service.transits().pending(stand[0].getUUID()), "the passage is not over")))
                .thenExecute(guard(() -> {
                    stand[0].discard();
                    ServerLevel level = get(made[0]);
                    check(SpaceServer.get().surfaces().blocker(main("reasons"), level) == null, "the world is held after the "
                            + "passage: " + SpaceServer.get().surfaces().blocker(main("reasons"), level));
                    Vessel ship = service.vessels().request(HULL).at(Destination.orbit(HOME)).create();
                    service.vessels().travel(ship.id(), Destination.surface(rock("reasons"), Surface.MAIN, 40, -24));
                    check(service.vessels().get(ship.id()).orElseThrow().state() instanceof VesselState.Travelling,
                            "the vehicle is not on its way");
                    String why = SpaceServer.get().surfaces().blocker(main("reasons"), level);
                    check(why != null && why.contains("on its way"), "a vehicle on its way to the surface is not a reason: "
                            + why);
                    service.vessels().remove(ship.id());
                    check(SpaceServer.get().surfaces().blocker(main("reasons"), level) == null,
                            "the world is held after the vehicle was removed");
                    clean(service, "reasons");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    // La descente qui attend son monde

    /**
     * La descente d'un engin en vol vers un astre dont le monde n'existe pas encore est « occupée » tant que le monde se prépare
     * (redemandée au tour suivant sans nouvel événement) ; un astre dont le monde ne peut pas se faire la refuse.
     */
    @GameTest(template = "empty", batch = "surfReviewDescent", timeoutTicks = 600)
    public static void aDescentWaitsForTheWorldTheEngineIsMaking(GameTestHelper helper) {
        SpaceService service = service(helper);
        MinecraftServer server = server(helper);
        start(helper, () -> {
        })
                .thenExecute(guard(() -> {
                    // Un astre sans modèle ni fournisseur, dont le monde n'existe pas : rien ne peut le faire.
                    Body nothing = Body.builder(rock("descent_none")).radius(1000).parent(HOME)
                            .surface(Surface.builder(Surface.MAIN, world("descent_none"))
                                    .box(new Box(-200, 0, -200, 200, 255, 200)).heights(120, 200).build()).build();
                    service.bodies().put(List.of(body("descent"), nothing));
                    Vessel first = flyingAt(service, "descent", 5000);
                    Vessel second = flyingAt(service, "descent_none", 5000);
                    check(server.getLevel(key("descent")) == null, "the world exists already");
                    check(enter(first, "descent").equals("BUSY"), "the descent towards a world being made is " + enter(first, "descent"));
                    check(SpaceServer.get().surfaces().preparingCount() > 0, "the world is not being prepared");
                    check(enter(second, "descent_none").equals("REFUSED"), "the descent towards a world nothing can make is "
                            + enter(second, "descent_none"));
                }))
                .thenWaitUntil(guard(() -> check(server.getLevel(key("descent")) != null, "the world is not made yet")))
                .thenExecute(guard(() -> {
                    service.vessels().all().stream().filter(v -> v.state() instanceof VesselState.Flying)
                            .forEach(v -> service.vessels().remove(v.id()));
                    clean(service, "descent");
                    clean(service, "descent_none");
                }))
                .thenIdle(3)
                .thenSucceed();
    }

    /** {@code Atmospheres.enterFromFlight} (privée) pour le véhicule en vol autour de cet astre ; le nom du résultat. */
    private static String enter(Vessel vessel, String name) {
        try {
            FleetVessel record = SpaceServer.get().vessels().flying().stream().filter(v -> v.id().equals(vessel.id()))
                    .findFirst().orElseThrow();
            Method method = Atmospheres.class.getDeclaredMethod("enterFromFlight", FleetVessel.class, Body.class);
            method.setAccessible(true);
            Object outcome = method.invoke(SpaceServer.get().atmospheres(), record,
                    SpaceServer.get().universe().universe().body(rock(name)).orElseThrow());
            return String.valueOf(outcome);
        } catch (ReflectiveOperationException e) {
            throw new GameTestAssertException("enterFromFlight: " + e);
        }
    }

    // I3 : mesure des chemins chauds avec beaucoup d'astres

    /**
     * La mesure du plan (tâche 11) : avec 1 000 puis 5 000 astres engendrés qui ont chacun une surface à modèle, le coût d'un
     * bloc posé ({@code Surfaces.blockChanged}, à chaque bloc posé ou cassé dans tous les mondes), d'un tour de surveillance
     * ({@code Surfaces.watch}, une fois par seconde) et d'un tick d'atmosphères ({@code Atmospheres.tick}), une valeur chacun dans
     * le journal (ligne {@code [surface-measure]}). Ce n'est pas un seuil : la machine fait varier le temps. N'emploie que ce
     * qui existe avant et après la correction, pour que le même essai mesure les deux.
     */
    @GameTest(template = "empty", batch = "surfMeasure", timeoutTicks = 1200)
    public static void measureTheHotPathsWithManyBodies(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        try {
            for (int total : new int[] {1000, 5000}) {
                List<StarSystem> systems = new ArrayList<>();
                List<Body> bodies = new ArrayList<>();
                int perSystem = 50;
                for (int i = 0; i < total / perSystem; i++) {
                    Id id = new Id("measure", "s" + i);
                    systems.add(StarSystem.builder(id).position(new GalacticPos(i, 0, 0)).build());
                    Id star = new Id("measure", "s" + i + "/star");
                    bodies.add(Body.builder(star).system(id).radius(7e8).build());
                    for (int j = 1; j < perSystem; j++) {
                        bodies.add(Body.builder(new Id("measure", "s" + i + "/b" + j)).system(id).parent(star).radius(1e6)
                                .motion(Motion.fixed(1e9 + j * 1e6, 0, 0))
                                .surface(Surface.builder(Surface.MAIN, new Id("measure", "w" + i + "_" + j))
                                        .box(new Box(-200, 0, -200, 200, 255, 200)).heights(120, 200).template(TEMPLATE).build())
                                .build());
                    }
                }
                space.universe().procedural(systems, bodies);
                check(space.universe().universe().body(new Id("measure", "s0/b1")).isPresent(), "the bodies are not there");
                int blocks = 20_000;
                int watches = 200;
                for (int i = 0; i < 2000; i++) {
                    space.surfaces().blockChanged(level, pos);
                }
                for (int i = 0; i < 20; i++) {
                    space.surfaces().watch();
                    space.atmospheres().tick();
                }
                long start = System.nanoTime();
                for (int i = 0; i < blocks; i++) {
                    space.surfaces().blockChanged(level, pos);
                }
                long block = System.nanoTime() - start;
                start = System.nanoTime();
                for (int i = 0; i < watches; i++) {
                    space.surfaces().watch();
                }
                long watch = System.nanoTime() - start;
                start = System.nanoTime();
                for (int i = 0; i < watches; i++) {
                    space.atmospheres().tick();
                }
                long atmosphere = System.nanoTime() - start;
                EriniumSpace.LOGGER.info("[surface-measure] {} bodies with a template surface: blockChanged {} us each "
                        + "({} blocks), watch {} us each ({} turns), atmospheres tick {} us each ({} ticks)", total,
                        String.format("%.3f", block / 1000.0 / blocks), blocks, String.format("%.1f", watch / 1000.0 / watches),
                        watches, String.format("%.1f", atmosphere / 1000.0 / watches), watches);
            }
        } finally {
            space.restartProcedural();
        }
        check(space.universe().universe().body(new Id("measure", "s0/b1")).isEmpty(), "the measure bodies stayed");
        helper.succeed();
    }
}
