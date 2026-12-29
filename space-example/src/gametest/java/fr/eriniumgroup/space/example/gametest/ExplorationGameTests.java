package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.spaceevents.SpaceEvent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.AsteroidField;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.common.Looks;
import fr.eriniumgroup.space.example.common.SiteKey;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.server.Deck;
import fr.eriniumgroup.space.example.server.Places;
import fr.eriniumgroup.space.example.server.Shuttles;
import fr.eriniumgroup.space.example.server.Sites;
import fr.eriniumgroup.space.example.server.Stations;
import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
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

@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class ExplorationGameTests {

    private static boolean breaks(ServerPlayer player, ServerLevel level, BlockPos pos) {
        return !MinecraftForge.EVENT_BUS
                .post(new BlockEvent.BreakEvent(level, pos, level.getBlockState(pos), player));
    }

    /**
     * Un lieu se bâtit par le service de constructions, sur plusieurs ticks : on y arrive quand il est fini. Charger les chunks
     * prend du temps réel et les ticks d'essai s'enchaînent sans pause : un tick d'attente qui échoue laisse 50 ms au serveur.
     */
    private static void arrivesOnASite(GameTestHelper helper, ServerPlayer player, String what) {
        boolean there = Trips.space(helper).regions().allAt((ServerLevel) player.level(), player.blockPosition()).stream()
                .anyMatch(region -> region.type().equals(Ids.SITE));
        if (!there) {
            Chunks.pace(helper.getLevel().getServer());
        }
        helper.assertTrue(there, what);
    }

    private static Region regionAt(GameTestHelper helper, ServerLevel level, BlockPos pos, Id type) {
        return Trips.space(helper).regions().allAt(level, pos).stream().filter(r -> r.type().equals(type))
                .findFirst().orElseThrow();
    }

    /** Un astéroïde devient un lieu quand on y sort, et permanent quand on y mine ; une épave a son butin. */
    @GameTest(template = "empty", timeoutTicks = 3000, batch = "exploration")
    public static void asteroidsAndWrecksCanBeVisited(GameTestHelper helper) {
        Body sun = Trips.space(helper).universe().body(Ids.id("sun")).orElseThrow();
        AsteroidField belt = AsteroidField.of(sun).orElse(null);
        helper.assertTrue(belt != null && Looks.RADIATION.read(
                Trips.space(helper).universe().body(Ids.id("cinder")).orElseThrow()).isPresent(),
                "the example field and zone are not loaded");
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        Shuttles.padUsed(player, helper.getLevel(), home, false);

        // Le monde d'essai peut survivre d'une passe à l'autre : on prend un astéroïde encore jamais visité.
        String name = IntStream.range(0, belt.count()).mapToObj(i -> SiteKey.asteroid(sun.id(), i))
                .filter(rock -> Trips.space(helper).regions().all().stream().noneMatch(r -> r.type().equals(Ids.SITE)
                        && r.data().getString("Place").startsWith(rock + "|")))
                .findFirst().orElseThrow();
        int index = SiteKey.index(name, sun.id()).orElseThrow();
        Destination asteroid = new Destination(Ids.PLACE,
                new SiteKey(name, sun.id(), belt.asteroid(sun.id(), index).orbit()).write());
        helper.assertTrue(Places.chart(Trips.shuttle(helper, player)).stream()
                .anyMatch(d -> d.type().equals(Ids.PLACE)), "the map offers no asteroid");
        Trips.leave(helper, player, asteroid);
        helper.startSequence().thenWaitUntil(() -> Trips.arrived(helper, player))
                .thenExecute(() -> Shuttles.airlockUsed(player, false))
                .thenWaitUntil(() -> arrivesOnASite(helper, player, "the asteroid is not built yet"))
                .thenExecute(() -> {
            ServerLevel level = (ServerLevel) player.level();
            helper.assertTrue(level.dimension() == Ids.SPACE_LEVEL, "not in space");
            BlockPos pad = player.blockPosition().west();
            helper.assertTrue(level.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get()), "not next to the pad");
            helper.assertTrue(!level.getBlockState(pad.below(5)).isAir(), "no rock under the pad");
            Region rock = regionAt(helper, level, pad, Ids.SITE);
            helper.assertTrue(!Sites.permanent(rock), "already permanent");
            helper.assertTrue(!breaks(player, level, pad) && !breaks(player, level, pad.below()),
                    "the pad or its support can be broken");
            helper.assertTrue(breaks(player, level, pad.below(5)), "the asteroid cannot be mined");
            helper.assertTrue(Sites.permanent(regionAt(helper, level, pad, Ids.SITE)), "mining did not keep it");

            level.setBlockAndUpdate(pad.below(5), Blocks.AIR.defaultBlockState());
            Shuttles.padUsed(player, level, pad, false);
            helper.assertTrue(Shuttles.boarded(player).isPresent(), "could not board again from the asteroid");

            // Un pas de tir disparu revient seul : l'astéroïde n'est pas rebâti, ce qu'on a miné reste miné.
            level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
            Shuttles.airlockUsed(player, false);
            helper.assertTrue(level.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get()), "the pad did not come back");
            helper.assertTrue(level.getBlockState(pad.below(5)).isAir(), "the asteroid was built a second time");
            Shuttles.padUsed(player, level, pad, false);

            SpaceEvent wreck = Trips.space(helper).events().start(Ids.WRECK);
            String key = SiteKey.wreck(wreck.id()) + "|";
            Trips.leave(helper, player, Places.chart(Trips.shuttle(helper, player)).stream()
                    .filter(d -> d.key().startsWith(key)).findFirst().orElseThrow());
        }).thenWaitUntil(() -> Trips.arrived(helper, player))
                .thenExecute(() -> Shuttles.airlockUsed(player, false))
                .thenWaitUntil(() -> arrivesOnASite(helper, player, "the wreck is not built yet"))
                .thenExecute(() -> {
            ServerLevel level = (ServerLevel) player.level();
            helper.assertTrue(level.getBlockState(player.blockPosition().west()).is(ExampleContent.LAUNCH_PAD.get()),
                    "not next to the wreck pad");
            BlockPos chest = player.blockPosition().west().offset(0, 0, -5);
            helper.assertTrue(level.getBlockEntity(chest) instanceof ChestBlockEntity, "no chest in the wreck");
            ChestBlockEntity loot = (ChestBlockEntity) level.getBlockEntity(chest);
            loot.unpackLootTable(player);
            helper.assertTrue(!loot.isEmpty(), "the wreck chest is empty");

            EventService events = Trips.space(helper).events();
            List<Id> asked = List.of(Ids.COMET, Ids.SOLAR_STORM);
            // Courts : un orage demandé agite le soleil jusqu'à son terme, les essais suivants le veulent calme.
            asked.forEach(type -> events.request(type).duration(5).start());
            // Des occurrences naturelles peuvent s'ajouter : on vérifie que les deux demandées courent bien.
            for (Id type : asked) {
                helper.assertTrue(events.active().stream().anyMatch(e -> e.type().equals(type)),
                        type + " did not start");
            }
            // Sur le pont d'observation : un visiteur n'actionne rien, et le pas de tir ramène chez soi.
            helper.assertTrue(Deck.observe(player, Trips.space(helper).universe().body(Ids.id("home")).orElseThrow()),
                    "no observation deck");
            BlockPos deck = Stations.dock(Trips.space(helper).regions().all().stream()
                    .filter(r -> r.type().equals(Ids.DECK)).findFirst().orElseThrow());
            BlockPos tnt = deck.offset(-2, 1, 0);
            level.setBlockAndUpdate(tnt, Blocks.TNT.defaultBlockState());
            PlayerInteractEvent.RightClickBlock click = new PlayerInteractEvent.RightClickBlock(player,
                    InteractionHand.MAIN_HAND, tnt,
                    new BlockHitResult(Vec3.atCenterOf(tnt), Direction.UP, tnt, false));
            MinecraftForge.EVENT_BUS.post(click);
            helper.assertTrue(click.getUseBlock() == Event.Result.DENY, "a visitor could prime TNT");
            level.setBlockAndUpdate(tnt, Blocks.AIR.defaultBlockState());
            Shuttles.padUsed(player, level, deck.offset(2, 1, 0), false);
            helper.assertTrue(player.level().dimension() == Level.OVERWORLD, "stuck on the observation deck");

            helper.getLevel().getServer().getPlayerList().remove(player);
        }).thenSucceed();
    }

    /** Parti depuis le pont, on ne garde pas la vue qu'il donnait. */
    @GameTest(template = "empty", batch = "exploration_deck")
    public static void leavingTheDeckGivesTheViewBack(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        helper.assertTrue(Deck.observe(player, Trips.space(helper).universe().body(Ids.id("home")).orElseThrow()),
                "no observation deck");
        UUID id = player.getUUID();
        helper.assertTrue(chosen(helper).containsKey(id), "the deck gives no view");
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(!chosen(helper).containsKey(id), "the view of the deck follows the player who left");
        helper.succeed();
    }

    /** Les points de vue fixés par les mods, lus dans le moteur : l'API n'a pas de quoi les demander. */
    private static Map<?, ?> chosen(GameTestHelper helper) {
        try {
            Object viewpoints = Trips.space(helper).viewpoints();
            Field field = viewpoints.getClass().getDeclaredField("chosen");
            field.setAccessible(true);
            return (Map<?, ?>) field.get(viewpoints);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Les commandes qui ajoutent à l'univers pendant la partie : une petite lune, une sonde. */
    @GameTest(template = "empty", batch = "exploration")
    public static void bodiesAndProbesCanBeAddedWhileRunning(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Id moonlet = Ids.id("moonlet_essai");
        int probes = Trips.space(helper).objects().all().size();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "space moonlet add Essai");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "space probe launch");
        helper.assertTrue(Trips.space(helper).universe().body(moonlet).isPresent(), "no moonlet");
        helper.assertTrue(Trips.space(helper).objects().all().size() == probes + 1, "no probe");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "space moonlet remove essai");
        helper.assertTrue(Trips.space(helper).universe().body(moonlet).isEmpty(), "the moonlet stayed");
        helper.succeed();
    }
}
