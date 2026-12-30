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
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureService;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.RecordBackend;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
import fr.eriniumgroup.space.core.structures.BlueprintIndex;
import fr.eriniumgroup.space.server.RegionProtection;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.StructureLocks;
import fr.eriniumgroup.space.server.structures.StructureServiceImpl;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Stream;
import java.util.zip.GZIPOutputStream;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Lot 3, tâche 7 (L20) : la capture d'une zone en plan, l'import et l'export des structures de Minecraft, le verrou de la
 * zone pendant le travail, les droits, le démarrage qui remet d'accord les fichiers et le registre.
 *
 * <p>Chaque essai bâtit dans le chunk de son propre emplacement, dans une tranche de hauteur à lui : les essais d'un lot se
 * jouent ensemble, et une zone verrouillée ne doit gêner que le sien. Les essais qui changent un réglage ou qui comptent des
 * ressources partagées (verrous, prises de chunks) ont leur lot.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
@SuppressWarnings({"unchecked", "rawtypes"})
public final class CaptureGameTests {
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final LevelResource DIRECTORY = new LevelResource(EriniumSpace.ID);

    private CaptureGameTests() {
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

    /** Un nom de plan à chaque essai et à chaque passe : le monde d'essai peut avoir gardé un plan d'une passe répétée. */
    private static Id plan(String what) {
        return new Id("test", "capture/" + what + "_" + UUID.randomUUID().toString().substring(0, 8));
    }

    /**
     * Le coin d'une zone dans le chunk de l'essai, à une hauteur qui est celle de la tranche demandée : deux essais d'un même
     * lot n'ont jamais de blocs en commun.
     */
    private static BlockPos corner(GameTestHelper helper, int band) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        return new BlockPos((origin.getX() & ~15) + 2, 100 + 10 * band, (origin.getZ() & ~15) + 2);
    }

    private static Box box(BlockPos from, int dx, int dy, int dz) {
        return new Box(from.getX(), from.getY(), from.getZ(), from.getX() + dx, from.getY() + dy, from.getZ() + dz);
    }

    private static Path plans(GameTestHelper helper) {
        return server(helper).getWorldPath(DIRECTORY).resolve("blueprints");
    }

    private static Path file(GameTestHelper helper, Id id) {
        return plans(helper).resolve(id.namespace()).resolve(id.path() + ".bp");
    }

    private static Blueprint read(GameTestHelper helper, Id id) {
        try {
            return BlueprintCodec.read(Files.readAllBytes(file(helper, id)), Blueprint.MAX_VOLUME);
        } catch (IOException e) {
            throw new GameTestAssertException("the plan " + id + " has no readable file: " + e);
        }
    }

    private static CompoundTag tag(byte[] bytes) {
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static boolean finished(StructureJob<?> job) {
        return job.state() != StructureJob.State.QUEUED && job.state() != StructureJob.State.RUNNING;
    }

    /** Attend la fin du travail, puis exige qu'il ait réussi. */
    private static void succeeded(GameTestHelper helper, StructureJob<?> job) {
        helper.assertTrue(finished(job), "the job is " + job.state() + " at " + job.progress());
        helper.assertTrue(job.state() == StructureJob.State.DONE, "the job ended " + job.state() + ": " + job.failure());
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

    private static void illegal(GameTestHelper helper, String what, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException e) {
            return;
        }
        throw new GameTestAssertException(what + " was accepted");
    }

    private static void cancelAll(StructureService structures, List<StructureJob<?>> jobs) {
        jobs.forEach(StructureJob::cancel);
    }

    /** Ce que le serveur tient pour les travaux : de quoi voir qu'un refus ou une annulation n'a rien laissé. */
    private static String left(GameTestHelper helper) {
        return "holds " + holds(helper) + ", jobs " + running(helper) + ", plans " + structures(helper).blueprints().size();
    }

    private static int holds(GameTestHelper helper) {
        return service(helper).chunks().all().size();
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

    private static void removeOp(GameTestHelper helper, ServerPlayer player) {
        server(helper).getPlayerList().getOps().remove(player.getGameProfile());
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            server(helper).getPlayerList().remove(player);
        }
    }

    private static Region region(GameTestHelper helper, Owner owner, List<Box> boxes) {
        return region(helper, owner, RegionGameTests.PLAIN, boxes);
    }

    private static Region region(GameTestHelper helper, Owner owner, Id type, List<Box> boxes) {
        var request = service(helper).regions().request(type).at(OVERWORLD, boxes);
        return (owner == null ? request : request.owner(owner)).create();
    }

    /** Une région dont le type refuse la capture à tout joueur, même à son propriétaire. */
    static final Id NO_CAPTURE = new Id(EriniumSpace.ID, "test_no_capture_region");

    /** Appelé par {@code TestDeclarations}. */
    static void declare(fr.eriniumgroup.space.api.RegisterSpaceEvent event) {
        event.regionType(new RegionType() {
            @Override
            public Id id() {
                return NO_CAPTURE;
            }

            @Override
            public boolean mayCapture(ServerPlayer player, Region region, fr.eriniumgroup.space.api.regions.Access access) {
                return false;
            }
        });
    }

    // Ce qu'une capture garde

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 400)
    public static void captureKeepsStatesAndBlockData(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 0);
        Box zone = box(at, 3, 1, 2);
        Id id = plan("states");
        // Un coffre plein, un panneau écrit, une porte, un lit, un fil de redstone, un levier.
        level.setBlock(at, Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(at.offset(1, 0, 0), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.EAST), 2);
        ((ChestBlockEntity) level.getBlockEntity(at.offset(1, 0, 0))).setItem(3, new ItemStack(Items.APPLE, 5));
        level.setBlock(at.offset(2, 0, 0), Blocks.OAK_SIGN.defaultBlockState(), 2);
        ((SignBlockEntity) level.getBlockEntity(at.offset(2, 0, 0)))
                .updateText(text -> text.setMessage(0, Component.literal("hello")), true);
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH);
        level.setBlock(at.offset(3, 0, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        level.setBlock(at.offset(3, 1, 0), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
        BlockState bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        level.setBlock(at.offset(0, 0, 1), bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
        level.setBlock(at.offset(0, 0, 2), bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
        level.setBlock(at.offset(1, 0, 1), Blocks.STONE.defaultBlockState(), 2);
        level.setBlock(at.offset(1, 1, 1), Blocks.REDSTONE_WIRE.defaultBlockState().setValue(RedStoneWireBlock.POWER, 7), 2);
        level.setBlock(at.offset(2, 0, 1), Blocks.LEVER.defaultBlockState().setValue(LeverBlock.POWERED, true)
                .setValue(LeverBlock.FACE, AttachFace.FLOOR), 2);
        StructureJob<BlueprintInfo>[] job = new StructureJob[1];
        StructureJob<BlueprintInfo>[] again = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> job[0] = structures(helper).capture(id, OVERWORLD).box(zone).anchor("door",
                        at.offset(3, 0, 0)).meta("name", "states").submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    BlueprintInfo info = get(job[0].result());
                    helper.assertTrue(info.sizeX() == 4 && info.sizeY() == 2 && info.sizeZ() == 3, "the size is " + info);
                    helper.assertTrue(info.meta().get("name").equals("states"), "the meta is " + info.meta());
                    helper.assertTrue(job[0].notes().isEmpty(), "the capture noted " + job[0].notes());
                    Blueprint plan = read(helper, id);
                    int air = 0;
                    for (int y = 0; y < 2; y++) {
                        for (int z = 0; z < 3; z++) {
                            for (int x = 0; x < 4; x++) {
                                String saved = plan.stateAt(x, y, z);
                                String now = BlockStateParser.serialize(level.getBlockState(at.offset(x, y, z)));
                                helper.assertTrue(saved.equals(now), "at " + x + "," + y + "," + z + " the plan has " + saved
                                        + " and the world " + now);
                                air += Blueprint.isAir(saved) ? 1 : 0;
                            }
                        }
                    }
                    helper.assertTrue(info.blocks() == 24 - air, "the info counts " + info.blocks() + " blocks, " + air
                            + " of 24 places are air");
                    helper.assertTrue(plan.stateAt(1, 0, 0).contains("facing=east"), plan.stateAt(1, 0, 0));
                    helper.assertTrue(plan.stateAt(3, 1, 0).contains("half=upper"), plan.stateAt(3, 1, 0));
                    helper.assertTrue(plan.stateAt(0, 0, 2).contains("part=head"), plan.stateAt(0, 0, 2));
                    // Le fil se recalcule dès qu'il est posé (aucune source : puissance 0) : le plan dit ce que le monde dit, ce que
                    // la boucle ci-dessus a déjà comparé ; ici seulement que ses propriétés sont écrites.
                    helper.assertTrue(plan.stateAt(1, 1, 1).startsWith("minecraft:redstone_wire[")
                            && plan.stateAt(1, 1, 1).contains("power="), plan.stateAt(1, 1, 1));
                    helper.assertTrue(plan.stateAt(2, 0, 1).contains("powered=true"), plan.stateAt(2, 0, 1));
                    // Les données : le coffre garde sa pomme, le panneau son texte, et aucune n'a de place dans le monde.
                    CompoundTag chest = tag(plan.dataAt(1, 0, 0));
                    helper.assertTrue(chest.getString("id").equals("minecraft:chest"), "chest data: " + chest);
                    helper.assertTrue(!chest.contains("x") && !chest.contains("y") && !chest.contains("z"),
                            "the data of a block keeps its place: " + chest);
                    ListTag items = chest.getList("Items", Tag.TAG_COMPOUND);
                    helper.assertTrue(items.size() == 1 && items.getCompound(0).getString("id").equals("minecraft:apple")
                            && items.getCompound(0).getByte("Count") == 5 && items.getCompound(0).getByte("Slot") == 3,
                            "the chest holds " + items);
                    helper.assertTrue(tag(plan.dataAt(2, 0, 0)).toString().contains("hello"),
                            "the sign lost its text: " + tag(plan.dataAt(2, 0, 0)));
                    helper.assertTrue(plan.dataAt(0, 0, 0) == null, "a stone block has data");
                    helper.assertTrue(Arrays.equals(plan.anchor("door"), new int[] {3, 0, 0}), "the anchor moved");
                    // Capturer ne change rien : le coffre a toujours sa pomme.
                    helper.assertTrue(((ChestBlockEntity) level.getBlockEntity(at.offset(1, 0, 0))).getItem(3).getCount() == 5,
                            "the capture changed the chest");
                    // Le plan est connu, une seconde capture du même nom est refusée, avec l'accord elle recommence.
                    helper.assertTrue(structures(helper).blueprint(id).isPresent(), "the plan is not listed");
                    helper.assertTrue(structures(helper).blueprints().stream().anyMatch(known -> known.id().equals(id)),
                            "the plan is not in the list");
                    refusedWith(helper, SpaceRefusedException.IN_USE, () -> structures(helper).capture(id, OVERWORLD)
                            .box(zone).submit());
                    again[0] = structures(helper).capture(id, OVERWORLD).box(zone).overwrite(true).withEntities(false)
                            .submit();
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, again[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(get(again[0].result()).createdAt() >= get(job[0].result()).createdAt(),
                            "the plan was not rewritten");
                    helper.assertTrue(read(helper, id).stateAt(1, 0, 0).contains("facing=east"), "the rewritten plan");
                    structures(helper).delete(id);
                    helper.assertTrue(structures(helper).blueprint(id).isEmpty(), "the plan is still listed");
                    helper.assertTrue(!Files.exists(file(helper, id)), "the file is still there");
                    structures(helper).delete(id);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 400)
    public static void captureTakesEntitiesButNotPlayers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 1);
        Box zone = box(at, 4, 3, 4);
        Id id = plan("entities");
        level.setBlock(at.offset(0, 1, 2), Blocks.STONE.defaultBlockState(), 2);
        ArmorStand stand = new ArmorStand(level, at.getX() + 1.5, at.getY(), at.getZ() + 1.5);
        stand.setCustomName(Component.literal("guard"));
        level.addFreshEntity(stand);
        ItemFrame frame = new ItemFrame(level, at.offset(1, 1, 2), Direction.EAST);
        frame.setItem(new ItemStack(Items.DIAMOND));
        level.addFreshEntity(frame);
        // Hors de la zone : pas pris.
        ArmorStand outside = new ArmorStand(level, at.getX() + 9.5, at.getY(), at.getZ() + 1.5);
        level.addFreshEntity(outside);
        ServerPlayer player = TestPlayers.connected(helper);
        player.moveTo(at.getX() + 3.5, at.getY(), at.getZ() + 3.5);
        StructureJob<BlueprintInfo>[] job = new StructureJob[1];
        StructureJob<BlueprintInfo>[] without = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> job[0] = structures(helper).capture(id, OVERWORLD).box(zone).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    BlueprintInfo info = get(job[0].result());
                    helper.assertTrue(info.entities() == 2, "the plan has " + info.entities() + " entities");
                    helper.assertTrue(job[0].notes().stream().anyMatch(note -> note.text().contains("player")),
                            "the job did not say it left a player out: " + job[0].notes());
                    Blueprint plan = read(helper, id);
                    List<String> types = new ArrayList<>();
                    for (var entity : plan.entities()) {
                        CompoundTag tag = tag(entity.nbt());
                        types.add(tag.getString("id"));
                        helper.assertTrue(!tag.contains("UUID") && !tag.contains("Pos"), "an entity kept its identity: " + tag);
                        if (tag.getString("id").equals("minecraft:armor_stand")) {
                            helper.assertTrue(Math.abs(entity.x() - 1.5) < 1e-6 && Math.abs(entity.z() - 1.5) < 1e-6,
                                    "the stand is at " + entity.x() + "," + entity.z() + ", not 1.5,1.5");
                            helper.assertTrue(tag.toString().contains("guard"), "the stand lost its name: " + tag);
                        } else {
                            helper.assertTrue(tag.toString().contains("minecraft:diamond"), "the frame lost its item: " + tag);
                        }
                    }
                    helper.assertTrue(types.contains("minecraft:armor_stand") && types.contains("minecraft:item_frame"),
                            "the plan holds " + types);
                    helper.assertTrue(stand.isAlive() && frame.isAlive(), "the capture removed an entity");
                    without[0] = structures(helper).capture(id, OVERWORLD).box(zone).withEntities(false).overwrite(true)
                            .submit();
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, without[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(get(without[0].result()).entities() == 0, "entities were taken though asked not to");
                    structures(helper).delete(id);
                    stand.discard();
                    frame.discard();
                    outside.discard();
                    leave(helper, player);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 400)
    public static void aRegionCaptureLeavesTheGapsEmpty(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 2);
        Box left = box(at, 1, 1, 1);
        Box right = box(at.offset(4, 0, 0), 1, 1, 1);
        fill(level, box(at, 5, 1, 1), Blocks.STONE.defaultBlockState());
        Region region = region(helper, null, List.of(left, right));
        Id id = plan("mask");
        StructureJob<BlueprintInfo>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> job[0] = structures(helper).capture(id, OVERWORLD).region(region.id()).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    Blueprint plan = read(helper, id);
                    helper.assertTrue(plan.sizeX() == 6, "the plan spans the boxes: " + plan.sizeX());
                    for (int x = 0; x < 6; x++) {
                        String expected = x == 2 || x == 3 ? Blueprint.VOID : "minecraft:stone";
                        helper.assertTrue(plan.stateAt(x, 0, 0).equals(expected), "at x=" + x + " the plan has "
                                + plan.stateAt(x, 0, 0) + ", not " + expected);
                    }
                    helper.assertTrue(get(job[0].result()).blocks() == 16, "the info counts " + get(job[0].result()).blocks()
                            + " blocks, not 16");
                    structures(helper).delete(id);
                    service(helper).regions().remove(region.id());
                }))
                .thenSucceed();
    }

    // Ce qu'une capture refuse, avant de rien faire

    @GameTest(template = "empty", batch = "structure_limits", timeoutTicks = 200)
    public static void captureOverTheLimitIsRefusedBeforeAnything(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 3);
        Id id = plan("limits");
        StructureService structures = structures(helper);
        Settings.hold(SpaceConfig.STRUCTURES_MAX_VOLUME, 100);
        Settings.hold(SpaceConfig.STRUCTURES_MAX_ENTITIES, 2);
        List<ArmorStand> stands = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            ArmorStand stand = new ArmorStand(level, at.getX() + 0.5 + i, at.getY(), at.getZ() + 0.5);
            level.addFreshEntity(stand);
            stands.add(stand);
        }
        helper.startSequence()
                .thenExecute(guard(() -> {
                    String before = left(helper);
                    // 5 x 5 x 5 = 125 places, la limite est 100.
                    refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures.capture(id, OVERWORLD)
                            .box(box(at, 4, 4, 4)).submit());
                    // Trois entités, la limite est deux.
                    refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures.capture(id, OVERWORLD)
                            .box(box(at, 3, 1, 1)).submit());
                    // Un monde qui n'est pas là, un chunk que personne ne charge, une zone hors du monde.
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures.capture(id, new Id("test",
                            "nowhere")).box(box(at, 1, 1, 1)).submit());
                    BlockPos far = new BlockPos(20_000_000, 100, 20_000_000);
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures.capture(id, OVERWORLD)
                            .box(box(far, 1, 1, 1)).submit());
                    refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures.capture(id, OVERWORLD)
                            .box(box(at.atY(level.getMaxBuildHeight() - 1), 1, 5, 1)).submit());
                    // Des demandes qui n'ont pas de sens.
                    illegal(helper, "a capture without a zone", () -> structures.capture(id, OVERWORLD).submit());
                    illegal(helper, "an anchor outside the zone", () -> structures.capture(id, OVERWORLD)
                            .box(box(at, 1, 1, 1)).anchor("x", at.offset(9, 0, 0)).submit());
                    illegal(helper, "a path with ..", () -> structures.capture(new Id("test", "a/../b"), OVERWORLD));
                    illegal(helper, "a path with an empty part", () -> structures.capture(new Id("test", "a//b"), OVERWORLD));
                    illegal(helper, "a reserved name", () -> structures.capture(new Id("test", "con"), OVERWORLD));
                    illegal(helper, "a path that ends with a dot", () -> structures.capture(new Id("test", "a."), OVERWORLD));
                    illegal(helper, "a very long path", () -> structures.capture(new Id("test", "a".repeat(300)), OVERWORLD));
                    illegal(helper, "a note without a key", () -> structures.capture(id, OVERWORLD).box(box(at, 1, 1, 1))
                            .meta("", "v").submit());
                    helper.assertTrue(left(helper).equals(before), "a refusal left something behind: " + before + " then "
                            + left(helper));
                    // La limite elle-même passe : 4 x 5 x 5 = 100 places, sans les entités qui sont trop nombreuses.
                    StructureJob<BlueprintInfo> exact = structures.capture(id, OVERWORLD).box(box(at, 3, 4, 4))
                            .withEntities(false).submit();
                    exact.cancel();
                    helper.assertTrue(exact.state() == StructureJob.State.CANCELLED, "state " + exact.state());
                    helper.assertTrue(exact.result().isCancelled(), "a cancelled job's result is not cancelled");
                    helper.assertTrue(left(helper).equals(before), "a cancelled job left something behind: " + before
                            + " then " + left(helper));
                    helper.assertTrue(!Files.exists(file(helper, id)), "a refused capture wrote a file");
                    stands.forEach(ArmorStand::discard);
                    Settings.release(SpaceConfig.STRUCTURES_MAX_VOLUME);
                    Settings.release(SpaceConfig.STRUCTURES_MAX_ENTITIES);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 400)
    public static void captureNeedsTheRight(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 4);
        Box zone = box(at, 2, 1, 2);
        UUID ownerId = UUID.randomUUID();
        Region region = region(helper, Owner.player(ownerId), List.of(zone));
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        ServerPlayer stranger = TestPlayers.connected(helper);
        ServerPlayer operator = TestPlayers.connected(helper);
        server(helper).getPlayerList().getOps().add(new ServerOpListEntry(operator.getGameProfile(), 4, false));
        StructureService structures = structures(helper);
        List<StructureJob<?>> jobs = new ArrayList<>();
        Set<UUID> known = structures.jobs().stream().filter(job -> !finished(job)).map(StructureJob::id)
                .collect(java.util.stream.Collectors.toSet());
        String before = left(helper);
        guard(() -> {
            // Un étranger est refusé, avant que rien ne soit pris ; le propriétaire, un opérateur et du code de confiance passent.
            refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures.capture(plan("denied"), OVERWORLD)
                    .box(zone).actor(stranger).submit());
            helper.assertTrue(left(helper).equals(before), "a refused capture left something behind");
            jobs.add(structures.capture(plan("owner"), OVERWORLD).box(zone).actor(owner).withEntities(false).submit());
            jobs.add(structures.capture(plan("operator"), OVERWORLD).box(zone).actor(operator).withEntities(false).submit());
            jobs.add(structures.capture(plan("trusted"), OVERWORLD).box(zone).actor(null).withEntities(false).submit());
            // Une zone qui ne touche pas la région n'a pas besoin de droit.
            jobs.add(structures.capture(plan("elsewhere"), OVERWORLD).box(box(at.offset(10, 0, 0), 1, 1, 1))
                    .actor(stranger).withEntities(false).submit());
            helper.assertTrue(jobs.size() == 4, "the jobs are " + jobs.size());
            cancelAll(structures, jobs);
            // Un type de région peut retirer le droit de capturer sans retirer celui d'utiliser : même le propriétaire est refusé.
            Region closed = region(helper, Owner.player(ownerId), NO_CAPTURE, List.of(box(at.offset(8, 0, 0), 1, 1, 1)));
            try {
                refusedWith(helper, SpaceRefusedException.NOT_ALLOWED, () -> structures.capture(plan("closed"), OVERWORLD)
                        .box(box(at.offset(8, 0, 0), 1, 1, 1)).actor(owner).submit());
                helper.assertTrue(structures.capture(plan("closed_op"), OVERWORLD).box(box(at.offset(8, 0, 0), 1, 1, 1))
                        .actor(operator).withEntities(false).submit().state() != StructureJob.State.FAILED,
                        "an operator was refused by the region type");
                structures.jobs().stream().filter(job -> !finished(job)).filter(job -> !known.contains(job.id()))
                        .forEach(StructureJob::cancel);
            } finally {
                service(helper).regions().remove(closed.id());
            }
            // La commande est la même voie : un joueur sans permission ne la lance pas, un opérateur la lance et reste jugé.
            String command = "space structure capture " + plan("command") + " " + at.getX() + " " + at.getY() + " "
                    + at.getZ() + " " + (at.getX() + 1) + " " + (at.getY() + 1) + " " + (at.getZ() + 1);
            int denied = server(helper).getCommands().performPrefixedCommand(stranger.createCommandSourceStack(), command);
            helper.assertTrue(denied == 0, "the command ran for a player without permission");
            helper.assertTrue(left(helper).equals(before), "a refused command left something behind: " + left(helper));
            int ran = server(helper).getCommands().performPrefixedCommand(operator.createCommandSourceStack(), command);
            helper.assertTrue(ran == 1, "the command did not run for an operator");
            structures.jobs().stream().filter(job -> !finished(job)).filter(job -> !known.contains(job.id()))
                    .forEach(StructureJob::cancel);
            helper.assertTrue(left(helper).equals(before), "the cancelled jobs left something behind: " + left(helper));
        }).run();
        service(helper).regions().remove(region.id());
        removeOp(helper, operator);
        leave(helper, owner, stranger, operator);
        helper.succeed();
    }

    // Le verrou

    @GameTest(template = "empty", batch = "structure_lock", timeoutTicks = 600)
    public static void theAreaIsLockedWhileCapturing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        BlockPos at = new BlockPos((origin.getX() & ~15), 64, (origin.getZ() & ~15));
        Box zone = box(at, 7, 130, 7);
        BlockPos inside = at.offset(3, 70, 3);
        BlockPos outside = at.offset(10, 70, 3);
        Id id = plan("lock");
        Id cancelled = plan("cancelled");
        StructureService structures = structures(helper);
        ServerPlayer player = TestPlayers.connected(helper);
        ServerPlayer operator = TestPlayers.connected(helper);
        server(helper).getPlayerList().getOps().add(new ServerOpListEntry(operator.getGameProfile(), 4, false));
        Settings.hold(SpaceConfig.STRUCTURES_NANOS_PER_TICK, 100_000);
        StructureJob<BlueprintInfo>[] job = new StructureJob[1];
        int[] holds = new int[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    holds[0] = holds(helper);
                    helper.assertTrue(RegionProtection.mayModify(player, level, inside), "the zone is locked before the job");
                    job[0] = structures.capture(id, OVERWORLD).box(zone).withEntities(false).submit();
                    helper.assertTrue(holds(helper) == holds[0] + 1, "the job holds " + (holds(helper) - holds[0])
                            + " chunk holds, not one");
                }))
                .thenExecute(guard(() -> {
                    helper.assertTrue(!finished(job[0]), "the job finished at once, the lock cannot be seen: "
                            + job[0].progress());
                    // Dans la zone rien ne change, ni pour un joueur, ni pour un opérateur, ni pour un mécanisme.
                    helper.assertTrue(!RegionProtection.mayModify(player, level, inside), "a player may build in the zone");
                    helper.assertTrue(!RegionProtection.mayModify(operator, level, inside), "an operator may build in the zone");
                    BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, inside, level.getBlockState(inside), player);
                    MinecraftForge.EVENT_BUS.post(event);
                    helper.assertTrue(event.isCanceled(), "a player broke a block of the zone");
                    helper.assertTrue(!RegionProtection.mayFlow(level, outside, inside), "a liquid flowed into the zone");
                    helper.assertTrue(!RegionProtection.mayBurn(level, outside, inside), "a fire spread into the zone");
                    helper.assertTrue(!RegionProtection.mayFall(level, outside, inside), "a block fell into the zone");
                    helper.assertTrue(!RegionProtection.mayDispense(level, outside, inside), "a dispenser acted in the zone");
                    helper.assertTrue(!service(helper).regions().mayChange(level, inside, RegionType.PISTON, null, outside),
                            "a piston moved a block of the zone");
                    helper.assertTrue(!service(helper).regions().mayChange(level, inside, RegionType.EXPLOSION, null, null),
                            "an explosion reached the zone");
                    // Hors de la zone tout se passe comme avant.
                    helper.assertTrue(RegionProtection.mayModify(player, level, outside), "a block outside the zone is locked");
                    helper.assertTrue(RegionProtection.mayFlow(level, inside.offset(20, 0, 0), outside), "a liquid outside is stopped");
                    // Une capture qu'on annule rend sa zone tout de suite.
                    StructureJob<BlueprintInfo> second = structures.capture(cancelled, OVERWORLD).box(zone).withEntities(false)
                            .submit();
                    second.cancel();
                    helper.assertTrue(second.state() == StructureJob.State.CANCELLED, "the cancelled job is " + second.state());
                    helper.assertTrue(!RegionProtection.mayModify(player, level, inside),
                            "cancelling a job freed the zone another job still locks");
                    helper.assertTrue(structures.blueprint(cancelled).isEmpty() && !Files.exists(file(helper, cancelled)),
                            "a cancelled capture wrote a plan");
                    helper.assertTrue(holds(helper) == holds[0] + 1, "cancelling a job kept or lost a chunk hold: "
                            + (holds(helper) - holds[0]));
                }))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    helper.assertTrue(RegionProtection.mayModify(player, level, inside), "the zone is still locked after the job");
                    helper.assertTrue(RegionProtection.mayModify(operator, level, inside), "the operator is still locked out");
                    helper.assertTrue(service(helper).regions().mayChange(level, inside, RegionType.PISTON, null, outside),
                            "pistons are still refused after the job");
                    BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(level, inside, level.getBlockState(inside), player);
                    MinecraftForge.EVENT_BUS.post(event);
                    helper.assertTrue(!event.isCanceled(), "a break is still cancelled after the job");
                    helper.assertTrue(holds(helper) == holds[0] && running(helper) == 0, "the job left something behind: "
                            + left(helper));
                    helper.assertTrue(Blueprint.volumeOf(8, 131, 8) == read(helper, id).volume(), "the plan has another size");
                    structures.delete(id);
                    Settings.release(SpaceConfig.STRUCTURES_NANOS_PER_TICK);
                    removeOp(helper, operator);
                    leave(helper, player, operator);
                }))
                .thenSucceed();
    }

    // Les structures de Minecraft

    private static final Id HOUSE = new Id(EriniumSpace.ID, "test_house");

    @GameTest(template = "empty", batch = "structure_import", timeoutTicks = 100)
    public static void importOfAVanillaStructure(GameTestHelper helper) {
        guard(() -> importOfAVanillaStructure0(helper)).run();
        helper.succeed();
    }

    private static void importOfAVanillaStructure0(GameTestHelper helper) {
        StructureService structures = structures(helper);
        structures.delete(HOUSE);
        Id imported = structures.importResource(HOUSE);
        helper.assertTrue(imported.equals(HOUSE), "the plan is named " + imported);
        BlueprintInfo info = structures.blueprint(HOUSE).orElseThrow(() -> new GameTestAssertException("not listed"));
        helper.assertTrue(info.sizeX() == 3 && info.sizeY() == 2 && info.sizeZ() == 3, "the size is " + info);
        // Deux pierres, la porte, le coffre : le vide de structure n'est pas un bloc.
        helper.assertTrue(info.blocks() == 4, "the plan has " + info.blocks() + " blocks");
        helper.assertTrue(info.entities() == 1, "the plan has " + info.entities() + " entities");
        helper.assertTrue(HOUSE.toString().equals(info.meta().get("source")), "the source is " + info.meta());
        Blueprint plan = read(helper, HOUSE);
        helper.assertTrue(plan.dataVersion() == 3465, "the data version is " + plan.dataVersion());
        helper.assertTrue(plan.stateAt(0, 0, 0).equals("minecraft:stone"), plan.stateAt(0, 0, 0));
        helper.assertTrue(plan.stateAt(0, 1, 0).equals("minecraft:oak_door[facing=north,half=lower,hinge=left,open=false,"
                + "powered=false]"), plan.stateAt(0, 1, 0));
        helper.assertTrue(plan.stateAt(1, 1, 0).equals(Blueprint.VOID), "a structure void is laid: " + plan.stateAt(1, 1, 0));
        helper.assertTrue(plan.stateAt(0, 0, 2).equals(Blueprint.VOID), "a place the file does not write is laid");
        helper.assertTrue(plan.stateAt(2, 0, 0).startsWith("minecraft:chest[facing=north"), plan.stateAt(2, 0, 0));
        CompoundTag chest = tag(plan.dataAt(2, 0, 0));
        helper.assertTrue(chest.getList("Items", Tag.TAG_COMPOUND).getCompound(0).getString("id").equals("minecraft:apple"),
                "the chest lost its apple: " + chest);
        CompoundTag stand = tag(plan.entities().get(0).nbt());
        helper.assertTrue(stand.getString("id").equals("minecraft:armor_stand") && !stand.contains("UUID"), "the entity: " + stand);
        helper.assertTrue(plan.entities().get(0).x() == 1.5 && plan.entities().get(0).z() == 1.5, "the entity is moved");
        // Une seconde fois : le plan existe ; une structure que personne n'a : introuvable.
        refusedWith(helper, SpaceRefusedException.IN_USE, () -> structures.importResource(HOUSE));
        refusedWith(helper, SpaceRefusedException.UNREACHABLE, () -> structures.importResource(new Id(EriniumSpace.ID,
                "nothing_like_it")));
        structures.delete(HOUSE);
    }

    @GameTest(template = "empty", batch = "structure_import", timeoutTicks = 400)
    public static void aHostileStructureFileIsOnlyRefused(GameTestHelper helper) {
        guard(() -> aHostileStructureFileIsOnlyRefused0(helper)).run();
        helper.succeed();
    }

    private static void aHostileStructureFileIsOnlyRefused0(GameTestHelper helper) {
        StructureService structures = structures(helper);
        Path folder = server(helper).getWorldPath(DIRECTORY).resolve("test-imports-" + UUID.randomUUID());
        try {
            Files.createDirectories(folder);
            String before = left(helper);
            Path garbage = folder.resolve("garbage.nbt");
            Files.writeString(garbage, "this is not a structure at all, just a sentence that is long enough");
            refusedWith(helper, SpaceRefusedException.UNREADABLE, () -> structures.importFile(garbage, plan("garbage")));
            Path empty = folder.resolve("empty.nbt");
            Files.write(empty, new byte[0]);
            refusedWith(helper, SpaceRefusedException.UNREADABLE, () -> structures.importFile(empty, plan("empty")));
            Path missing = folder.resolve("missing.nbt");
            refusedWith(helper, SpaceRefusedException.UNREADABLE, () -> structures.importFile(missing, plan("missing")));
            // Une taille annoncée de cent mille blocs de côté : refusée avant toute place.
            CompoundTag huge = skeleton(100_000, 100_000, 100_000);
            Path hugeFile = folder.resolve("huge.nbt");
            NbtIo.writeCompressed(huge, hugeFile.toFile());
            refusedWith(helper, SpaceRefusedException.TOO_LARGE, () -> structures.importFile(hugeFile, plan("huge")));
            // Une taille négative, un état hors palette, un bloc hors de la structure, trop de blocs pour la place.
            Path negative = folder.resolve("negative.nbt");
            NbtIo.writeCompressed(skeleton(-1, 2, 2), negative.toFile());
            refusedWith(helper, SpaceRefusedException.UNREADABLE, () -> structures.importFile(negative, plan("negative")));
            for (int variant = 0; variant < 3; variant++) {
                CompoundTag broken = skeleton(2, 2, 2);
                ListTag blocks = new ListTag();
                int count = variant == 2 ? 9 : 1;
                for (int i = 0; i < count; i++) {
                    CompoundTag block = new CompoundTag();
                    ListTag position = new ListTag();
                    position.add(net.minecraft.nbt.IntTag.valueOf(variant == 1 ? 5 : 0));
                    position.add(net.minecraft.nbt.IntTag.valueOf(0));
                    position.add(net.minecraft.nbt.IntTag.valueOf(0));
                    block.put("pos", position);
                    block.putInt("state", variant == 0 ? 7 : 0);
                    blocks.add(block);
                }
                broken.put("blocks", blocks);
                Path brokenFile = folder.resolve("broken" + variant + ".nbt");
                NbtIo.writeCompressed(broken, brokenFile.toFile());
                refusedWith(helper, SpaceRefusedException.UNREADABLE, () -> structures.importFile(brokenFile, plan("broken")));
            }
            // Une bombe : un tableau d'octets qui annonce cent mégaoctets, et soixante-dix mégaoctets de zéros derrière.
            Path bomb = folder.resolve("bomb.nbt");
            try (OutputStream out = new GZIPOutputStream(Files.newOutputStream(bomb))) {
                java.io.DataOutputStream data = new java.io.DataOutputStream(out);
                data.writeByte(10);
                data.writeUTF("");
                data.writeByte(7);
                data.writeUTF("x");
                data.writeInt(100 << 20);
                byte[] zeros = new byte[1 << 20];
                for (int i = 0; i < 70; i++) {
                    data.write(zeros);
                }
            }
            long start = System.nanoTime();
            SpaceRefusedException e = refused(() -> structures.importFile(bomb, plan("bomb")));
            helper.assertTrue(e.reason().equals(SpaceRefusedException.UNREADABLE) || e.reason().equals(SpaceRefusedException.TOO_LARGE),
                    "the bomb was refused for " + e.reason());
            helper.assertTrue(System.nanoTime() - start < 30_000_000_000L, "the bomb took too long to refuse");
            helper.assertTrue(left(helper).equals(before), "a refused file left something behind: " + before + " then "
                    + left(helper));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deleteTree(folder);
        }
    }

    /** Une structure vide de cette taille : de quoi fabriquer ses variantes abîmées. */
    private static CompoundTag skeleton(int x, int y, int z) {
        CompoundTag tag = new CompoundTag();
        ListTag size = new ListTag();
        size.add(net.minecraft.nbt.IntTag.valueOf(x));
        size.add(net.minecraft.nbt.IntTag.valueOf(y));
        size.add(net.minecraft.nbt.IntTag.valueOf(z));
        tag.put("size", size);
        ListTag palette = new ListTag();
        CompoundTag stone = new CompoundTag();
        stone.putString("Name", "minecraft:stone");
        palette.add(stone);
        tag.put("palette", palette);
        tag.put("blocks", new ListTag());
        tag.put("entities", new ListTag());
        tag.putInt("DataVersion", 3465);
        return tag;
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

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 400)
    public static void exportThenImportRoundTrips(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 5);
        Box left = box(at, 1, 1, 1);
        Box right = box(at.offset(4, 0, 0), 1, 1, 1);
        fill(level, box(at, 5, 1, 1), Blocks.OAK_PLANKS.defaultBlockState());
        level.setBlock(at.offset(1, 1, 1), Blocks.CHEST.defaultBlockState(), 2);
        ((ChestBlockEntity) level.getBlockEntity(at.offset(1, 1, 1))).setItem(0, new ItemStack(Items.GOLD_INGOT, 9));
        ArmorStand stand = new ArmorStand(level, at.getX() + 0.5, at.getY() + 1, at.getZ() + 0.5);
        level.addFreshEntity(stand);
        Region region = region(helper, null, List.of(left, right));
        Id id = plan("round");
        Id back = plan("back");
        Path exported = server(helper).getWorldPath(DIRECTORY).resolve("test-exports-" + UUID.randomUUID())
                .resolve("round.nbt");
        StructureJob<BlueprintInfo>[] job = new StructureJob[1];
        helper.startSequence()
                .thenExecute(guard(() -> job[0] = structures(helper).capture(id, OVERWORLD).region(region.id())
                        .anchor("here", at).submit()))
                .thenWaitUntil(guard(() -> succeeded(helper, job[0])))
                .thenExecute(guard(() -> {
                    structures(helper).exportVanilla(id, exported);
                    CompoundTag file;
                    try {
                        file = NbtIo.readCompressed(exported.toFile());
                    } catch (IOException e) {
                        throw new GameTestAssertException("the export is not readable: " + e);
                    }
                    helper.assertTrue(file.contains("DataVersion") && file.contains("palette") && file.contains("blocks"),
                            "the export is not a structure: " + file.getAllKeys());
                    // Minecraft lui-même sait la lire.
                    StructureTemplate template = new StructureTemplate();
                    template.load(server(helper).registryAccess().lookupOrThrow(Registries.BLOCK), file);
                    helper.assertTrue(template.getSize().getX() == 6 && template.getSize().getY() == 2
                            && template.getSize().getZ() == 2, "Minecraft reads the size " + template.getSize());
                    helper.assertTrue(structures(helper).importFile(exported, back).equals(back), "the import has another name");
                    Blueprint first = read(helper, id);
                    Blueprint second = read(helper, back);
                    helper.assertTrue(first.sizeX() == second.sizeX() && first.sizeY() == second.sizeY()
                            && first.sizeZ() == second.sizeZ(), "the size changed");
                    for (int y = 0; y < first.sizeY(); y++) {
                        for (int z = 0; z < first.sizeZ(); z++) {
                            for (int x = 0; x < first.sizeX(); x++) {
                                helper.assertTrue(first.stateAt(x, y, z).equals(second.stateAt(x, y, z)), "the state at " + x
                                        + "," + y + "," + z + " is " + second.stateAt(x, y, z) + ", it was "
                                        + first.stateAt(x, y, z));
                                byte[] was = first.dataAt(x, y, z);
                                byte[] now = second.dataAt(x, y, z);
                                helper.assertTrue(was == null ? now == null : now != null && tag(was).equals(tag(now)),
                                        "the data at " + x + "," + y + "," + z + " changed");
                            }
                        }
                    }
                    helper.assertTrue(first.stateAt(2, 0, 0).equals(Blueprint.VOID), "the gap is not empty in the plan");
                    helper.assertTrue(second.stateAt(2, 0, 0).equals(Blueprint.VOID), "the gap was filled by the round trip");
                    helper.assertTrue(first.entities().size() == 1 && second.entities().size() == 1, "the entity was lost");
                    helper.assertTrue(tag(first.entities().get(0).nbt()).equals(tag(second.entities().get(0).nbt())),
                            "the entity changed: " + tag(first.entities().get(0).nbt()) + " then "
                                    + tag(second.entities().get(0).nbt()));
                    helper.assertTrue(first.entities().get(0).x() == second.entities().get(0).x(), "the entity moved");
                    // Ce que Minecraft ne connaît pas ne sort pas : les repères.
                    helper.assertTrue(first.anchors().size() == 1 && second.anchors().isEmpty(), "anchors: " + second.anchors());
                    structures(helper).delete(id);
                    structures(helper).delete(back);
                    service(helper).regions().remove(region.id());
                    stand.discard();
                    deleteTree(exported.getParent());
                }))
                .thenSucceed();
    }

    // Le démarrage

    /**
     * Un redémarrage : un second service sur les mêmes dossiers, avec un stockage rouvert depuis le disque. Il a ses propres
     * fichiers, son propre registre et ses propres verrous, pour ne rien défaire de ceux du serveur d'essai ; il relâche les
     * prises de chunks des captures que le premier a laissées, comme le fait un vrai démarrage : l'essai a donc son lot.
     */
    @GameTest(template = "empty", batch = "structure_restart", timeoutTicks = 400)
    public static void blueprintsSurviveARestart(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 6);
        MinecraftServer server = server(helper);
        ExecutorService background = Executors.newSingleThreadExecutor();
        Path folder = server.getWorldPath(DIRECTORY).resolve("test-restart-" + UUID.randomUUID());
        Path records = folder.resolve("records");
        CachedStore[] store = new CachedStore[1];
        StructureServiceImpl[] first = new StructureServiceImpl[1];
        fill(level, box(at, 1, 1, 1), Blocks.STONE.defaultBlockState());
        Id kept = plan("kept");
        Id vanished = plan("vanished");
        Id orphan = plan("orphan");
        Id corrupt = plan("corrupt");
        StructureJob<BlueprintInfo>[] jobs = new StructureJob[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    try {
                        store[0] = new CachedStore(RecordBackend.open(records), Runnable::run);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                    first[0] = new StructureServiceImpl(server, service(helper), store[0], background, folder,
                            new StructureLocks(), type -> null);
                    jobs[0] = first[0].capture(kept, OVERWORLD).box(box(at, 1, 1, 1)).withEntities(false).submit();
                    jobs[1] = first[0].capture(vanished, OVERWORLD).box(box(at, 1, 1, 1)).withEntities(false).submit();
                }))
                .thenWaitUntil(guard(() -> {
                    first[0].tick();
                    succeeded(helper, jobs[0]);
                    succeeded(helper, jobs[1]);
                }))
                .thenExecute(guard(() -> {
                    try {
                        store[0].flush();
                        Path blueprints = folder.resolve("blueprints");
                        // Ce qu'une coupure laisse : une notice dont le fichier n'est plus, un fichier que personne n'a noté, un
                        // reste d'écriture, un fichier abîmé, un fichier d'un nom qui n'est pas celui d'un plan.
                        Files.delete(blueprints.resolve(vanished.namespace()).resolve(vanished.path() + ".bp"));
                        Blueprint other = Blueprint.builder(2, 1, 1).block(0, 0, 0, "minecraft:stone").build();
                        Path orphanFile = blueprints.resolve(orphan.namespace()).resolve(orphan.path() + ".bp");
                        Files.createDirectories(orphanFile.getParent());
                        Files.write(orphanFile, BlueprintCodec.write(other));
                        Path leftover = blueprints.resolve(orphan.namespace()).resolve("half.bp.tmp");
                        Files.writeString(leftover, "half a plan");
                        Path corruptFile = blueprints.resolve(corrupt.namespace()).resolve(corrupt.path() + ".bp");
                        Files.write(corruptFile, new byte[] {1, 2, 3});
                        Path strange = blueprints.resolve("not a name.bp");
                        Files.write(strange, new byte[] {1});
                        CachedStore reopened = new CachedStore(RecordBackend.open(records), Runnable::run);
                        StructureServiceImpl second = new StructureServiceImpl(server, service(helper), reopened, background,
                                folder, new StructureLocks(), type -> null);
                        helper.assertTrue(second.blueprint(kept).isPresent(), "a plan did not survive the restart");
                        helper.assertTrue(second.blueprint(vanished).isEmpty(), "a plan without a file is still listed");
                        helper.assertTrue(second.blueprint(orphan).map(BlueprintInfo::sizeX).orElse(0) == 2,
                                "a file nobody noted was not found");
                        helper.assertTrue(second.blueprint(corrupt).isEmpty(), "a corrupt file was listed");
                        helper.assertTrue(Files.exists(corruptFile) && Files.exists(strange),
                                "a file the engine could not read was deleted");
                        helper.assertTrue(!Files.exists(leftover), "the leftover of a write was not cleaned");
                        helper.assertTrue(second.problems().stream().anyMatch(problem -> problem.text().contains(corrupt.toString())),
                                "the corrupt file was not reported: " + second.problems());
                        helper.assertTrue(second.problems().stream().anyMatch(problem -> problem.text().contains("not a name")),
                                "the odd file was not reported: " + second.problems());
                        helper.assertTrue(second.problems().stream().anyMatch(problem -> problem.text().contains(vanished.toString())),
                                "the lost file was not reported: " + second.problems());
                        Blueprint again = BlueprintCodec.read(Files.readAllBytes(blueprints.resolve(kept.namespace())
                                .resolve(kept.path() + ".bp")), Blueprint.MAX_VOLUME);
                        helper.assertTrue(again.stateAt(0, 0, 0).equals("minecraft:stone"), "the plan changed");
                        helper.assertTrue(second.blueprint(kept).orElseThrow().sizeX() == 2, "the listed size is wrong");
                        // Un second démarrage, sans rien changer entre-temps, ne trouve plus rien à signaler de nouveau.
                        reopened.flush();
                        StructureServiceImpl third = new StructureServiceImpl(server, service(helper),
                                new CachedStore(RecordBackend.open(records), Runnable::run), background, folder,
                                new StructureLocks(), type -> null);
                        helper.assertTrue(third.blueprints().size() == 2, "the third start lists " + third.blueprints());
                        helper.assertTrue(third.problems().stream().noneMatch(problem -> problem.text().contains(vanished.toString())),
                                "a lost plan is reported twice: " + third.problems());
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    } finally {
                        background.shutdown();
                        deleteTree(folder);
                    }
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "structures", timeoutTicks = 100)
    public static void anAbandonedBatchRestoresTheIndex(GameTestHelper helper) {
        guard(() -> anAbandonedBatchRestoresTheIndex0(helper)).run();
        helper.succeed();
    }

    private static void anAbandonedBatchRestoresTheIndex0(GameTestHelper helper) {
        CachedStore store = SpaceServer.get().simulation().store();
        BlueprintIndex index = new BlueprintIndex(store);
        Id known = plan("known");
        Id lost = plan("lost");
        BlueprintEntry entry = new BlueprintEntry(known, 2, 2, 2, 3, 0, 100, 1, Map.of());
        try {
            index.put(entry);
            try {
                store.batch(false, () -> {
                    index.put(new BlueprintEntry(lost, 1, 1, 1, 0, 0, 1, 1, Map.of()));
                    index.remove(known);
                    throw new IllegalStateException("not paid");
                });
                throw new GameTestAssertException("the batch was not abandoned");
            } catch (IllegalStateException expected) {
                helper.assertTrue(expected.getMessage().equals("not paid"), "another failure: " + expected);
            }
            helper.assertTrue(index.get(known).isPresent() && index.get(lost).isEmpty(), "the index kept the abandoned changes");
            helper.assertTrue(new BlueprintIndex(store).get(known).isPresent(), "the storage lost a plan the batch did not remove");
            helper.assertTrue(new BlueprintIndex(store).get(lost).isEmpty(), "the storage kept a plan of the abandoned batch");
        } finally {
            index.remove(known);
            index.remove(lost);
        }
    }

    // Ce que le moteur ne sait pas copier

    @GameTest(template = "empty", batch = "structure_craft", timeoutTicks = 200)
    public static void aCaptureWithACraftInItIsRefused(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos at = corner(helper, 7);
        Id id = plan("craft");
        Assembly[] craft = new Assembly[1];
        String[] before = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    before[0] = left(helper);
                    craft[0] = AxionApi.get().assemblies().spawn(level, BUGGY,
                            new net.minecraft.world.phys.Vec3(at.getX() + 4.5, at.getY() + 2, at.getZ() + 4.5), new Quaternionf());
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    AABB around = new AABB(at).inflate(8);
                    helper.assertTrue(craft[0].entity().getBoundingBox().intersects(around), "the craft is not where it was put");
                    SpaceRefusedException e = refused(() -> structures(helper).capture(id, OVERWORLD).box(box(at, 8, 8, 8))
                            .submit());
                    helper.assertTrue(e.reason().equals(SpaceRefusedException.IN_USE), "refused for " + e.reason());
                    helper.assertTrue(e.getMessage().contains("AxionEngine"), "the refusal does not say why: " + e.getMessage());
                    helper.assertTrue(left(helper).equals(before[0]), "the refusal left something behind: " + left(helper));
                    helper.assertTrue(structures(helper).blueprint(id).isEmpty() && !Files.exists(file(helper, id)),
                            "a plan was written");
                    // Une zone sans l'engin passe.
                    StructureJob<BlueprintInfo> clear = structures(helper).capture(id, OVERWORLD)
                            .box(box(at.offset(-40, 0, 0), 2, 2, 2)).withEntities(false).submit();
                    clear.cancel();
                    craft[0].remove();
                }))
                .thenSucceed();
    }
}
