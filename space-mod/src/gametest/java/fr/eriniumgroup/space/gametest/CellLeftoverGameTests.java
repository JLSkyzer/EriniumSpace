package fr.eriniumgroup.space.gametest;

import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.ASIDE;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.ASIDE_WORLD;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.CELLS;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.HOMEBODY;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.NARROW;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.RESERVING;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.centre;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.first;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.force;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.level;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.loaded;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.noneToEmpty;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.nothingToEmpty;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.regions;
import static fr.eriniumgroup.space.gametest.CellReleaseGameTests.stand;
import static fr.eriniumgroup.space.gametest.DimensionGameTests.done;
import static fr.eriniumgroup.space.gametest.DimensionGameTests.get;
import static fr.eriniumgroup.space.gametest.DimensionGameTests.guard;
import static fr.eriniumgroup.space.gametest.RegionGameTests.SHARED;
import static fr.eriniumgroup.space.gametest.RegionGameTests.awaitingErasure;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.event.CellEraseEvent;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.vehicle.ChestBoat;
import net.minecraft.world.entity.vehicle.MinecartChest;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce qui naît ou se pose dans une parcelle rendue pendant qu'on la vide : rien n'en passe à la région suivante, et rien n'en
 * fige le monde.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class CellLeftoverGameTests {
    private CellLeftoverGameTests() {
    }

    // Une entité qui en laisse une autre

    /** L'entité d'un mod : ce qu'elle fait naître quand on la retire. */
    private static class Leaving extends ArmorStand {
        private final BiFunction<ServerLevel, BlockPos, Entity> heir;

        private Leaving(ServerLevel level, BlockPos at, BiFunction<ServerLevel, BlockPos, Entity> heir) {
            super(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            setNoGravity(true);
            this.heir = heir;
        }

        final void leave() {
            Entity born = heir.apply((ServerLevel) level(), blockPosition());
            if (born != null) {
                level().addFreshEntity(born);
            }
        }

        @Override
        public void remove(RemovalReason reason) {
            super.remove(reason);
            if (reason.shouldDestroy()) {
                leave();
            }
        }
    }

    /** Ce qui fait renaître une entité chaque fois qu'on la retire, jusqu'à ce qu'on l'arrête. */
    private static final class Rebirth {
        /** Aussi quand elle sort du monde sans être détruite. */
        private final boolean always;
        private boolean over;

        private Rebirth(boolean always) {
            this.always = always;
        }

        private Entity at(ServerLevel level, BlockPos at) {
            return over ? null : new Leaving(level, at, this::at) {
                @Override
                public void onRemovedFromWorld() {
                    super.onRemovedFromWorld();
                    if (always && !getRemovalReason().shouldDestroy()) {
                        leave();
                    }
                }
            };
        }
    }

    private static <T extends Entity & Container> T filled(T vehicle) {
        vehicle.setItem(0, new ItemStack(Items.STONE, 64));
        vehicle.setNoGravity(true);
        return vehicle;
    }

    private static MinecartChest cart(ServerLevel level, BlockPos at) {
        return filled(new MinecartChest(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5));
    }

    private static ItemEntity item(ServerLevel level, BlockPos at) {
        ItemEntity item = new ItemEntity(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, new ItemStack(Items.STONE));
        item.setNoGravity(true);
        return item;
    }

    // Un monde qui se ferme

    /**
     * Une parcelle mise de côté, parce que les entités de son morceau ne se lisent pas ; une entité y est arrivée depuis, et
     * Minecraft ne saura jamais l'écrire.
     */
    private static final class Stuck {
        private final Logs logs = new Logs();
        private DimensionService dimensions;
        private ServerLevel world;
        private Region parcel;
        private ChunkPos chunk;
        private StoredChunk damaged;
        private Entity late;
        private Rescue rescue;
        private CompletableFuture<?> asked;
    }

    private static GameTestSequence stuck(GameTestHelper helper, Stuck made,
            BiFunction<ServerLevel, BlockPos, Entity> late) {
        RegionService regions = regions(helper);
        made.dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        return nothingToEmpty(helper)
                .thenExecute(guard(() -> made.asked = made.dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 60L)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the creation")))
                .thenWaitUntil(guard(() -> noneToEmpty(helper)))
                .thenExecute(guard(() -> {
                    made.world = (ServerLevel) get(made.asked);
                    made.parcel = regions.request(HOMEBODY).inSpace(ASIDE, 1, 1).create();
                    made.chunk = new ChunkPos(centre(made.parcel, 0));
                    force(made.world, made.parcel, true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(loaded(made.world, made.parcel), "not read yet")))
                .thenExecute(guard(() -> {
                    stand(made.world, centre(made.parcel, 0));
                    force(made.world, made.parcel, false);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(StoredChunk.gone(made.world, made.chunk), "still loaded")))
                .thenExecute(guard(() -> made.asked = StoredChunk.written(made.world)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the writing")))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(1));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    made.damaged = StoredChunk.damage(made.world, StoredChunk.ENTITIES, made.chunk);
                    regions.remove(made.parcel.id());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(made.logs.said(made.parcel.id().toString()) == 1,
                        "not set aside yet")))
                .thenExecute(guard(() -> force(made.world, made.parcel, true)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Chunks.loaded(made.world, made.chunk), "not loaded again")))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!loaded(made.world, made.parcel), "the damaged entities were read");
                    made.late = late.apply(made.world, centre(made.parcel, 5));
                    made.world.addFreshEntity(made.late);
                    made.rescue = new Rescue(made.world, made.chunk);
                }))
                // Tant que son morceau n'est pas tout à fait là, le monde ne la montre pas, et ne dit rien quand elle part.
                .thenWaitUntil(guard(() -> helper.assertTrue(made.world.getEntity(made.late.getUUID()) != null, "not shown yet")));
    }

    private static void notStuck(GameTestHelper helper, Stuck made) {
        helper.assertTrue(!made.rescue.needed(), "the server was stuck in the saving of the world for " + Rescue.SECONDS
                + " s, and would have stayed there");
    }

    /** Le monde s'en va, et l'essai avec lui. */
    private static void removed(GameTestHelper helper, GameTestSequence sequence, Stuck made) {
        sequence.thenExecute(guard(() -> made.asked = made.dimensions.remove(ASIDE_WORLD)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the removal")))
                .thenExecute(guard(() -> {
                    made.logs.close();
                    Settings.reset();
                    if (level(helper, made.parcel) == null) {
                        // Tant que le monde est là, l'arrêt du serveur d'essai peut encore avoir besoin du veilleur.
                        made.rescue.close();
                    }
                    notStuck(helper, made);
                    helper.assertTrue(Boolean.TRUE.equals(get(made.asked)), "the world is still there");
                }))
                .thenSucceed();
    }

    /** Ce qu'un chariot contient tombe quand on le retire : le monde attendrait sans fin de l'écrire. */
    @GameTest(template = "empty", batch = "cell_left_unload", timeoutTicks = 12_000)
    public static void aCartInAParcelSetAsideDoesNotFreezeTheUnloading(GameTestHelper helper) {
        Stuck made = new Stuck();
        removed(helper, stuck(helper, made, CellLeftoverGameTests::cart)
                .thenExecute(guard(() -> made.asked = made.dimensions.unload(ASIDE_WORLD)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the unloading")))
                .thenExecute(guard(() -> {
                    notStuck(helper, made);
                    helper.assertTrue(Boolean.TRUE.equals(get(made.asked)), "a parcel set aside keeps its world loaded");
                    helper.assertTrue(made.late.getRemovalReason() == Entity.RemovalReason.DISCARDED,
                            "the cart left as " + made.late.getRemovalReason());
                    made.damaged.restore();
                    // Un monde qui s'ouvre peut mettre plus d'une seconde à donner ses morceaux.
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    made.asked = made.dimensions.load(ASIDE_WORLD);
                }))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the loading")))
                .thenExecute(guard(() -> made.world = (ServerLevel) ((Optional<?>) get(made.asked)).orElseThrow()))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions(helper), made.parcel),
                        "not emptied once its file was put back")))
                // Le morceau est encore chargé : le disque, lui, garde l'ancien jusqu'à la prochaine sauvegarde.
                .thenExecute(guard(() -> helper.assertTrue(loaded(made.world, made.parcel) && made.world.getEntities((Entity) null,
                        new AABB(made.chunk.getWorldPosition()).expandTowards(16, 320, 16)).isEmpty(),
                        "something was left in the parcel"))), made);
    }

    @GameTest(template = "empty", batch = "cell_left_remove", timeoutTicks = 12_000)
    public static void aCartInAParcelSetAsideDoesNotFreezeTheRemoval(GameTestHelper helper) {
        Stuck made = new Stuck();
        removed(helper, stuck(helper, made, CellLeftoverGameTests::cart), made);
    }

    /** Une entité qui renaît chaque fois qu'on la retire : le monde reste ouvert, et le journal la nomme. */
    @GameTest(template = "empty", batch = "cell_left_reborn", timeoutTicks = 12_000)
    public static void anEntityThatAlwaysComesBackKeepsItsWorldOpen(GameTestHelper helper) {
        Stuck made = new Stuck();
        Rebirth rebirth = new Rebirth(false);
        removed(helper, stuck(helper, made, rebirth::at)
                .thenExecute(guard(() -> made.asked = made.dimensions.unload(ASIDE_WORLD)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the unloading")))
                .thenExecute(guard(() -> {
                    notStuck(helper, made);
                    helper.assertTrue(Boolean.FALSE.equals(get(made.asked)) && level(helper, made.parcel) == made.world,
                            "the world was closed over an entity it could not write");
                    int said = made.logs.said(ASIDE_WORLD.location() + " stays loaded");
                    helper.assertTrue(said == 1, "the log said it " + said + " time(s)");
                })), made);
    }

    /** La même, quoi qu'il arrive : le retrait échoue et le dit, le monde reste là, et il part une fois qu'elle cesse. */
    @GameTest(template = "empty", batch = "cell_left_reborn_always", timeoutTicks = 12_000)
    public static void aWorldThatCannotBeClearedIsNotRemoved(GameTestHelper helper) {
        Stuck made = new Stuck();
        Rebirth rebirth = new Rebirth(true);
        removed(helper, stuck(helper, made, rebirth::at)
                .thenExecute(guard(() -> made.asked = made.dimensions.remove(ASIDE_WORLD)))
                .thenWaitUntil(guard(() -> done(helper, made.asked, "the first removal")))
                .thenExecute(guard(() -> {
                    notStuck(helper, made);
                    helper.assertTrue(made.asked.isCompletedExceptionally() && level(helper, made.parcel) == made.world,
                            "the world was closed over an entity it could not write");
                    rebirth.over = true;
                })), made);
    }

    // Une parcelle qu'on vide

    /** Une parcelle rendue où ces entités se trouvent, et le morceau qui les porte. */
    private static GameTestSequence emptied(GameTestHelper helper, Region[] parcel, Consumer<ServerLevel> put) {
        return nothingToEmpty(helper)
                .thenExecute(guard(() -> {
                    parcel[0] = regions(helper).request(HOMEBODY).inSpace(CELLS, 1, 1).create();
                    force(level(helper, parcel[0]), parcel[0], true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(loaded(level(helper, parcel[0]), parcel[0]), "not read yet")))
                .thenExecute(guard(() -> {
                    put.accept(level(helper, parcel[0]));
                    regions(helper).remove(parcel[0].id());
                }));
    }

    /** Tant qu'un morceau vidé est chargé, le disque garde l'ancien s'il a été sauvegardé entre-temps : il s'y lit après. */
    private static void unloaded(GameTestHelper helper, Region parcel, int west) {
        helper.assertTrue(StoredChunk.gone(level(helper, parcel), new ChunkPos(centre(parcel, 0).west(west))), "still loaded");
    }

    private static boolean left(GameTestHelper helper, Region parcel, int west) {
        return StoredChunk.hasEntities(level(helper, parcel), new ChunkPos(centre(parcel, 0).west(west)));
    }

    /** Un chariot à coffre, un chariot à entonnoir et un bateau à coffre partent avec ce qu'ils portent : rien ne tombe. */
    @GameTest(template = "empty", batch = "cell_left_vehicles", timeoutTicks = 6000)
    public static void whatAVehicleCarriesGoesWithIt(GameTestHelper helper) {
        Region[] parcel = new Region[1];
        int[] fell = new int[1];
        Consumer<EntityJoinLevelEvent> falling = event -> {
            if (event.getEntity() instanceof ItemEntity && parcel[0] != null && event.getLevel() == level(helper, parcel[0])) {
                fell[0]++;
            }
        };
        emptied(helper, parcel, space -> {
            BlockPos at = centre(parcel[0], 0);
            MinecraftForge.EVENT_BUS.addListener(falling);
            List.of(cart(space, at), filled(new MinecartHopper(space, at.getX() + 2.5, at.getY(), at.getZ() + 0.5)),
                    filled(new ChestBoat(space, at.getX() + 0.5, at.getY(), at.getZ() + 2.5))).forEach(space::addFreshEntity);
        })
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions(helper), parcel[0]), "not emptied yet")))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(falling);
                    force(level(helper, parcel[0]), parcel[0], false);
                }))
                .thenWaitUntil(guard(() -> unloaded(helper, parcel[0], 0)))
                .thenExecute(guard(() -> {
                    boolean left = left(helper, parcel[0], 0);
                    helper.assertTrue(!left && fell[0] == 0, fell[0] + " stack(s) fell, something was left in the parcel: " + left);
                }))
                .thenSucceed();
    }

    /** Ce que l'entité d'un mod laisse en partant s'en va aussi, même tombé dans un morceau que le vidage avait déjà passé. */
    @GameTest(template = "empty", batch = "cell_left_heirs", timeoutTicks = 6000)
    public static void whatAnEntityLeavesGoesToo(GameTestHelper helper) {
        Region[] parcel = new Region[1];
        emptied(helper, parcel, space -> {
            space.addFreshEntity(new Leaving(space, centre(parcel[0], 0), CellLeftoverGameTests::item));
            space.addFreshEntity(new Leaving(space, centre(parcel[0], 2), (level, at) -> item(level, at.west(16))));
        })
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions(helper), parcel[0]), "not emptied yet")))
                .thenExecute(guard(() -> force(level(helper, parcel[0]), parcel[0], false)))
                .thenWaitUntil(guard(() -> {
                    unloaded(helper, parcel[0], 0);
                    unloaded(helper, parcel[0], 16);
                }))
                .thenExecute(guard(() -> {
                    boolean here = left(helper, parcel[0], 0);
                    boolean before = left(helper, parcel[0], 16);
                    helper.assertTrue(!here && !before, "left in the parcel: in the same chunk " + here
                            + ", in one already emptied " + before);
                }))
                .thenSucceed();
    }

    /**
     * Une entité qui renaît sans fin met sa parcelle de côté ; les autres passent. Rien d'autre que le vidage ne garde son
     * morceau : il se décharge et revient sans cesse, et ce n'est pas lui qu'il faut accuser.
     */
    @GameTest(template = "empty", batch = "cell_left_parcel", timeoutTicks = 12_000)
    public static void anEntityThatAlwaysComesBackPutsItsParcelAside(GameTestHelper helper) {
        RegionService regions = regions(helper);
        DockingGameTests.Said check = new DockingGameTests.Said(helper.getLevel().getServer(), 4);
        Logs logs = new Logs();
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[2];
        ChunkPos[] chunk = new ChunkPos[1];
        int[] back = new int[1];
        Consumer<CellEraseEvent.Creature> again = event -> {
            if (event.level() == world[0]) {
                back[0]++;
                stand(world[0], event.entity().blockPosition());
            }
        };
        finished(helper, parcels(helper, world, held, 1, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    MinecraftForge.EVENT_BUS.addListener(again);
                    BlockPos at = first(held[0].region());
                    chunk[0] = new ChunkPos(at);
                    stand(world[0], at);
                    force(world[0], at, false);
                    regions.remove(held[0].region().id());
                    regions.remove(held[1].region().id());
                }))
                // Un serveur d'essai fait ses tics plus vite que son disque : le délai ne court qu'une fois le morceau venu.
                .thenWaitUntil(guard(() -> helper.assertTrue(back[0] >= 3, "the entity came back " + back[0] + " time(s)")))
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(2))))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[1].region()),
                        "the parcel behind it is still waiting")))
                .thenExecute(guard(() -> {
                    String parcel = held[0].region().id().toString();
                    helper.assertTrue(awaitingErasure(regions, held[0].region()), "given again with an entity in it");
                    int said = logs.said(parcel);
                    helper.assertTrue(said == 1, "the log said it " + said + " time(s)");
                    check.run("space check");
                    helper.assertTrue(check.said.stream().filter(line -> line.contains(parcel) && line.contains("appears"))
                            .count() == 1, "the check: " + check.said);
                    MinecraftForge.EVENT_BUS.unregister(again);
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[0].region()),
                        "not emptied once the entity stays away")))
                // Son autre morceau gardait celui-ci à moitié chargé.
                .thenExecute(guard(() -> force(world[0], held[0].silent().getMiddleBlockPosition(120), false)))
                .thenWaitUntil(guard(() -> helper.assertTrue(StoredChunk.gone(world[0], chunk[0]), "still loaded")))
                .thenExecute(guard(() -> {
                    logs.close();
                    helper.assertTrue(!StoredChunk.hasEntities(world[0], chunk[0]), "the entity is still there");
                })));
    }

    // Un joueur qui passe

    /** Une région du monde de l'essai, avec un morceau qui n'arrive pas : le vidage y avance, mais ne peut pas y finir. */
    private record Held(Region region, ChunkPos silent) {
        private static Held of(GameTestHelper helper, Id type, Id space, int width) {
            Region region = regions(helper).request(type).inSpace(space, width, 1).create();
            BlockPos last = new BlockPos(region.boxes().get(0).maxX(), 120, region.boxes().get(0).maxZ());
            force(level(helper, region), first(region), true);
            force(level(helper, region), last, true);
            return new Held(region, new ChunkPos(last));
        }

        private boolean loaded(ServerLevel world) {
            return world.areEntitiesLoaded(new ChunkPos(first(region)).toLong()) && world.areEntitiesLoaded(silent.toLong());
        }

        /** La rend, un bloc dans son premier morceau : parti, le vidage a passé ce morceau. */
        private void free(GameTestHelper helper, ServerLevel world) {
            world.setBlockAndUpdate(first(region), Blocks.GOLD_BLOCK.defaultBlockState());
            world.setBlockAndUpdate(silent.getMiddleBlockPosition(120), Blocks.GOLD_BLOCK.defaultBlockState());
            Rescue.silence(world, silent);
            regions(helper).remove(region.id());
        }

        private boolean begun(ServerLevel world) {
            return world.getBlockState(first(region)).isAir();
        }
    }

    /** Un monde neuf et ses parcelles, de ces largeurs, prêtes à être rendues. */
    private static GameTestSequence parcels(GameTestHelper helper, ServerLevel[] world, Held[] made, int... widths) {
        return parcels(helper, world, made, HOMEBODY, ASIDE, widths);
    }

    private static GameTestSequence parcels(GameTestHelper helper, ServerLevel[] world, Held[] made, Id type, Id space,
            int... widths) {
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        CompletableFuture<?>[] asked = new CompletableFuture<?>[1];
        return nothingToEmpty(helper)
                .thenExecute(guard(() -> asked[0] = dimensions.create(ASIDE_WORLD, DimensionGameTests.sky(helper), 60L)))
                .thenWaitUntil(guard(() -> done(helper, asked[0], "the creation")))
                .thenWaitUntil(guard(() -> noneToEmpty(helper)))
                .thenExecute(guard(() -> {
                    world[0] = (ServerLevel) get(asked[0]);
                    Settings.hold(SpaceConfig.ERASE_NANOS_PER_TICK, Integer.valueOf(50_000_000));
                    for (int i = 0; i < widths.length; i++) {
                        made[i] = Held.of(helper, type, space, widths[i]);
                    }
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Stream.of(made).allMatch(held -> held.loaded(world[0])),
                        "not read yet")));
    }

    private static void finished(GameTestHelper helper, GameTestSequence sequence) {
        DimensionService dimensions = SpaceApi.require(helper.getLevel().getServer()).dimensions();
        CompletableFuture<?>[] asked = new CompletableFuture<?>[1];
        sequence.thenExecute(guard(() -> {
            Settings.reset();
            asked[0] = dimensions.remove(ASIDE_WORLD);
        }))
                .thenWaitUntil(guard(() -> done(helper, asked[0], "the removal")))
                .thenExecute(guard(() -> get(asked[0])))
                .thenSucceed();
    }

    /** Un bloc posé comme le font les mods de construction : toute la section est remplacée, aucun changement n'est dit. */
    private static void replaceSection(ServerLevel world, BlockPos at) {
        LevelChunkSection section = new LevelChunkSection(world.registryAccess().registryOrThrow(Registries.BIOME));
        section.setBlockState(at.getX() & 15, at.getY() & 15, at.getZ() & 15, Blocks.GOLD_BLOCK.defaultBlockState());
        LevelChunk chunk = world.getChunkAt(at);
        chunk.getSections()[chunk.getSectionIndex(at.getY())] = section;
        chunk.setUnsaved(true);
    }

    /**
     * Un joueur pose quelque chose dans un morceau déjà vidé d'une parcelle, et s'en va avant qu'elle soit finie.
     *
     * @param behind vrai si, pendant tout son passage, c'est une autre parcelle, plus petite, que l'on vide
     * @param above  vrai s'il reste au-dessus de la hauteur de construction
     */
    private static void passing(GameTestHelper helper, boolean behind, boolean above) {
        RegionService regions = regions(helper);
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[behind ? 2 : 1];
        ServerPlayer[] player = new ServerPlayer[1];
        ArmorStand[] left = new ArmorStand[1];
        GameTestSequence sequence = parcels(helper, world, held, behind ? new int[] {2, 1} : new int[] {1})
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(held[0].begun(world[0]), "the first chunk is not emptied yet")));
        if (behind) {
            sequence = sequence.thenExecute(guard(() -> held[1].free(helper, world[0])))
                    .thenWaitUntil(guard(() -> helper.assertTrue(held[1].begun(world[0]), "the small one has not its turn yet")));
        }
        sequence = sequence.thenExecute(guard(() -> {
            BlockPos at = first(held[0].region());
            BlockPos there = above ? at.atY(world[0].getMaxBuildHeight() + 3) : at.above(4);
            player[0] = TestPlayers.connected(helper);
            RegionGameTests.teleport(player[0], world[0], there);
            world[0].setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
            left[0] = stand(world[0], there);
            // Dans le morceau voisin, vidé lui aussi : là, rien ne dit que quelque chose a changé.
            replaceSection(world[0], at.east(16));
        }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    RegionGameTests.leave(helper, player[0]);
                    helper.assertTrue(awaitingErasure(regions, held[0].region()), "given again under a player");
                }))
                .thenIdle(5);
        for (int i = held.length - 1; i >= 0; i--) {
            int turn = i;
            sequence = sequence.thenExecute(guard(() -> Rescue.answer(world[0], held[turn].silent())))
                    .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[turn].region()),
                            "not emptied once its entities are read")));
        }
        finished(helper, sequence.thenExecute(guard(() -> {
            BlockPos at = first(held[0].region());
            boolean block = !world[0].getBlockState(at).isAir();
            boolean section = !world[0].getBlockState(at.east(16)).isAir();
            helper.assertTrue(!block && !section && left[0].isRemoved(), "left by a player in a chunk already emptied, and given "
                    + "to the next region: a block " + block + ", a whole section " + section + ", an entity "
                    + !left[0].isRemoved());
        })));
    }

    @GameTest(template = "empty", batch = "cell_left_player", timeoutTicks = 12_000)
    public static void whatAPlayerLeavesInAParcelBeingEmptiedGoesToo(GameTestHelper helper) {
        passing(helper, false, false);
    }

    @GameTest(template = "empty", batch = "cell_left_player_behind", timeoutTicks = 12_000)
    public static void whatAPlayerLeavesWhileAnotherParcelHasItsTurnGoesToo(GameTestHelper helper) {
        passing(helper, true, false);
    }

    @GameTest(template = "empty", batch = "cell_left_player_above", timeoutTicks = 12_000)
    public static void whatAPlayerDropsFromAboveTheWorldGoesToo(GameTestHelper helper) {
        passing(helper, false, true);
    }

    /** Un bloc posé et une entité venue du dehors, dans un morceau déjà vidé, sans que personne y entre : ils s'en vont aussi. */
    @GameTest(template = "empty", batch = "cell_left_outside", timeoutTicks = 12_000)
    public static void whatComesInFromOutsideGoesToo(GameTestHelper helper) {
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        ArmorStand[] walker = new ArmorStand[1];
        finished(helper, parcels(helper, world, held, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    walker[0] = stand(world[0], first(held[0].region()).west(8));
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(held[0].begun(world[0]), "the first chunk is not emptied yet")))
                .thenExecute(guard(() -> {
                    BlockPos at = first(held[0].region());
                    walker[0].setPos(at.getX() + 1.5, at.getY(), at.getZ() + 1.5);
                    world[0].setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> Rescue.answer(world[0], held[0].silent())))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions(helper), held[0].region()),
                        "not emptied once its entities are read")))
                .thenExecute(guard(() -> {
                    boolean block = !world[0].getBlockState(first(held[0].region())).isAir();
                    helper.assertTrue(!block && walker[0].isRemoved(), "in a chunk already emptied, and given to the next region: "
                            + "a block " + block + ", an entity " + !walker[0].isRemoved());
                })));
    }

    /** Une entité qu'un mod garde se promène d'un morceau vidé à l'autre : la parcelle finit quand même, et l'entité y reste. */
    @GameTest(template = "empty", batch = "cell_left_kept", timeoutTicks = 12_000)
    public static void anEntityKeptByAModMayWalkAround(GameTestHelper helper) {
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        ArmorStand[] walker = new ArmorStand[1];
        int[] steps = new int[1];
        Consumer<CellEraseEvent.Creature> keeping = event -> event.setCanceled(event.entity() == walker[0]);
        finished(helper, parcels(helper, world, held, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(3));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    MinecraftForge.EVENT_BUS.addListener(keeping);
                    walker[0] = stand(world[0], first(held[0].region()).above());
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(held[0].begun(world[0]), "the first chunk is not emptied yet")))
                .thenExecute(guard(() -> Rescue.answer(world[0], held[0].silent())))
                .thenWaitUntil(guard(() -> {
                    BlockPos at = first(held[0].region());
                    walker[0].setPos(at.getX() + 1.5 + 16 * (++steps[0] % 2), at.getY(), at.getZ() + 1.5);
                    helper.assertTrue(steps[0] > 200 || !awaitingErasure(regions(helper), held[0].region()), "not emptied yet");
                }))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(keeping);
                    boolean waiting = awaitingErasure(regions(helper), held[0].region());
                    boolean gone = walker[0].isRemoved();
                    walker[0].discard();
                    helper.assertTrue(!waiting && !gone, "after " + steps[0] + " ticks, still to be emptied: " + waiting
                            + ", the entity was removed: " + gone);
                })));
    }

    /** Un joueur qui va et vient fait tout revoir, mais ne cache pas un morceau qui n'arrive jamais : le délai court quand même. */
    @GameTest(template = "empty", batch = "cell_left_player_again", timeoutTicks = 12_000)
    public static void aPlayerComingAndGoingDoesNotHideAChunkThatNeverComes(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Logs logs = new Logs();
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        ServerPlayer[] player = new ServerPlayer[1];
        int[] waited = new int[1];
        finished(helper, parcels(helper, world, held, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(5));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    player[0] = TestPlayers.connected(helper);
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> {
                    BlockPos at = first(held[0].region());
                    // Dix tics dedans, trente dehors : jamais cinq secondes de suite.
                    if (waited[0] % 40 == 0) {
                        RegionGameTests.teleport(player[0], world[0], at);
                    } else if (waited[0] % 40 == 10) {
                        RegionGameTests.teleport(player[0], world[0], at.offset(0, 0, 600));
                    }
                    helper.assertTrue(waited[0]++ > 2000 || logs.said(held[0].region().id().toString()) > 0, "not set aside yet");
                }))
                .thenExecute(guard(() -> {
                    RegionGameTests.leave(helper, player[0]);
                    logs.close();
                    helper.assertTrue(logs.said(held[0].region().id().toString()) == 1, "5 seconds without a chunk, a player in "
                            + "and out every 2 seconds: not set aside after " + waited[0] + " ticks");
                    helper.assertTrue(waited[0] > 100, "set aside after " + waited[0] + " ticks, not 5 seconds of its turns");
                    Rescue.answer(world[0], held[0].silent());
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(1));
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[0].region()),
                        "not emptied once its entities are read"))));
    }

    /** Un morceau qui tarde, mais arrive chaque fois, n'est pas en faute, même si des joueurs reviennent sans cesse avant la fin. */
    @GameTest(template = "empty", batch = "cell_left_slow", timeoutTicks = 12_000)
    public static void aChunkThatComesAtLastIsNotBlamed(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Logs logs = new Logs();
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        ServerPlayer[] player = new ServerPlayer[1];
        int[] ticks = new int[1];
        finished(helper, parcels(helper, world, held, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(1));
                    Settings.hold(SpaceConfig.ERASE_RETRY_SECONDS, Integer.valueOf(0));
                    player[0] = TestPlayers.connected(helper);
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> {
                    // Quinze tics sans lui : moins que la seconde du réglage, mais plus en deux fois.
                    int step = ++ticks[0] % 30;
                    BlockPos at = first(held[0].region());
                    if (step == 15) {
                        Rescue.answer(world[0], held[0].silent());
                        RegionGameTests.teleport(player[0], world[0], at);
                    } else if (step == 0 && ticks[0] < 150) {
                        Rescue.silence(world[0], held[0].silent());
                        RegionGameTests.teleport(player[0], world[0], at.offset(0, 0, 600));
                    }
                    helper.assertTrue(ticks[0] >= 150, "a few more passages");
                }))
                .thenExecute(guard(() -> RegionGameTests.leave(helper, player[0])))
                .thenWaitUntil(guard(() -> helper.assertTrue(logs.said(held[0].region().id().toString()) > 0
                        || !awaitingErasure(regions, held[0].region()), "not emptied once they stay away")))
                .thenExecute(guard(() -> {
                    logs.close();
                    helper.assertTrue(logs.said(held[0].region().id().toString()) == 0, "set aside for a chunk that always came");
                })));
    }

    // Le bord d'une parcelle

    /**
     * Ce qui est dans la parcelle d'à côté y reste, même dans un morceau commun aux deux.
     *
     * @param type  ce que devient la parcelle d'à côté
     * @param above vrai si la chose est au-dessus de la hauteur de construction, où aucune région ne monte
     */
    private static void beside(GameTestHelper helper, Id type, boolean above) {
        RegionService regions = regions(helper);
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        Region[] neighbour = new Region[1];
        BlockPos[] common = new BlockPos[1];
        ArmorStand[] own = new ArmorStand[1];
        finished(helper, parcels(helper, world, held, HOMEBODY, NARROW, 1)
                .thenExecute(guard(() -> {
                    neighbour[0] = regions.request(type).inSpace(NARROW, 1, 1).create();
                    Box ours = held[0].region().boxes().get(0);
                    Box theirs = neighbour[0].boxes().get(0);
                    common[0] = BlockPos.betweenClosedStream(theirs.minX(), 120, theirs.minZ(), theirs.maxX(), 120, theirs.maxZ())
                            .filter(pos -> ours.intersects(new Box(pos.getX() & -16, 120, pos.getZ() & -16, pos.getX() | 15, 120,
                                    pos.getZ() | 15))).findFirst()
                            .orElseThrow(() -> new IllegalStateException("no common chunk: " + ours + ", " + theirs)).immutable();
                    force(world[0], common[0], true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(world[0].areEntitiesLoaded(new ChunkPos(common[0]).toLong()),
                        "not read yet")))
                .thenExecute(guard(() -> {
                    own[0] = stand(world[0], above ? common[0].atY(world[0].getMaxBuildHeight() + 3) : common[0]);
                    if (type.equals(RESERVING)) {
                        regions.remove(neighbour[0].id());
                    }
                    regions.remove(held[0].region().id());
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[0].region()), "not emptied yet")))
                .thenExecute(guard(() -> {
                    boolean gone = own[0].isRemoved();
                    own[0].discard();
                    if (!regions.freeReserved(neighbour[0].id(), false)) {
                        regions.remove(neighbour[0].id());
                    }
                    helper.assertTrue(!gone, "an entity of the parcel next to it was removed");
                }))
                .thenWaitUntil(guard(() -> noneToEmpty(helper))));
    }

    @GameTest(template = "empty", batch = "cell_left_beside_above", timeoutTicks = 12_000)
    public static void anEntityOfTheRegionNextToItStaysAboveTheWorld(GameTestHelper helper) {
        beside(helper, HOMEBODY, true);
    }

    @GameTest(template = "empty", batch = "cell_left_beside_reserved", timeoutTicks = 12_000)
    public static void anEntityOfTheReservedParcelNextToItStays(GameTestHelper helper) {
        beside(helper, RESERVING, false);
    }

    /**
     * Ce qui entre dans la parcelle sans changer de morceau ne se voit pas entrer : ses bords sont revus avant qu'on la rende.
     *
     * @param covered vrai s'il sort d'une région qui couvre une partie de la parcelle, faux s'il en franchit le bord
     */
    private static void slipping(GameTestHelper helper, boolean covered) {
        RegionService regions = regions(helper);
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        Region[] over = new Region[1];
        ArmorStand[] walker = new ArmorStand[1];
        BlockPos[] inside = new BlockPos[1];
        finished(helper, parcels(helper, world, held, covered ? SHARED : HOMEBODY, covered ? ASIDE : NARROW, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    Box box = held[0].region().boxes().get(0);
                    // Ni le premier morceau, ni celui qui n'arrive pas.
                    inside[0] = new BlockPos(box.maxX(), 120, box.minZ());
                    force(world[0], inside[0], true);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(world[0].areEntitiesLoaded(new ChunkPos(inside[0]).toLong()),
                        "not read yet")))
                .thenExecute(guard(() -> {
                    BlockPos outside = covered ? inside[0].west(4) : inside[0].east();
                    helper.assertTrue(new ChunkPos(outside).equals(new ChunkPos(inside[0])), "not in the same chunk");
                    if (covered) {
                        over[0] = regions.request(SHARED).at(held[0].region().dimension(), List.of(new Box(outside.getX(), 118,
                                outside.getZ(), outside.getX(), 124, outside.getZ()))).create();
                    }
                    walker[0] = stand(world[0], outside);
                    world[0].setBlockAndUpdate(inside[0].above(4), Blocks.GOLD_BLOCK.defaultBlockState());
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(world[0].getBlockState(inside[0].above(4)).isAir(),
                        "its chunk is not emptied yet")))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!walker[0].isRemoved(), "an entity that was not in the parcel was removed");
                    walker[0].setPos(inside[0].getX() + 0.5, inside[0].getY(), inside[0].getZ() + 0.5);
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> Rescue.answer(world[0], held[0].silent())))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[0].region()),
                        "not emptied once its entities are read")))
                .thenExecute(guard(() -> {
                    boolean gone = walker[0].isRemoved();
                    walker[0].discard();
                    if (covered) {
                        regions.remove(over[0].id());
                    }
                    helper.assertTrue(gone, "an entity came into the parcel within a chunk, and was given to the next region");
                })));
    }

    @GameTest(template = "empty", batch = "cell_left_edge", timeoutTicks = 12_000)
    public static void whatCrossesTheEdgeWithinAChunkGoesToo(GameTestHelper helper) {
        slipping(helper, false);
    }

    @GameTest(template = "empty", batch = "cell_left_edge_region", timeoutTicks = 12_000)
    public static void whatLeavesARegionWithinAChunkGoesToo(GameTestHelper helper) {
        slipping(helper, true);
    }

    /** Une région qui couvrait une partie de la parcelle s'en va pendant le vidage : ce qu'elle y gardait part aussi. */
    private static void uncovered(GameTestHelper helper, BiFunction<RegionService, Region, Boolean> leaving) {
        RegionService regions = regions(helper);
        ServerLevel[] world = new ServerLevel[1];
        Held[] held = new Held[1];
        Region[] over = new Region[1];
        finished(helper, parcels(helper, world, held, SHARED, ASIDE, 1)
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.ERASE_WAIT_SECONDS, Integer.valueOf(0));
                    BlockPos kept = first(held[0].region()).east(4);
                    over[0] = regions.request(SHARED).at(held[0].region().dimension(), List.of(new Box(kept.getX(), 118,
                            kept.getZ(), kept.getX(), 124, kept.getZ()))).create();
                    world[0].setBlockAndUpdate(kept, Blocks.GOLD_BLOCK.defaultBlockState());
                    held[0].free(helper, world[0]);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(held[0].begun(world[0]), "the first chunk is not emptied yet")))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!world[0].getBlockState(first(held[0].region()).east(4)).isAir(), "the region lost a block");
                    boolean still = leaving.apply(regions, over[0]);
                    Rescue.answer(world[0], held[0].silent());
                    over[0] = still ? over[0] : null;
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!awaitingErasure(regions, held[0].region()),
                        "not emptied once its entities are read")))
                .thenExecute(guard(() -> {
                    boolean block = !world[0].getBlockState(first(held[0].region()).east(4)).isAir();
                    if (over[0] != null) {
                        regions.remove(over[0].id());
                    }
                    helper.assertTrue(!block, "a block of the region that left is given to the next one");
                })));
    }

    @GameTest(template = "empty", batch = "cell_left_uncovered", timeoutTicks = 12_000)
    public static void whatARemovedRegionKeptInTheParcelGoesToo(GameTestHelper helper) {
        uncovered(helper, (regions, over) -> {
            regions.remove(over.id());
            return false;
        });
    }

    @GameTest(template = "empty", batch = "cell_left_redrawn", timeoutTicks = 12_000)
    public static void whatARedrawnRegionKeptInTheParcelGoesToo(GameTestHelper helper) {
        uncovered(helper, (regions, over) -> {
            Box box = over.boxes().get(0);
            regions.setBoxes(over.id(), List.of(new Box(box.minX(), box.minY(), box.minZ() + 1000, box.maxX(), box.maxY(),
                    box.maxZ() + 1000)));
            return true;
        });
    }
}
