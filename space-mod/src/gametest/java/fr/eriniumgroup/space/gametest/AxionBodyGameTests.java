package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.VesselBodyAttachedEvent;
import fr.eriniumgroup.space.api.vessels.BodyCause;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.VesselBodyLostEvent;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/** Le corps d'un véhicule posé : une assembly, retrouvée et jamais doublée. Par la seule API des mods. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class AxionBodyGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id OVERWORLD = Id.parse("minecraft:overworld");
    private static final DefinitionRef BUGGY = new DefinitionRef(
            ResourceLocation.fromNamespaceAndPath("axion", "example/buggy"));

    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void aLandedVesselGetsOneAssembly(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 0);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(40)
                .thenExecute(() -> {
                    PilotableBody body = site.body();
                    helper.assertTrue(body.key().equals(site.vessel().bodyKey()), "the link does not name the body");
                    helper.assertTrue(site.crafts().size() == 1, "crafts of the vessel: " + site.crafts().size());
                    site.close();
                })
                .thenSucceed();
    }

    /** Ses chunks déchargés puis rechargés, le véhicule retrouve son engin et n'en fait pas un second. */
    @GameTest(template = "empty", batch = "bodiesReload", timeoutTicks = 2000)
    public static void theSavedBodyIsFoundNotRespawned(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 1);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    site.unforce();
                })
                .thenWaitUntil(() -> site.gone(key[0]))
                .thenIdle(150)
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "an unloaded craft was taken for destroyed");
                    helper.assertTrue(!site.vessel().bodyMissing(), "an unloaded craft was taken for missing");
                    helper.assertTrue(site.vessel().bodyKey().equals(Optional.of(key[0])),
                            "the unload broke the link: " + site.vessel().bodyKey());
                    helper.assertTrue(site.vessel().state() instanceof VesselState.Landed,
                            "state " + site.vessel().state());
                    helper.assertTrue(site.vessels.bodyOf(site.id).isEmpty(), "a body without its craft");
                    site.force();
                })
                .thenWaitUntil(site::embodied)
                .thenIdle(40)
                .thenExecute(() -> {
                    helper.assertTrue(site.body().key().orElseThrow().equals(key[0]), "another craft");
                    helper.assertTrue(site.crafts().size() == 1, "crafts of the vessel: " + site.crafts().size());
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void travelNeverDestroysTheBody(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 2);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    Destination moon = Destination.orbit(Id.parse("eriniumspace:moon"));
                    // Des réglages qui écartent la zone de vol des essais : le véhicule ne peut plus quitter son monde.
                    Settings.hold(SpaceConfig.JOIN_DISTANCE, SpaceConfig.SPLIT_DISTANCE.get() + 1);
                    try {
                        helper.assertTrue(site.vessels.estimate(site.id, moon).isEmpty(), "an estimate to leave");
                        refused(helper, "travel", () -> site.vessels.travel(site.id, moon));
                        refused(helper, "park", () -> site.vessels.park(site.id, moon));
                        refused(helper, "release", () -> site.vessels.release(site.id,
                                new Anchor(Ref.system(StarSystem.DEFAULT), Motion.fixed(0, 0, 0))));
                    } finally {
                        Settings.release(SpaceConfig.JOIN_DISTANCE);
                    }
                    helper.assertTrue(site.body().key().orElseThrow().equals(key[0]), "the body changed");

                    WorldPos next = site.at(8);
                    site.vessels.land(site.id, HOME, Surface.MAIN, next);
                    PilotableBody moved = site.body();
                    helper.assertTrue(moved.key().orElseThrow().equals(key[0]), "moved by making another body");
                    double off = moved.location().position().minus(next.position()).length();
                    helper.assertTrue(off < 1, "the body is " + off + " blocks from where the vessel was put");
                    helper.assertTrue(site.crafts().size() == 1, "crafts of the vessel: " + site.crafts().size());
                })
                .thenIdle(5)
                // Avec la zone, le même corps part dans l'espace avec son véhicule, et en revient.
                .thenExecute(() -> {
                    try {
                        site.vessels.park(site.id, Destination.orbit(Id.parse("eriniumspace:moon")));
                    } catch (SpaceRefusedException e) {
                        helper.fail("park was refused: " + e.getMessage());
                    }
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        site.body().location().dimension().equals(Id.parse("eriniumspace:test_zone")),
                        "still in " + site.body().location().dimension()))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(site.body().key().orElseThrow().equals(key[0]), "another body in space");
                    site.vessels.land(site.id, HOME, Surface.MAIN, site.at(0));
                })
                .thenWaitUntil(() -> helper.assertTrue(site.body().location().dimension().equals(OVERWORLD),
                        "still in " + site.body().location().dimension()))
                .thenExecute(() -> {
                    helper.assertTrue(site.body().key().orElseThrow().equals(key[0]), "another body back");
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void removingTheVesselRemovesTheAssembly(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 3);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    site.vessels.remove(site.id);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(AxionApi.get().assemblies().byId(key[0]).isEmpty(), "the craft stayed");
                    site.close();
                })
                .thenSucceed();
    }

    /** Retiré pendant que son engin n'est pas chargé, un véhicule l'emporte quand même : à son retour. */
    @GameTest(template = "empty", batch = "bodiesRemovedAway", timeoutTicks = 2000)
    public static void theCraftOfARemovedVesselIsRemovedWhenItComesBack(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 4);
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    key[0] = site.body().key().orElseThrow();
                    site.unforce();
                })
                .thenWaitUntil(() -> site.gone(key[0]))
                .thenExecute(() -> {
                    site.vessels.remove(site.id);
                    site.force();
                })
                .thenWaitUntil(site::loaded)
                .thenIdle(60)
                .thenExecute(() -> {
                    helper.assertTrue(AxionApi.get().assemblies().byId(key[0]).isEmpty(), "the craft stayed");
                    site.close();
                })
                .thenSucceed();
    }

    /**
     * Ce qu'un journal d'AxionEngine peut rendre après un arrêt brutal : un second engin au nom d'un véhicule. Il peut porter
     * un chargement, et rien ne dit à qui il est : immobilisé, jamais retiré.
     */
    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void aSecondCraftOfTheSameVesselIsHeld(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 5);
        Assembly[] second = new Assembly[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenIdle(20)
                .thenExecute(() -> {
                    WorldPos at = site.at(8);
                    Assembly copy = AxionApi.get().assemblies().spawn(helper.getLevel(), BUGGY,
                            new Vec3(at.position().x(), at.position().y(), at.position().z()), new Quaternionf());
                    copy.customData().put(EriniumSpace.ID, site.id.toString().getBytes(StandardCharsets.UTF_8));
                    second[0] = copy;
                })
                .thenIdle(30)
                .thenExecute(() -> {
                    boolean stayed = second[0].isValid();
                    List<String> held = stayed ? second[0].freezeCauses() : List.of();
                    UUID copy = second[0].id();
                    Vessel vessel = site.vessel();
                    if (stayed) {
                        second[0].entity().discard();
                    }
                    helper.assertTrue(stayed, "the copy was removed from the world, with what it carries");
                    helper.assertTrue(held.equals(List.of("eriniumspace:duplicate")), "what holds the copy: " + held);
                    helper.assertTrue(vessel.bodyKey().isPresent() && !vessel.bodyKey().get().equals(copy) && !vessel.wrecked(),
                            "the vessel lost its own craft");
                    helper.assertTrue(site.crafts().size() == 1, "crafts of the vessel: " + site.crafts().size());
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void aDestroyedBodyLeavesAWreck(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 6);
        List<UUID> lost = new ArrayList<>();
        Consumer<VesselBodyLostEvent> listener = event -> lost.add(event.vessel().id());
        UUID[] key = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselBodyLostEvent.class,
                            listener);
                    key[0] = site.body().key().orElseThrow();
                    AxionApi.get().assemblies().byId(key[0]).orElseThrow().remove();
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().wrecked(), "not a wreck"))
                .thenIdle(40)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    helper.assertTrue(lost.stream().filter(site.id::equals).count() == 1, "events " + lost);
                    helper.assertTrue(site.vessels.bodyOf(site.id).isEmpty(), "a wreck got a new body by itself");
                    helper.assertTrue(site.crafts().isEmpty(), "crafts of the wreck: " + site.crafts().size());
                    site.vessels.repair(site.id);
                })
                .thenWaitUntil(site::embodied)
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "still a wreck");
                    helper.assertTrue(!site.body().key().orElseThrow().equals(key[0]), "the destroyed body");
                    site.close();
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void anUnknownDefinitionKeepsTheVessel(GameTestHelper helper) {
        if (skipped(helper)) {
            return;
        }
        Site site = new Site(helper, 7);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.NO_CRAFT))
                .thenIdle(40)
                .thenExecute(() -> {
                    Vessel vessel = site.vessel();
                    helper.assertTrue(vessel.state() instanceof VesselState.Landed, "state " + vessel.state());
                    helper.assertTrue(vessel.bodyKey().isEmpty() && !vessel.wrecked()
                            && site.vessels.bodyOf(site.id).isEmpty(), "a body from nowhere");
                    site.close();
                })
                .thenSucceed();
    }

    /** Sans AxionEngine, le véhicule n'a pas de corps et rien n'est tenu pour perdu. */
    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 800)
    public static void withoutAxionEngineAVesselStaysWithoutABody(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            helper.succeed();
            return;
        }
        Site site = new Site(helper, 8);
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> site.land(TestDeclarations.CRAFT))
                .thenIdle(150)
                .thenExecute(() -> {
                    helper.assertTrue(site.vessel().bodyKey().isEmpty() && !site.vessel().wrecked()
                            && site.vessels.bodyOf(site.id).isEmpty(), "a body without AxionEngine");
                    site.close();
                })
                .thenSucceed();
    }

    /**
     * La règle des corps qui durent vaut pour le fournisseur d'un mod, avec ou sans AxionEngine : introuvable n'est pas
     * détruit, et seul le mod déclare la destruction.
     */
    @GameTest(template = "empty", batch = "bodies", timeoutTicks = 2000)
    public static void aLastingBodyThatStaysMissingIsNotAWreck(GameTestHelper helper) {
        Site site = new Site(helper, 9);
        UUID[] old = new UUID[1];
        List<BodyCause> attached = new ArrayList<>();
        Consumer<VesselBodyAttachedEvent> listener = event -> {
            if (event.vessel().id().equals(site.id)) {
                attached.add(event.cause());
            }
        };
        helper.startSequence()
                .thenWaitUntil(site::loaded)
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, VesselBodyAttachedEvent.class,
                            listener);
                    site.land(TestDeclarations.LASTING);
                    // Perdu avant même d'avoir été annoncé aux mods.
                    TestDeclarations.LOST.add(site.id);
                })
                .thenIdle(60)
                .thenExecute(() -> helper.assertTrue(!site.vessel().bodyMissing(), "given up too soon"))
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().bodyMissing(), "still waiting for it"))
                .thenExecute(() -> {
                    helper.assertTrue(!site.vessel().wrecked(), "a body not found is not a destroyed one");
                    helper.assertTrue(TestDeclarations.MADE.stream().filter(site.id::equals).count() == 1,
                            "a second body was made");
                    TestDeclarations.LOST.remove(site.id);
                })
                .thenWaitUntil(() -> helper.assertTrue(!site.vessel().bodyMissing()
                        && site.vessels.bodyOf(site.id).isPresent(), "not taken back"))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(attached.equals(List.of(BodyCause.CREATED)), "a new body is news: " + attached);
                    TestDeclarations.LOST.add(site.id);
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().bodyMissing(), "still waiting for it"))
                .thenExecute(() -> TestDeclarations.LOST.remove(site.id))
                .thenWaitUntil(() -> helper.assertTrue(!site.vessel().bodyMissing()
                        && site.vessels.bodyOf(site.id).isPresent(), "not taken back"))
                .thenIdle(5)
                .thenExecute(() -> {
                    helper.assertTrue(attached.equals(List.of(BodyCause.CREATED, BodyCause.LOADED)),
                            "attached " + attached);
                    TestDeclarations.LOST.add(site.id);
                })
                .thenWaitUntil(() -> helper.assertTrue(site.vessel().bodyMissing(), "still waiting for it"))
                .thenExecute(() -> {
                    old[0] = site.vessel().bodyKey().orElseThrow();
                    TestDeclarations.LOST.remove(site.id);
                    site.vessels.repair(site.id);
                })
                .thenWaitUntil(() -> helper.assertTrue(attached.contains(BodyCause.REPLACED), "attached " + attached))
                .thenExecute(() -> {
                    helper.assertTrue(TestDeclarations.REPLACED.contains(old[0]), "the provider was not told");
                    helper.assertTrue(!site.vessel().bodyKey().orElseThrow().equals(old[0]), "the old body is back");
                    site.vessels.wreck(site.id);
                    helper.assertTrue(site.vessel().wrecked(), "not a wreck when the mod says so");
                    helper.assertTrue(site.vessels.bodyOf(site.id).isEmpty(), "a wreck keeps a body");
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    site.close();
                    helper.assertTrue(!TestDeclarations.REMOVED.contains(site.id),
                            "the provider was told to remove the body of a wreck");
                })
                .thenSucceed();
    }

    static boolean skipped(GameTestHelper helper) {
        if (AxionBridge.ready()) {
            return false;
        }
        helper.succeed();
        return true;
    }

    private static void refused(GameTestHelper helper, String what, Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            helper.assertTrue(e.reason().path().equals("unreachable"), what + " refused with " + e.reason());
            return;
        }
        helper.fail(what + " was not refused");
    }

    /** Un coin du monde à soi, loin des autres essais, dont on tient ou lâche les chunks. */
    static final class Site {
        private final GameTestHelper helper;
        final ServerLevel level;
        final VesselService vessels;
        private final BlockPos centre;
        private final List<ChunkPos> forced = new ArrayList<>();
        private final Chunks.Await wait;
        UUID id;

        Site(GameTestHelper helper, int number) {
            this.helper = helper;
            this.wait = new Chunks.Await(helper);
            this.level = helper.getLevel();
            this.vessels = SpaceApi.require(level.getServer()).vessels();
            this.centre = new BlockPos(6008 + number * 400, 200, -5992);
            Settings.reset();
            force();
        }

        void force() {
            ChunkPos middle = new ChunkPos(centre);
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    ChunkPos chunk = new ChunkPos(middle.x + x, middle.z + z);
                    if (level.setChunkForced(chunk.x, chunk.z, true)) {
                        forced.add(chunk);
                    }
                }
            }
        }

        void unforce() {
            forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
            forced.clear();
        }

        /**
         * Attend que ces engins soient partis avec leurs chunks ; sinon dit ce qui les retient.
         *
         * <p>AxionEngine repose chaque engin à chaque tick, et Minecraft charge alors le chunk où il est : une fois son
         * terrain lu, un engin que plus rien ne charge ne part donc jamais (D26 de {@code BESOINS-AXIONENGINE.md}).
         * Un des quatre derniers chunks lus dans le tick n'est pas redemandé : on lit le sien ici, et l'essai a son
         * propre lot, sans autre engin. À retirer quand D26 est livrée.
         */
        void gone(UUID... crafts) {
            List<Entity> here = Stream.of(crafts).map(level::getEntity).filter(Objects::nonNull).toList();
            here.forEach(craft -> level.getChunkSource().getChunkNow(craft.chunkPosition().x, craft.chunkPosition().z));
            helper.assertTrue(here.isEmpty(), "still loaded: " + here.stream()
                    .map(craft -> Chunks.retained(level, craft.chunkPosition())).toList());
        }

        /** Attend, en temps réel, que les neuf chunks tenus autour du site tournent avec leurs entités. */
        void loaded() {
            wait.until(level, surroundings());
        }

        private List<BlockPos> surroundings() {
            List<BlockPos> around = new ArrayList<>();
            for (int x = -1; x <= 1; x++) {
                for (int z = -1; z <= 1; z++) {
                    around.add(centre.offset(x * 16, 0, z * 16));
                }
            }
            return around;
        }

        WorldPos at(int east) {
            return new WorldPos(OVERWORLD, new Vec3d(centre.getX() + east + 0.5, centre.getY(), centre.getZ() + 0.5),
                    Quat.IDENTITY);
        }

        void land(Id type) {
            floor();
            id = landAt(type, 0);
        }

        /** Un sol à soi, en plein air : le monde des essais a du relief, et un engin pris dans la roche n'a pas de place pour faire descendre. */
        void floor() {
            for (BlockPos floor : BlockPos.betweenClosed(centre.offset(-6, -1, -6), centre.offset(30, -1, 6))) {
                level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
            }
        }

        /** Un véhicule posé sur ce sol, {@code east} blocs à l'est ; l'appelant le retire. */
        UUID landAt(Id type, int east) {
            UUID landed = vessels.request(type).at(Destination.orbit(HOME)).create().id();
            vessels.land(landed, HOME, Surface.MAIN, at(east));
            return landed;
        }

        Vessel vessel() {
            return vessels.get(id).orElseThrow();
        }

        void embodied() {
            PilotableBody body = vessels.bodyOf(id).filter(PilotableBody.class::isInstance)
                    .map(PilotableBody.class::cast).orElse(null);
            helper.assertTrue(body != null && !body.seats().isEmpty(), "no craft yet: " + body);
        }

        PilotableBody body() {
            return (PilotableBody) vessels.bodyOf(id).orElseThrow();
        }

        /** Les engins chargés qui portent la marque de ce véhicule. */
        List<Assembly> crafts() {
            return AxionApi.get().assemblies().all(level).stream()
                    .filter(craft -> craft.isValid() && craft.customData().get(EriniumSpace.ID)
                            .map(bytes -> new String(bytes, StandardCharsets.UTF_8).equals(id.toString()))
                            .orElse(false))
                    .toList();
        }

        void close() {
            if (id != null && vessels.get(id).isPresent()) {
                vessels.remove(id);
            }
            unforce();
        }
    }
}
