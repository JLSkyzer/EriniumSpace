package fr.eriniumgroup.space.example.gametest;

import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.example.EriniumSpaceExample;
import fr.eriniumgroup.space.example.common.Ids;
import fr.eriniumgroup.space.example.content.ExampleContent;
import fr.eriniumgroup.space.example.server.Places;
import fr.eriniumgroup.space.example.server.Shuttles;
import fr.eriniumgroup.space.example.server.Stations;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpaceExample.ID)
@PrefixGameTestTemplate(false)
public final class ShuttleGameTests {
    private static final String SPACE = "eriniumspace_example:space";
    private static final String MOON = "eriniumspace_example:moon";
    private static final String OVERWORLD = "minecraft:overworld";

    private static Destination orbit(String body) {
        return Destination.orbit(Ids.id(body));
    }

    /** Du pas de tir de l'Overworld à la lune, à une station fondée là-bas, puis retour au même pas de tir. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "shuttle")
    public static void aWholeJourneyByShuttle(GameTestHelper helper) {
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());

        // Seul qui se tient sur le pas de tir part avec le propriétaire.
        ServerPlayer rider = TestPlayers.connected(helper);
        rider.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
        ServerPlayer bystander = TestPlayers.connected(helper);
        bystander.teleportTo(helper.getLevel(), home.getX() + 1.5, home.getY(), home.getZ() + 0.5, 0, 0);

        Shuttles.padUsed(player, helper.getLevel(), home, false);
        Trips.standsIn(helper, player, SPACE);
        Trips.standsIn(helper, rider, SPACE);
        Trips.standsIn(helper, bystander, OVERWORLD);
        helper.getLevel().getServer().getPlayerList().remove(bystander);
        Vessel vessel = Shuttles.boarded(player).orElseThrow();
        helper.assertTrue(player.level().getBlockState(player.blockPosition().offset(0, 0, -2))
                .is(ExampleContent.NAV_CONSOLE.get()), "there is no console in the cabin");

        Destination moon = orbit("moon");
        helper.assertTrue(Places.chart(vessel).contains(moon), "the map does not offer the moon");
        helper.assertTrue(Trips.space(helper).vessels().estimate(vessel.id(), moon).orElse(0) > 0,
                "the trip to the moon has no duration");
        Trips.leave(helper, player, moon);
        Shuttles.airlockUsed(player, false);
        Trips.standsIn(helper, player, SPACE);

        Region[] station = new Region[1];
        helper.startSequence().thenWaitUntil(() -> Trips.arrived(helper, player)).thenExecute(() -> {
            Shuttles.airlockUsed(player, false);
            Trips.standsIn(helper, player, MOON);

            ServerLevel surface = (ServerLevel) player.level();
            Body body = Trips.space(helper).universe().body(Ids.id("moon")).orElseThrow();
            BlockPos moonPad = Shuttles.landingPad(surface, body.surfaces().get(0));
            Shuttles.padUsed(player, surface, moonPad, false);
            Trips.standsIn(helper, player, SPACE);

            station[0] = Shuttles.foundStation(player, "journey " + player.getUUID().toString().substring(0, 8));
            helper.assertTrue(station[0].anchor().orElseThrow().around().key().equals(MOON), "wrong body");
            // Le passager, resté à bord, n'a pas accès à cette station privée : le sas le renvoie chez lui.
            Shuttles.airlockUsed(rider, false);
            Trips.standsIn(helper, rider, OVERWORLD);
            helper.getLevel().getServer().getPlayerList().remove(rider);
            Shuttles.airlockUsed(player, false);
            BlockPos dock = Stations.dock(station[0]);
            helper.assertTrue(player.blockPosition().closerThan(dock, 3), "the airlock did not lead to the dock");
            Shuttles.padUsed(player, (ServerLevel) player.level(), dock.offset(2, 1, 0), false);
            helper.assertTrue(Shuttles.boarded(player).isPresent(), "could not board again at the station");

            Trips.leave(helper, player, orbit("home"));
        }).thenWaitUntil(() -> Trips.arrived(helper, player)).thenExecute(() -> {
            // La place habituelle est murée : on arrive à côté, pas dans la pierre.
            helper.getLevel().setBlockAndUpdate(home.east(), Blocks.STONE.defaultBlockState());
            Shuttles.airlockUsed(player, false);
            Trips.standsIn(helper, player, OVERWORLD);
            helper.assertTrue(player.blockPosition().closerThan(home, 3), "not back at the departure pad");
            helper.assertTrue(helper.getLevel().noCollision(player), "arrived inside a block");
            helper.getLevel().setBlockAndUpdate(home.east(), Blocks.AIR.defaultBlockState());

            Stations.delete(helper.getLevel().getServer(), station[0]);
            helper.getLevel().getServer().getPlayerList().remove(player);
        }).thenSucceed();
    }

    /** Le passage masqué : parti plus tard, une seule fois, et annulé si le joueur n'est plus à bord. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "transit")
    public static void atmosphereEntryRevalidatesBeforeMoving(GameTestHelper helper) {
        ServerPlayer lander = TestPlayers.connected(helper);
        ServerPlayer deserter = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, ExampleContent.LAUNCH_PAD.get().defaultBlockState());
        for (ServerPlayer player : new ServerPlayer[] {lander, deserter}) {
            player.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
            Shuttles.padUsed(player, helper.getLevel(), home, false);
            Trips.leave(helper, player, orbit("moon"));
        }
        helper.startSequence().thenWaitUntil(() -> {
            Trips.arrived(helper, lander);
            Trips.arrived(helper, deserter);
        }).thenExecute(() -> {
            for (ServerPlayer player : new ServerPlayer[] {lander, deserter}) {
                Shuttles.airlockUsed(player, true);
                Trips.standsIn(helper, player, SPACE);
                helper.assertTrue(Trips.space(helper).transits().pending(player.getUUID()), "no entry started");
            }
            Shuttles.airlockUsed(lander, false);
            Trips.standsIn(helper, lander, SPACE);
            deserter.teleportTo(helper.getLevel(), home.getX() + 2.5, home.getY(), home.getZ() + 0.5, 0, 0);
        }).thenWaitUntil(() -> {
            Trips.standsIn(helper, lander, MOON);
            Trips.standsIn(helper, deserter, OVERWORLD);
            helper.assertTrue(!Trips.space(helper).transits().pending(lander.getUUID())
                    && !Trips.space(helper).transits().pending(deserter.getUUID()), "an entry never ended");
        }).thenExecute(() -> {
            helper.getLevel().getServer().getPlayerList().remove(lander);
            helper.getLevel().getServer().getPlayerList().remove(deserter);
        }).thenSucceed();
    }

    /** Les deux astres d'exemple ont leur dimension, on s'y pose sur un sol et non dans le vide. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void landingSitesAreBuiltOnSolidGround(GameTestHelper helper) {
        for (String name : new String[] {"moon", "cinder"}) {
            Body body = Trips.space(helper).universe().body(Ids.id(name)).orElseThrow();
            ServerLevel level = helper.getLevel().getServer().getLevel(Ids.level(Ids.id(name)));
            helper.assertTrue(level != null, "the dimension of " + name + " is missing");
            BlockPos pad = Shuttles.landingPad(level, body.surfaces().get(0));
            helper.assertTrue(level.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get()), "no pad on " + name);
            helper.assertTrue(pad.getY() > 30 && pad.getY() < 130, "the ground of " + name + " is at " + pad.getY());
            helper.assertTrue(!level.getBlockState(pad.below(8).east(9)).isAir(), name + " has no rock underfoot");
            helper.assertTrue(pad.equals(Shuttles.landingPad(level, body.surfaces().get(0))),
                    "a second landing built a second pad");
            Player passer = helper.makeMockSurvivalPlayer();
            BlockEvent.BreakEvent broke = new BlockEvent.BreakEvent(level, pad.below().east(2),
                    level.getBlockState(pad.below().east(2)), passer);
            MinecraftForge.EVENT_BUS.post(broke);
            helper.assertTrue(broke.isCanceled(), "the landing area of " + name + " can be dug");
            // Un pas de tir disparu revient sans rien effacer autour.
            level.setBlockAndUpdate(pad.north(), Blocks.GOLD_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
            helper.assertTrue(pad.equals(Shuttles.landingPad(level, body.surfaces().get(0))),
                    "the pad of " + name + " moved");
            helper.assertTrue(level.getBlockState(pad).is(ExampleContent.LAUNCH_PAD.get()), "the pad did not come back");
            helper.assertTrue(level.getBlockState(pad.north()).is(Blocks.GOLD_BLOCK), "a block was erased");
            level.setBlockAndUpdate(pad.north(), Blocks.AIR.defaultBlockState());
        }
        helper.succeed();
    }
}
