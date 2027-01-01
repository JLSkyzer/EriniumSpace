package fr.eriniumgroup.space.gametest;

import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.world.level.chunk.LevelChunk;
import fr.eriniumgroup.space.mixin.ChunkMapAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.entity.decoration.ArmorStand;
import java.util.Map;
import java.util.ArrayList;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.core.mirror.MirrorCell;
import fr.eriniumgroup.space.core.mirror.BlockMirror;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.RegionCreateEvent;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.server.RegionProtection;
import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les régions par leur service public : parcelles, boîtes, chevauchement, protection et rappel. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class RegionGameTests {
    static final Id PLAIN = new Id(EriniumSpace.ID, "test_region");
    static final Id BROKEN = new Id(EriniumSpace.ID, "test_broken_region");
    static final Id CLOSED = new Id(EriniumSpace.ID, "test_closed_region");
    /** Accepte d'être recouverte par une autre de sa sorte. */
    static final Id SHARED = new Id(EriniumSpace.ID, "test_shared_region");
    /** Déclaré par les données d'essai, dans la dimension spatiale. */
    private static final Id CELLS = new Id(EriniumSpace.ID, "test");

    static RegionType type(Id id) {
        return new RegionType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                if (id.equals(BROKEN)) {
                    throw new IllegalStateException("broken on purpose");
                }
                return RegionType.super.mayModify(player, region, access);
            }

            @Override
            public boolean confines(ServerPlayer player, Region region) {
                return id.equals(CLOSED);
            }

            @Override
            public boolean mayOverlap(Region region, Region other) {
                return id.equals(SHARED);
            }
        };
    }

    private static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    private static ServerLevel level(GameTestHelper helper, Id dimension) {
        return helper.getLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path())));
    }

    private static BlockPos centre(Region region) {
        Box box = region.boxes().get(0);
        return new BlockPos((box.minX() + box.maxX()) / 2, 100, (box.minZ() + box.maxZ()) / 2);
    }

    private static boolean overlaps(Box a, Box b) {
        return a.minX() <= b.maxX() && b.minX() <= a.maxX() && a.minZ() <= b.maxZ() && b.minZ() <= a.maxZ()
                && a.minY() <= b.maxY() && b.minY() <= a.maxY();
    }

    @GameTest(template = "empty", batch = "regions")
    public static void regionsOfDifferentSizesNeverOverlap(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region small = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        Region wide = regions.request(PLAIN).inSpace(CELLS, 3, 2).create();
        Box a = small.boxes().get(0);
        Box b = wide.boxes().get(0);
        helper.assertTrue(!overlaps(a, b), "they overlap: " + a + " and " + b);
        helper.assertTrue(b.maxX() - b.minX() > a.maxX() - a.minX(), "the wide one is not wider");
        ServerLevel space = level(helper, small.dimension());
        helper.assertTrue(regions.at(space, centre(wide)).map(Region::id).equals(java.util.Optional.of(wide.id())),
                "the region is not found where it is");
        regions.remove(small.id());
        regions.remove(wide.id());
        helper.assertTrue(regions.get(small.id()).isEmpty(), "still there");
        // Une parcelle pas encore vidée ne va à personne.
        Region next = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        for (Box freed : List.of(a, b)) {
            helper.assertTrue(!overlaps(freed, next.boxes().get(0)),
                    "a region was given cells still waiting to be emptied");
        }
        regions.remove(next.id());
        helper.succeed();
    }

    /** Les parcelles rendues sont vidées, sauf ce qu'une autre région couvre depuis. */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 6000)
    public static void freedCellsAreEmptied(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(SHARED).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        BlockPos left = centre(gone);
        BlockPos covered = left.offset(40, 0, 0);
        space.getChunkAt(left);
        space.getChunkAt(covered);
        space.setBlockAndUpdate(left, Blocks.GOLD_BLOCK.defaultBlockState());
        space.setBlockAndUpdate(covered, Blocks.GOLD_BLOCK.defaultBlockState());
        // Posée avant : sur une parcelle déjà rendue, plus rien ne se pose.
        Region keeper = regions.request(SHARED).at(gone.dimension(), List.of(new Box(covered.getX(), covered.getY(),
                covered.getZ(), covered.getX(), covered.getY(), covered.getZ()))).create();
        regions.remove(gone.id());
        helper.succeedWhen(() -> {
            helper.assertTrue(space.getBlockState(left).isAir(), "not emptied yet");
            helper.assertTrue(space.getBlockState(covered).is(Blocks.GOLD_BLOCK), "another region lost a block");
            regions.remove(keeper.id());
        });
    }

    /** Un morceau déjà sorti de la mémoire, même pas encore écrit sur le disque, est vidé lui aussi. */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 6000)
    public static void freedCellsAreEmptiedOnceUnloaded(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        BlockPos left = centre(gone).offset(0, 0, 64);
        space.getChunkAt(left);
        space.setBlockAndUpdate(left, Blocks.GOLD_BLOCK.defaultBlockState());
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        space.getChunkSource().getChunkNow(left.getX() >> 4, left.getZ() >> 4) == null,
                        "still loaded"))
                .thenExecute(() -> regions.remove(gone.id()))
                // Rien ne doit la recharger avant la fin du vidage : on attend sans la lire.
                .thenWaitUntil(() -> helper.assertTrue(!awaitingErasure(regions, gone), "still waiting to be emptied"))
                .thenExecute(() -> helper.assertTrue(space.getBlockState(left).isAir(), "the block survived"))
                .thenSucceed();
    }

    static boolean awaitingErasure(RegionService regions, Region gone) {
        try {
            Method method = regions.getClass().getDeclaredMethod("awaitingErasure", Id.class, Box.class);
            method.setAccessible(true);
            return (boolean) method.invoke(regions, gone.dimension(), gone.boxes().get(0));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Une boîte posée dans l'Overworld est protégée ; qui n'en est pas propriétaire n'y touche pas. */
    @GameTest(template = "empty", batch = "regions")
    public static void aBoxInTheOverworldIsProtected(GameTestHelper helper) {
        RegionService regions = regions(helper);
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 1, 1));
        ServerPlayer owner = TestPlayers.connected(helper);
        ServerPlayer stranger = TestPlayers.connected(helper);
        Box box = new Box(inside.getX(), inside.getY(), inside.getZ(), inside.getX() + 1, inside.getY() + 1,
                inside.getZ() + 1);
        Id dimension = new Id("minecraft", "overworld");
        Region region = regions.request(PLAIN).at(dimension, List.of(box)).owner(Owner.player(owner.getUUID()))
                .create();
        helper.assertTrue(RegionProtection.mayModify(owner, world, inside), "the owner is refused");
        helper.assertTrue(!RegionProtection.mayModify(stranger, world, inside), "a stranger may build");
        helper.assertTrue(RegionProtection.mayModify(stranger, world, inside.offset(8, 0, 0)), "refused outside");
        BlockEvent.BreakEvent broke = new BlockEvent.BreakEvent(world, inside, world.getBlockState(inside), stranger);
        MinecraftForge.EVENT_BUS.post(broke);
        helper.assertTrue(broke.isCanceled(), "the stranger's break went through");

        String refused = "";
        try {
            regions.request(PLAIN).at(dimension, List.of(box)).create();
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        }
        helper.assertTrue(refused.equals("overlap"), "an overlapping region was accepted: " + refused);
        regions.remove(region.id());

        Region broken = regions.request(BROKEN).at(dimension, List.of(box)).owner(Owner.player(owner.getUUID()))
                .create();
        helper.assertTrue(!RegionProtection.mayModify(owner, world, inside), "a failing rule let the owner through");
        regions.remove(broken.id());
        leave(helper, owner, stranger);
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "regions")
    public static void aCancelledRegionTakesNoCell(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Box[] asked = new Box[1];
        Consumer<RegionCreateEvent> cancel = event -> {
            if (event.region().name().fallback().equals("gt cancel")) {
                asked[0] = event.region().boxes().get(0);
                event.setCanceled(true);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(cancel);
        int before = regions.all().size();
        String refused = "";
        try {
            regions.request(PLAIN).inSpace(CELLS, 2, 1).name(Label.literal("gt cancel")).create();
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        } finally {
            MinecraftForge.EVENT_BUS.unregister(cancel);
        }
        helper.assertTrue(refused.equals("cancelled"), "not refused: " + refused);
        helper.assertTrue(regions.all().size() == before, "a region was created all the same");
        Region next = regions.request(PLAIN).inSpace(CELLS, 2, 1).create();
        helper.assertTrue(next.boxes().get(0).equals(asked[0]), "the cancelled request kept its cell");
        regions.remove(next.id());
        helper.succeed();
    }

    /** Arrivé par téléportation hors de toute région, on y reste ; seule une région qui retient rappelle. */
    @GameTest(template = "empty", batch = "regions_recall", timeoutTicks = 200)
    public static void onlyAConfiningRegionCallsBack(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region open = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        Region closed = regions.request(CLOSED).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, open.dimension());
        ServerPlayer free = TestPlayers.connected(helper);
        ServerPlayer held = TestPlayers.connected(helper);
        ServerPlayer let = TestPlayers.connected(helper);
        teleport(free, space, centre(open));
        teleport(held, space, centre(closed));
        teleport(let, space, centre(closed));
        BlockPos beyond = centre(open).offset(700, 0, 0);
        BlockPos outside = centre(closed).offset(0, 0, 700);
        helper.runAfterDelay(20, () -> {
            teleport(free, space, beyond);
            teleport(held, space, outside);
            regions.release(let);
            teleport(let, space, outside);
        });
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(free.level() == space && Math.abs(free.getBlockX() - beyond.getX()) <= 1,
                    "a player outside an open region was moved to " + free.blockPosition());
            helper.assertTrue(held.level() == space && Math.abs(held.getBlockZ() - centre(closed).getZ()) <= 1,
                    "the confined player was not called back: " + held.blockPosition());
            helper.assertTrue(Math.abs(let.getBlockZ() - outside.getZ()) <= 1,
                    "a released player was called back: " + let.blockPosition());
            regions.remove(open.id());
            regions.remove(closed.id());
            leave(helper, free, held, let);
            helper.succeed();
        });
    }

    private static void teleport(ServerPlayer player, ServerLevel level, BlockPos to) {
        level.getChunkAt(to);
        player.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, 0, 0);
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** Un lot abandonné laisse la région, sa copie, et rien à effacer. */
    @GameTest(template = "empty", batch = "regions", timeoutTicks = 200)
    public static void anAbandonedBatchKeepsARegionAndItsMirror(GameTestHelper helper) {
        SpaceService space = SpaceApi.require(helper.getLevel().getServer());
        Region kept = space.regions().request(PLAIN).inSpace(CELLS, 1, 1).create();
        short[] blocks = new short[MirrorCell.VOLUME];
        blocks[0] = 1;
        SpaceServer.get().simulation().mirror().save(kept.id(), Map.of(new BlockMirror.CellPos(0, 0, 0),
                new MirrorCell(List.of("minecraft:air", "minecraft:stone"), blocks, Map.of())));
        try {
            space.storage().batch(Durability.IMMEDIATE, batch -> {
                space.regions().remove(kept.id());
                throw new IllegalStateException("not paid");
            });
        } catch (IllegalStateException expected) {
            // Le lot est abandonné.
        }
        helper.assertTrue(space.regions().get(kept.id()).isPresent(), "the region is gone");
        helper.assertTrue(!awaitingErasure(space.regions(), kept), "its parcel is queued for erasure");
        helper.runAfterDelay(40, () -> {
            helper.assertTrue(!SpaceServer.get().simulation().mirror().load(kept.id(), new ArrayList<>()).isEmpty(),
                    "its mirror was deleted");
            space.regions().remove(kept.id());
            helper.succeed();
        });
    }

    /**
     * Autour de chaque morceau entier, Minecraft en écrit d'autres à peine commencés, où personne n'a rien pu poser. Le vidage ne
     * les demande pas : il les ferait fabriquer, avec d'autres autour d'eux, et ainsi de suite jusqu'au bout de la parcelle.
     */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 6000)
    public static void emptyingAParcelMakesNoChunk(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        Box box = gone.boxes().get(0);
        BlockPos left = centre(gone);
        space.getChunkAt(left);
        space.setBlockAndUpdate(left, Blocks.GOLD_BLOCK.defaultBlockState());
        List<ChunkPos> made = new ArrayList<>();
        Consumer<ChunkEvent.Load> loading = event -> {
            BlockPos at = event.getChunk().getPos().getMiddleBlockPosition(left.getY());
            if (event.isNewChunk() && event.getLevel() == space && box.contains(at.getX(), at.getY(), at.getZ())) {
                made.add(event.getChunk().getPos());
            }
        };
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(
                        space.getChunkSource().getChunkNow(left.getX() >> 4, left.getZ() >> 4) == null, "still loaded"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(loading);
                    regions.remove(gone.id());
                })
                .thenWaitUntil(() -> helper.assertTrue(!awaitingErasure(regions, gone), "still waiting to be emptied"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(loading);
                    helper.assertTrue(made.isEmpty(), made.size() + " chunks nobody ever entered were made to be emptied");
                    helper.assertTrue(space.getBlockState(left).isAir(), "the block survived");
                })
                .thenSucceed();
    }

    /** Les entités d'un morceau déchargé, lues après lui, partent aussi avec la parcelle rendue. */
    @GameTest(template = "empty", batch = "regions_erase", timeoutTicks = 6000)
    public static void freedCellsLoseTheirEntitiesToo(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        BlockPos at = centre(gone).offset(96, 0, 96);
        ChunkPos chunk = new ChunkPos(at);
        space.setChunkForced(chunk.x, chunk.z, true);
        UUID[] left = new UUID[1];
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(space.areEntitiesLoaded(chunk.toLong()), "not read yet"))
                .thenExecute(() -> {
                    ArmorStand stand = new ArmorStand(space, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                    stand.setNoGravity(true);
                    space.addFreshEntity(stand);
                    left[0] = stand.getUUID();
                    space.setChunkForced(chunk.x, chunk.z, false);
                })
                .thenWaitUntil(() -> helper.assertTrue(space.getChunkSource().getChunkNow(chunk.x, chunk.z) == null
                        && !space.areEntitiesLoaded(chunk.toLong()), "still loaded"))
                .thenExecute(() -> regions.remove(gone.id()))
                .thenWaitUntil(() -> helper.assertTrue(!awaitingErasure(regions, gone), "still waiting to be emptied"))
                .thenExecute(() -> space.setChunkForced(chunk.x, chunk.z, true))
                .thenWaitUntil(() -> helper.assertTrue(space.areEntitiesLoaded(chunk.toLong()), "not read back"))
                .thenIdle(5)
                .thenExecute(() -> {
                    boolean survived = space.getEntity(left[0]) != null;
                    space.setChunkForced(chunk.x, chunk.z, false);
                    helper.assertTrue(!survived, "the entity of the freed parcel survived");
                })
                .thenSucceed();
    }

    /**
     * Une entité téléportée là où aucun morceau n'est entier y est enregistrée quand même : d'abord en mémoire ; une première
     * sauvegarde du monde y relit ce qui était écrit, la deuxième l'écrit et l'oublie. Elle part avec la parcelle rendue, où
     * qu'elle en soit.
     */
    @GameTest(template = "empty", batch = "regions_erase_unfinished", timeoutTicks = 12_000)
    public static void entitiesInChunksNeverFinishedLeaveWithTheParcel(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, gone.dimension());
        ChunkPos chunk = new ChunkPos(centre(gone));
        Box box = gone.boxes().get(0);
        // Dans l'ordre : l'entité écrite, la relue, celle qui n'est qu'en mémoire.
        List<ChunkPos> places = new ArrayList<>();
        PersistentEntitySectionManager<?> entities = ((ServerLevelAccessor) space).eriniumspace$entities();
        helper.startSequence()
                // Le vidage finit ceux que cet essai prend : au passage suivant, il lui en faut d'autres. Et une parcelle que
                // l'essai d'avant vient de rendre tient encore tous ses morceaux en mémoire.
                .thenWaitUntil(DimensionGameTests.guard(() -> {
                    places.clear();
                    ChunkPos.rangeClosed(new ChunkPos(new BlockPos(box.minX(), 0, box.minZ())),
                            new ChunkPos(new BlockPos(box.maxX(), 0, box.maxZ())))
                            .filter(at -> at.getChessboardDistance(chunk) >= 6 && unfinished(space, at)).limit(3)
                            .forEach(places::add);
                    helper.assertTrue(places.size() == 3, "no unfinished chunk to put an entity in");
                }))
                .thenExecute(() -> space.setChunkForced(chunk.x, chunk.z, true))
                .thenWaitUntil(() -> helper.assertTrue(space.areEntitiesLoaded(chunk.toLong()), "not read yet"))
                // Loin d'une sauvegarde du serveur (toutes les 6 000 tics) : elle les ferait toutes avancer d'un pas.
                .thenWaitUntil(() -> helper.assertTrue(space.getServer().getTickCount() % 6000 < 4000, "a save is near"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    sent(space, chunk, places.get(0));
                    entities.autoSave();
                }))
                .thenWaitUntil(() -> helper.assertTrue(space.areEntitiesLoaded(places.get(0).toLong()), "not asked for yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    sent(space, chunk, places.get(1));
                    entities.autoSave();
                    sent(space, chunk, places.get(2));
                    space.setChunkForced(chunk.x, chunk.z, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(StoredChunk.gone(space, chunk) && StoredChunk.gone(space, places.get(0))
                        && StoredChunk.gone(space, places.get(2)) && space.areEntitiesLoaded(places.get(1).toLong()),
                        "not in place yet"))
                .thenExecute(DimensionGameTests.guard(() -> {
                    helper.assertTrue(StoredChunk.entities(space).loadAsync(places.get(0)).join().isPresent()
                            && StoredChunk.entities(space).loadAsync(places.get(1)).join().isEmpty()
                            && StoredChunk.entities(space).loadAsync(places.get(2)).join().isEmpty(),
                            "one of them must be on the disk, the others in memory only");
                    helper.assertTrue(places.stream().allMatch(at -> space.getChunkSource().getChunkNow(at.x, at.z) == null
                            && !whole(space, at)), "the chunks must stay unfinished");
                    regions.remove(gone.id());
                }))
                .thenWaitUntil(() -> helper.assertTrue(!awaitingErasure(regions, gone), "still waiting to be emptied"))
                .thenWaitUntil(() -> helper.assertTrue(places.stream().allMatch(at -> StoredChunk.gone(space, at)),
                        "not written back yet"))
                .thenExecute(() -> {
                    List<Boolean> stayed = places.stream().map(at -> StoredChunk.hasEntities(space, at)).toList();
                    helper.assertTrue(!stayed.contains(true), "in the freed parcel, the entity survived: on the disk "
                            + stayed.get(0) + ", in memory after a first save " + stayed.get(1) + ", in memory " + stayed.get(2));
                })
                .thenSucceed();
    }

    /** Minecraft n'a jamais fini ce morceau : rien ne dit qu'il existe, ou il n'est écrit qu'à peine commencé. */
    private static boolean unfinished(ServerLevel space, ChunkPos at) {
        return StoredChunk.gone(space, at) && !whole(space, at);
    }

    private static boolean whole(ServerLevel space, ChunkPos at) {
        return space.getChunkSource().chunkMap.read(at).join()
                .filter(saved -> saved.getString("Status").contains("full")).isPresent();
    }

    /** Une entité née dans le premier morceau, et envoyée dans l'autre comme le fait {@code /tp}. */
    private static void sent(ServerLevel space, ChunkPos from, ChunkPos to) {
        BlockPos at = from.getMiddleBlockPosition(100);
        ArmorStand stand = new ArmorStand(space, at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        stand.setNoGravity(true);
        space.addFreshEntity(stand);
        BlockPos there = to.getMiddleBlockPosition(100);
        stand.teleportTo(space, there.getX() + 0.5, there.getY(), there.getZ() + 0.5, java.util.Set.of(), 0, 0);
    }

    /**
     * Un morceau qu'un voisin fait remonter au moment d'être déchargé garde en mémoire ses blocs et ses entités, mais
     * Minecraft rechaîne alors sa sauvegarde pendant une dizaine de tics : le vidage doit le voir quand même (il ne
     * regarde que ce que le morceau tient, en mémoire ou sur le disque). Rouge avant : un morceau pas encore écrit
     * échappait au balayage, et ses entités survivaient à la parcelle rendue (voir {@link #freedCellsLoseTheirEntitiesToo}).
     * L'essai attend cet état ; s'il n'y entre jamais il échoue, car il ne prouverait rien.
     */
    @GameTest(template = "empty", batch = "regions_erase_back", timeoutTicks = 600)
    public static void aChunkBroughtBackByItsNeighbourIsStillSeenByTheErasure(GameTestHelper helper) {
        Settings.reset();
        RegionService regions = regions(helper);
        Region[] cell = new Region[1];
        ServerLevel[] space = new ServerLevel[1];
        ChunkPos[] chunk = new ChunkPos[1];
        ChunkPos[] neighbour = new ChunkPos[1];
        int[] entered = new int[1];
        int[] missed = new int[1];
        helper.startSequence()
                .thenExecute(() -> {
                    cell[0] = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
                    space[0] = level(helper, cell[0].dimension());
                    BlockPos at = centre(cell[0]).offset(96, 0, 96);
                    chunk[0] = new ChunkPos(at);
                    neighbour[0] = new ChunkPos(chunk[0].x - 1, chunk[0].z - 1);
                    space[0].setChunkForced(chunk[0].x, chunk[0].z, true);
                })
                .thenWaitUntil(() -> helper.assertTrue(space[0].areEntitiesLoaded(chunk[0].toLong()), "not read yet"))
                .thenExecute(() -> {
                    BlockPos at = chunk[0].getWorldPosition().offset(8, 100, 8);
                    space[0].setBlockAndUpdate(at, Blocks.GOLD_BLOCK.defaultBlockState());
                    space[0].setChunkForced(chunk[0].x, chunk[0].z, false);
                })
                .thenIdle(2)
                // Le morceau est en route vers le déchargement : un voisin le fait remonter.
                .thenExecute(() -> space[0].setChunkForced(neighbour[0].x, neighbour[0].z, true))
                .thenWaitUntil(() -> {
                    ChunkHolder holder = ((ChunkMapAccessor) space[0].getChunkSource().chunkMap)
                            .eriniumspace$visible(chunk[0].toLong());
                    boolean inside = holder != null && holder.getLastAvailable() instanceof LevelChunk
                            && !holder.getChunkToSave().isDone();
                    if (inside) {
                        entered[0]++;
                        if (!chunkExists(space[0], chunk[0])) {
                            missed[0]++;
                        }
                    }
                    helper.assertTrue(entered[0] > 0 && !inside, entered[0] == 0 ? "the chunk is not being brought back"
                            : "the chunk is still being brought back");
                })
                .thenExecute(() -> {
                    space[0].setChunkForced(neighbour[0].x, neighbour[0].z, false);
                    regions.remove(cell[0].id());
                    helper.assertTrue(missed[0] == 0, "the erasure did not see, for " + missed[0] + " of " + entered[0]
                            + " ticks, a chunk held in memory, not written yet, being brought back");
                })
                .thenSucceed();
    }

    private static boolean chunkExists(ServerLevel level, ChunkPos chunk) {
        try {
            Method method = Class.forName("fr.eriniumgroup.space.server.RegionServiceImpl")
                    .getDeclaredMethod("exists", ServerLevel.class, ChunkPos.class, BiConsumer.class);
            method.setAccessible(true);
            BiConsumer<String, Throwable> unread = (what, failure) -> {
            };
            return (boolean) method.invoke(null, level, chunk, unread);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Ni une boîte ni une région redessinée ne se pose sur une parcelle qui attend d'être vidée. */
    @GameTest(template = "empty", batch = "regions")
    public static void nothingIsPlacedOnAParcelStillToBeEmptied(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region gone = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        BlockPos at = centre(gone);
        Box inside = new Box(at.getX(), at.getY(), at.getZ(), at.getX() + 4, at.getY() + 4, at.getZ() + 4);
        Box beside = new Box(at.getX(), at.getY(), at.getZ() + 50_000, at.getX() + 4, at.getY() + 4,
                at.getZ() + 50_004);
        regions.remove(gone.id());
        helper.assertTrue(refusal(() -> regions.request(PLAIN).at(gone.dimension(), List.of(inside)).create())
                .equals("overlap"), "a box was placed on a parcel still to be emptied");
        Region box = regions.request(PLAIN).at(gone.dimension(), List.of(beside)).create();
        helper.assertTrue(refusal(() -> regions.setBoxes(box.id(), List.of(inside))).equals("overlap"),
                "a region was moved onto a parcel still to be emptied");
        regions.remove(box.id());
        helper.succeed();
    }

    /** Une région en parcelles reste dans les siennes, et les garde toutes même rétrécie. */
    @GameTest(template = "empty", batch = "regions")
    public static void aRegionInCellsKeepsThem(GameTestHelper helper) {
        RegionService regions = regions(helper);
        Region wide = regions.request(PLAIN).inSpace(CELLS, 2, 1).create();
        Box own = wide.boxes().get(0);
        Box away = new Box(own.minX(), own.minY(), own.minZ() + 40_000, own.minX() + 4, own.maxY(),
                own.minZ() + 40_004);
        helper.assertTrue(refusal(() -> regions.setBoxes(wide.id(), List.of(away))).equals("not_allowed"),
                "a region left its cells");
        regions.setBoxes(wide.id(), List.of(new Box(own.minX(), own.minY(), own.minZ(), own.minX() + 4, own.maxY(),
                own.minZ() + 4)));
        Region next = regions.request(PLAIN).inSpace(CELLS, 1, 1).create();
        helper.assertTrue(!overlaps(own, next.boxes().get(0)), "a cell still held was given away");
        regions.remove(next.id());
        regions.remove(wide.id());
        helper.succeed();
    }

    /** Un déplacement du moteur n'est pas une sortie : rien ne ramène le joueur. */
    @GameTest(template = "empty", batch = "regions_recall", timeoutTicks = 600)
    public static void aTransitOutOfAConfiningRegionStays(GameTestHelper helper) {
        RegionService regions = regions(helper);
        SpaceService service = SpaceApi.require(helper.getLevel().getServer());
        Region closed = regions.request(CLOSED).inSpace(CELLS, 1, 1).create();
        ServerLevel space = level(helper, closed.dimension());
        ServerPlayer player = TestPlayers.connected(helper);
        teleport(player, space, centre(closed));
        BlockPos outside = centre(closed).offset(0, 0, -700);
        helper.startSequence()
                .thenIdle(20)
                .thenExecute(() -> service.transits().request(space, outside).passengers(List.of(player)).start())
                .thenWaitUntil(() -> helper.assertTrue(!service.transits().pending(player.getUUID()), "in transit"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(Math.abs(player.getBlockZ() - outside.getZ()) <= 1,
                            "the engine's own move was undone: " + player.blockPosition());
                    regions.remove(closed.id());
                    leave(helper, player);
                })
                .thenSucceed();
    }

    private static String refusal(Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            return e.reason().path();
        }
        return "nothing refused";
    }
}
