package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureEndEvent;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProgressEvent;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.structures.StructureService;
import fr.eriniumgroup.space.api.structures.StructureStartEvent;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.blueprint.Mirror;
import fr.eriniumgroup.space.core.blueprint.Transform;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import fr.eriniumgroup.space.server.RegionProtection;
import fr.eriniumgroup.space.server.StructureLocks;
import fr.eriniumgroup.space.server.structures.PlacementJob;
import fr.eriniumgroup.space.server.structures.StructureServiceImpl;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Lot 3, tâche 8 (L29) : poser un plan, déplacer une zone, tout défaire en cas d'échec, d'annulation ou d'arrêt brutal.
 *
 * <p>Chaque essai bâtit dans le chunk de son propre emplacement, à une hauteur à lui. Les essais qui changent un réglage, qui
 * comptent des ressources partagées (verrous, prises de chunks, travaux en cours) ou qui construisent un second service
 * (le démarrage qui défait) ont leur lot : un lot se joue en parallèle, et le réglage ou le décompte d'un essai ne doit
 * pas être vu par un autre.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"unchecked", "rawtypes"})
public final class PlacementGameTests {
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final LevelResource DIRECTORY = new LevelResource(EriniumSpace.ID);

    private PlacementGameTests() {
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

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static SpaceService service(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    private static StructureService structures(GameTestHelper helper) {
        return service(helper).structures();
    }

    private static <T> T get(CompletableFuture<T> future) {
        if (!future.isDone()) {
            throw new GameTestAssertException("the request is not done");
        }
        try {
            return future.join();
        } catch (CompletionException | java.util.concurrent.CancellationException e) {
            throw new GameTestAssertException("the request failed: " + (e.getCause() == null ? e : e.getCause()));
        }
    }

    private static Id plan(String what) {
        return new Id("test", "placement/" + what + "_" + UUID.randomUUID().toString().substring(0, 8));
    }

    /**
     * Le coin d'une zone dans le chunk de l'essai, à la hauteur de la tranche demandée. Chaque essai a ses tranches à lui
     * (six blocs de haut chacune) : deux essais d'un même chunk, de lots différents, ne se retrouvent jamais sur les blocs
     * que l'autre a laissés.
     */
    private static BlockPos corner(GameTestHelper helper, int band) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        BlockPos corner = new BlockPos((origin.getX() & ~15) + 1, 70 + 6 * band, (origin.getZ() & ~15) + 1);
        // Le monde d'essai survit d'un lancement à l'autre : ce que le lancement d'avant a laissé ici n'est pas à l'essai.
        wipe(helper.getLevel(), new Box(corner.getX() - 1, corner.getY(), corner.getZ() - 1, corner.getX() + 24,
                corner.getY() + 5, corner.getZ() + 10));
        return corner;
    }

    /** Efface les blocs et les entités (hors joueurs) d'une zone, sans rien dire à personne. */
    private static void wipe(ServerLevel level, Box box) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        level.getEntities((Entity) null, area, candidate -> !(candidate instanceof Player)).forEach(Entity::discard);
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (!level.getBlockState(pos).isAir()) {
                        level.removeBlockEntity(pos);
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
                    }
                }
            }
        }
    }

    private static Box box(BlockPos from, int dx, int dy, int dz) {
        return new Box(from.getX(), from.getY(), from.getZ(), from.getX() + dx, from.getY() + dy, from.getZ() + dz);
    }

    private static boolean finished(StructureJob<?> job) {
        return job.state() != StructureJob.State.QUEUED && job.state() != StructureJob.State.RUNNING
                && job.state() != StructureJob.State.ROLLING_BACK;
    }

    private static void succeeded(GameTestHelper helper, StructureJob<?> job) {
        helper.assertTrue(finished(job), "the job is " + job.state() + " at " + job.progress());
        helper.assertTrue(job.state() == StructureJob.State.DONE, "the job ended " + job.state() + ": " + job.failure());
    }

    private static void ended(GameTestHelper helper, StructureJob<?> job, StructureJob.State expected) {
        helper.assertTrue(finished(job), "the job is " + job.state() + " at " + job.progress());
        helper.assertTrue(job.state() == expected, "the job ended " + job.state() + " (" + job.failure() + "), not " + expected);
    }

    private static SpaceRefusedException refused(Runnable action) {
        try {
            action.run();
        } catch (SpaceRefusedException e) {
            return e;
        }
        throw new GameTestAssertException("it was not refused");
    }

    private static void refusedWith(GameTestHelper helper, Id reason, Runnable action) {
        SpaceRefusedException e = refused(action);
        helper.assertTrue(e.reason().equals(reason), "refused for " + e.reason() + " (" + e.getMessage() + "), not " + reason);
    }

    private static String left(GameTestHelper helper) {
        return "holds " + service(helper).chunks().all().size() + ", jobs " + running(helper) + ", plans "
                + structures(helper).blueprints().size();
    }

    /** Les prises de chunks que ce travail tient encore. */
    private static long holdsOf(GameTestHelper helper, StructureJob<?> job) {
        return service(helper).chunks().all().stream().filter(hold -> hold.owner().equals(job.id())).count();
    }

    private static long running(GameTestHelper helper) {
        return structures(helper).jobs().stream().filter(job -> !finished(job)).count();
    }

    private static void fill(ServerLevel level, Box box, BlockState state) {
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int y = box.minY(); y <= box.maxY(); y++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    level.setBlock(new BlockPos(x, y, z), state, 2);
                }
            }
        }
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            server(helper).getPlayerList().remove(player);
        }
    }

    private static Region region(GameTestHelper helper, Owner owner, List<Box> boxes) {
        var request = service(helper).regions().request(RegionGameTests.PLAIN).at(OVERWORLD, boxes);
        return (owner == null ? request : request.owner(owner)).create();
    }

    private static PlacementJob placement(StructureJob<?> job) {
        return (PlacementJob) job;
    }

    private static StructureJob<BlueprintInfo> capture(GameTestHelper helper, Id id, Box zone) {
        return structures(helper).capture(id, OVERWORLD).box(zone).submit();
    }

    /** Ce que le monde montre d'une zone : chaque bloc, ses données, chaque entité sauf les joueurs, par place relative. */
    private static String print(ServerLevel level, Box box) {
        List<String> lines = new ArrayList<>();
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState state = level.getBlockState(pos);
                    BlockEntity entity = level.getBlockEntity(pos);
                    String data = "";
                    if (entity != null) {
                        CompoundTag tag = entity.saveWithId();
                        tag.remove("x");
                        tag.remove("y");
                        tag.remove("z");
                        data = " " + tag;
                    }
                    lines.add((x - box.minX()) + "," + (y - box.minY()) + "," + (z - box.minZ()) + " "
                            + BlockStateParser.serialize(state) + data);
                }
            }
        }
        List<String> entities = new ArrayList<>();
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        for (Entity entity : level.getEntities((Entity) null, area, candidate -> !(candidate instanceof Player))) {
            CompoundTag tag = new CompoundTag();
            entity.save(tag);
            // Ce que Minecraft ne garde pas à l'identique d'une sauvegarde à l'autre : l'identité, le mouvement, les
            // attributs (qu'un monstre n'écrit qu'une fois créés) et l'angle, qui vaut le même à 360° près.
            for (String key : List.of("UUID", "Pos", "Motion", "FallDistance", "Fire", "Air", "OnGround", "PortalCooldown",
                    "TileX", "TileY", "TileZ", "Attributes")) {
                tag.remove(key);
            }
            if (tag.contains("Rotation", 9)) {
                ListTag rotation = tag.getList("Rotation", 5);
                ListTag wrapped = new ListTag();
                wrapped.add(net.minecraft.nbt.FloatTag.valueOf(Mth.positiveModulo(rotation.getFloat(0), 360.0f)));
                wrapped.add(net.minecraft.nbt.FloatTag.valueOf(rotation.getFloat(1)));
                tag.put("Rotation", wrapped);
            }
            entities.add(String.format(Locale.ROOT, "entity %.2f,%.2f,%.2f %s", entity.getX() - box.minX(),
                    entity.getY() - box.minY(), entity.getZ() - box.minZ(), tag));
        }
        entities.sort(Comparator.naturalOrder());
        lines.addAll(entities);
        return String.join("\n", lines);
    }

    private static int entitiesIn(ServerLevel level, Box box) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        return level.getEntities((Entity) null, area, candidate -> !(candidate instanceof Player)).size();
    }

    private static int items(ServerLevel level, Box box) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0)
                .inflate(3);
        return level.getEntitiesOfClass(ItemEntity.class, area).size();
    }

    /** Les pommes de tous les coffres de la zone : de quoi voir qu'un contenu n'est ni perdu ni doublé. */
    private static int apples(ServerLevel level, Box box) {
        int count = 0;
        for (int y = box.minY(); y <= box.maxY(); y++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                for (int x = box.minX(); x <= box.maxX(); x++) {
                    if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof ChestBlockEntity chest) {
                        for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                            if (chest.getItem(slot).is(Items.APPLE)) {
                                count += chest.getItem(slot).getCount();
                            }
                        }
                    }
                }
            }
        }
        return count;
    }

    /**
     * Une petite maison, dans {@code box(at, 4, 2, 3)} : un coffre qui garde cinq pommes, un panneau écrit, une porte, un
     * escalier, un levier, un porte-armure et un cadre. Rend les entités, à retirer en fin d'essai.
     */
    private static List<Entity> house(ServerLevel level, BlockPos at) {
        level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(at.offset(1, 0, 0), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.EAST), 2);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(at.offset(1, 0, 0));
        chest.setItem(3, new ItemStack(Items.APPLE, 5));
        chest.setItem(10, new ItemStack(Items.DIAMOND, 2));
        level.setBlock(at.offset(2, 0, 0), Blocks.OAK_SIGN.defaultBlockState(), 2);
        ((SignBlockEntity) level.getBlockEntity(at.offset(2, 0, 0)))
                .updateText(text -> text.setMessage(0, Component.literal("hello")), true);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        level.setBlock(at.offset(3, 0, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(at.offset(3, 1, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        level.setBlock(at.offset(0, 0, 1), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), 2);
        level.setBlock(at.offset(2, 0, 1), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.POWERED, true)
                .setValue(LeverBlock.FACE, AttachFace.FLOOR), 2);
        level.setBlock(at.offset(0, 1, 3), Blocks.STONE.defaultBlockState(), 2);
        ArmorStand stand = new ArmorStand(level, at.getX() + 1.5, at.getY(), at.getZ() + 2.5);
        stand.setNoGravity(true);
        stand.setCustomName(Component.literal("guard"));
        level.addFreshEntity(stand);
        ItemFrame frame = new ItemFrame(level, at.offset(1, 1, 3), Direction.EAST);
        frame.setItem(new ItemStack(Items.DIAMOND));
        level.addFreshEntity(frame);
        return List.of(stand, frame);
    }

    private static void discard(Box box, ServerLevel level) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0)
                .inflate(2);
        level.getEntities((Entity) null, area, candidate -> !(candidate instanceof Player)).forEach(Entity::discard);
    }

    private static CompoundTag skeleton(int x, int y, int z, List<String> names) {
        CompoundTag tag = new CompoundTag();
        ListTag size = new ListTag();
        size.add(IntTag.valueOf(x));
        size.add(IntTag.valueOf(y));
        size.add(IntTag.valueOf(z));
        tag.put("size", size);
        ListTag palette = new ListTag();
        for (String name : names) {
            CompoundTag state = new CompoundTag();
            state.putString("Name", name);
            palette.add(state);
        }
        tag.put("palette", palette);
        tag.put("blocks", new ListTag());
        tag.put("entities", new ListTag());
        tag.putInt("DataVersion", 3465);
        return tag;
    }

    /** Un plan de cette taille, par le chemin de l'import ; {@code blocks} dit chaque bloc : x, y, z, état de la palette. */
    private static Id vanilla(GameTestHelper helper, Id id, int sx, int sy, int sz, List<String> names, int[][] blocks) {
        return vanilla(helper, id, sx, sy, sz, names, blocks, new CompoundTag[blocks.length]);
    }

    /** Comme ci-dessus, avec les données du bloc {@code i} (ou {@code null}) : un coffre, un panneau. */
    private static Id vanilla(GameTestHelper helper, Id id, int sx, int sy, int sz, List<String> names, int[][] blocks,
            CompoundTag[] data) {
        CompoundTag tag = skeleton(sx, sy, sz, names);
        ListTag list = new ListTag();
        for (int i = 0; i < blocks.length; i++) {
            int[] block = blocks[i];
            CompoundTag entry = new CompoundTag();
            if (data[i] != null) {
                entry.put("nbt", data[i]);
            }
            ListTag position = new ListTag();
            position.add(IntTag.valueOf(block[0]));
            position.add(IntTag.valueOf(block[1]));
            position.add(IntTag.valueOf(block[2]));
            entry.put("pos", position);
            entry.putInt("state", block[3]);
            list.add(entry);
        }
        tag.put("blocks", list);
        Path folder = server(helper).getWorldPath(DIRECTORY).resolve("test-placement-" + UUID.randomUUID());
        try {
            Files.createDirectories(folder);
            Path file = folder.resolve("plan.nbt");
            NbtIo.writeCompressed(tag, file.toFile());
            return structures(helper).importFile(file, id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteTree(folder);
        }
    }

    private static void deleteTree(Path folder) {
        try (Stream<Path> walk = Files.walk(folder)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (IOException | UncheckedIOException e) {
            // Un reste dans le monde d'essai, qui sera effacé avec lui.
        }
    }

    private static UndoJournal.Contents journal(PlacementJob job) {
        try {
            return UndoJournal.read(job.journal());
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    private static long journaledBatches(UndoJournal.Contents contents) {
        return contents == null ? 0 : contents.entries().stream().filter(entry -> entry instanceof UndoJournal.Batch).count();
    }

    private static <T extends net.minecraftforge.eventbus.api.Event> void listen(Class<T> type, Consumer<T> listener) {
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, type, listener);
    }

    /**
     * Le monde est sur le disque : ce que le moteur dit après une sauvegarde de Minecraft, une fois les fils d'écriture
     * vidés. Le journal d'un travail fini attend cela pour chacun de ses mondes avant de disparaître.
     */
    private static void saved(GameTestHelper helper) {
        impl(helper).saved(OVERWORLD);
    }

    private static StructureServiceImpl impl(GameTestHelper helper) {
        return (StructureServiceImpl) structures(helper);
    }

    /**
     * Le journal d'un travail fini est encore là, défaisable (pas « fini »), tant que le monde n'est pas sauvegardé ; une
     * sauvegarde d'un autre monde n'y change rien ; celle du monde le supprime.
     */
    private static void journalSettles(GameTestHelper helper, StructureJob<?> job) {
        Path file = placement(job).journal();
        helper.assertTrue(Files.exists(file), "the journal of the finished job was removed before its world was saved");
        UndoJournal.Contents contents = journal(placement(job));
        helper.assertTrue(contents != null && contents.outcome() == UndoJournal.Outcome.UNDO,
                "the journal of the finished job is " + (contents == null ? "unreadable" : contents.outcome())
                        + ", not undoable");
        helper.assertTrue(impl(helper).awaitsSave(job.id()), "the service does not wait for the save of the job's world");
        impl(helper).saved(new Id("test", "another_world"));
        helper.assertTrue(Files.exists(file), "the save of another world removed the journal");
        saved(helper);
        helper.assertTrue(!Files.exists(file), "the journal is still there once the world is saved");
        helper.assertTrue(!impl(helper).awaitsSave(job.id()), "the service still waits for the job's world");
    }

    // La pose reproduit la capture

    /**
     * La sauvegarde de Minecraft clôt le journal d'un travail fini, mais seulement une fois que le disque a reçu les chunks :
     * pas au tick de l'événement, qui est posté avant que rien ne soit écrit.
     */
    @GameTest(template = "empty", batch = "placement_disk", timeoutTicks = 400)
    public static void aSaveClosesTheJournalOnceTheDiskHasIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 40);
        Id id = plan("on_disk");
        level.setBlockAndUpdate(at, Blocks.STONE.defaultBlockState());
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, box(at, 1, 1, 1))))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> job[0] = structures(helper).place(id).at(OVERWORLD, at.offset(3, 0, 0)).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    Path file = placement(job[0]).journal();
                    MinecraftForge.EVENT_BUS.post(new LevelEvent.Save(level));
                    helper.assertTrue(Files.exists(file), "the journal is gone before anything is written");
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(!Files.exists(placement(job[0]).journal())
                        && !impl(helper).awaitsSave(job[0].id()), "the journal stays after the save")))
                .thenExecute(guard(() -> {
                    structures(helper).delete(id);
                    level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(at.offset(3, 0, 0), Blocks.AIR.defaultBlockState());
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void placeReproducesTheCapture(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 0);
        Box zone = box(at, 4, 2, 3);
        BlockPos to = at.offset(8, 0, 0);
        Box target = box(to, 4, 2, 3);
        Id id = plan("copy");
        List<Entity> made = house(level, at);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        ServerPlayer player = TestPlayers.connected(helper);
        String[] events = new String[3];
        Consumer<StructureStartEvent> started = event -> events[0] = "start " + event.kind() + " " + event.box();
        Consumer<StructureEndEvent> ended = event -> events[1] = "end " + event.state();
        listen(StructureStartEvent.class, started);
        listen(StructureEndEvent.class, ended);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    String source = print(level, zone);
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                    helper.assertTrue(holdsOf(helper, job[0]) == 1, "the job holds " + holdsOf(helper, job[0]) + " chunk holds");
                    helper.assertTrue(job[0].state() == StructureJob.State.QUEUED, "a new job is " + job[0].state());
                    helper.assertTrue(events[0] != null && events[0].equals("start PLACE " + target), "the start event: "
                            + events[0]);
                    helper.assertTrue(source.equals(print(level, zone)), "submitting changed the source");
                    helper.assertTrue(print(level, target).lines().noneMatch(line -> line.contains("chest")),
                            "the target was written before the first tick");
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(started);
                    MinecraftForge.EVENT_BUS.unregister(ended);
                    StructureResult result = get(job[0].result());
                    BlueprintInfo info = get(captured[0].result());
                    helper.assertTrue(result.placed() == info.blocks(), "placed " + result.placed() + " of " + info.blocks());
                    helper.assertTrue(result.entities() == 2, "the result counts " + result.entities() + " entities");
                    helper.assertTrue(result.replaced() == 0, "the result counts " + result.replaced() + " replaced");
                    helper.assertTrue(result.skipped().isEmpty(), "the job skipped " + result.skipped());
                    helper.assertTrue(job[0].notes().isEmpty(), "the job noted " + job[0].notes());
                    String copy = print(level, target);
                    String source = print(level, zone);
                    helper.assertTrue(copy.equals(source), "the placement is not the capture:\n" + source + "\n--\n" + copy);
                    // Un nouvel identifiant à chaque entité, et la source n'a rien perdu.
                    AABB area = new AABB(target.minX(), target.minY(), target.minZ(), target.maxX() + 1.0,
                            target.maxY() + 1.0, target.maxZ() + 1.0);
                    List<Entity> copies = level.getEntities((Entity) null, area, e -> !(e instanceof Player));
                    helper.assertTrue(copies.size() == 2, "the target has " + copies.size() + " entities");
                    helper.assertTrue(copies.stream().noneMatch(copy2 -> made.stream().anyMatch(old -> old.getUUID()
                            .equals(copy2.getUUID()))), "a placed entity kept the identifier of a captured one");
                    helper.assertTrue(made.stream().allMatch(Entity::isAlive), "the placement removed an entity of the source");
                    helper.assertTrue(apples(level, zone) == 5 && apples(level, target) == 5, "the chests hold "
                            + apples(level, zone) + " and " + apples(level, target) + " apples");
                    helper.assertTrue(events[1] != null && events[1].equals("end DONE"), "the end event: " + events[1]);
                    helper.assertTrue(holdsOf(helper, job[0]) == 0, "the job still holds chunks");
                    helper.assertTrue(RegionProtection.mayModify(player, level, to), "the target is still locked");
                    journalSettles(helper, job[0]);
                    helper.assertTrue(structures(helper).jobs().stream().anyMatch(known -> known.id().equals(job[0].id())),
                            "the finished job is not listed");
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                    leave(helper, player);
                }))
                .thenSucceed();
    }

    // Un plan construit par le code

    /**
     * Un plan que le code construit (un astéroïde, une épave) s'enregistre comme un plan capturé : le registre le connaît,
     * il se pose avec ses données de bloc et son ancre, un second du même nom est refusé, et il se supprime.
     */
    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void aPlanBuiltInCodeIsRegisteredAndPlaced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 32).offset(3, 2, 2);
        Id id = plan("code");
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.putString("CustomName", "{\"text\":\"built by code\"}");
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            NbtIo.write(chest, new java.io.DataOutputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        fr.eriniumgroup.space.core.blueprint.Blueprint plan = fr.eriniumgroup.space.core.blueprint.Blueprint.builder(3, 2, 2)
                .block(0, 0, 0, "minecraft:stone").block(1, 0, 0, "minecraft:chest").data(1, 0, 0, bytes.toByteArray())
                .block(2, 1, 1, "minecraft:gold_block").anchor("gold", 2, 1, 1).build();
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(structures(helper).blueprint(id).isEmpty(), "the plan exists before it is registered");
                    helper.assertTrue(structures(helper).register(id, plan).equals(id), "register did not return the id");
                    BlueprintInfo info = structures(helper).blueprint(id).orElse(null);
                    helper.assertTrue(info != null, "the register does not know the plan " + id);
                    helper.assertTrue(info.blocks() == 3, "the plan has " + info.blocks() + " blocks, not 3");
                    helper.assertTrue(info.meta().getOrDefault("source", "").equals("code"), "the source of the plan is "
                            + info.meta());
                    refusedWith(helper, SpaceRefusedException.IN_USE, () -> structures(helper).register(id, plan));
                    // L'ancre « gold » tombe sur le point demandé : l'or est en {@code at}.
                    job[0] = structures(helper).place(id).at(OVERWORLD, at).anchor("gold").submit();
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(level.getBlockState(at).is(Blocks.GOLD_BLOCK), "the anchor is not on " + at + ": "
                            + level.getBlockState(at));
                    helper.assertTrue(level.getBlockState(at.offset(-2, -1, -1)).is(Blocks.STONE), "no stone at the origin");
                    BlockEntity placed = level.getBlockEntity(at.offset(-1, -1, -1));
                    helper.assertTrue(placed instanceof ChestBlockEntity chestAt
                            && chestAt.getCustomName() != null
                            && chestAt.getCustomName().getString().equals("built by code"),
                            "the data of the chest were not placed: " + placed);
                    structures(helper).delete(id);
                    helper.assertTrue(structures(helper).blueprint(id).isEmpty(), "the plan is still registered");
                    wipe(level, box(at.offset(-2, -1, -1), 3, 2, 2));
                }))
                .thenSucceed();
    }

    /**
     * {@code register} refuse ce qu'il ne saurait garder, avant d'écrire quoi que ce soit : un plan au-delà de
     * {@code structures.maxVolume} ou de {@code structures.maxEntities} (TOO_LARGE), un nom qui ne peut pas être un fichier
     * (IllegalArgumentException). Dans les trois cas rien n'est enregistré : ni notice au registre ni fichier, et le plan
     * qu'on refuse n'empêche pas d'en enregistrer un autre ensuite.
     */
    @GameTest(template = "empty", batch = "registerLimits", timeoutTicks = 400)
    public static void registerRefusesAPlanItCannotKeepAndWritesNothing(GameTestHelper helper) {
        Id big = plan("toobig");
        Id crowded = plan("crowded");
        Id small = plan("small");
        fr.eriniumgroup.space.core.blueprint.Blueprint flat = fr.eriniumgroup.space.core.blueprint.Blueprint.builder(10, 4, 4)
                .block(0, 0, 0, "minecraft:stone").build();
        CompoundTag stand = new CompoundTag();
        stand.putString("id", "minecraft:armor_stand");
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try {
            NbtIo.write(stand, new java.io.DataOutputStream(bytes));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        fr.eriniumgroup.space.core.blueprint.Blueprint withAStand = fr.eriniumgroup.space.core.blueprint.Blueprint
                .builder(2, 2, 2).block(0, 0, 0, "minecraft:stone").entity(0.5, 0, 0.5, bytes.toByteArray()).build();
        fr.eriniumgroup.space.core.blueprint.Blueprint tiny = fr.eriniumgroup.space.core.blueprint.Blueprint.builder(1, 1, 1)
                .block(0, 0, 0, "minecraft:stone").build();
        int[] before = new int[1];
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    before[0] = structures(helper).blueprints().size();
                    Settings.hold(SpaceConfig.STRUCTURES_MAX_VOLUME, 100);
                    Settings.hold(SpaceConfig.STRUCTURES_MAX_ENTITIES, 0);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    try {
                        refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures(helper).register(big, flat));
                        refusedWith(helper, SpaceRefusedException.TOO_LARGE,
                                () -> structures(helper).register(crowded, withAStand));
                        helper.assertTrue(structures(helper).blueprint(big).isEmpty(), "the plan over maxVolume is registered");
                        helper.assertTrue(structures(helper).blueprint(crowded).isEmpty(),
                                "the plan over maxEntities is registered");
                        helper.assertTrue(structures(helper).blueprints().size() == before[0],
                                "a refused plan left a notice: " + structures(helper).blueprints().size() + " plans, "
                                        + before[0] + " before");
                        // Un nom qui ne peut pas être un fichier : refusé avant tout, comme pour une capture.
                        for (Id bad : List.of(new Id("test", "placement/aux"), new Id("test", "placement/dot."))) {
                            try {
                                structures(helper).register(bad, tiny);
                                helper.assertTrue(false, "the name " + bad + " was accepted");
                            } catch (IllegalArgumentException expected) {
                                // refusé : voulu
                            }
                            helper.assertTrue(structures(helper).blueprint(bad).isEmpty(), "the plan " + bad + " is registered");
                        }
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    Settings.release(SpaceConfig.STRUCTURES_MAX_VOLUME);
                    Settings.release(SpaceConfig.STRUCTURES_MAX_ENTITIES);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not back yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    helper.assertTrue(problem[0] == null, problem[0]);
                    // Le refus n'a rien laissé : le même plan, une fois les limites rendues, s'enregistre.
                    helper.assertTrue(structures(helper).register(big, flat).equals(big), "the plan was not registered after");
                    structures(helper).delete(big);
                    helper.assertTrue(structures(helper).register(small, tiny).equals(small), "the small plan was not registered");
                    structures(helper).delete(small);
                    helper.assertTrue(structures(helper).blueprints().size() == before[0], "the test left a plan behind");
                }))
                .thenSucceed();
    }

    /**
     * Les prises d'une pose tiennent tant que la pose dure, que l'horloge de l'univers saute ou non : elles se comptent en
     * secondes de la machine. (Comptées à l'heure de l'univers, un saut d'une heure ou une accélération les relâchait, et la
     * pose perdait ses chunks.)
     */
    @GameTest(template = "empty", batch = "placementClock", timeoutTicks = 1200)
    public static void aPlacementKeepsItsChunksWhenTheUniverseClockJumps(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 9);
        Id id = plan("clock");
        fr.eriniumgroup.space.core.blueprint.Blueprint.Builder builder = fr.eriniumgroup.space.core.blueprint.Blueprint
                .builder(8, 4, 8);
        for (int x = 0; x < 8; x++) {
            for (int z = 0; z < 8; z++) {
                builder.block(x, 0, z, "minecraft:stone");
            }
        }
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] violation = new String[1];
        int[] watched = new int[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    structures(helper).register(id, builder.build());
                    job[0] = structures(helper).place(id).at(OVERWORLD, at).pace(20).submit();
                    helper.assertTrue(holdsOf(helper, job[0]) > 0, "the job holds no chunk at its start");
                }))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    helper.assertTrue(!finished(job[0]), "the job is already " + job[0].state() + ": nothing left to watch");
                    // Plus que les 3 600 s que la pose demandait quand elles se comptaient en secondes d'univers.
                    SpaceServer.get().simulation().clock().skip(7200);
                }))
                .thenWaitUntil(guard(() -> {
                    // Une faute est notée au tick où elle a lieu : une attente qui échoue est rejouée, la faute se perdrait.
                    if (!finished(job[0])) {
                        watched[0]++;
                        if (holdsOf(helper, job[0]) == 0 && violation[0] == null) {
                            violation[0] = "the job runs (" + job[0].state() + ", " + job[0].progress()
                                    + ") and holds no chunk after a jump of the universe clock, tick " + watched[0];
                        }
                    }
                    succeeded(helper, job[0]);
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(violation[0] == null, violation[0]);
                    helper.assertTrue(watched[0] >= 2, "the job was watched " + watched[0] + " ticks: it proves nothing");
                    helper.assertTrue(holdsOf(helper, job[0]) == 0, "the job ended and still holds chunks");
                    structures(helper).delete(id);
                    wipe(level, box(at, 7, 3, 7));
                }))
                .thenSucceed();
    }

    // Rotation et miroir

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void rotationAndMirrorTurnBlocksAndEntities(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 1);
        // 3 x 2 x 2 : une pierre, un escalier tourné vers l'est, une porte tournée vers le nord, un cadre et un porte-armure.
        Box zone = box(at, 2, 1, 1);
        level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(at.offset(2, 0, 0), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), 2);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        level.setBlock(at.offset(1, 0, 1), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(at.offset(1, 1, 1), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        ItemFrame frame = new ItemFrame(level, at.offset(1, 0, 0), Direction.WEST);
        frame.setItem(new ItemStack(Items.DIAMOND));
        level.addFreshEntity(frame);
        ArmorStand stand = new ArmorStand(level, at.getX() + 0.5, at.getY(), at.getZ() + 1.5);
        stand.setNoGravity(true);
        stand.setYRot(30);
        level.addFreshEntity(stand);
        Id id = plan("turn");
        BlockPos turnedAt = at.offset(5, 0, 0);
        BlockPos mirroredAt = at.offset(10, 0, 0);
        Transform turn = new Transform(1, Mirror.NONE);
        Transform flip = new Transform(0, Mirror.LEFT_RIGHT);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] turned = new StructureJob[1];
        StructureJob<StructureResult>[] flipped = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    turned[0] = structures(helper).place(id).at(OVERWORLD, turnedAt).rotation(1).submit();
                    flipped[0] = structures(helper).place(id).at(OVERWORLD, mirroredAt).mirror(Mirror.LEFT_RIGHT).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    succeeded(helper, turned[0]);
                    succeeded(helper, flipped[0]);
                }))
                .thenExecute(guard(() -> {
                    // Chaque bloc est celui du plan, retourné puis tourné : comme le fait Minecraft.
                    check(helper, level, zone, turnedAt, turn, net.minecraft.world.level.block.Mirror.NONE,
                            Rotation.CLOCKWISE_90);
                    check(helper, level, zone, mirroredAt, flip, net.minecraft.world.level.block.Mirror.LEFT_RIGHT,
                            Rotation.NONE);
                    // Et en toutes lettres : un escalier vers l'est regarde le sud après un quart de tour ; une porte vers le
                    // nord regarde le sud après un retournement gauche-droite.
                    int[] stairs = turn.apply(3, 2, 2, 2, 0, 0);
                    BlockState turnedStairs = level.getBlockState(turnedAt.offset(stairs[0], stairs[1], stairs[2]));
                    helper.assertTrue(turnedStairs.getValue(StairBlock.FACING) == Direction.SOUTH, "the stairs face "
                            + turnedStairs.getValue(StairBlock.FACING));
                    int[] doorAt = flip.apply(3, 2, 2, 1, 0, 1);
                    BlockState flippedDoor = level.getBlockState(mirroredAt.offset(doorAt[0], doorAt[1], doorAt[2]));
                    helper.assertTrue(flippedDoor.getValue(DoorBlock.FACING) == Direction.SOUTH, "the door faces "
                            + flippedDoor.getValue(DoorBlock.FACING));
                    // Les entités : le cadre a tourné de l'ouest au nord, le porte-armure de 90° ; au miroir, le cadre reste
                    // tourné vers l'ouest et le porte-armure change de sens.
                    ItemFrame turnedFrame = frameIn(level, boxAround(turnedAt, turn.size(3, 2, 2)));
                    helper.assertTrue(turnedFrame.getDirection() == Direction.NORTH, "the turned frame faces "
                            + turnedFrame.getDirection());
                    helper.assertTrue(turnedFrame.getItem().is(Items.DIAMOND), "the frame lost its item");
                    int[] frameBlock = turn.apply(3, 2, 2, 1, 0, 0);
                    helper.assertTrue(turnedFrame.getPos().equals(turnedAt.offset(frameBlock[0], frameBlock[1], frameBlock[2])),
                            "the frame is at " + turnedFrame.getPos() + ", not at the turned place");
                    ArmorStand turnedStand = standIn(level, boxAround(turnedAt, turn.size(3, 2, 2)));
                    helper.assertTrue(Mth.degreesDifferenceAbs(turnedStand.getYRot(), 120) < 0.01f, "the turned stand looks at "
                            + turnedStand.getYRot());
                    double[] standAt = turn.apply(3, 2, 2, 0.5, 0, 1.5);
                    helper.assertTrue(Math.abs(turnedStand.getX() - (turnedAt.getX() + standAt[0])) < 1e-6
                            && Math.abs(turnedStand.getZ() - (turnedAt.getZ() + standAt[2])) < 1e-6, "the stand is at "
                            + turnedStand.getX() + "," + turnedStand.getZ());
                    ItemFrame flippedFrame = frameIn(level, boxAround(mirroredAt, flip.size(3, 2, 2)));
                    helper.assertTrue(flippedFrame.getDirection() == Direction.WEST, "the mirrored frame faces "
                            + flippedFrame.getDirection());
                    ArmorStand flippedStand = standIn(level, boxAround(mirroredAt, flip.size(3, 2, 2)));
                    helper.assertTrue(Mth.degreesDifferenceAbs(flippedStand.getYRot(), 150) < 0.01f,
                            "the mirrored stand looks at " + flippedStand.getYRot());
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(boxAround(turnedAt, turn.size(3, 2, 2)), level);
                    discard(boxAround(mirroredAt, flip.size(3, 2, 2)), level);
                }))
                .thenSucceed();
    }

    private static Box boxAround(BlockPos at, int[] size) {
        return new Box(at.getX(), at.getY(), at.getZ(), at.getX() + size[0] - 1, at.getY() + size[1] - 1,
                at.getZ() + size[2] - 1);
    }

    private static ItemFrame frameIn(ServerLevel level, Box box) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        List<ItemFrame> frames = level.getEntitiesOfClass(ItemFrame.class, area);
        if (frames.size() != 1) {
            throw new GameTestAssertException(frames.size() + " frames in " + box);
        }
        return frames.get(0);
    }

    private static ArmorStand standIn(ServerLevel level, Box box) {
        AABB area = new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0);
        List<ArmorStand> stands = level.getEntitiesOfClass(ArmorStand.class, area);
        if (stands.size() != 1) {
            throw new GameTestAssertException(stands.size() + " stands in " + box);
        }
        return stands.get(0);
    }

    private static void check(GameTestHelper helper, ServerLevel level, Box zone, BlockPos to, Transform transform,
            net.minecraft.world.level.block.Mirror mirror, Rotation rotation) {
        int sx = zone.maxX() - zone.minX() + 1;
        int sy = zone.maxY() - zone.minY() + 1;
        int sz = zone.maxZ() - zone.minZ() + 1;
        for (int y = 0; y < sy; y++) {
            for (int z = 0; z < sz; z++) {
                for (int x = 0; x < sx; x++) {
                    BlockState source = level.getBlockState(new BlockPos(zone.minX() + x, zone.minY() + y, zone.minZ() + z));
                    int[] moved = transform.apply(sx, sy, sz, x, y, z);
                    BlockState expected = source.mirror(mirror).rotate(rotation);
                    BlockState found = level.getBlockState(to.offset(moved[0], moved[1], moved[2]));
                    helper.assertTrue(found == expected, "at " + x + "," + y + "," + z + " the world has "
                            + BlockStateParser.serialize(found) + ", not " + BlockStateParser.serialize(expected));
                }
            }
        }
    }

    // Le rythme

    /** Une zone pleine de pierre : de quoi poser des centaines de blocs. */
    private static void block(ServerLevel level, BlockPos at, int sx, int sy, int sz) {
        fill(level, new Box(at.getX(), at.getY(), at.getZ(), at.getX() + sx - 1, at.getY() + sy - 1, at.getZ() + sz - 1),
                Blocks.GOLD_BLOCK.defaultBlockState());
    }

    /**
     * Pose un bloc plein dans une zone vide, en vérifiant à chaque tick ce que le journal doit à ce que le monde montre :
     * jamais plus de places changées que de places au journal.
     */
    private static void paced(GameTestHelper helper, int band, int targetBand, int sx, int sy, int sz, int pace, int cap,
            long minTicks, String what) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, band);
        BlockPos to = corner(helper, targetBand);
        Box zone = box(at, sx - 1, sy - 1, sz - 1);
        Box target = box(to, sx - 1, sy - 1, sz - 1);
        wipe(level, target);
        block(level, at, sx, sy, sz);
        Id id = plan(what);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] violation = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, cap);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).pace(pace).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    // Tant que le travail va : ce que le monde a de changé est au journal, avant. Une attente qui échoue est
                    // rejouée au tick suivant : la faute est notée, et jugée après.
                    if (!finished(job[0])) {
                        checkJournal(level, target, job[0], violation);
                    }
                    succeeded(helper, job[0]);
                }))
                .thenExecute(guard(() -> {
                    PlacementJob stats = placement(job[0]);
                    helper.assertTrue(violation[0] == null, violation[0]);
                    helper.assertTrue(stats.maxBatch() <= cap, "a batch wrote " + stats.maxBatch() + " places, over the cap "
                            + cap);
                    helper.assertTrue(stats.ticks() >= minTicks, "the job took " + stats.ticks() + " ticks, not " + minTicks
                            + " or more (max batch " + stats.maxBatch() + ")");
                    helper.assertTrue(stats.batches() >= 2, "the job wrote " + stats.batches() + " batches");
                    helper.assertTrue(print(level, zone).equals(print(level, target)), "the placement is not the plan");
                    System.out.printf("MEASURE %s: %d places, %d ticks, %d batches, max batch %d, journal %d bytes, %.2f ms on the "
                            + "server thread%n", what, sx * sy * sz, stats.ticks(), stats.batches(), stats.maxBatch(),
                            stats.journalBytes(), stats.workNanos() / 1e6);
                    structures(helper).delete(id);
                    Settings.reset();
                }))
                .thenSucceed();
    }

    /** Ce que le monde a de changé dans la cible est déjà au journal, forcé : jamais plus de places changées que journalisées. */
    private static void checkJournal(ServerLevel level, Box target, StructureJob<?> job, String[] violation) {
        int changed = 0;
        for (int y = target.minY(); y <= target.maxY(); y++) {
            for (int z = target.minZ(); z <= target.maxZ(); z++) {
                for (int x = target.minX(); x <= target.maxX(); x++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) {
                        changed++;
                    }
                }
            }
        }
        if (job.progress() >= 0.97) {
            // Tout est écrit et le travail s'achève (0,97) : son journal, validé, disparaît.
            return;
        }
        UndoJournal.Contents contents = journal(placement(job));
        if (contents == null && Files.exists(placement(job).journal())) {
            return; // le fichier est en train d'être écrit : on regardera au tick suivant
        }
        long journaled = contents == null ? 0 : contents.entries().stream().filter(entry -> entry instanceof UndoJournal.Batch)
                .mapToLong(entry -> ((UndoJournal.Batch) entry).cells().size()).sum();
        if (changed > journaled && violation[0] == null) {
            violation[0] = "the world changed " + changed + " places, the journal has " + journaled;
        }
    }

    @GameTest(template = "empty", batch = "placement_pace_cap", timeoutTicks = 600)
    public static void placementIsPacedWithinTheBudget(GameTestHelper helper) {
        Settings.reset();
        // 1 000 places, 50 par tick au plus : au moins vingt ticks, jamais plus de cinquante places dans un tick.
        paced(helper, 2, 4, 10, 10, 10, 0, 50, 20, "cap");
    }

    @GameTest(template = "empty", batch = "placement_pace_time", timeoutTicks = 1200)
    public static void placementKeepsToTheTimeBudget(GameTestHelper helper) {
        Settings.reset();
        Settings.hold(SpaceConfig.STRUCTURES_NANOS_PER_TICK, 100_000);
        // Une tranche de 1 440 places ne tient pas dans 0,1 ms : le travail s'étale sur plusieurs ticks. Seul l'invariant est
        // jugé (plus d'une tranche), pas le temps d'un tick, que la machine fait varier.
        paced(helper, 6, 8, 12, 10, 12, 0, 100_000, 2, "time");
    }

    @GameTest(template = "empty", batch = "placement_pace_rate", timeoutTicks = 1200)
    public static void placementKeepsToItsPace(GameTestHelper helper) {
        Settings.reset();
        // 1 000 places à 200 par seconde : au plus vingt par tick (le crédit d'un tick en retard ne vaut que deux ticks), donc au
        // moins cinquante ticks.
        paced(helper, 10, 12, 10, 10, 10, 200, 4096, 50, "rate");
    }

    // La mesure : cent mille places

    /**
     * Mesure d'une pose de 100 000 places (40 x 50 x 50), trois fois de suite sur de l'air (la première à froid, les suivantes
     * à chaud), puis d'une pose annulée à mi-chemin. Les chiffres sortent sur la sortie standard, lignes {@code MEASURE100K} ;
     * l'essai ne juge que l'invariant (la pose est celle du plan, le journal disparaît, rien n'est tenu), jamais un temps.
     */
    @GameTest(template = "empty", batch = "placement_measure", timeoutTicks = 6000)
    public static void measureAHundredThousandPlacement(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        BlockPos at = new BlockPos((origin.getX() & ~15) + 161, 100, (origin.getZ() & ~15) + 161);
        Box zone = box(at, 39, 49, 49);
        Id id = plan("hundred_thousand");
        int[] size = {40, 50, 50};
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        long[] started = new long[2];
        BlockPos[] to = new BlockPos[1];
        UUID[] held = new UUID[1];
        int[] cancelAt = new int[1];
        List<String> lines = new ArrayList<>();
        Runnable load = () -> {
            for (int dx = -16; dx <= 16 * 16; dx += 16) {
                for (int dz = -16; dz <= 16 * 5; dz += 16) {
                    level.getChunk((at.getX() + dx) >> 4, (at.getZ() + dz) >> 4);
                }
            }
        };
        var sequence = helper.startSequence();
        sequence.thenExecute(guard(() -> {
            load.run();
            wipe(level, new Box(at.getX(), at.getY(), at.getZ(), at.getX() + 5 * 48 + 40, at.getY() + 49, at.getZ() + 49));
            fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
            // Les chunks (et leurs entités, qui suivent quelques ticks plus tard) sont tenus pour toute la mesure.
            held[0] = service(helper).chunks().request(OVERWORLD)
                    .chunks((at.getX() - 16) >> 4, (at.getZ() - 16) >> 4, (at.getX() + 5 * 48 + 48) >> 4, (at.getZ() + 80) >> 4)
                    .owner(UUID.randomUUID()).lifetime(900).reason("placement measure").hold().id();
        }));
        sequence.thenWaitUntil(guard(() -> {
            started[0] = System.nanoTime();
            captured[0] = capture(helper, id, zone);
        }));
        sequence.thenWaitUntil(guard(() -> succeeded(helper, captured[0])));
        // Les entités des chunks tenus se chargent quelques ticks après les blocs : la pose les exige, on les attend.
        List<BlockPos> corners = new ArrayList<>();
        for (int number = 1; number <= 3; number++) {
            for (int dx = 0; dx <= 40; dx += 8) {
                for (int dz = 0; dz <= 50; dz += 8) {
                    corners.add(at.offset(48 * number + Math.min(dx, 39), 0, Math.min(dz, 49)));
                }
            }
        }
        sequence.thenWaitUntil(guard(() -> {
            for (BlockPos corner : corners) {
                helper.assertTrue(level.hasChunkAt(corner) && level.areEntitiesLoaded(
                        net.minecraft.world.level.ChunkPos.asLong(corner.getX() >> 4, corner.getZ() >> 4)),
                        "the entities of " + corner + " are not loaded yet");
            }
        }));
        sequence.thenExecute(guard(() -> lines.add(String.format(Locale.ROOT, "MEASURE100K capture: %d places in %.0f ms "
                + "wall clock, plan file %d bytes", size[0] * size[1] * size[2], (System.nanoTime() - started[0]) / 1e6,
                get(captured[0].result()).bytes()))));
        for (int run = 0; run < 3; run++) {
            int number = run + 1;
            sequence.thenExecute(guard(() -> {
                to[0] = at.offset(48 * number, 0, 0);
                long before = System.nanoTime();
                job[0] = structures(helper).place(id).at(OVERWORLD, to[0]).submit();
                started[1] = System.nanoTime();
                lines.add(String.format(Locale.ROOT, "MEASURE100K place %d: submit took %.1f ms on the server thread", number,
                        (started[1] - before) / 1e6));
            }));
            sequence.thenWaitUntil(guard(() -> succeeded(helper, job[0])));
            sequence.thenExecute(guard(() -> {
                PlacementJob stats = placement(job[0]);
                StructureResult result = get(job[0].result());
                helper.assertTrue(result.placed() == size[0] * size[1] * size[2], "placed " + result.placed());
                lines.add(String.format(Locale.ROOT, "MEASURE100K place %d: %d ticks, %d batches, max batch %d, %.2f ms per tick "
                        + "on average, longest step %.2f ms (%s), %.0f ms of server thread in all, %.0f ms wall clock, journal %d bytes",
                        number, stats.ticks(), stats.batches(), stats.maxBatch(), stats.workNanos() / 1e6 / stats.ticks(),
                        stats.maxStepNanos() / 1e6, stats.maxStepPhase(), stats.workNanos() / 1e6, (System.nanoTime() - started[1]) / 1e6,
                        stats.journalBytes()));
                journalSettles(helper, job[0]);
                helper.assertTrue(level.getBlockState(to[0].offset(39, 49, 49)).is(Blocks.GOLD_BLOCK), "the far corner is not there");
            }));
        }
        // Une pose annulée à mi-chemin : le temps de tout défaire.
        sequence.thenExecute(guard(() -> {
            to[0] = at.offset(48 * 4, 0, 0);
            job[0] = structures(helper).place(id).at(OVERWORLD, to[0]).submit();
        }));
        sequence.thenWaitUntil(guard(() -> helper.assertTrue(job[0].progress() >= 0.5, "progress " + job[0].progress())));
        sequence.thenExecute(guard(() -> {
            started[1] = System.nanoTime();
            cancelAt[0] = (int) level.getGameTime();
            job[0].cancel();
        }));
        sequence.thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.CANCELLED)));
        sequence.thenExecute(guard(() -> {
            PlacementJob stats = placement(job[0]);
            lines.add(String.format(Locale.ROOT, "MEASURE100K cancel at 50%%: the job had written %d batches; undone in %d server ticks, "
                    + "%.0f ms wall clock, longest step %.2f ms (%s)", stats.batches(), level.getGameTime() - cancelAt[0],
                    (System.nanoTime() - started[1]) / 1e6, stats.maxStepNanos() / 1e6, stats.maxStepPhase()));
            journalSettles(helper, job[0]);
            helper.assertTrue(level.getBlockState(to[0].offset(0, 0, 0)).isAir() && level.getBlockState(to[0].offset(39, 49, 49))
                    .isAir(), "the rollback left blocks");
        }));
        // Une pose qui remplace 100 000 places déjà occupées (quatre blocs en alternance) : le journal garde de vrais originaux.
        sequence.thenExecute(guard(() -> {
            to[0] = at.offset(48 * 5, 0, 0);
            BlockState[] mix = {Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState(),
                    Blocks.OAK_PLANKS.defaultBlockState(), Blocks.GLASS.defaultBlockState()};
            for (int y = 0; y < 50; y++) {
                for (int z = 0; z < 50; z++) {
                    for (int x = 0; x < 40; x++) {
                        level.setBlock(to[0].offset(x, y, z), mix[(x + 3 * y + 7 * z) & 3], 2 | 16);
                    }
                }
            }
            job[0] = structures(helper).place(id).at(OVERWORLD, to[0]).replaceNonAir(true).submit();
            started[1] = System.nanoTime();
        }));
        sequence.thenWaitUntil(guard(() -> succeeded(helper, job[0])));
        sequence.thenExecute(guard(() -> {
            PlacementJob stats = placement(job[0]);
            StructureResult result = get(job[0].result());
            helper.assertTrue(result.placed() == 100_000 && result.replaced() == 100_000, "placed " + result.placed()
                    + ", replaced " + result.replaced());
            lines.add(String.format(Locale.ROOT, "MEASURE100K place over 100 000 other blocks: %d ticks, %d batches, max batch %d, "
                    + "%.2f ms per tick on average, longest step %.2f ms (%s), %.0f ms wall clock, journal %d bytes",
                    stats.ticks(), stats.batches(), stats.maxBatch(), stats.workNanos() / 1e6 / stats.ticks(),
                    stats.maxStepNanos() / 1e6, stats.maxStepPhase(), (System.nanoTime() - started[1]) / 1e6,
                    stats.journalBytes()));
            lines.forEach(System.out::println);
            service(helper).chunks().release(held[0]);
            structures(helper).delete(id);
            wipe(level, new Box(at.getX(), at.getY(), at.getZ(), at.getX() + 5 * 48 + 40, at.getY() + 49, at.getZ() + 49));
        }));
        sequence.thenSucceed();
    }

    /**
     * Mesure ce que coûte, sur le fil du serveur, de tenir puis relâcher une prise de chunks (le registre est écrit sur le disque
     * et forcé à chaque fois). Les chiffres sortent sur la sortie standard, lignes {@code MEASUREHOLD} ; l'essai ne juge que
     * l'invariant (la prise relâchée n'est plus tenue), jamais un temps.
     */
    @GameTest(template = "empty", batch = "placement_hold_cost", timeoutTicks = 600)
    public static void measureAChunkHoldRelease(GameTestHelper helper) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        int cx = origin.getX() >> 4;
        int cz = origin.getZ() >> 4;
        long[] request = new long[40];
        long[] release = new long[40];
        var sequence = helper.startSequence();
        sequence.thenExecute(guard(() -> {
            for (int i = 0; i < request.length; i++) {
                long before = System.nanoTime();
                UUID hold = service(helper).chunks().request(OVERWORLD).chunks(cx, cz, cx, cz).owner(UUID.randomUUID())
                        .lifetime(60).reason("eriniumspace:structure measure").hold().id();
                request[i] = System.nanoTime() - before;
                before = System.nanoTime();
                service(helper).chunks().release(hold);
                release[i] = System.nanoTime() - before;
                helper.assertTrue(service(helper).chunks().all().stream().noneMatch(each -> each.id().equals(hold)),
                        "the released hold is still held");
            }
            // La première est à froid : on la sépare des autres.
            System.out.println(String.format(Locale.ROOT, "MEASUREHOLD release: first %.2f ms, then mean %.2f ms, max %.2f ms "
                    + "(%d runs); request: first %.2f ms, then mean %.2f ms, max %.2f ms", release[0] / 1e6,
                    java.util.Arrays.stream(release).skip(1).average().orElse(0) / 1e6,
                    java.util.Arrays.stream(release).skip(1).max().orElse(0) / 1e6, release.length - 1, request[0] / 1e6,
                    java.util.Arrays.stream(request).skip(1).average().orElse(0) / 1e6,
                    java.util.Arrays.stream(request).skip(1).max().orElse(0) / 1e6));
        }));
        sequence.thenSucceed();
    }

    // Tout défaire

    /** Une cible avec de quoi perdre : des coffres pleins, des blocs, un porte-armure. */
    private static void stockedTarget(ServerLevel level, BlockPos to) {
        fill(level, box(to, 4, 2, 3), Blocks.COBBLESTONE.defaultBlockState());
        level.setBlock(to.offset(1, 0, 0), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH), 2);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(to.offset(1, 0, 0));
        chest.setItem(0, new ItemStack(Items.GOLDEN_APPLE, 3));
        chest.setItem(5, new ItemStack(Items.APPLE, 7));
        level.setBlock(to.offset(0, 0, 0), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST), 2);
        ((ChestBlockEntity) level.getBlockEntity(to)).setItem(2, new ItemStack(Items.EMERALD, 9));
        level.setBlock(to.offset(4, 2, 3), Blocks.OAK_PLANKS.defaultBlockState(), 2);
        ArmorStand stand = new ArmorStand(level, to.getX() + 3.5, to.getY() + 1, to.getZ() + 0.5);
        stand.setNoGravity(true);
        stand.setCustomName(Component.literal("bystander"));
        level.addFreshEntity(stand);
    }

    @GameTest(template = "empty", batch = "placement_failure", timeoutTicks = 600)
    public static void aFailureRollsEverythingBack(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 14);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("failure");
        house(level, at);
        stockedTarget(level, to);
        ServerPlayer player = TestPlayers.connected(helper);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        String[] left = new String[1];
        int[] holds = new int[1];
        boolean[] seen = new boolean[1];
        String[] events = new String[1];
        Consumer<StructureProgressEvent> cancel = event -> {
            if (job[0] != null && event.job() == job[0] && event.progress() >= 0.5) {
                event.setCanceled(true);
            }
        };
        Consumer<StructureEndEvent> ended = event -> {
            if (job[0] != null && event.job() == job[0]) {
                events[0] = "end " + event.state();
            }
        };
        listen(StructureProgressEvent.class, cancel);
        listen(StructureEndEvent.class, ended);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 10);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    left[0] = left(helper);
                    holds[0] = service(helper).chunks().all().size();
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true).actor(player).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    // Pendant le travail, la cible n'est plus ce qu'elle était, et rien n'est au sol.
                    if (!finished(job[0]) && !print(level, target).equals(before[0])) {
                        seen[0] = true;
                    }
                    helper.assertTrue(items(level, target) == 0, "a block dropped its contents");
                    ended(helper, job[0], StructureJob.State.FAILED);
                }))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(cancel);
                    MinecraftForge.EVENT_BUS.unregister(ended);
                    helper.assertTrue(seen[0], "the placement never changed the target before it was undone");
                    helper.assertTrue(job[0].failure().map(Object::toString).orElse("").contains("listener"), "the failure is " + job[0].failure());
                    helper.assertTrue(job[0].result().isCompletedExceptionally(), "the result is not failed");
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    helper.assertTrue(items(level, target) == 0, "the rollback dropped items");
                    helper.assertTrue(apples(level, target) == 7, "the chests hold " + apples(level, target) + " apples");
                    helper.assertTrue("end FAILED".equals(events[0]), "the end event: " + events[0]);
                    journalSettles(helper, job[0]);
                    helper.assertTrue(RegionProtection.mayModify(player, level, to), "the target is still locked");
                    helper.assertTrue(left(helper).equals(left[0]) && service(helper).chunks().all().size() == holds[0],
                            "the job left something behind: " + left(helper));
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                    leave(helper, player);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_cancel", timeoutTicks = 600)
    public static void cancelRollsBack(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 15);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("cancel");
        house(level, at);
        stockedTarget(level, to);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 10);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(placement(job[0]).batches() >= 3 && !finished(job[0]),
                        "the job has written " + placement(job[0]).batches() + " batches, state " + job[0].state())))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!print(level, target).equals(before[0]), "nothing was written yet");
                    job[0].cancel();
                    helper.assertTrue(job[0].state() == StructureJob.State.ROLLING_BACK
                            || job[0].state() == StructureJob.State.CANCELLED, "the job is " + job[0].state());
                    // Annuler deux fois ne change rien.
                    job[0].cancel();
                }))
                .thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.CANCELLED)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(job[0].result().isCancelled(), "the result is not cancelled");
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    helper.assertTrue(items(level, target) == 0, "the rollback dropped items");
                    journalSettles(helper, job[0]);
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_containers", timeoutTicks = 600)
    public static void containersAreNotDuplicatedOrLostByARollback(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 16);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("containers");
        house(level, at);
        stockedTarget(level, to);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        StructureJob<StructureResult>[] done = new StructureJob[1];
        String[] before = new String[1];
        // Ce qui est tombé au sol est noté à chaque tick et jugé à la fin : une attente qui échoue est rejouée, et le dernier
        // message (le travail est fini) cacherait le premier (le coffre a lâché son contenu).
        String[] dropped = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 10);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    // Les pommes de la cible (7) et de la source (5) : le plan les a, les remplace, puis on annule.
                    helper.assertTrue(apples(level, target) == 7 && apples(level, zone) == 5, "the setup is wrong");
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    if (items(level, target) != 0 && dropped[0] == null) {
                        dropped[0] = "a replaced chest dropped its contents (" + items(level, target) + " items) at batch "
                                + placement(job[0]).batches();
                    }
                    helper.assertTrue(placement(job[0]).batches() >= 4 && !finished(job[0]), "the job has written "
                            + placement(job[0]).batches() + " batches, state " + job[0].state());
                }))
                .thenExecute(guard(() -> job[0].cancel()))
                .thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.CANCELLED)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(dropped[0] == null, dropped[0]);
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was");
                    helper.assertTrue(apples(level, target) == 7 && apples(level, zone) == 5, "the chests hold "
                            + apples(level, target) + " and " + apples(level, zone) + " apples after the rollback");
                    helper.assertTrue(items(level, target) == 0 && items(level, zone) == 0, "the rollback dropped items");
                    // Menée à bout, la pose remplace les coffres de la cible : leur contenu n'est pas lâché au sol non plus,
                    // et la source n'a rien perdu.
                    done[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    if (items(level, target) != 0 && dropped[0] == null) {
                        dropped[0] = "a replaced chest dropped its contents while the placement ran";
                    }
                    succeeded(helper, done[0]);
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(dropped[0] == null, dropped[0]);
                    helper.assertTrue(apples(level, target) == 5 && apples(level, zone) == 5, "the chests hold "
                            + apples(level, target) + " and " + apples(level, zone) + " apples after the placement");
                    helper.assertTrue(items(level, target) == 0, "the placement dropped items");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Un arrêt brutal

    /** Un second service sur les mêmes dossiers, comme un redémarrage, avec son propre stockage rouvert depuis le disque. */
    private static final class Rig {
        final ExecutorService background = Executors.newSingleThreadExecutor();
        final Path folder;
        final Path records;
        StructureLocks locks = new StructureLocks();
        CachedStore store;
        StructureServiceImpl service;

        Rig(MinecraftServer server) {
            this.folder = server.getWorldPath(DIRECTORY).resolve("test-crash-" + UUID.randomUUID());
            this.records = folder.resolve("records");
        }

        StructureServiceImpl open(GameTestHelper helper) {
            try {
                if (store != null) {
                    store.flush();
                }
                store = new CachedStore(RecordBackend.open(records), Runnable::run);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            locks = new StructureLocks();
            service = new StructureServiceImpl(server(helper), PlacementGameTests.service(helper), store, background, folder,
                    locks, type -> null);
            return service;
        }

        void close() {
            background.shutdown();
            deleteTree(folder);
        }
    }

    @GameTest(template = "empty", batch = "placement_crash_place", timeoutTicks = 900)
    public static void aCrashMidPlacementIsUndoneAtStart(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 29);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("crash");
        house(level, at);
        stockedTarget(level, to);
        Rig rig = new Rig(server(helper));
        StructureServiceImpl[] first = new StructureServiceImpl[1];
        StructureServiceImpl[] second = new StructureServiceImpl[1];
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    first[0] = rig.open(helper);
                    captured[0] = first[0].capture(id, OVERWORLD).box(zone).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    first[0].tick();
                    succeeded(helper, captured[0]);
                }))
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 8);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = first[0].place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    // Le serveur « s'arrête » ici : on ne fait plus avancer ce service, comme si le processus était mort au
                    // milieu de la pose, des tranches écrites dans le monde et au journal.
                    first[0].tick();
                    UndoJournal.Contents contents = journal(placement(job[0]));
                    helper.assertTrue(journaledBatches(contents) >= 4, "the journal has " + journaledBatches(contents)
                            + " batches");
                    helper.assertTrue(!finished(job[0]), "the job finished: " + job[0].state());
                }))
                .thenIdle(10)
                .thenExecute(guard(() -> {
                    helper.assertTrue(!print(level, target).equals(before[0]), "the crash came before anything was written");
                    helper.assertTrue(Files.exists(placement(job[0]).journal()), "there is no journal");
                    second[0] = rig.open(helper);
                    helper.assertTrue(second[0].problems().isEmpty(), "the start found problems: " + second[0].problems());
                    helper.assertTrue(second[0].jobs().size() == 1, "the start has " + second[0].jobs().size() + " jobs");
                    helper.assertTrue(second[0].jobs().get(0).state() == StructureJob.State.ROLLING_BACK, "the recovery is "
                            + second[0].jobs().get(0).state());
                }))
                .thenWaitUntil(guard(() -> {
                    second[0].tick();
                    helper.assertTrue(finished(second[0].jobs().get(0)), "the recovery is "
                            + second[0].jobs().get(0).state());
                }))
                .thenExecute(guard(() -> {
                    StructureJob<?> recovery = second[0].jobs().get(0);
                    helper.assertTrue(recovery.state() == StructureJob.State.FAILED && recovery.failure().map(Object::toString).orElse("")
                            .contains("interrupted"), "the recovery is " + recovery.state() + ": " + recovery.failure());
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    helper.assertTrue(items(level, target) == 0, "the recovery dropped items");
                    helper.assertTrue(Files.exists(placement(job[0]).journal()), "the journal went before the world was saved");
                    second[0].saved(OVERWORLD);
                    helper.assertTrue(!Files.exists(placement(job[0]).journal()), "the journal is still there");
                    helper.assertTrue(second[0].blueprint(id).isPresent(), "the plan is gone");
                    // Un troisième démarrage n'a plus rien à défaire.
                    StructureServiceImpl third = rig.open(helper);
                    helper.assertTrue(third.jobs().isEmpty(), "a third start found jobs: " + third.jobs());
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    rig.close();
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Déplacer

    @GameTest(template = "empty", batch = "placement_move", timeoutTicks = 900)
    public static void aMoveNeverLosesNorDuplicates(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 17);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        house(level, at);
        String original = print(level, zone);
        String empty = print(level, target);
        StructureJob<StructureResult>[] job = new StructureJob[1];
        int[] seen = new int[2];
        // Ce qui est vu à chaque tick est noté ici et jugé à la fin : une assertion levée dans l'attente est rejouée au tick
        // suivant (et oubliée) quand le monde change.
        List<String> violations = new ArrayList<>();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 12);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    job[0] = structures(helper).move().from(OVERWORLD, zone).to(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    // À aucun moment il n'y a moins de cinq pommes ni de dix : rien n'est perdu, ni doublé au-delà de ce que
                    // le déplacement doit montrer entre ses deux phases (les deux copies coexistent).
                    int count = apples(level, zone) + apples(level, target);
                    if (count < 5 || count > 10) {
                        violations.add("the move shows " + count + " apples");
                    }
                    if (count == 10) {
                        seen[0]++;
                    }
                    if (items(level, zone) != 0 || items(level, target) != 0) {
                        violations.add("the move dropped items");
                    }
                    seen[1] = Math.max(seen[1], placement(job[0]).batches());
                    succeeded(helper, job[0]);
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(violations.isEmpty(), "the move broke an invariant: " + violations);
                    helper.assertTrue(seen[0] > 0, "the check never saw both copies together: it did not watch the move");
                    StructureResult result = get(job[0].result());
                    helper.assertTrue(print(level, target).equals(original), "the target is not the source:\n" + original
                            + "\n--\n" + print(level, target));
                    // La source est vide : plus un bloc, plus une entité.
                    String after = print(level, zone);
                    helper.assertTrue(after.lines().noneMatch(line -> line.contains("entity")), "the source has an entity");
                    helper.assertTrue(after.lines().filter(line -> !line.contains("minecraft:air")).findAny().isEmpty(),
                            "the source still has blocks:\n" + after);
                    helper.assertTrue(apples(level, zone) == 0 && apples(level, target) == 5, "the chests hold "
                            + apples(level, zone) + " and " + apples(level, target) + " apples");
                    helper.assertTrue(entitiesIn(level, target) == 2 && entitiesIn(level, zone) == 0, "the entities are "
                            + entitiesIn(level, zone) + " in the source, " + entitiesIn(level, target) + " in the target");
                    helper.assertTrue(result.entities() == 2, "the result counts " + result.entities() + " entities");
                    helper.assertTrue(result.skipped().isEmpty(), "the move skipped " + result.skipped());
                    helper.assertTrue(items(level, zone) == 0 && items(level, target) == 0, "the move dropped items");
                    journalSettles(helper, job[0]);
                    helper.assertTrue(seen[1] >= 4, "the move had " + seen[1] + " batches");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    discard(zone, level);
                    discard(target, level);
                    helper.assertTrue(empty.lines().noneMatch(line -> line.contains("chest")), "the target was not empty");
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_crash_move", timeoutTicks = 900)
    public static void aCrashBetweenTheTwoPhasesOfAMoveLeavesTheSource(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 30);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        house(level, at);
        String original = print(level, zone);
        String empty = print(level, target);
        Rig rig = new Rig(server(helper));
        StructureServiceImpl[] first = new StructureServiceImpl[1];
        StructureServiceImpl[] second = new StructureServiceImpl[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        StructureLocks[] locks = new StructureLocks[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 6);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    first[0] = rig.open(helper);
                    job[0] = first[0].move().from(OVERWORLD, zone).to(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    // On s'arrête quand le journal dit « la cible est posée » et qu'il a déjà effacé de la source : le monde a
                    // les deux, ou presque.
                    first[0].tick();
                    UndoJournal.Contents contents = journal(placement(job[0]));
                    helper.assertTrue(contents != null && contents.entries().stream().anyMatch(entry -> entry
                            instanceof UndoJournal.PhaseDone) && contents.entries().stream().filter(entry -> entry
                            instanceof UndoJournal.Batch batch && batch.zone() == 1).count() >= 2,
                            "the journal is not between the two phases: " + (contents == null ? null : contents.entries().size()));
                    helper.assertTrue(!finished(job[0]), "the job finished: " + job[0].state());
                }))
                .thenIdle(10)
                .thenExecute(guard(() -> {
                    helper.assertTrue(!print(level, zone).equals(original), "the source was not touched yet");
                    helper.assertTrue(!print(level, target).equals(empty), "the target was not written yet");
                    second[0] = rig.open(helper);
                    helper.assertTrue(second[0].jobs().size() == 1, "the start has " + second[0].jobs().size() + " jobs");
                }))
                .thenWaitUntil(guard(() -> {
                    second[0].tick();
                    helper.assertTrue(finished(second[0].jobs().get(0)), "the recovery is "
                            + second[0].jobs().get(0).state());
                }))
                .thenExecute(guard(() -> {
                    // Ni l'un ni l'autre, ni les deux : la source comme avant, la cible comme avant.
                    helper.assertTrue(print(level, zone).equals(original), "the source is not what it was:\n" + original
                            + "\n--\n" + print(level, zone));
                    helper.assertTrue(print(level, target).equals(empty), "the target is not empty:\n" + print(level, target));
                    helper.assertTrue(apples(level, zone) == 5 && apples(level, target) == 0, "the chests hold "
                            + apples(level, zone) + " and " + apples(level, target) + " apples");
                    helper.assertTrue(items(level, zone) == 0 && items(level, target) == 0, "the recovery dropped items");
                    second[0].saved(OVERWORLD);
                    helper.assertTrue(!Files.exists(placement(job[0]).journal()), "the journal is still there");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    rig.close();
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Ce qui est refusé avant d'écrire

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 200)
    public static void overlappingSourceAndTargetIsRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 18);
        Box zone = box(at, 4, 2, 3);
        house(level, at);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    String print = print(level, zone);
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).move().from(OVERWORLD, zone)
                            .to(OVERWORLD, at.offset(2, 0, 0)).submit());
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).move().from(OVERWORLD, zone)
                            .to(OVERWORLD, at.offset(0, 1, 1)).rotation(1).submit());
                    // Tourné, le coin d'arrivée peut ne pas recouvrir la source : c'est la boîte tournée qui compte.
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).move().from(OVERWORLD, zone)
                            .to(OVERWORLD, at.offset(3, 0, 0)).rotation(1).submit());
                    helper.assertTrue(left(helper).equals(before) && print(level, zone).equals(print), "a refusal left "
                            + "something behind: " + left(helper));
                    discard(zone, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void placingOnAnotherOwnersRegionIsRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 19);
        Box zone = box(at, 2, 1, 2);
        BlockPos to = at.offset(6, 0, 0);
        Box target = box(to, 2, 1, 2);
        Id id = plan("rights");
        fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
        UUID ownerId = UUID.randomUUID();
        Region region = region(helper, Owner.player(ownerId), List.of(target));
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        ServerPlayer stranger = TestPlayers.connected(helper);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    String print = print(level, target);
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(OVERWORLD, to).actor(stranger).submit());
                    // Poser à moitié sur la région, à moitié dehors, est refusé aussi.
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(OVERWORLD, to.offset(2, 0, 0)).actor(stranger).submit());
                    helper.assertTrue(left(helper).equals(before) && print(level, target).equals(print),
                            "a refusal left something behind: " + left(helper));
                    // Le propriétaire passe, et du code sans joueur aussi ; une zone hors de la région n'a besoin de rien.
                    StructureJob<StructureResult> mine = structures(helper).place(id).at(OVERWORLD, to).actor(owner).submit();
                    mine.cancel();
                    helper.assertTrue(mine.state() == StructureJob.State.CANCELLED, "the cancelled job is " + mine.state());
                    StructureJob<StructureResult> trusted = structures(helper).place(id).at(OVERWORLD, to).actor(null).submit();
                    trusted.cancel();
                    StructureJob<StructureResult> elsewhere = structures(helper).place(id).at(OVERWORLD, at.offset(12, 0, 0))
                            .actor(stranger).submit();
                    elsewhere.cancel();
                    helper.assertTrue(left(helper).equals(before), "the cancelled jobs left something behind: " + left(helper));
                    service(helper).regions().remove(region.id());
                    leave(helper, owner, stranger);
                    structures(helper).delete(id);
                    discard(zone, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void anOperatorMay(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 20);
        Box zone = box(at, 2, 1, 2);
        BlockPos to = at.offset(6, 0, 0);
        Box target = box(to, 2, 1, 2);
        Id id = plan("operator");
        fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
        Region region = region(helper, Owner.player(UUID.randomUUID()), List.of(target));
        ServerPlayer operator = TestPlayers.connected(helper);
        server(helper).getPlayerList().getOps().add(new ServerOpListEntry(operator.getGameProfile(), 4, false));
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> job[0] = structures(helper).place(id).at(OVERWORLD, to).actor(operator).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(print(level, target).equals(print(level, zone)), "the operator's placement is not the plan");
                    service(helper).regions().remove(region.id());
                    server(helper).getPlayerList().getOps().remove(operator.getGameProfile());
                    leave(helper, operator);
                    structures(helper).delete(id);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void aBoxStraddlingTwoRegionsNeedsBoth(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 21);
        Box zone = box(at, 3, 1, 1);
        BlockPos to = at.offset(6, 0, 0);
        Id id = plan("straddle");
        fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Region left = region(helper, Owner.player(first), List.of(box(to, 1, 1, 1)));
        Region right = region(helper, Owner.player(second), List.of(box(to.offset(2, 0, 0), 1, 1, 1)));
        ServerPlayer one = TestPlayers.connected(helper, first);
        ServerPlayer two = TestPlayers.connected(helper, second);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    // Le plan fait quatre de large : il recouvre les deux régions, qui sont à deux propriétaires.
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(OVERWORLD, to).actor(one).submit());
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(OVERWORLD, to).actor(two).submit());
                    helper.assertTrue(left(helper).equals(before), "a refusal left something behind");
                    // La seconde région donnée au premier : il passe.
                    service(helper).regions().remove(right.id());
                    Region both = region(helper, Owner.player(first), List.of(box(to.offset(2, 0, 0), 1, 1, 1)));
                    StructureJob<StructureResult> job = structures(helper).place(id).at(OVERWORLD, to).actor(one).submit();
                    job.cancel();
                    helper.assertTrue(job.state() == StructureJob.State.CANCELLED, "the job is " + job.state());
                    service(helper).regions().remove(both.id());
                    service(helper).regions().remove(left.id());
                    leave(helper, one, two);
                    structures(helper).delete(id);
                    discard(zone, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 200)
    public static void anUnloadedWorldIsRefused(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 22);
        Id id = plan("unloaded");
        fill(level, box(at, 1, 1, 1), Blocks.GOLD_BLOCK.defaultBlockState());
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, box(at, 1, 1, 1))))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).place(id)
                            .at(new Id("test", "nowhere"), at).submit());
                    BlockPos far = new BlockPos(20_000_000, 100, 20_000_000);
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).place(id)
                            .at(OVERWORLD, far).submit());
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).place(id)
                            .at(OVERWORLD, at.atY(level.getMaxBuildHeight() - 1)).submit());
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).place(new Id("test",
                            "no_such_plan")).at(OVERWORLD, at).submit());
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).move()
                            .from(new Id("test", "nowhere"), box(at, 1, 1, 1)).to(OVERWORLD, at.offset(4, 0, 0)).submit());
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).move()
                            .from(OVERWORLD, box(far, 1, 1, 1)).to(OVERWORLD, at.offset(4, 0, 0)).submit());
                    helper.assertTrue(left(helper).equals(before), "a refusal left something behind: " + left(helper));
                    structures(helper).delete(id);
                    discard(box(at, 1, 1, 1), level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_size", timeoutTicks = 200)
    public static void aTooBigOrTooTallPlacementIsRefusedBeforeAnything(GameTestHelper helper) {
        Settings.reset();
        BlockPos at = corner(helper, 23);
        Id tall = plan("tall");
        Id wide = plan("wide");
        Id many = plan("many");
        vanilla(helper, tall, 1, 400, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
        vanilla(helper, wide, 5, 5, 5, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
        vanilla(helper, many, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_MAX_VOLUME, 100)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = left(helper);
                    // 5 x 5 x 5 = 125 places, la limite est 100 ; 400 de haut : plus que le monde.
                    refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures(helper).place(wide)
                            .at(OVERWORLD, at).submit());
                    refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures(helper).place(tall)
                            .at(OVERWORLD, at).submit());
                    Settings.release(SpaceConfig.STRUCTURES_MAX_VOLUME);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures(helper).place(tall)
                            .at(OVERWORLD, at).submit());
                    Settings.hold(SpaceConfig.STRUCTURES_MAX_VOLUME, 125);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    // La limite elle-même passe.
                    StructureJob<StructureResult> exact = structures(helper).place(wide).at(OVERWORLD, at).submit();
                    exact.cancel();
                    helper.assertTrue(exact.state() == StructureJob.State.CANCELLED, "state " + exact.state());
                    Settings.release(SpaceConfig.STRUCTURES_MAX_VOLUME);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    // Des demandes qui n'ont pas de sens.
                    try {
                        structures(helper).place(many).at(OVERWORLD, at).anchor("nowhere").submit();
                        throw new GameTestAssertException("an unknown anchor was accepted");
                    } catch (IllegalArgumentException expected) {
                        helper.assertTrue(expected.getMessage().contains("nowhere"), expected.getMessage());
                    }
                    try {
                        structures(helper).place(many).submit();
                        throw new GameTestAssertException("a placement without a place was accepted");
                    } catch (IllegalStateException expected) {
                        // voulu
                    }
                    try {
                        structures(helper).place(many).pace(-1);
                        throw new GameTestAssertException("a negative pace was accepted");
                    } catch (IllegalArgumentException expected) {
                        // voulu
                    }
                    helper.assertTrue(left(helper).equals(before[0]), "a refusal left something behind: " + left(helper));
                    structures(helper).delete(tall);
                    structures(helper).delete(wide);
                    structures(helper).delete(many);
                }))
                .thenSucceed();
    }

    // Les limites

    @GameTest(template = "empty", batch = "placement_limits", timeoutTicks = 300)
    public static void limitsPerOwnerAndQueue(GameTestHelper helper) {
        Settings.reset();
        BlockPos at = corner(helper, 31);
        Id id = plan("limits");
        vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}, {1, 0, 0, 0}});
        ServerPlayer one = TestPlayers.connected(helper);
        ServerPlayer two = TestPlayers.connected(helper);
        List<StructureJob<?>> jobs = new ArrayList<>();
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    before[0] = left(helper);
                    Settings.hold(SpaceConfig.STRUCTURES_JOBS_PER_OWNER, 2);
                    Settings.hold(SpaceConfig.STRUCTURES_MAX_QUEUED, 3);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    // Au rythme d'un bloc par seconde, aucun ne finit pendant l'essai.
                    jobs.add(structures(helper).place(id).at(OVERWORLD, at).pace(1).actor(one).submit());
                    jobs.add(structures(helper).place(id).at(OVERWORLD, at.offset(4, 0, 0)).pace(1).actor(one).submit());
                    refusedWith(helper, SpaceRefusedException.LIMIT_REACHED, () -> structures(helper).place(id)
                            .at(OVERWORLD, at.offset(8, 0, 0)).pace(1).actor(one).submit());
                    jobs.add(structures(helper).place(id).at(OVERWORLD, at.offset(8, 0, 0)).pace(1).actor(two).submit());
                    // Trois travaux en cours : la file est pleine, pour tous, du code de confiance compris.
                    refusedWith(helper, SpaceRefusedException.LIMIT_REACHED, () -> structures(helper).place(id)
                            .at(OVERWORLD, at.offset(12, 0, 0)).pace(1).actor(two).submit());
                    refusedWith(helper, SpaceRefusedException.LIMIT_REACHED, () -> structures(helper).place(id)
                            .at(OVERWORLD, at.offset(12, 0, 0)).pace(1).submit());
                    helper.assertTrue(running(helper) == 3, "the server has " + running(helper) + " jobs");
                    // Un travail fini libère sa place.
                    jobs.get(0).cancel();
                    helper.assertTrue(running(helper) == 2, "the server has " + running(helper) + " jobs after a cancel");
                    jobs.add(structures(helper).place(id).at(OVERWORLD, at.offset(12, 0, 0)).pace(1).actor(one).submit());
                    jobs.forEach(StructureJob::cancel);
                    helper.assertTrue(left(helper).equals(before[0]), "the jobs left something behind: " + left(helper));
                    // Sans limite, 0 : autant qu'on veut.
                    Settings.hold(SpaceConfig.STRUCTURES_JOBS_PER_OWNER, 0);
                    Settings.hold(SpaceConfig.STRUCTURES_MAX_QUEUED, 0);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    List<StructureJob<?>> many = new ArrayList<>();
                    for (int i = 0; i < 6; i++) {
                        many.add(structures(helper).place(id).at(OVERWORLD, at.offset(2 * i, 0, 4)).pace(1).actor(one)
                                .submit());
                    }
                    many.forEach(StructureJob::cancel);
                    Settings.release(SpaceConfig.STRUCTURES_JOBS_PER_OWNER);
                    Settings.release(SpaceConfig.STRUCTURES_MAX_QUEUED);
                    leave(helper, one, two);
                    structures(helper).delete(id);
                }))
                .thenSucceed();
    }

    // Le verrou

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void theLockRefusesOtherChanges(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 24);
        Id id = plan("lock");
        vanilla(helper, id, 4, 1, 4, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}, {3, 0, 3, 0}});
        BlockPos to = at.offset(4, 0, 4);
        BlockPos inside = to.offset(1, 0, 1);
        BlockPos outside = to.offset(8, 0, 1);
        ServerPlayer player = TestPlayers.connected(helper);
        ServerPlayer operator = TestPlayers.connected(helper);
        server(helper).getPlayerList().getOps().add(new ServerOpListEntry(operator.getGameProfile(), 4, false));
        StructureJob<StructureResult>[] job = new StructureJob[1];
        StructureJob<BlueprintInfo>[] capture = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(RegionProtection.mayModify(player, level, inside), "the zone is locked before the job");
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).pace(1).submit();
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!finished(job[0]), "the job finished at once");
                    helper.assertTrue(!RegionProtection.mayModify(player, level, inside), "a player may build in the zone");
                    helper.assertTrue(!RegionProtection.mayModify(operator, level, inside), "an operator may build in the zone");
                    helper.assertTrue(!RegionProtection.mayFlow(level, outside, inside), "a liquid flowed into the zone");
                    helper.assertTrue(!RegionProtection.mayMoveItems(level, outside, inside), "a hopper acted in the zone");
                    helper.assertTrue(!RegionProtection.mayFall(level, outside, inside), "a block fell into the zone");
                    helper.assertTrue(!service(helper).regions().mayChange(level, inside, RegionType.PISTON, null, outside),
                            "a piston moved a block of the zone");
                    helper.assertTrue(!service(helper).regions().mayChange(level, inside, RegionType.EXPLOSION, null, null),
                            "an explosion reached the zone");
                    helper.assertTrue(RegionProtection.mayModify(player, level, outside), "a block outside the zone is locked");
                    // Un autre travail ne s'y glisse pas : ni pose, ni déplacement, ni capture.
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).place(id)
                            .at(OVERWORLD, to.offset(1, 0, 0)).submit());
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).move()
                            .from(OVERWORLD, box(to, 1, 0, 1)).to(OVERWORLD, to.offset(8, 0, 0)).submit());
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).capture(plan("inside"), OVERWORLD)
                            .box(box(to, 1, 0, 1)).submit());
                    job[0].cancel();
                }))
                .thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.CANCELLED)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(RegionProtection.mayModify(player, level, inside), "the zone is still locked");
                    helper.assertTrue(RegionProtection.mayModify(operator, level, inside), "the operator is still locked out");
                    helper.assertTrue(service(helper).regions().mayChange(level, inside, RegionType.PISTON, null, outside),
                            "pistons are still refused");
                    // La zone rendue, une capture y passe.
                    capture[0] = structures(helper).capture(plan("after"), OVERWORLD).box(box(to, 1, 0, 1)).submit();
                    capture[0].cancel();
                    server(helper).getPlayerList().getOps().remove(operator.getGameProfile());
                    leave(helper, player, operator);
                    structures(helper).delete(id);
                }))
                .thenSucceed();
    }

    // Un engin d'AxionEngine

    @GameTest(template = "empty", batch = "placement_craft", timeoutTicks = 200)
    public static void anAssemblyInTheWayRefuses(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 28);
        Id id = plan("craft");
        Assembly[] craft = new Assembly[1];
        String[] before = new String[1];
        // La zone visée plus loin est hors des chunks de l'essai, et les entités d'un chunk arrivent après ses blocs : tant
        // qu'elles n'étaient pas là, le refus attendu pour l'engin était rendu « injoignable ».
        BlockPos far = at.offset(-40, 0, 0);
        List<BlockPos> zones = List.of(at, far, far.offset(8, 0, 0));
        List<ChunkPos> forced = zones.stream().map(ChunkPos::new).distinct()
                .filter(chunk -> level.setChunkForced(chunk.x, chunk.z, true)).toList();
        Chunks.Await await = new Chunks.Await(helper);
        helper.startSequence()
                .thenWaitUntil(guard(() -> await.until(level, zones)))
                .thenExecute(guard(() -> {
                    vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
                    before[0] = left(helper);
                    craft[0] = AxionApi.get().assemblies().spawn(level, BUGGY,
                            new net.minecraft.world.phys.Vec3(at.getX() + 4.5, at.getY() + 2, at.getZ() + 4.5), new Quaternionf());
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    Box around = box(at, 8, 8, 8);
                    BlockPos clear = at.offset(-40, 0, 0);
                    // Poser dans la zone de l'engin, déplacer sa zone, ou déplacer vers lui : refusé, sans rien lâcher.
                    SpaceRefusedException placed = refused(() -> structures(helper).place(id).at(OVERWORLD, at.offset(3, 0, 3))
                            .submit());
                    helper.assertTrue(placed.reason().equals(SpaceRefusedException.IN_USE) && placed.getMessage()
                            .contains("AxionEngine"), "refused for " + placed.reason() + ": " + placed.getMessage());
                    refusedWith(helper, SpaceRefusedException.IN_USE, () -> structures(helper).move().from(OVERWORLD, around)
                            .to(OVERWORLD, clear).submit());
                    refusedWith(helper, SpaceRefusedException.IN_USE, () -> structures(helper).move()
                            .from(OVERWORLD, box(clear, 1, 1, 1)).to(OVERWORLD, at.offset(2, 0, 2)).submit());
                    helper.assertTrue(left(helper).equals(before[0]), "a refusal left something behind: " + left(helper));
                    // Une zone sans l'engin passe.
                    StructureJob<StructureResult> clearPlace = structures(helper).place(id).at(OVERWORLD, clear).submit();
                    clearPlace.cancel();
                    craft[0].remove();
                    structures(helper).delete(id);
                    forced.forEach(chunk -> level.setChunkForced(chunk.x, chunk.z, false));
                }))
                .thenSucceed();
    }

    /** Commencer une construction ne force rien sur le disque pendant le tick : sa prise de chunks attend le vidage. */
    @GameTest(template = "empty", batch = "placement_start_cost", timeoutTicks = 400)
    public static void aJobStartForcesNothingToDisk(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 29);
        Id id = plan("start_cost");
        Chunks.Await await = new Chunks.Await(helper);
        helper.startSequence()
                .thenWaitUntil(guard(() -> await.until(level, List.of(at))))
                .thenExecute(guard(() -> {
                    vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
                    var store = fr.eriniumgroup.space.server.SpaceServer.get().simulation().store();
                    store.flush();
                    StructureJob<StructureResult> job = structures(helper).place(id).at(OVERWORLD, at).submit();
                    boolean waiting = store.hasPending();
                    job.cancel();
                    structures(helper).delete(id);
                    helper.assertTrue(waiting, "the start of the job was forced to disk on the server thread");
                }))
                .thenSucceed();
    }

    // Ce que le plan ne dit pas, ou ne sait pas poser

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void unknownBlocksAndVoidAreNotPlaced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 26);
        Id id = plan("unknown");
        // Quatre places : une pierre, un bloc que ce serveur ne connaît pas, du vide de structure, de l'air.
        vanilla(helper, id, 4, 1, 1, List.of("minecraft:stone", "nomod:ghost", "minecraft:structure_void", "minecraft:air"),
                new int[][] {{0, 0, 0, 0}, {1, 0, 0, 1}, {2, 0, 0, 2}, {3, 0, 0, 3}});
        BlockPos keep = at.offset(0, 2, 0);
        BlockPos replace = at.offset(0, 4, 0);
        level.setBlock(keep.offset(2, 0, 0), Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
        level.setBlock(keep.offset(3, 0, 0), Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
        level.setBlock(replace.offset(2, 0, 0), Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
        level.setBlock(replace.offset(3, 0, 0), Blocks.DIAMOND_BLOCK.defaultBlockState(), 2);
        StructureJob<StructureResult>[] gentle = new StructureJob[1];
        StructureJob<StructureResult>[] firm = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    gentle[0] = structures(helper).place(id).at(OVERWORLD, keep).submit();
                    firm[0] = structures(helper).place(id).at(OVERWORLD, replace).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    succeeded(helper, gentle[0]);
                    succeeded(helper, firm[0]);
                }))
                .thenExecute(guard(() -> {
                    StructureResult soft = get(gentle[0].result());
                    helper.assertTrue(soft.placed() == 1, "placed " + soft.placed());
                    helper.assertTrue(soft.skipped().stream().anyMatch(note -> note.text().contains("nomod:ghost")),
                            "the unknown block is not named: " + soft.skipped());
                    helper.assertTrue(level.getBlockState(keep).is(Blocks.STONE), "the stone is not there");
                    helper.assertTrue(level.getBlockState(keep.offset(1, 0, 0)).isAir(), "an unknown block was placed");
                    // Le vide n'est pas de l'air : le bloc qui était là y reste ; l'air, sans accord, laisse aussi le monde.
                    helper.assertTrue(level.getBlockState(keep.offset(2, 0, 0)).is(Blocks.DIAMOND_BLOCK), "the void erased a block");
                    helper.assertTrue(level.getBlockState(keep.offset(3, 0, 0)).is(Blocks.DIAMOND_BLOCK),
                            "air erased a block without the leave to replace");
                    // Avec l'accord, l'air efface, le vide jamais.
                    StructureResult hard = get(firm[0].result());
                    helper.assertTrue(hard.placed() == 1 && hard.replaced() == 1, "placed " + hard.placed() + ", replaced "
                            + hard.replaced());
                    helper.assertTrue(level.getBlockState(replace.offset(2, 0, 0)).is(Blocks.DIAMOND_BLOCK), "the void erased a block");
                    helper.assertTrue(level.getBlockState(replace.offset(3, 0, 0)).isAir(), "air did not erase a block");
                    structures(helper).delete(id);
                    // Sans l'accord, une place prise est refusée, avant d'écrire ; le plan est tout de même celui-ci.
                    Id solid = plan("solid");
                    vanilla(helper, solid, 1, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}});
                    refusedWith(helper, SpaceRefusedException.OVERLAP, () -> structures(helper).place(solid)
                            .at(OVERWORLD, keep.offset(2, 0, 0)).submit());
                    // L'herbe, elle, se remplace d'elle-même.
                    level.setBlock(keep.offset(0, 1, 0), Blocks.GRASS.defaultBlockState(), 2);
                    StructureJob<StructureResult> over = structures(helper).place(solid).at(OVERWORLD, keep.offset(0, 1, 0))
                            .submit();
                    over.cancel();
                    structures(helper).delete(solid);
                    level.setBlock(keep, Blocks.AIR.defaultBlockState(), 2);
                    for (int i = 0; i < 4; i++) {
                        level.setBlock(keep.offset(i, 0, 0), Blocks.AIR.defaultBlockState(), 2);
                        level.setBlock(replace.offset(i, 0, 0), Blocks.AIR.defaultBlockState(), 2);
                    }
                    level.setBlock(keep.offset(0, 1, 0), Blocks.AIR.defaultBlockState(), 2);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void aLeashHeldOutsideTheZoneIsNotCarried(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 27);
        // La clôture et son nœud restent hors de la zone capturée.
        Box zone = box(at.offset(1, 0, 0), 2, 1, 3);
        BlockPos to = at.offset(6, 0, 0);
        Box target = box(to, 3, 1, 3);
        Id id = plan("leash");
        level.setBlock(at.offset(0, 0, 0), Blocks.OAK_FENCE.defaultBlockState(), 2);
        LeashFenceKnotEntity knot = LeashFenceKnotEntity.getOrCreateKnot(level, at);
        Pig pig = new Pig(net.minecraft.world.entity.EntityType.PIG, level);
        pig.setNoAi(true);
        pig.moveTo(at.getX() + 2.5, at.getY(), at.getZ() + 2.5);
        level.addFreshEntity(pig);
        pig.setLeashedTo(knot, true);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(pig.isLeashed(), "the pig is not leashed");
                    captured[0] = capture(helper, id, zone);
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> job[0] = structures(helper).place(id).at(OVERWORLD, to).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(captured[0].notes().stream().anyMatch(note -> note.text().contains("leash")),
                            "the leash is not reported: " + captured[0].notes());
                    AABB area = new AABB(target.minX(), target.minY(), target.minZ(), target.maxX() + 1.0, target.maxY() + 1.0,
                            target.maxZ() + 1.0);
                    List<Pig> pigs = level.getEntitiesOfClass(Pig.class, area);
                    helper.assertTrue(pigs.size() == 1, "the target has " + pigs.size() + " pigs");
                    helper.assertTrue(!pigs.get(0).isLeashed(), "the placed pig is leashed to " + pigs.get(0).getLeashHolder());
                    helper.assertTrue(pig.isLeashed(), "the placement freed the original pig");
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Les prises de chunks

    @GameTest(template = "empty", batch = "placement_holds", timeoutTicks = 600)
    public static void chunksAreReleasedAtTheEnd(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 33);
        Id id = plan("holds");
        wipe(level, new Box(at.getX(), at.getY(), at.getZ(), at.getX() + 12, at.getY() + 8, at.getZ() + 4));
        Box zone = box(at, 3, 1, 3);
        fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
        BlockPos to = at.offset(6, 0, 0);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] done = new StructureJob[1];
        StructureJob<StructureResult>[] failed = new StructureJob[1];
        StructureJob<StructureResult>[] cancelled = new StructureJob[1];
        StructureJob<StructureResult>[] moved = new StructureJob[1];
        int[] holds = new int[1];
        Consumer<StructureProgressEvent> cancel = event -> {
            if (failed[0] != null && event.job() == failed[0]) {
                event.setCanceled(true);
            }
        };
        listen(StructureProgressEvent.class, cancel);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 4)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    holds[0] = service(helper).chunks().all().size();
                    // Un refus ne tient rien.
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures(helper).place(id)
                            .at(new Id("test", "nowhere"), at).submit());
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0], "a refusal held chunks");
                    done[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0] + 1, "a placement holds "
                            + (service(helper).chunks().all().size() - holds[0]) + " chunk holds, not one");
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, done[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0], "a finished placement kept a hold");
                    failed[0] = structures(helper).place(id).at(OVERWORLD, to.offset(0, 2, 0)).submit();
                }))
                .thenWaitUntil(guard(() -> ended(helper, failed[0], StructureJob.State.FAILED)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0], "a failed placement kept a hold");
                    cancelled[0] = structures(helper).place(id).at(OVERWORLD, to.offset(0, 4, 0)).submit();
                    cancelled[0].cancel();
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0], "a cancelled placement kept a hold");
                    moved[0] = structures(helper).move().from(OVERWORLD, box(to, 3, 1, 3)).to(OVERWORLD, to.offset(0, 6, 0))
                            .submit();
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0] + 2, "a move holds "
                            + (service(helper).chunks().all().size() - holds[0]) + " chunk holds, not two");
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, moved[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(service(helper).chunks().all().size() == holds[0], "a finished move kept holds");
                    MinecraftForge.EVENT_BUS.unregister(cancel);
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    fill(level, box(to, 3, 7, 3), Blocks.AIR.defaultBlockState());
                    fill(level, zone, Blocks.AIR.defaultBlockState());
                }))
                .thenSucceed();
    }

    // Relecture de la tâche 8 : le journal ne disparaît qu'une fois ses mondes sauvegardés

    @GameTest(template = "empty", batch = "placement_journal", timeoutTicks = 900)
    public static void aFinishedJobKeepsItsJournalUntilItsWorldsAreSaved(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 34);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("journal");
        house(level, at);
        stockedTarget(level, to);
        ServerPlayer player = TestPlayers.connected(helper);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] done = new StructureJob[1];
        StructureJob<StructureResult>[] cancelled = new StructureJob[1];
        BlockPos farther = to.offset(12, 0, 0);
        Box second = box(farther, 4, 2, 3);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> done[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true)
                        .actor(player).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, done[0])))
                .thenExecute(guard(() -> {
                    // Le travail est fini : sa zone est rendue et ses chunks relâchés, mais le monde n'a pas été sauvegardé :
                    // un arrêt brutal ici perdrait ce que le monde n'a pas encore écrit, et seul le journal sait le défaire.
                    helper.assertTrue(RegionProtection.mayModify(player, level, to), "the target is still locked");
                    helper.assertTrue(holdsOf(helper, done[0]) == 0, "the job still holds chunks");
                    journalSettles(helper, done[0]);
                    // Une place par tick : la maison n'a que neuf blocs, et l'annulation vient un tick après qu'on a vu
                    // trois tranches ; avec quatre places elle était déjà finie.
                    Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 1);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> cancelled[0] = structures(helper).place(id).at(OVERWORLD, farther).submit()))
                .thenWaitUntil(guard(() -> helper.assertTrue(placement(cancelled[0]).batches() >= 2 && !finished(cancelled[0]),
                        "the job has written " + placement(cancelled[0]).batches() + " batches, state "
                                + cancelled[0].state())))
                .thenExecute(guard(() -> cancelled[0].cancel()))
                .thenWaitUntil(guard(() -> ended(helper, cancelled[0], StructureJob.State.CANCELLED)))
                .thenExecute(guard(() -> {
                    // Un retour arrière fini garde son journal aussi : ce qu'il a remis n'est pas encore sur le disque.
                    helper.assertTrue(print(level, second).lines().allMatch(line -> line.contains("minecraft:air")),
                            "the rollback left blocks in the second target");
                    journalSettles(helper, cancelled[0]);
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                    discard(second, level);
                    leave(helper, player);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_journal_recovery", timeoutTicks = 900)
    public static void aRecoveredJobKeepsItsJournalUntilItsWorldsAreSaved(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 35);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("recovered");
        house(level, at);
        stockedTarget(level, to);
        Rig rig = new Rig(server(helper));
        StructureServiceImpl[] first = new StructureServiceImpl[1];
        StructureServiceImpl[] second = new StructureServiceImpl[1];
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    first[0] = rig.open(helper);
                    captured[0] = first[0].capture(id, OVERWORLD).box(zone).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    first[0].tick();
                    succeeded(helper, captured[0]);
                }))
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 8)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = first[0].place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    first[0].tick();
                    helper.assertTrue(journaledBatches(journal(placement(job[0]))) >= 3 && !finished(job[0]),
                            "the journal has " + journaledBatches(journal(placement(job[0]))) + " batches");
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> second[0] = rig.open(helper)))
                .thenWaitUntil(guard(() -> {
                    second[0].tick();
                    helper.assertTrue(finished(second[0].jobs().get(0)), "the recovery is " + second[0].jobs().get(0).state());
                }))
                .thenExecute(guard(() -> {
                    UUID recovered = second[0].jobs().get(0).id();
                    Path file = placement(job[0]).journal();
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was");
                    // Défait en mémoire, pas encore sur le disque : le journal reste jusqu'à la sauvegarde du monde, pour
                    // qu'un nouvel arrêt rejoue le retour arrière.
                    helper.assertTrue(Files.exists(file), "the journal went before the world was saved");
                    helper.assertTrue(second[0].awaitsSave(recovered), "the recovery does not wait for the save of the world");
                    second[0].saved(new Id("test", "another_world"));
                    helper.assertTrue(Files.exists(file), "the save of another world removed the journal");
                    second[0].saved(OVERWORLD);
                    helper.assertTrue(!Files.exists(file), "the journal is still there once the world is saved");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    rig.close();
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_crash_unsaved", timeoutTicks = 900)
    public static void aMoveWhoseTargetWasNotWrittenIsUndoneAtStart(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 36);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        house(level, at);
        String original = print(level, zone);
        String empty = print(level, target);
        Rig rig = new Rig(server(helper));
        StructureServiceImpl[] first = new StructureServiceImpl[1];
        StructureServiceImpl[] second = new StructureServiceImpl[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    first[0] = rig.open(helper);
                    job[0] = first[0].move().from(OVERWORLD, zone).to(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    first[0].tick();
                    succeeded(helper, job[0]);
                }))
                .thenExecute(guard(() -> {
                    // Le déplacement est fini en mémoire. Sur le disque : le chunk de la source est écrit (vide), celui de la
                    // cible ne l'est pas (elle est telle qu'avant). Le processus s'arrête avant la sauvegarde de la cible.
                    helper.assertTrue(print(level, zone).lines().noneMatch(line -> line.contains("chest")), "the source is not empty");
                    wipe(level, target);
                    helper.assertTrue(print(level, target).equals(empty), "the target was not emptied");
                    second[0] = rig.open(helper);
                    helper.assertTrue(second[0].jobs().size() == 1, "the start found " + second[0].jobs().size()
                            + " jobs: the journal of the finished move went before its worlds were saved");
                }))
                .thenWaitUntil(guard(() -> {
                    second[0].tick();
                    helper.assertTrue(finished(second[0].jobs().get(0)), "the recovery is " + second[0].jobs().get(0).state());
                }))
                .thenExecute(guard(() -> {
                    // Ni source vide et cible vide, ni les deux : le déplacement est défait en entier.
                    helper.assertTrue(print(level, zone).equals(original), "the source is not what it was:\n" + original
                            + "\n--\n" + print(level, zone));
                    helper.assertTrue(print(level, target).equals(empty), "the target is not empty:\n" + print(level, target));
                    helper.assertTrue(apples(level, zone) == 5 && apples(level, target) == 0, "the chests hold "
                            + apples(level, zone) + " and " + apples(level, target) + " apples");
                    second[0].saved(OVERWORLD);
                    rig.close();
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Relecture : une tranche dont l'écriture lève est défaite aussi

    @GameTest(template = "empty", batch = "placement_throw_entities", timeoutTicks = 600)
    public static void aThrowingWriteIsUndoneToo(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 37);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("throwing");
        house(level, at);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        boolean[] armed = new boolean[1];
        int[] joined = new int[1];
        String[] before = new String[1];
        // Un écouteur qui lève pour la deuxième entité du plan : la première est déjà dans le monde, la tranche est à moitié
        // écrite.
        Consumer<net.minecraftforge.event.entity.EntityJoinLevelEvent> bomb = event -> {
            BlockPos at2 = event.getEntity().blockPosition();
            if (armed[0] && event.getLevel() == level && target.contains(at2.getX(), at2.getY(), at2.getZ())
                    && ++joined[0] == 2) {
                throw new IllegalStateException("a listener refuses the second entity");
            }
        };
        listen(net.minecraftforge.event.entity.EntityJoinLevelEvent.class, bomb);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    armed[0] = true;
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.FAILED)))
                .thenExecute(guard(() -> {
                    armed[0] = false;
                    MinecraftForge.EVENT_BUS.unregister(bomb);
                    helper.assertTrue(joined[0] >= 2, "the listener never refused an entity (" + joined[0] + " joined)");
                    helper.assertTrue(job[0].failure().map(Object::toString).orElse("").contains("second entity"), "the failure is "
                            + job[0].failure());
                    helper.assertTrue(entitiesIn(level, target) == 0, "the rollback left " + entitiesIn(level, target)
                            + " entities of the plan in the target");
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_throw_blocks", timeoutTicks = 600)
    public static void aThrowingBlockWriteIsUndoneToo(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 38);
        BlockPos to = at.offset(8, 0, 0);
        Box target = box(to, 4, 2, 3);
        Id id = plan("throwing_block");
        stockedTarget(level, to);
        // Une pierre, un coffre dont le nom n'est pas du JSON (son chargement lève), une pierre : la tranche est à moitié
        // écrite quand le coffre lève.
        CompoundTag broken = new CompoundTag();
        broken.putString("id", "minecraft:chest");
        broken.putString("CustomName", "{");
        CompoundTag[] data = new CompoundTag[3];
        data[1] = broken;
        vanilla(helper, id, 3, 1, 1, List.of("minecraft:stone", "minecraft:chest"),
                new int[][] {{0, 0, 0, 0}, {1, 0, 0, 1}, {2, 0, 0, 0}}, data);
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> ended(helper, job[0], StructureJob.State.FAILED)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(job[0].failure().isPresent(), "a failed job says nothing");
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    helper.assertTrue(apples(level, target) == 7, "the chests hold " + apples(level, target) + " apples");
                    helper.assertTrue(items(level, target) == 0, "the rollback dropped items");
                    structures(helper).delete(id);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Relecture : ce qu'un déplacement fait des joueurs, de ce qu'il ne sait pas porter, de ce qui bouge pendant qu'il travaille

    @GameTest(template = "empty", batch = "placement_move_player", timeoutTicks = 400)
    public static void aMoveNeverDiscardsAPassengerPlayer(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 39);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 2, 1, 2);
        Box target = box(to, 2, 1, 2);
        level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
        Pig pig = new Pig(net.minecraft.world.entity.EntityType.PIG, level);
        pig.setNoAi(true);
        pig.moveTo(at.getX() + 1.5, at.getY(), at.getZ() + 1.5);
        level.addFreshEntity(pig);
        ServerPlayer player = TestPlayers.connected(helper);
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    player.teleportTo(level, pig.getX(), pig.getY(), pig.getZ(), 0, 0);
                    helper.assertTrue(player.startRiding(pig, true), "the player cannot ride the pig");
                    job[0] = structures(helper).move().from(OVERWORLD, zone).to(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!player.isRemoved(), "the move discarded the player who rode the pig");
                    helper.assertTrue(server(helper).getPlayerList().getPlayer(player.getUUID()) == player,
                            "the player is gone from the player list");
                    helper.assertTrue(!pig.isAlive() && entitiesIn(level, zone) == 0, "the pig is still in the source");
                    helper.assertTrue(entitiesIn(level, target) == 1, "the target has " + entitiesIn(level, target) + " entities");
                    helper.assertTrue(player.getVehicle() == null, "the player still rides the old pig");
                    helper.assertTrue(job[0].notes().stream().anyMatch(note -> note.text().contains("player") && note.text().contains("riding")),
                            "the move does not say what it did to the player: " + job[0].notes());
                    leave(helper, player);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_move_big", timeoutTicks = 400)
    public static void aMoveRefusesWhatItCannotCarry(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 40);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 1, 0, 1);
        Box target = box(to, 1, 0, 1);
        // Un coffre dont les données (1,2 Mo) dépassent ce que le réglage laisse porter (1 Mio ici).
        level.setBlock(at, Blocks.CHEST.defaultBlockState(), 2);
        ChestBlockEntity chest = (ChestBlockEntity) level.getBlockEntity(at);
        ItemStack heavy = new ItemStack(Items.DIAMOND, 3);
        CompoundTag tag = new CompoundTag();
        tag.putByteArray("noise", new byte[1_200_000]);
        heavy.setTag(tag);
        chest.setItem(0, heavy);
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_MAX_DATA_BYTES, 1 << 20)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenExecute(guard(() -> job[0] = structures(helper).move().from(OVERWORLD, zone).to(OVERWORLD, to).submit()))
                .thenWaitUntil(guard(() -> helper.assertTrue(finished(job[0]), "the job is " + job[0].state())))
                .thenExecute(guard(() -> {
                    // Un déplacement qui ne peut pas tout porter n'efface rien : il échoue avant d'écrire.
                    helper.assertTrue(job[0].state() == StructureJob.State.FAILED, "the move ended " + job[0].state()
                            + ": it erased a source whose data it could not carry");
                    helper.assertTrue(level.getBlockEntity(at) instanceof ChestBlockEntity kept
                            && kept.getItem(0).is(Items.DIAMOND) && kept.getItem(0).getCount() == 3
                            && kept.getItem(0).getTag() != null && kept.getItem(0).getTag().getByteArray("noise").length == 1_200_000,
                            "the source chest lost its content");
                    helper.assertTrue(level.getBlockState(to).isAir(), "the target was written");
                    helper.assertTrue(job[0].failure().map(Object::toString).orElse("").contains("bytes"), "the failure does not say why: "
                            + job[0].failure());
                    level.removeBlockEntity(at);
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), 2 | 16);
                    discard(zone, level);
                    Settings.release(SpaceConfig.STRUCTURES_MAX_DATA_BYTES);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_move_item", timeoutTicks = 600)
    public static void aMoveDoesNotDuplicateWhatLeavesTheSource(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 34);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 1, 4);
        Box target = box(to, 4, 1, 4);
        fill(level, box(at, 4, 0, 4), Blocks.STONE.defaultBlockState());
        ItemEntity pile = new ItemEntity(level, at.getX() + 2.5, at.getY() + 1.0, at.getZ() + 2.5, new ItemStack(Items.DIAMOND, 64));
        pile.setNoGravity(true);
        pile.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        pile.setUnlimitedLifetime();
        pile.setNeverPickUp();
        level.addFreshEntity(pile);
        ServerPlayer player = TestPlayers.connected(helper);
        StructureJob<StructureResult>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 4)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> job[0] = structures(helper).move().from(OVERWORLD, zone).to(OVERWORLD, to).submit()))
                .thenWaitUntil(guard(() -> helper.assertTrue(placement(job[0]).batches() >= 2 && !finished(job[0]),
                        "the move has written " + placement(job[0]).batches() + " batches, state " + job[0].state())))
                .thenExecute(guard(() -> {
                    // À mi-travail, un joueur prend l'objet dans la source.
                    helper.assertTrue(pile.isAlive(), "the pile is gone before the player takes it");
                    pile.discard();
                    helper.assertTrue(player.getInventory().add(new ItemStack(Items.DIAMOND, 64)), "the inventory is full");
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    int diamonds = player.getInventory().countItem(Items.DIAMOND);
                    AABB around = new AABB(at.getX() - 4, at.getY() - 2, at.getZ() - 4, at.getX() + 16, at.getY() + 4, at.getZ() + 8);
                    for (ItemEntity found : level.getEntitiesOfClass(ItemEntity.class, around)) {
                        if (found.getItem().is(Items.DIAMOND)) {
                            diamonds += found.getItem().getCount();
                        }
                    }
                    helper.assertTrue(diamonds == 64, "there are " + diamonds + " diamonds, the player took 64 from the source");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    leave(helper, player);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Relecture : un monde absent à la reprise, un retour arrière qui n'aboutit pas

    @GameTest(template = "empty", batch = "placement_gone_world", timeoutTicks = 600)
    public static void aRecoveryWithAGoneWorldUndoesWhatItCan(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 35);
        Box target = box(at, 1, 0, 1);
        Id gone = new Id("test", "gone_world");
        Box lost = new Box(0, 70, 0, 1, 70, 1);
        fill(level, target, Blocks.STONE.defaultBlockState());
        Rig rig = new Rig(server(helper));
        UUID jobId = UUID.randomUUID();
        // Le journal d'un déplacement que l'arrêt a interrompu : la cible est dans le monde d'essai, la source dans un monde
        // que ce serveur n'a plus (un mod retiré). La cible est restée de pierre ; la source est dans le monde absent.
        UndoJournal.Header header = new UndoJournal.Header(jobId, UndoJournal.Kind.MOVE, System.currentTimeMillis() / 1000.0,
                List.of(new UndoJournal.Zone(OVERWORLD.toString(), target), new UndoJournal.Zone(gone.toString(), lost)));
        List<UndoJournal.Cell> near = new ArrayList<>();
        for (int x = target.minX(); x <= target.maxX(); x++) {
            for (int z = target.minZ(); z <= target.maxZ(); z++) {
                near.add(new UndoJournal.Cell(x, target.minY(), z, "minecraft:air", null));
            }
        }
        UndoJournal.Batch nearBatch = new UndoJournal.Batch(0, near, List.of(), List.of());
        UndoJournal.Batch lostBatch = new UndoJournal.Batch(1, List.of(new UndoJournal.Cell(0, 70, 0, "minecraft:stone", null)),
                List.of(), List.of());
        Path journalFile = rig.folder.resolve("jobs").resolve(jobId + ".undo");
        StructureServiceImpl[] opened = new StructureServiceImpl[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    try {
                        byte[] prefix = UndoJournal.prefix(header);
                        byte[] first = UndoJournal.frame(nearBatch);
                        byte[] all = new byte[prefix.length + first.length];
                        System.arraycopy(prefix, 0, all, 0, prefix.length);
                        System.arraycopy(first, 0, all, prefix.length, first.length);
                        UndoJournal.append(journalFile, all);
                        UndoJournal.append(journalFile, UndoJournal.frame(lostBatch));
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    opened[0] = rig.open(helper);
                    helper.assertTrue(opened[0].jobs().size() == 1, "the start found " + opened[0].jobs().size() + " jobs");
                }))
                .thenWaitUntil(guard(() -> {
                    opened[0].tick();
                    // La part du monde qui est là est défaite, sans attendre celle qui n'y est pas.
                    helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.offset(1, 0, 1)).isAir(),
                            "the part of the job in a world that is here was not undone");
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    opened[0].tick();
                    StructureJob<?> recovery = opened[0].jobs().get(0);
                    helper.assertTrue(!finished(recovery), "the recovery ended " + recovery.state() + " with a world missing");
                    helper.assertTrue(Files.exists(journalFile), "the journal was removed before the whole job was undone");
                    helper.assertTrue(rig.locks.locked(gone, 0, 70, 0), "the zone in the missing world is not locked");
                    helper.assertTrue(!rig.locks.locked(OVERWORLD, at.getX(), at.getY(), at.getZ()),
                            "the zone that was undone is still locked");
                    String said = recovery.failure().map(Object::toString).orElse("") + recovery.notes();
                    helper.assertTrue(said.contains(gone.toString()), "the recovery does not say which world it waits for: " + said);
                    rig.close();
                    discard(target, level);
                }))
                .thenSucceed();
    }

    /**
     * Un journal dont l'en-tête est abîmé (alors que d'autres enregistrements le suivent) ne dit plus où est sa zone : il ne
     * verrouille rien, mais il n'est pas supprimé non plus, car ce qu'il dit des lots n'est pas perdu pour qui voudra le lire.
     * Il est gardé sous le nom {@code .incomplete}, et le dit dans la liste des problèmes.
     */
    @GameTest(template = "empty", batch = "placement_damaged_header", timeoutTicks = 200)
    public static void aJournalWithADamagedHeaderIsKept(GameTestHelper helper) {
        Settings.reset();
        Rig rig = new Rig(server(helper));
        UUID jobId = UUID.randomUUID();
        UndoJournal.Header header = new UndoJournal.Header(jobId, UndoJournal.Kind.PLACE, System.currentTimeMillis() / 1000.0,
                List.of(new UndoJournal.Zone(OVERWORLD.toString(), new Box(0, 70, 0, 1, 70, 1))));
        Path journalFile = rig.folder.resolve("jobs").resolve(jobId + ".undo");
        helper.startSequence()
                .thenExecute(guard(() -> {
                    byte[] prefix = UndoJournal.prefix(header);
                    // Un octet du corps de l'en-tête change : sa somme ne tient plus, et un enregistrement valide le suit.
                    prefix[prefix.length - 6] ^= 0x55;
                    byte[] after = UndoJournal.frame(new UndoJournal.PhaseDone(0));
                    byte[] all = new byte[prefix.length + after.length];
                    System.arraycopy(prefix, 0, all, 0, prefix.length);
                    System.arraycopy(after, 0, all, prefix.length, after.length);
                    try {
                        UndoJournal.append(journalFile, all);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    UndoJournal.Contents read;
                    try {
                        read = UndoJournal.read(journalFile);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    helper.assertTrue(read.header() == null && read.damaged(), "the fixture is not a damaged header: header "
                            + read.header() + ", damaged " + read.damaged());
                    StructureServiceImpl opened = rig.open(helper);
                    Path kept = journalFile.resolveSibling(journalFile.getFileName() + ".incomplete");
                    helper.assertTrue(!Files.exists(journalFile) && Files.exists(kept), "the damaged journal was "
                            + (Files.exists(journalFile) ? "left in place" : "deleted"));
                    helper.assertTrue(opened.problems().stream().anyMatch(problem -> problem.text().contains("damaged header")),
                            "the problems do not mention it: " + opened.problems());
                    helper.assertTrue(opened.jobs().isEmpty() && rig.locks.isEmpty(), "a job or a lock came from a journal that "
                            + "says nothing of its zone");
                    rig.close();
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_abandon", timeoutTicks = 900)
    public static void aRollbackThatCannotFinishKeepsTheZoneLocked(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 36);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("abandon");
        // Vingt porte-armure : plus qu'une tranche d'entités (seize), pour que le travail ne soit pas déjà à son terme quand
        // les premiers sont posés.
        for (int i = 0; i < 20; i++) {
            ArmorStand stand = new ArmorStand(level, at.getX() + 0.5 + i % 5, at.getY(), at.getZ() + 0.5 + i / 5);
            stand.setNoGravity(true);
            level.addFreshEntity(stand);
        }
        ServerPlayer player = TestPlayers.connected(helper);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        boolean[] armed = new boolean[1];
        boolean[] cancelled = new boolean[1];
        int[] thrown = new int[1];
        String[] before = new String[1];
        // Un écouteur qui lève quand le retour arrière retire une entité posée : le retour arrière échoue, une fois.
        Consumer<net.minecraftforge.event.entity.EntityLeaveLevelEvent> bomb = event -> {
            BlockPos here = event.getEntity().blockPosition();
            if (armed[0] && event.getLevel() == level && target.contains(here.getX(), here.getY(), here.getZ())) {
                armed[0] = false;
                thrown[0]++;
                throw new IllegalStateException("a listener refuses to let an entity leave");
            }
        };
        listen(net.minecraftforge.event.entity.EntityLeaveLevelEvent.class, bomb);
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                // Quatre places par tranche : vingt entités font cinq tranches, on en annule le travail entre la deuxième et la
                // dernière (avec dix par tranche, deux tranches suffisaient et le travail était fini avant l'annulation).
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 4)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    if (!cancelled[0]) {
                        // Les premières tranches d'entités sont posées, pas les dernières : on annule à ce moment.
                        helper.assertTrue(entitiesIn(level, target) >= 8 && !finished(job[0]),
                                "no entity placed yet: " + entitiesIn(level, target) + ", state " + job[0].state());
                        cancelled[0] = true;
                        armed[0] = true;
                        job[0].cancel();
                    }
                    helper.assertTrue(thrown[0] == 1 && finished(job[0]), "the rollback did not fail: " + job[0].state()
                            + ", thrown " + thrown[0]);
                }))
                .thenExecute(guard(() -> {
                    // Le retour arrière n'a pas abouti : la cible n'est pas rendue, son journal est gardé, et la zone reste
                    // verrouillée tant qu'elle n'est pas remise comme avant.
                    helper.assertTrue(Files.exists(placement(job[0]).journal()), "the journal of the failed undo is gone");
                    helper.assertTrue(!RegionProtection.mayModify(player, level, to),
                            "the zone was handed back although it was not undone");
                    helper.assertTrue(job[0].failure().map(Object::toString).orElse("").contains("undo"), "the failure is " + job[0].failure());
                }))
                .thenWaitUntil(guard(() -> {
                    // L'écouteur ne lève plus : la reprise retente et rend la zone.
                    helper.assertTrue(RegionProtection.mayModify(player, level, to), "the zone is still locked");
                }))
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(bomb);
                    helper.assertTrue(entitiesIn(level, target) == 0, "the retry left " + entitiesIn(level, target)
                            + " entities in the target");
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    saved(helper);
                    helper.assertTrue(!Files.exists(placement(job[0]).journal()), "the journal is still there after the retry");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    leave(helper, player);
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }

    // Relecture : un plan lâché de la mémoire à la fin

    private static List<WeakReference<Object>> planReferences(PlacementJob job) {
        List<WeakReference<Object>> refs = new ArrayList<>();
        try {
            for (String name : List.of("plan", "cells", "palette", "reader", "readerBuilder")) {
                Field field = PlacementJob.class.getDeclaredField(name);
                field.setAccessible(true);
                Object value = field.get(job);
                if (value != null && !(value instanceof short[] array && array.length == 0)
                        && !(value instanceof Object[] objects && objects.length == 0)) {
                    refs.add(new WeakReference<>(value));
                }
            }
            Field done = PlacementJob.class.getDeclaredField("done");
            done.setAccessible(true);
            for (Object batch : (List<?>) done.get(job)) {
                refs.add(new WeakReference<>(batch));
            }
            Field spec = PlacementJob.class.getDeclaredField("spec");
            spec.setAccessible(true);
            Object value = spec.get(job);
            java.lang.reflect.Method plan = value.getClass().getDeclaredMethod("plan");
            plan.setAccessible(true);
            Object blueprint = plan.invoke(value);
            if (blueprint != null) {
                refs.add(new WeakReference<>(blueprint));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return refs;
    }

    @GameTest(template = "empty", batch = "placement_retention", timeoutTicks = 900)
    public static void aFinishedJobDoesNotKeepItsPlan(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 37);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        BlockPos again = at.offset(16, 0, 0);
        Id id = plan("retention");
        house(level, at);
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] placed = new StructureJob[1];
        StructureJob<StructureResult>[] moved = new StructureJob[1];
        List<List<WeakReference<Object>>> refs = new ArrayList<>();
        boolean[] followed = new boolean[2];
        int[] tries = new int[1];
        String[] why = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> captured[0] = capture(helper, id, zone)))
                .thenWaitUntil(guard(() -> succeeded(helper, captured[0])))
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 4)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> placed[0] = structures(helper).place(id).at(OVERWORLD, to).submit()))
                .thenWaitUntil(guard(() -> {
                    // Tant que le travail va, on suit ce qu'il tient : on ne garde que des références faibles.
                    if (!followed[0]) {
                        helper.assertTrue(placement(placed[0]).batches() >= 1 && !finished(placed[0]), "the placement has "
                                + placement(placed[0]).batches() + " batches, state " + placed[0].state());
                        refs.add(planReferences(placement(placed[0])));
                        followed[0] = true;
                    }
                    succeeded(helper, placed[0]);
                }))
                .thenExecute(guard(() -> moved[0] = structures(helper).move().from(OVERWORLD, box(to, 4, 2, 3))
                        .to(OVERWORLD, again).submit()))
                .thenWaitUntil(guard(() -> {
                    if (!followed[1]) {
                        helper.assertTrue(placement(moved[0]).batches() >= 1 && !finished(moved[0]), "the move has "
                                + placement(moved[0]).batches() + " batches, state " + moved[0].state());
                        refs.add(planReferences(placement(moved[0])));
                        followed[1] = true;
                    }
                    succeeded(helper, moved[0]);
                }))
                .thenExecute(guard(() -> {
                    for (List<WeakReference<Object>> group : refs) {
                        helper.assertTrue(group.size() >= 4, "the test follows " + group.size() + " objects of a job");
                    }
                }))
                .thenWaitUntil(guard(() -> {
                    // Le service garde les travaux finis (256) pour qu'on les interroge : ce qu'ils ont servi à écrire
                    // (plan, tranches du journal, cases, palette, lecteur de zone) n'a plus rien à faire en mémoire.
                    // Le test se rejoue tant qu'il échoue : la recherche du chemin de rétention (lente) n'est faite qu'une fois.
                    System.gc();
                    int alive = 0;
                    Object first = null;
                    for (List<WeakReference<Object>> group : refs) {
                        for (WeakReference<Object> ref : group) {
                            Object left = ref.get();
                            if (left != null) {
                                alive++;
                                first = first == null ? left : first;
                            }
                        }
                    }
                    if (alive > 0) {
                        if (++tries[0] == 3) {
                            why[0] = Retention.describe(server(helper), first);
                        }
                        helper.fail("a finished job still holds " + alive + " object(s), such as a "
                                + first.getClass().getSimpleName() + (why[0] == null ? "" : ": " + why[0]));
                    }
                }))
                .thenExecute(guard(() -> {
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    structures(helper).delete(id);
                    discard(zone, level);
                    discard(target, level);
                    discard(box(again, 4, 2, 3), level);
                }))
                .thenSucceed();
    }

    // Relecture : un écouteur du début qui annule le travail, ou qui en soumet un autre

    @GameTest(template = "empty", batch = "placement_start_listener", timeoutTicks = 400)
    public static void aStartListenerThatCancelsTheJobLeavesNothingLocked(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 38);
        Id id = plan("listener_cancel");
        vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}, {1, 0, 0, 0}});
        BlockPos to = at.offset(4, 0, 0);
        ServerPlayer player = TestPlayers.connected(helper);
        boolean[] armed = new boolean[1];
        Consumer<StructureStartEvent> cancel = event -> {
            if (armed[0]) {
                event.job().cancel();
            }
        };
        listen(StructureStartEvent.class, cancel);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    armed[0] = true;
                    try {
                        refusedWith(helper, SpaceRefusedException.CANCELLED, () -> structures(helper).place(id).at(OVERWORLD, to)
                                .submit());
                    } finally {
                        armed[0] = false;
                        MinecraftForge.EVENT_BUS.unregister(cancel);
                    }
                    helper.assertTrue(RegionProtection.mayModify(player, level, to),
                            "the zone of a job its own listener cancelled is locked for good");
                    helper.assertTrue(left(helper).equals(before), "the cancelled job left something behind: " + left(helper));
                    structures(helper).delete(id);
                    leave(helper, player);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_start_listener_nested", timeoutTicks = 400)
    public static void aStartListenerThatSubmitsAJobOnTheSameZoneIsRefused(GameTestHelper helper) {
        Settings.reset();
        BlockPos at = corner(helper, 39);
        Id id = plan("listener_nested");
        vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}, {1, 0, 0, 0}});
        BlockPos to = at.offset(4, 0, 0);
        int[] depth = new int[1];
        Id[] reason = new Id[1];
        StructureJob<?>[] other = new StructureJob[1];
        Consumer<StructureStartEvent> nested = event -> {
            if (depth[0] == 0) {
                depth[0]++;
                try {
                    other[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                } catch (SpaceRefusedException e) {
                    reason[0] = e.reason();
                } finally {
                    depth[0]--;
                }
            }
        };
        listen(StructureStartEvent.class, nested);
        StructureJob<StructureResult>[] first = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    try {
                        first[0] = structures(helper).place(id).at(OVERWORLD, to).submit();
                    } finally {
                        MinecraftForge.EVENT_BUS.unregister(nested);
                    }
                    if (other[0] != null) {
                        other[0].cancel();
                    }
                    first[0].cancel();
                    helper.assertTrue(other[0] == null && SpaceRefusedException.OVERLAP.equals(reason[0]),
                            "a job submitted on the zone of a starting job was " + (other[0] != null ? "accepted"
                                    : "refused for " + reason[0]) + ": two jobs would write the same places");
                    structures(helper).delete(id);
                }))
                .thenSucceed();
    }

    // Relecture : les droits sur la source d'un déplacement, un monde fermé, une reprise interrompue

    @GameTest(template = "empty", batch = "placement", timeoutTicks = 400)
    public static void aMoveNeedsTheRightOnTheSourceToo(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 25);
        Box zone = box(at, 2, 1, 2);
        BlockPos to = at.offset(8, 0, 0);
        fill(level, zone, Blocks.GOLD_BLOCK.defaultBlockState());
        UUID ownerId = UUID.randomUUID();
        // La région est sur la SOURCE (celle d'un autre) ; la cible est libre.
        Region region = region(helper, Owner.player(ownerId), List.of(zone));
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        ServerPlayer stranger = TestPlayers.connected(helper);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    String print = print(level, zone);
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).move()
                            .from(OVERWORLD, zone).to(OVERWORLD, to).actor(stranger).submit());
                    helper.assertTrue(left(helper).equals(before) && print(level, zone).equals(print),
                            "a refusal left something behind: " + left(helper));
                    // Le propriétaire de la source, lui, déplace.
                    StructureJob<StructureResult> mine = structures(helper).move().from(OVERWORLD, zone).to(OVERWORLD, to)
                            .actor(owner).submit();
                    mine.cancel();
                    helper.assertTrue(mine.state() == StructureJob.State.CANCELLED, "the owner's move is " + mine.state());
                    service(helper).regions().remove(region.id());
                    leave(helper, owner, stranger);
                    fill(level, zone, Blocks.AIR.defaultBlockState());
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_closed", timeoutTicks = 600)
    public static void aPlacementInAClosedWorldNeedsCoverage(GameTestHelper helper) {
        Settings.reset();
        Id cells = new Id(EriniumSpace.ID, "test");
        UUID ownerId = UUID.randomUUID();
        Region region = service(helper).regions().request(RegionGameTests.PLAIN).inSpace(cells, 1, 1)
                .owner(Owner.player(ownerId)).create();
        ServerLevel space = server(helper).getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(region.dimension().namespace(), region.dimension().path())));
        Box cell = region.boxes().get(0);
        Id id = plan("closed");
        vanilla(helper, id, 2, 1, 1, List.of("minecraft:stone"), new int[][] {{0, 0, 0, 0}, {1, 0, 0, 0}});
        BlockPos inside = new BlockPos((cell.minX() + cell.maxX()) / 2, 100, (cell.minZ() + cell.maxZ()) / 2);
        BlockPos outside = new BlockPos(cell.maxX() + 700, 100, cell.minZ() + 10);
        BlockPos straddling = new BlockPos(cell.maxX(), 100, cell.minZ() + 10);
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        ServerPlayer stranger = TestPlayers.connected(helper);
        Chunks.Await chunks = new Chunks.Await(helper);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(space != null, "the cell space has no world");
                    // Un monde créé n'a rien de chargé : on tient le chunk pour la durée de l'essai.
                    space.setChunkForced(inside.getX() >> 4, inside.getZ() >> 4, true);
                }))
                .thenWaitUntil(guard(() -> chunks.until(space, List.of(inside, inside.offset(1, 0, 0)))))
                .thenExecute(guard(() -> {
                    Id dimension = region.dimension();
                    String before = left(helper);
                    // Dans un monde fermé, hors de toute région : refusé, même au propriétaire d'une région voisine.
                    SpaceRefusedException far = refused(() -> structures(helper).place(id).at(dimension, outside)
                            .actor(owner).submit());
                    helper.assertTrue(far.reason().equals(SpaceRefusedException.NOT_ALLOWED), "outside every region: refused for "
                            + far.reason() + " (" + far.getMessage() + ")");
                    helper.assertTrue(far.getMessage().contains("closed"), "the refusal does not say the world is closed: "
                            + far.getMessage());
                    // À cheval sur le bord de sa région : la moitié n'est couverte par rien.
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(dimension, straddling).actor(owner).submit());
                    // Un autre dans la région : refusé par la région.
                    refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures(helper).place(id)
                            .at(dimension, inside).actor(stranger).submit());
                    helper.assertTrue(left(helper).equals(before), "a refusal left something behind: " + left(helper));
                    // Son propriétaire, dans sa région : accepté.
                    StructureJob<StructureResult> mine = structures(helper).place(id).at(dimension, inside).actor(owner).submit();
                    mine.cancel();
                    helper.assertTrue(mine.state() == StructureJob.State.CANCELLED, "the owner's placement is " + mine.state());
                    space.setChunkForced(inside.getX() >> 4, inside.getZ() >> 4, false);
                    service(helper).regions().remove(region.id());
                    structures(helper).delete(id);
                    leave(helper, owner, stranger);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "placement_crash_twice", timeoutTicks = 1200)
    public static void aRecoveryInterruptedThenReplayedIsUndone(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 40);
        BlockPos to = at.offset(8, 0, 0);
        Box zone = box(at, 4, 2, 3);
        Box target = box(to, 4, 2, 3);
        Id id = plan("twice");
        house(level, at);
        stockedTarget(level, to);
        Rig rig = new Rig(server(helper));
        StructureServiceImpl[] services = new StructureServiceImpl[3];
        StructureJob<BlueprintInfo>[] captured = new StructureJob[1];
        StructureJob<StructureResult>[] job = new StructureJob[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    services[0] = rig.open(helper);
                    captured[0] = services[0].capture(id, OVERWORLD).box(zone).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    services[0].tick();
                    succeeded(helper, captured[0]);
                }))
                // Peu de places par tranche : de quoi avoir beaucoup de tranches à défaire.
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, 2)))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    before[0] = print(level, target);
                    job[0] = services[0].place(id).at(OVERWORLD, to).replaceNonAir(true).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    services[0].tick();
                    helper.assertTrue(journaledBatches(journal(placement(job[0]))) >= 12 && !finished(job[0]),
                            "the journal has " + journaledBatches(journal(placement(job[0]))) + " batches");
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    // Premier redémarrage : la reprise est arrêtée au bout d'un tick à budget réduit, comme par un second arrêt
                    // du serveur.
                    Settings.hold(SpaceConfig.STRUCTURES_NANOS_PER_TICK, 1);
                    services[1] = rig.open(helper);
                    helper.assertTrue(services[1].jobs().size() == 1, "the start has " + services[1].jobs().size() + " jobs");
                    services[1].tick();
                    helper.assertTrue(!finished(services[1].jobs().get(0)), "the recovery finished in one tick of a tiny budget");
                    helper.assertTrue(Files.exists(placement(job[0]).journal()), "the journal went with an unfinished recovery");
                    Settings.release(SpaceConfig.STRUCTURES_NANOS_PER_TICK);
                }))
                .thenWaitUntil(guard(() -> helper.assertTrue(Settings.settled(), "the settings are not in place yet")))
                .thenExecute(guard(() -> {
                    // Second redémarrage : le journal est intact, la reprise est refaite en entier.
                    services[2] = rig.open(helper);
                    helper.assertTrue(services[2].jobs().size() == 1, "the second start has " + services[2].jobs().size()
                            + " jobs");
                }))
                .thenWaitUntil(guard(() -> {
                    services[2].tick();
                    helper.assertTrue(finished(services[2].jobs().get(0)), "the recovery is " + services[2].jobs().get(0).state());
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(print(level, target).equals(before[0]), "the target is not what it was:\n" + before[0]
                            + "\n--\n" + print(level, target));
                    helper.assertTrue(items(level, target) == 0, "the recovery dropped items");
                    services[2].saved(OVERWORLD);
                    helper.assertTrue(!Files.exists(placement(job[0]).journal()), "the journal is still there");
                    // Les prises que le premier redémarrage tenait ont été rendues au second.
                    helper.assertTrue(service(helper).chunks().all().stream().noneMatch(hold -> hold.reason()
                            .startsWith("eriniumspace:structure ")), "a hold of the stopped services is still there");
                    Settings.release(SpaceConfig.STRUCTURES_BLOCKS_PER_TICK);
                    rig.close();
                    discard(zone, level);
                    discard(target, level);
                }))
                .thenSucceed();
    }
}
