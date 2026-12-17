package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.server.SpaceEventTypes;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.asteroids.AsteroidField;
import fr.eriniumgroup.space.core.events.BuiltinEvents;
import fr.eriniumgroup.space.core.events.SpaceEvent;
import fr.eriniumgroup.space.core.sites.SiteKeys;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceDimension;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.Stations;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ExplorationGameTests {

    private static void fly(GameTestHelper helper, ServerPlayer player, Destination to) {
        SpaceServer space = SpaceServer.get();
        space.shuttles().travel(player, to);
        Vessel vessel = space.simulation().vessels().ownedBy(player.getUUID()).orElseThrow();
        helper.assertTrue(vessel.travelling(), "the shuttle did not leave for " + to);
        UniverseClock clock = space.simulation().clock();
        clock.advance((vessel.voyage().arrival() - clock.time()) / clock.rate() + 1);
        space.simulation().vessels().arrive(clock.time());
    }

    private static boolean breaks(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return !MinecraftForge.EVENT_BUS
                .post(new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player));
    }

    /** Un astéroïde devient un lieu quand on y sort, et permanent quand on y mine ; une épave a son butin. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "exploration")
    public static void asteroidsAndWrecksCanBeVisited(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        helper.assertTrue(Definitions.fields().size() == 1 && Definitions.zones().size() == 1,
                "the example field and zone are not loaded: " + Definitions.problems());
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, SpaceContent.LAUNCH_PAD.get().defaultBlockState());
        space.shuttles().padUsed(player, helper.getLevel(), home);

        // Le monde d'essai peut survivre d'une passe à l'autre : on prend un astéroïde encore jamais visité.
        AsteroidField belt = Definitions.fields().get(0);
        String rock = IntStream.range(0, belt.count()).mapToObj(belt::key)
                .filter(key -> space.simulation().sites().get(key).isEmpty()).findFirst().orElseThrow();
        Destination asteroid = new Destination.Site(rock);
        helper.assertTrue(space.shuttles().map(player,
                space.shuttles().boarded(player).orElseThrow()).stream()
                .anyMatch(e -> e.target() instanceof Destination.Site), "the map offers no asteroid");
        fly(helper, player, asteroid);
        space.shuttles().airlockUsed(player);
        ServerLevel level = (ServerLevel) player.level();
        helper.assertTrue(level.dimension() == SpaceDimension.KEY, "not in space");
        BlockPos pad = player.blockPosition().west();
        helper.assertTrue(level.getBlockState(pad).is(SpaceContent.LAUNCH_PAD.get()), "not next to the pad");
        helper.assertTrue(!level.getBlockState(pad.below(5)).isAir(), "no rock under the pad");
        helper.assertTrue(!space.simulation().sites().get(rock).orElseThrow().permanent(), "already permanent");
        helper.assertTrue(!breaks(player, level, pad) && !breaks(player, level, pad.below()),
                "the pad or its support can be broken");
        helper.assertTrue(breaks(player, level, pad.below(5)), "the asteroid cannot be mined");
        helper.assertTrue(space.simulation().sites().get(rock).orElseThrow().permanent(), "mining did not keep it");

        level.setBlockAndUpdate(pad.below(5), Blocks.AIR.defaultBlockState());
        space.shuttles().padUsed(player, level, pad);
        helper.assertTrue(space.shuttles().boarded(player).isPresent(), "could not board again from the asteroid");

        // Un pas de tir disparu revient seul : l'astéroïde n'est pas rebâti, ce qu'on a miné reste miné.
        level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
        space.shuttles().airlockUsed(player);
        helper.assertTrue(level.getBlockState(pad).is(SpaceContent.LAUNCH_PAD.get()), "the pad did not come back");
        helper.assertTrue(level.getBlockState(pad.below(5)).isAir(), "the asteroid was built a second time");
        space.shuttles().padUsed(player, level, pad);

        SpaceEvent wreck = space.exploration().start(SpaceEventTypes.all().stream()
                .filter(type -> type.id().equals(BuiltinEvents.WRECK)).findFirst().orElseThrow());
        fly(helper, player, new Destination.Site(SiteKeys.wreck(wreck.id())));
        space.shuttles().airlockUsed(player);
        BlockPos chest = player.blockPosition().west().offset(0, 0, -5);
        helper.assertTrue(level.getBlockEntity(chest) instanceof ChestBlockEntity, "no chest in the wreck");
        ChestBlockEntity loot = (ChestBlockEntity) level.getBlockEntity(chest);
        loot.unpackLootTable(player);
        helper.assertTrue(!loot.isEmpty(), "the wreck chest is empty");

        for (var type : List.of(BuiltinEvents.COMET, BuiltinEvents.SOLAR_STORM)) {
            space.exploration().start(SpaceEventTypes.all().stream().filter(t -> t.id().equals(type)).findFirst()
                    .orElseThrow());
        }
        // Des occurrences naturelles peuvent s'ajouter : on vérifie que les deux demandées courent bien.
        List<SpaceEvent> active = space.simulation().events().active(space.simulation().clock().time());
        for (var type : List.of(BuiltinEvents.COMET, BuiltinEvents.SOLAR_STORM)) {
            helper.assertTrue(active.stream().anyMatch(e -> e.type().equals(type)), type + " did not start");
        }
        // Sur le pont d'observation : un visiteur n'actionne rien, et le pas de tir ramène chez soi.
        space.observe(player, Definitions.universe().body(Id.parse("eriniumspace:home")).orElseThrow());
        BlockPos deck = Stations.dock(0);
        BlockPos tnt = deck.offset(-2, 1, 0);
        level.setBlockAndUpdate(tnt, Blocks.TNT.defaultBlockState());
        PlayerInteractEvent.RightClickBlock click = new PlayerInteractEvent.RightClickBlock(player,
                InteractionHand.MAIN_HAND, tnt, new BlockHitResult(Vec3.atCenterOf(tnt), Direction.UP, tnt, false));
        MinecraftForge.EVENT_BUS.post(click);
        helper.assertTrue(click.getUseBlock() == Event.Result.DENY, "a visitor could prime TNT");
        level.setBlockAndUpdate(tnt, Blocks.AIR.defaultBlockState());
        space.shuttles().padUsed(player, level, deck.offset(2, 1, 0));
        helper.assertTrue(player.level().dimension() == Level.OVERWORLD, "stuck on the observation deck");

        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }
}
