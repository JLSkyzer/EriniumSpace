package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.StructureBlock;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.api.structures.StructureService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Ce qu'un mod peut demander à une capture, une pose et un déplacement (audit A38). */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class StructureOptionsGameTests {
    private static final Id OVERWORLD = new Id("minecraft", "overworld");

    private StructureOptionsGameTests() {
    }

    private static StructureService structures(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).structures();
    }

    private static Id plan(String what) {
        return new Id("test", "options/" + what + "_" + UUID.randomUUID().toString().substring(0, 8));
    }

    /** Un coin du chunk de l'essai, haut au-dessus des tranches des autres essais de structures, vidé. */
    private static BlockPos corner(GameTestHelper helper, int band) {
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        BlockPos corner = new BlockPos((origin.getX() & ~15) + 1, 200 + 6 * band, (origin.getZ() & ~15) + 1);
        wipe(helper.getLevel(), new Box(corner.getX() - 1, corner.getY() - 1, corner.getZ() - 1, corner.getX() + 13,
                corner.getY() + 4, corner.getZ() + 13));
        return corner;
    }

    private static void wipe(ServerLevel level, Box box) {
        entities(level, box).forEach(Entity::discard);
        BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()).forEach(pos -> {
            if (!level.getBlockState(pos).isAir()) {
                level.removeBlockEntity(pos);
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2 | 16);
            }
        });
    }

    private static List<Entity> entities(ServerLevel level, Box box) {
        return level.getEntities((Entity) null, new AABB(box.minX(), box.minY(), box.minZ(), box.maxX() + 1.0,
                box.maxY() + 1.0, box.maxZ() + 1.0), entity -> !(entity instanceof Player));
    }

    private static Box box(BlockPos from, int dx, int dy, int dz) {
        return new Box(from.getX(), from.getY(), from.getZ(), from.getX() + dx, from.getY() + dy, from.getZ() + dz);
    }

    private static Pig pig(ServerLevel level, BlockPos at, String name) {
        Pig pig = new Pig(net.minecraft.world.entity.EntityType.PIG, level);
        pig.moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        pig.setNoAi(true);
        pig.setNoGravity(true);
        pig.setCustomName(Component.literal(name));
        level.addFreshEntity(pig);
        return pig;
    }

    private static Optional<Pig> named(ServerLevel level, Box box, String name) {
        return entities(level, box).stream().filter(entity -> entity instanceof Pig && entity.hasCustomName()
                && entity.getCustomName().getString().equals(name)).map(Pig.class::cast).findFirst();
    }

    private static void done(GameTestHelper helper, StructureJob<?> job) {
        helper.assertTrue(job != null, "the step before did not submit the job");
        helper.assertTrue(job.state() == StructureJob.State.DONE, "the job is " + job.state() + ": "
                + job.failure().map(Object::toString).orElse("running"));
    }

    /** Un traitement change ou retire blocs et entités, en capture puis en pose ; le plan se relit. */
    @GameTest(template = "empty", batch = "structure_options", timeoutTicks = 600)
    public static void aProcessorDecidesWhatIsCapturedAndPlaced(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureService structures = structures(helper);
        BlockPos from = corner(helper, 0);
        BlockPos to = from.offset(0, 0, 8);
        level.setBlockAndUpdate(from, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(from.offset(1, 0, 0), Blocks.GOLD_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(from.offset(2, 0, 0), Blocks.CHEST.defaultBlockState());
        ((ChestBlockEntity) level.getBlockEntity(from.offset(2, 0, 0))).setItem(0, new ItemStack(Items.DIAMOND));
        pig(level, from.offset(3, 0, 0), "captured");
        ArmorStand stand = new ArmorStand(level, from.getX() + 4.5, from.getY(), from.getZ() + 0.5);
        stand.setNoGravity(true);
        level.addFreshEntity(stand);
        Id id = plan("processor");
        StructureJob<BlueprintInfo> capture = structures.capture(id, OVERWORLD).box(box(from, 4, 0, 0))
                .processor(new StructureProcessor() {
                    @Override
                    public Optional<StructureBlock> block(BlockPos pos, StructureBlock block) {
                        if (block.state().is(Blocks.GOLD_BLOCK)) {
                            return Optional.empty();
                        }
                        return Optional.of(block.state().is(Blocks.STONE)
                                ? new StructureBlock(Blocks.DIRT.defaultBlockState(), null) : block);
                    }

                    @Override
                    public Optional<CompoundTag> entity(CompoundTag data) {
                        return data.getString("id").equals("minecraft:pig") ? Optional.of(data) : Optional.empty();
                    }
                }).submit();
        StructureProcessor placing = new StructureProcessor() {
            @Override
            public Optional<StructureBlock> block(BlockPos pos, StructureBlock block) {
                if (block.state().is(Blocks.CHEST)) {
                    return Optional.empty();
                }
                return Optional.of(block.state().is(Blocks.DIRT)
                        ? new StructureBlock(Blocks.DIAMOND_BLOCK.defaultBlockState(), null) : block);
            }

            @Override
            public Optional<CompoundTag> entity(CompoundTag data) {
                data.putString("CustomName", Component.Serializer.toJson(Component.literal("placed")));
                return Optional.of(data);
            }
        };
        StructureJob<?>[] placed = new StructureJob<?>[2];
        helper.startSequence()
                .thenWaitUntil(() -> done(helper, capture))
                .thenExecute(() -> {
                    Blueprint read = structures.read(id).orElseThrow();
                    helper.assertTrue(read.stateAt(0, 0, 0).equals("minecraft:dirt")
                            && !read.stateAt(1, 0, 0).contains("gold") && read.entities().size() == 1
                            && read.dataAt(2, 0, 0) != null, "the plan is " + read);
                    helper.assertTrue(structures.read(plan("missing")).isEmpty(), "a missing plan was read");
                    placed[0] = structures.place(id).at(OVERWORLD, to).processor(placing).submit();
                })
                .thenWaitUntil(() -> done(helper, placed[0]))
                .thenExecute(() -> {
                    helper.assertTrue(level.getBlockState(to).is(Blocks.DIAMOND_BLOCK), "not processed: "
                            + level.getBlockState(to));
                    helper.assertTrue(level.getBlockState(to.offset(2, 0, 0)).isAir(), "the refused chest was placed");
                    helper.assertTrue(named(level, box(to, 4, 0, 0), "placed").isPresent(), "no processed pig");
                    placed[1] = structures.place(id).at(OVERWORLD, to.offset(0, 3, 0))
                            .processor(new StructureProcessor() {
                                @Override
                                public Optional<StructureBlock> block(BlockPos pos, StructureBlock block) {
                                    throw new IllegalStateException("broken processor");
                                }
                            }).submit();
                })
                .thenWaitUntil(() -> helper.assertTrue(placed[1] != null && placed[1].state() == StructureJob.State.FAILED,
                        "the broken processor left the job " + placed[1].state()))
                .thenExecute(() -> {
                    helper.assertTrue(placed[1].failure().map(Object::toString).orElse("").contains("processor")
                            && level.getBlockState(to.offset(0, 3, 0)).isAir(), "failure: " + placed[1].failure());
                    wipe(level, box(from, 4, 4, 8));
                    structures.delete(id);
                })
                .thenSucceed();
    }

    /** Ce qu'un traitement refuse dans un déplacement reste à la source. */
    @GameTest(template = "empty", batch = "structure_options", timeoutTicks = 600)
    public static void aMoveLeavesWhatTheProcessorRefuses(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos from = corner(helper, 1);
        BlockPos to = from.offset(0, 0, 8);
        level.setBlockAndUpdate(from, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(from.offset(1, 0, 0), Blocks.GOLD_BLOCK.defaultBlockState());
        Pig staying = pig(level, from.offset(2, 0, 0), "staying");
        pig(level, from.offset(3, 0, 0), "leaving");
        StructureJob<StructureResult> move = structures(helper).move().from(OVERWORLD, box(from, 3, 0, 0))
                .to(OVERWORLD, to).processor(new StructureProcessor() {
                    @Override
                    public Optional<StructureBlock> block(BlockPos pos, StructureBlock block) {
                        return block.state().is(Blocks.GOLD_BLOCK) ? Optional.empty() : Optional.of(block);
                    }

                    @Override
                    public Optional<CompoundTag> entity(CompoundTag data) {
                        return data.getString("CustomName").contains("staying") ? Optional.empty() : Optional.of(data);
                    }
                }).submit();
        helper.startSequence()
                .thenWaitUntil(() -> done(helper, move))
                .thenExecute(() -> {
                    helper.assertTrue(level.getBlockState(to).is(Blocks.STONE) && level.getBlockState(from).isAir(),
                            "the stone did not move");
                    helper.assertTrue(level.getBlockState(from.offset(1, 0, 0)).is(Blocks.GOLD_BLOCK)
                            && level.getBlockState(to.offset(1, 0, 0)).isAir(), "the refused gold moved or was lost");
                    helper.assertTrue(!staying.isRemoved() && named(level, box(to, 3, 0, 0), "leaving").isPresent()
                            && named(level, box(to, 3, 0, 0), "staying").isEmpty(), "the pigs are wrong");
                    wipe(level, box(from, 3, 0, 8));
                })
                .thenSucceed();
    }

    /** Les voisins ne sont mis à jour que sur demande : clôtures raccordées, torche sans support partie. */
    @GameTest(template = "empty", batch = "structure_options", timeoutTicks = 600)
    public static void neighborsAreUpdatedWhenAsked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureService structures = structures(helper);
        BlockPos at = corner(helper, 2);
        Id id = plan("neighbors");
        structures.register(id, Blueprint.builder(4, 2, 1).block(0, 0, 0, "minecraft:oak_fence")
                .block(1, 0, 0, "minecraft:oak_fence").block(3, 1, 0, "minecraft:torch").build());
        BlockPos quiet = at.offset(0, 0, 4);
        BlockPos updated = at.offset(0, 0, 8);
        StructureJob<?> first = structures.place(id).at(OVERWORLD, quiet).submit();
        StructureJob<?> second = structures.place(id).at(OVERWORLD, updated).updateNeighbors(true).submit();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    done(helper, first);
                    done(helper, second);
                })
                .thenExecute(() -> {
                    helper.assertTrue(!level.getBlockState(quiet).getValue(FenceBlock.EAST)
                            && level.getBlockState(quiet.offset(3, 1, 0)).is(Blocks.TORCH),
                            "updated without being asked: " + level.getBlockState(quiet));
                    helper.assertTrue(level.getBlockState(updated).getValue(FenceBlock.EAST)
                            && level.getBlockState(updated.offset(1, 0, 0)).getValue(FenceBlock.WEST)
                            && level.getBlockState(updated.offset(3, 1, 0)).isAir(), "not updated: "
                            + level.getBlockState(updated) + " " + level.getBlockState(updated.offset(3, 1, 0)));
                    wipe(level, box(at, 3, 1, 8));
                    structures.delete(id);
                })
                .thenSucceed();
    }

    /** Une laisse suit : au nœud d'une clôture de la zone, ou entre deux créatures, en déplacement comme en copie. */
    @GameTest(template = "empty", batch = "structure_options", timeoutTicks = 600)
    public static void leashesFollowTheCreatures(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureService structures = structures(helper);
        BlockPos from = corner(helper, 3);
        BlockPos to = from.offset(0, 0, 6);
        BlockPos copy = from.offset(0, 0, 11);
        level.setBlockAndUpdate(from, Blocks.OAK_FENCE.defaultBlockState());
        pig(level, from.offset(1, 0, 0), "tied").setLeashedTo(LeashFenceKnotEntity.getOrCreateKnot(level, from), true);
        Pig holder = pig(level, from.offset(2, 0, 0), "holder");
        pig(level, from.offset(3, 0, 0), "led").setLeashedTo(holder, true);
        StructureJob<?> move = structures.move().from(OVERWORLD, box(from, 3, 0, 0)).to(OVERWORLD, to).submit();
        Id id = plan("leashes");
        StructureJob<?>[] copies = new StructureJob<?>[2];
        helper.startSequence()
                .thenWaitUntil(() -> done(helper, move))
                // La créature refait sa laisse à son premier tic.
                .thenIdle(10)
                .thenExecute(() -> {
                    tied(helper, level, to, "moved");
                    helper.assertTrue(entities(level, box(from, 3, 1, 8)).stream()
                            .noneMatch(entity -> entity instanceof ItemEntity), "a lead fell");
                    copies[0] = structures.capture(id, OVERWORLD).box(box(to, 3, 0, 0)).submit();
                })
                .thenWaitUntil(() -> done(helper, copies[0]))
                .thenExecute(() -> copies[1] = structures.place(id).at(OVERWORLD, copy).submit())
                .thenWaitUntil(() -> done(helper, copies[1]))
                .thenIdle(10)
                .thenExecute(() -> {
                    tied(helper, level, copy, "copied");
                    tied(helper, level, to, "kept by the original");
                    wipe(level, box(from, 4, 1, 11));
                    structures.delete(id);
                })
                .thenSucceed();
    }

    private static void tied(GameTestHelper helper, ServerLevel level, BlockPos zone, String what) {
        Box box = box(zone, 3, 0, 0);
        Pig tied = named(level, box, "tied").orElse(null);
        Pig holder = named(level, box, "holder").orElse(null);
        Pig led = named(level, box, "led").orElse(null);
        helper.assertTrue(tied != null && holder != null && led != null, what + ": a pig is missing");
        helper.assertTrue(tied.getLeashHolder() instanceof LeashFenceKnotEntity knot && knot.getPos().equals(zone),
                what + ": not tied to the fence of the zone but to " + tied.getLeashHolder());
        helper.assertTrue(led.getLeashHolder() == holder, what + ": led by " + led.getLeashHolder());
    }

    /** Des chunks non chargés sont refusés, sauf à demander qu'on les charge. */
    @GameTest(template = "empty", batch = "structure_options", timeoutTicks = 1200)
    public static void jobsWaitForUnloadedChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureService structures = structures(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        // Loin de tout, et jamais au même endroit d'un lancement à l'autre.
        int shift = 16 * (2000 + (int) (System.nanoTime() % 4000));
        BlockPos far = new BlockPos((origin.getX() & ~15) + shift + 1, 200, (origin.getZ() & ~15) + 1);
        Id id = plan("far");
        structures.register(id, Blueprint.builder(2, 1, 1).block(0, 0, 0, "minecraft:stone")
                .block(1, 0, 0, "minecraft:stone").build());
        String refused = "nothing";
        try {
            structures.place(id).at(OVERWORLD, far).submit();
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        }
        helper.assertTrue(refused.equals("unreachable"), "unloaded chunks: " + refused);
        StructureJob<?> place = structures.place(id).at(OVERWORLD, far).loadChunks(true).submit();
        Id captured = plan("far_capture");
        StructureJob<?>[] capture = new StructureJob<?>[1];
        helper.startSequence()
                .thenWaitUntil(() -> {
                    Chunks.pace(level);
                    done(helper, place);
                })
                .thenExecute(() -> capture[0] = structures.capture(captured, OVERWORLD).box(box(far, 1, 0, 0))
                        .loadChunks(true).submit())
                .thenWaitUntil(() -> {
                    Chunks.pace(level);
                    done(helper, capture[0]);
                })
                .thenExecute(() -> {
                    Blueprint read = structures.read(captured).orElseThrow();
                    helper.assertTrue(read.stateAt(0, 0, 0).equals("minecraft:stone")
                            && read.stateAt(1, 0, 0).equals("minecraft:stone"), "captured " + read);
                    level.getChunkAt(far);
                    wipe(level, box(far, 1, 0, 0));
                    structures.delete(id);
                    structures.delete(captured);
                })
                .thenSucceed();
    }
}
