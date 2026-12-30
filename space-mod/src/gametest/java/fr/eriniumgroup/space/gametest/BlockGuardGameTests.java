package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.server.SpaceServer;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les changements de blocs faits directement par un mod (ici les essais eux-mêmes) : jugés dans les régions dont le type
 * le demande, selon ce qui était en train d'agir ; les changements de Minecraft seul ne le sont pas.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class BlockGuardGameTests {
    static final Id GUARDED = new Id(EriniumSpace.ID, "test_guarded_region");
    static final Id NATURAL = new Id(EriniumSpace.ID, "test_natural_region");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    static void declare(RegisterSpaceEvent event) {
        event.regionType(new RegionType() {
            @Override
            public Id id() {
                return NATURAL;
            }

            @Override
            public boolean guardsNaturalChanges() {
                return true;
            }
        });
        event.regionType(new RegionType() {
            @Override
            public Id id() {
                return GUARDED;
            }

            @Override
            public boolean guardsModChanges() {
                return true;
            }

            /** Une région « gt open use » laisse tout le monde s'en servir. */
            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                return region.name().fallback().equals("gt open use")
                        || RegionType.super.mayInteract(player, region, access);
            }
        });
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    /** Une région de cette sorte sur les blocs relatifs de {@code from} à {@code to}. */
    private static Region region(GameTestHelper helper, Id type, BlockPos from, BlockPos to, UUID owner, String name) {
        BlockPos a = helper.absolutePos(from);
        BlockPos b = helper.absolutePos(to);
        return space(helper).regions().request(type)
                .at(OVERWORLD, List.of(new Box(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()),
                        Math.min(a.getZ(), b.getZ()), Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()),
                        Math.max(a.getZ(), b.getZ()))))
                .owner(Owner.player(owner)).name(Label.literal(name)).create();
    }

    private static boolean put(ServerLevel level, BlockPos pos, Block block) {
        return level.setBlock(pos, block.defaultBlockState(), FLAGS);
    }

    /**
     * Un {@code setBlock} sans événement, comme celui d'un mod, est refusé dans la région qui surveille, à tous les étages
     * (monde, chunk, section) ; ailleurs, sous un type qui ne surveille pas, ou le réglage coupé, il passe.
     */
    @GameTest(template = "empty", batch = "guardSettings", timeoutTicks = 100)
    public static void aDirectChangeIsRefused(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos outside = helper.absolutePos(new BlockPos(1, 4, 1));
        List<String> seen = new ArrayList<>();
        Consumer<RegionProtectionEvent> listener = event -> {
            if (event.access().pos().equals(inside) && event.access().action().equals(RegionType.MOD_CHANGE)) {
                Access access = event.access();
                seen.add(access.mod().orElse("?") + " " + access.previous().map(BlockState::getBlock).orElse(null)
                        + " " + access.state().map(BlockState::getBlock).orElse(null) + " " + event.allowed());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        Region guarded = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), UUID.randomUUID(), "gt");
        boolean placed = put(level, inside, Blocks.STONE);
        LevelChunk chunk = level.getChunkAt(inside);
        boolean chunkRefused = chunk.setBlockState(inside, Blocks.STONE.defaultBlockState(), false) == null;
        int index = chunk.getSectionIndex(inside.getY());
        chunk.getSections()[index].setBlockState(inside.getX() & 15, inside.getY() & 15, inside.getZ() & 15,
                Blocks.STONE.defaultBlockState());
        // Et par la palette de la section, des trois façons qu'elle offre.
        var states = chunk.getSections()[index].getStates();
        states.set(inside.getX() & 15, inside.getY() & 15, inside.getZ() & 15, Blocks.STONE.defaultBlockState());
        states.getAndSet(inside.getX() & 15, inside.getY() & 15, inside.getZ() & 15, Blocks.STONE.defaultBlockState());
        states.getAndSetUnchecked(inside.getX() & 15, inside.getY() & 15, inside.getZ() & 15,
                Blocks.STONE.defaultBlockState());
        boolean stillAir = level.getBlockState(inside).isAir();
        boolean free = put(level, outside, Blocks.STONE);
        put(level, outside, Blocks.AIR);
        space(helper).regions().remove(guarded.id());
        Region plain = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2),
                UUID.randomUUID(), "gt");
        boolean unguarded = put(level, inside, Blocks.STONE);
        put(level, inside, Blocks.AIR);
        space(helper).regions().remove(plain.id());
        MinecraftForge.EVENT_BUS.unregister(listener);
        helper.startSequence()
                .thenExecute(() -> Settings.hold(SpaceConfig.GUARD_DIRECT_CHANGES, false))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings not taken yet"))
                .thenIdle(2)
                .thenExecute(() -> {
                    Region again = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2),
                            UUID.randomUUID(), "gt");
                    boolean off = put(level, inside, Blocks.STONE);
                    put(level, inside, Blocks.AIR);
                    space(helper).regions().remove(again.id());
                    Settings.release(SpaceConfig.GUARD_DIRECT_CHANGES);
                    helper.assertTrue(!placed && chunkRefused && stillAir, "a direct change went through: world "
                            + placed + ", chunk refused " + chunkRefused + ", block " + !stillAir);
                    helper.assertTrue(free && unguarded && off, "refused where it should pass: outside " + free
                            + ", type that does not watch " + unguarded + ", setting off " + off);
                    String expected = "gametest " + Blocks.AIR + " " + Blocks.STONE + " false";
                    helper.assertTrue(seen.size() == 6 && seen.stream().allMatch(expected::equals),
                            "the events said " + seen);
                })
                .thenSucceed();
    }

    /**
     * Une section remplacée ne passe par aucune méthode : à la fin du tick, ce qu'elle change dans la région qui surveille
     * est remis, ce qu'elle change dehors reste, et la section nouvelle est suivie.
     */
    @GameTest(template = "empty", batch = "guardSections", timeoutTicks = 100)
    public static void aReplacedSectionIsPutBack(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos outside = helper.absolutePos(new BlockPos(1, 4, 1));
        List<String> seen = new ArrayList<>();
        Consumer<RegionProtectionEvent> listener = event -> {
            if (event.access().pos().equals(inside) && event.access().action().equals(RegionType.MOD_CHANGE)) {
                seen.add(event.access().mod().orElse("?") + " " + event.allowed());
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        Region guarded = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), UUID.randomUUID(), "gt");
        LevelChunk chunk = level.getChunkAt(inside);
        int index = chunk.getSectionIndex(inside.getY());
        LevelChunkSection before = chunk.getSections()[index];
        // La copie d'un mod : la même section, ces deux blocs posés, mise à sa place.
        LevelChunkSection copy = new LevelChunkSection(before.getStates().copy(), before.getBiomes());
        copy.setBlockState(inside.getX() & 15, inside.getY() & 15, inside.getZ() & 15, Blocks.STONE.defaultBlockState());
        boolean same = chunk.getSectionIndex(outside.getY()) == index;
        if (same) {
            copy.setBlockState(outside.getX() & 15, outside.getY() & 15, outside.getZ() & 15,
                    Blocks.STONE.defaultBlockState());
        }
        chunk.getSections()[index] = copy;
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    long[] cost = SpaceServer.sectionSweepCost();
                    EriniumSpace.LOGGER.info("Section sweep: {} chunks in {} ns", cost[0], cost[1]);
                    helper.assertTrue(cost[0] > 0, "no chunk is watched");
                    boolean putBack = level.getBlockState(inside).isAir();
                    boolean kept = !same || level.getBlockState(outside).is(Blocks.STONE);
                    boolean followed = !put(level, inside, Blocks.STONE);
                    space(helper).regions().remove(guarded.id());
                    put(level, inside, Blocks.AIR);
                    put(level, outside, Blocks.AIR);
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    helper.assertTrue(putBack && kept && followed, "put back " + putBack + ", outside kept " + kept
                            + ", the new section followed " + followed);
                    helper.assertTrue(!seen.isEmpty() && seen.get(0).equals("unknown false"), "the events said " + seen);
                })
                .thenSucceed();
    }

    /** Au nom d'un joueur : ses droits ; le même bloc dans un autre état n'est qu'un usage. */
    @GameTest(template = "empty", batch = "guard", timeoutTicks = 100)
    public static void aChangeMadeForAPlayerFollowsTheirRights(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos button = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos beside = helper.absolutePos(new BlockPos(2, 2, 1));
        ServerPlayer owner = TestPlayers.connected(helper);
        ServerPlayer stranger = TestPlayers.connected(helper);
        put(level, button, Blocks.STONE_BUTTON);
        BlockState pressed = level.getBlockState(button).setValue(ButtonBlock.POWERED, true);
        Region region = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), owner.getUUID(),
                "gt open use");
        boolean[] done = new boolean[3];
        space(helper).regions().actingAs(stranger, () -> {
            done[0] = level.setBlock(button, pressed, FLAGS);
            done[1] = put(level, beside, Blocks.STONE);
        });
        space(helper).regions().actingAs(owner, () -> done[2] = put(level, beside, Blocks.STONE));
        space(helper).regions().remove(region.id());
        put(level, beside, Blocks.AIR);
        put(level, button, Blocks.AIR);
        helper.getLevel().getServer().getPlayerList().remove(owner);
        helper.getLevel().getServer().getPlayerList().remove(stranger);
        helper.assertTrue(done[0], "the stranger who may use the region cannot change a button's state");
        helper.assertTrue(!done[1], "the stranger placed a block");
        helper.assertTrue(done[2], "the owner could not place a block");
        helper.succeed();
    }

    /**
     * Pendant le tick d'un bloc de la région, ce qu'un mod change part de là et passe ; d'un bloc dehors, ou pendant celui
     * d'une entité, non. La croissance de la canne à sucre annonce un événement : l'écouteur joue le code d'un mod.
     */
    @GameTest(template = "empty", batch = "guard", timeoutTicks = 100)
    public static void theTickingBlockOrEntityIsBlamed(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos cane = helper.absolutePos(new BlockPos(0, 2, 0));
        BlockPos far = helper.absolutePos(new BlockPos(0, 2, 4));
        BlockPos target = helper.absolutePos(new BlockPos(2, 2, 0));
        put(level, cane, Blocks.SUGAR_CANE);
        put(level, far, Blocks.SUGAR_CANE);
        var pig = helper.spawn(EntityType.PIG, new BlockPos(1, 2, 2));
        pig.setNoAi(true);
        pig.setNoGravity(true);
        boolean[] fromInside = new boolean[1];
        boolean[] fromOutside = new boolean[1];
        List<Boolean> fromPig = new ArrayList<>();
        BlockPos pigTarget = helper.absolutePos(new BlockPos(2, 2, 2));
        boolean[] watching = new boolean[1];
        Consumer<BlockEvent.CropGrowEvent.Pre> grew = event -> {
            if (event.getPos().equals(cane)) {
                fromInside[0] = put(level, target, Blocks.STONE);
                put(level, target, Blocks.AIR);
            } else if (event.getPos().equals(far)) {
                fromOutside[0] = put(level, target, Blocks.STONE);
            }
        };
        Consumer<LivingEvent.LivingTickEvent> ticked = event -> {
            if (event.getEntity() == pig && watching[0] && fromPig.isEmpty()) {
                fromPig.add(put(level, pigTarget, Blocks.STONE));
            }
        };
        MinecraftForge.EVENT_BUS.addListener(grew);
        MinecraftForge.EVENT_BUS.addListener(ticked);
        Region region = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), UUID.randomUUID(), "gt");
        level.getBlockState(cane).randomTick(level, cane, level.random);
        level.getBlockState(far).randomTick(level, far, level.random);
        watching[0] = true;
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(!fromPig.isEmpty(), "the pig never ticked"))
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.unregister(grew);
                    MinecraftForge.EVENT_BUS.unregister(ticked);
                    space(helper).regions().remove(region.id());
                    pig.discard();
                    put(level, cane, Blocks.AIR);
                    put(level, far, Blocks.AIR);
                    put(level, pigTarget, Blocks.AIR);
                    helper.assertTrue(fromInside[0], "a block of the region was not allowed to change its neighbour");
                    helper.assertTrue(!fromOutside[0], "a block outside changed the region");
                    helper.assertTrue(!fromPig.get(0), "an entity changed the region");
                })
                .thenSucceed();
    }

    /** Ce que Minecraft fait seul (un bouton qui se relâche) n'est pas jugé. */
    @GameTest(template = "empty", batch = "guard", timeoutTicks = 100)
    public static void minecraftAloneIsNotJudged(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        put(level, at, Blocks.STONE_BUTTON);
        level.setBlock(at, level.getBlockState(at).setValue(ButtonBlock.POWERED, true), FLAGS);
        level.scheduleTick(at, Blocks.STONE_BUTTON, 5);
        Region region = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), UUID.randomUUID(), "gt");
        helper.runAfterDelay(30, () -> {
            boolean released = !level.getBlockState(at).getValue(ButtonBlock.POWERED);
            space(helper).regions().remove(region.id());
            put(level, at, Blocks.AIR);
            helper.assertTrue(released, "the button stayed pressed: a change by Minecraft alone was refused");
            helper.succeed();
        });
    }

    /** Une zone qu'un travail de construction tient refuse les changements directs, sans région ni type qui surveille. */
    @GameTest(template = "empty", batch = "guardLock", timeoutTicks = 200)
    public static void aLockedZoneRefusesADirectChange(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos from = helper.absolutePos(new BlockPos(0, 2, 0));
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        Id plan = new Id("test", "guard/" + UUID.randomUUID().toString().substring(0, 8));
        var structures = space(helper).structures();
        var job = structures.capture(plan, OVERWORLD).box(new Box(from.getX(), from.getY(), from.getZ(),
                from.getX() + 2, from.getY(), from.getZ() + 2)).withEntities(false).submit();
        boolean during = put(level, at, Blocks.STONE);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(job.result().isDone(), "capture still running"))
                .thenExecute(() -> {
                    boolean after = put(level, at, Blocks.STONE);
                    put(level, at, Blocks.AIR);
                    structures.delete(plan);
                    helper.assertTrue(!during, "a direct change went into a locked zone");
                    helper.assertTrue(after, "the zone still refuses after the job");
                })
                .thenSucceed();
    }

    /** Ce que coûte la surveillance à un {@code setBlock}, dit au journal (rien n'est exigé : la machine varie). */
    /**
     * Une colonne de bulles qui monte d'un bloc d'âme posé sous la région : Minecraft seul, au tick d'un bloc. Un type qui
     * ne le demande pas laisse faire ; un type qui le demande l'arrête.
     */
    @GameTest(template = "empty", batch = "guard", timeoutTicks = 200)
    public static void whatMinecraftGrowsFromOutsideIsStopped(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos kept = new BlockPos(0, 2, 0);
        BlockPos open = new BlockPos(2, 2, 2);
        for (BlockPos column : List.of(kept, open)) {
            for (int up = 0; up < 3; up++) {
                BlockPos at = column.above(up);
                for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    helper.setBlock(at.relative(side), Blocks.GLASS);
                }
                helper.setBlock(at, Blocks.WATER);
            }
        }
        Region natural = region(helper, NATURAL, kept.above(), kept.above(2), UUID.randomUUID(), "gt");
        Region plain = region(helper, RegionGameTests.PLAIN, open.above(), open.above(2), UUID.randomUUID(), "gt");
        helper.setBlock(kept.below(), Blocks.SOUL_SAND);
        helper.setBlock(open.below(), Blocks.SOUL_SAND);
        for (BlockPos column : List.of(kept, open)) {
            level.scheduleTick(helper.absolutePos(column.below()), Blocks.SOUL_SAND, 2);
        }
        helper.startSequence()
                .thenIdle(40)
                .thenExecute(() -> {
                    boolean outside = helper.getBlockState(kept).is(Blocks.BUBBLE_COLUMN);
                    boolean inside = helper.getBlockState(kept.above()).is(Blocks.BUBBLE_COLUMN);
                    boolean elsewhere = helper.getBlockState(open.above()).is(Blocks.BUBBLE_COLUMN);
                    space(helper).regions().remove(natural.id());
                    space(helper).regions().remove(plain.id());
                    helper.assertTrue(outside && elsewhere, "no bubbles where nothing stops them: " + outside + ", "
                            + elsewhere);
                    helper.assertTrue(!inside, "the column grew into the region");
                })
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "guardCost", timeoutTicks = 100)
    public static void theGuardCostIsSaid(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        ServerPlayer owner = TestPlayers.connected(helper);
        double unguarded = nanos(level, at);
        Region plain = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2),
                owner.getUUID(), "gt");
        double other = nanos(level, at);
        space(helper).regions().remove(plain.id());
        Region guarded = region(helper, GUARDED, new BlockPos(0, 1, 0), new BlockPos(2, 2, 2), owner.getUUID(), "gt");
        double[] watched = new double[1];
        space(helper).regions().actingAs(owner, () -> watched[0] = nanos(level, at));
        double[] palette = new double[1];
        space(helper).regions().actingAs(owner, () -> palette[0] = paletteNanos(level, at));
        space(helper).regions().remove(guarded.id());
        double unwatched = paletteNanos(level, at);
        put(level, at, Blocks.AIR);
        helper.getLevel().getServer().getPlayerList().remove(owner);
        EriniumSpace.LOGGER.info("guard cost per setBlock: {} ns outside any region, {} ns in a region that does not "
                        + "watch, {} ns judged in a watching region; per palette write: {} ns judged, {} ns not",
                Math.round(unguarded), Math.round(other), Math.round(watched[0]), Math.round(palette[0]),
                Math.round(unwatched));
        helper.succeed();
    }

    private static double paletteNanos(ServerLevel level, BlockPos at) {
        BlockState one = Blocks.STONE.defaultBlockState();
        BlockState two = Blocks.DIRT.defaultBlockState();
        LevelChunk chunk = level.getChunkAt(at);
        var states = chunk.getSections()[chunk.getSectionIndex(at.getY())].getStates();
        for (int i = 0; i < 2000; i++) {
            states.set(at.getX() & 15, at.getY() & 15, at.getZ() & 15, (i & 1) == 0 ? one : two);
        }
        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) {
            states.set(at.getX() & 15, at.getY() & 15, at.getZ() & 15, (i & 1) == 0 ? one : two);
        }
        return (System.nanoTime() - start) / 2000.0;
    }

    private static double nanos(ServerLevel level, BlockPos at) {
        BlockState one = Blocks.STONE.defaultBlockState();
        BlockState two = Blocks.DIRT.defaultBlockState();
        for (int i = 0; i < 2000; i++) {
            level.setBlock(at, (i & 1) == 0 ? one : two, FLAGS);
        }
        long start = System.nanoTime();
        for (int i = 0; i < 2000; i++) {
            level.setBlock(at, (i & 1) == 0 ? one : two, FLAGS);
        }
        return (System.nanoTime() - start) / 2000.0;
    }
}
