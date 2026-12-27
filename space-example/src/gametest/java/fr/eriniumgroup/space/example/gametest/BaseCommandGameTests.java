package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** Les commandes {@code /space base} de l'exemple : chaque opérateur n'annule que ses propres travaux. */
@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class BaseCommandGameTests {
    private BaseCommandGameTests() {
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

    private static void run(GameTestHelper helper, ServerPlayer who, String command) {
        MinecraftServer server = helper.getLevel().getServer();
        CommandSourceStack source = server.createCommandSourceStack().withEntity(who).withLevel(helper.getLevel())
                .withPermission(2);
        server.getCommands().performPrefixedCommand(source, command);
    }

    private static StructureJob<?> started(SpaceService space, Set<UUID> before) {
        List<StructureJob<?>> fresh = new java.util.ArrayList<>();
        for (StructureJob<?> job : space.structures().jobs()) {
            if (!before.contains(job.id())) {
                fresh.add(job);
            }
        }
        check(fresh.size() == 1, "the command started " + fresh.size() + " jobs");
        return fresh.get(0);
    }

    /**
     * Deux opérateurs lancent chacun une pose lente ; l'un annule les siennes : celle de l'autre continue. (Une liste commune à
     * tous les opérateurs annulait les travaux de tout le monde.)
     */
    @GameTest(template = "empty", batch = "baseCommands", timeoutTicks = 900)
    public static void baseCancelOnlyCancelsTheJobsOfWhoAsked(GameTestHelper helper) {
        SpaceService space = Trips.space(helper);
        ServerPlayer one = TestPlayers.connected(helper);
        ServerPlayer two = TestPlayers.connected(helper);
        BlockPos origin = helper.absolutePos(BlockPos.ZERO);
        // Dans le ciel du chunk de l'essai : rien d'autre n'y est posé.
        BlockPos atOne = new BlockPos((origin.getX() & ~15) + 1, 290, (origin.getZ() & ~15) + 1);
        BlockPos atTwo = atOne.offset(8, 0, 0);
        String nameOne = "a" + UUID.randomUUID().toString().substring(0, 8);
        String nameTwo = "b" + UUID.randomUUID().toString().substring(0, 8);
        Id planOne = Ids.id("base/" + nameOne);
        Id planTwo = Ids.id("base/" + nameTwo);
        Blueprint tiny = Blueprint.builder(2, 2, 2).block(0, 0, 0, "minecraft:stone").build();
        StructureJob<?>[] jobs = new StructureJob<?>[2];
        String[] problem = new String[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    space.structures().register(planOne, tiny);
                    space.structures().register(planTwo, tiny);
                    Set<UUID> before = new HashSet<>();
                    space.structures().jobs().forEach(job -> before.add(job.id()));
                    run(helper, one, "space base place " + nameOne + " " + atOne.getX() + " " + atOne.getY() + " "
                            + atOne.getZ() + " 1");
                    jobs[0] = started(space, before);
                    before.add(jobs[0].id());
                    run(helper, two, "space base place " + nameTwo + " " + atTwo.getX() + " " + atTwo.getY() + " "
                            + atTwo.getZ() + " 1");
                    jobs[1] = started(space, before);
                    run(helper, one, "space base cancel");
                }))
                .thenWaitUntil(guard(() -> check(jobs[0].state() == StructureJob.State.CANCELLED,
                        "the job of the one who cancelled is " + jobs[0].state())))
                .thenExecute(guard(() -> {
                    try {
                        check(jobs[1].state() == StructureJob.State.QUEUED || jobs[1].state() == StructureJob.State.RUNNING,
                                "the job of the other operator is " + jobs[1].state() + ": it was cancelled by someone else");
                    } catch (GameTestAssertException e) {
                        problem[0] = e.getMessage();
                    }
                    run(helper, two, "space base cancel");
                }))
                .thenWaitUntil(guard(() -> check(jobs[1].state() == StructureJob.State.CANCELLED,
                        "the job of the second operator is " + jobs[1].state() + " after he cancelled it")))
                .thenExecute(guard(() -> {
                    space.structures().delete(planOne);
                    space.structures().delete(planTwo);
                    helper.getLevel().getServer().getPlayerList().remove(one);
                    helper.getLevel().getServer().getPlayerList().remove(two);
                    check(problem[0] == null, problem[0]);
                }))
                .thenSucceed();
    }
}
