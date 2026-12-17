package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.legacy.bodies.Body;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.legacy.vessels.Destination;
import fr.eriniumgroup.space.core.legacy.vessels.Vessel;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.Stations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ShuttleGameTests {

    private static void arrive(GameTestHelper helper, ServerPlayer player, String where) {
        SpaceServer space = SpaceServer.get();
        Vessel vessel = space.shuttles().ownedBy(player.getUUID()).orElseThrow();
        helper.assertTrue(vessel.travelling(), "the shuttle did not leave for " + where);
        UniverseClock clock = space.simulation().clock();
        clock.advance((vessel.voyage().arrival() - clock.time()) / clock.rate() + 1);
        space.finishTrips();
        helper.assertTrue(!space.shuttles().ownedBy(player.getUUID()).orElseThrow().travelling(),
                "no arrival at " + where);
    }

    private static void standsIn(GameTestHelper helper, ServerPlayer player, String dimension) {
        helper.assertTrue(player.level().dimension().location().toString().equals(dimension),
                "expected to be in " + dimension + ", is in " + player.level().dimension().location());
    }

    /** Du pas de tir de l'Overworld à la lune, à une station fondée là-bas, puis retour au même pas de tir. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "shuttle")
    public static void aWholeJourneyByShuttle(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        ServerPlayer player = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, SpaceContent.LAUNCH_PAD.get().defaultBlockState());

        // Seul qui se tient sur le pas de tir part avec le propriétaire.
        ServerPlayer rider = TestPlayers.connected(helper);
        rider.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
        ServerPlayer bystander = TestPlayers.connected(helper);
        bystander.teleportTo(helper.getLevel(), home.getX() + 1.5, home.getY(), home.getZ() + 0.5, 0, 0);

        space.shuttles().padUsed(player, helper.getLevel(), home, false);
        standsIn(helper, player, "eriniumspace:space");
        standsIn(helper, rider, "eriniumspace:space");
        standsIn(helper, bystander, "minecraft:overworld");
        helper.getLevel().getServer().getPlayerList().remove(bystander);
        Vessel vessel = space.shuttles().boarded(player).orElseThrow();
        helper.assertTrue(player.level().getBlockState(player.blockPosition().offset(0, 0, -2))
                .is(SpaceContent.NAV_CONSOLE.get()), "there is no console in the cabin");

        Destination moon = new Destination.Orbit(Id.parse("eriniumspace:moon"));
        helper.assertTrue(space.shuttles().map(player, vessel).stream()
                .anyMatch(e -> e.target().equals(moon) && e.seconds() > 0), "the map does not offer the moon");
        space.shuttles().travel(player, moon);
        space.shuttles().airlockUsed(player, false);
        standsIn(helper, player, "eriniumspace:space");
        arrive(helper, player, "the moon");
        space.shuttles().airlockUsed(player, false);
        standsIn(helper, player, "eriniumspace:moon");

        BlockPos moonPad = space.shuttles().landingPad((ServerLevel) player.level(),
                Definitions.universe().body(Id.parse("eriniumspace:moon")).orElseThrow().surface());
        space.shuttles().padUsed(player, (ServerLevel) player.level(), moonPad, false);
        standsIn(helper, player, "eriniumspace:space");

        Station station = space.shuttles().foundStation(player, "journey " + player.getUUID().toString()
                .substring(0, 8));
        helper.assertTrue(station.anchor().body().toString().equals("eriniumspace:moon"), "wrong body");
        // Le passager, resté à bord, n'a pas accès à cette station privée : le sas le renvoie chez lui.
        space.shuttles().airlockUsed(rider, false);
        standsIn(helper, rider, "minecraft:overworld");
        helper.getLevel().getServer().getPlayerList().remove(rider);
        space.shuttles().airlockUsed(player, false);
        BlockPos dock = Stations.dock(station.parcel());
        helper.assertTrue(player.blockPosition().closerThan(dock, 3), "the airlock did not lead to the dock");
        space.shuttles().padUsed(player, (ServerLevel) player.level(), dock.offset(2, 1, 0), false);
        helper.assertTrue(space.shuttles().boarded(player).isPresent(), "could not board again at the station");

        space.shuttles().travel(player, new Destination.Orbit(Id.parse("eriniumspace:home")));
        arrive(helper, player, "home");
        // La place habituelle est murée : on arrive à côté, pas dans la pierre.
        helper.getLevel().setBlockAndUpdate(home.east(), Blocks.STONE.defaultBlockState());
        space.shuttles().airlockUsed(player, false);
        standsIn(helper, player, "minecraft:overworld");
        helper.assertTrue(player.blockPosition().closerThan(home, 3), "not back at the departure pad");
        helper.assertTrue(helper.getLevel().noCollision(player), "arrived inside a block");
        helper.getLevel().setBlockAndUpdate(home.east(), Blocks.AIR.defaultBlockState());

        space.stations().delete(station);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
    }

    /** Le passage masqué : parti plus tard, une seule fois, et annulé si le joueur n'est plus à bord. */
    @GameTest(template = "empty", timeoutTicks = 20000, batch = "transit")
    public static void atmosphereEntryRevalidatesBeforeMoving(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        ServerPlayer lander = TestPlayers.connected(helper);
        ServerPlayer deserter = TestPlayers.connected(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, SpaceContent.LAUNCH_PAD.get().defaultBlockState());
        Destination moon = new Destination.Orbit(Id.parse("eriniumspace:moon"));
        for (ServerPlayer player : new ServerPlayer[] {lander, deserter}) {
            player.teleportTo(helper.getLevel(), home.getX() + 0.5, home.getY() + 0.5, home.getZ() + 0.5, 0, 0);
            space.shuttles().padUsed(player, helper.getLevel(), home, false);
            space.shuttles().travel(player, moon);
            arrive(helper, player, "the moon");
            space.shuttles().airlockUsed(player, true);
            standsIn(helper, player, "eriniumspace:space");
            helper.assertTrue(space.shuttles().inTransit(player.getUUID()), "no entry started");
        }
        space.shuttles().airlockUsed(lander, false);
        standsIn(helper, lander, "eriniumspace:space");
        deserter.teleportTo(helper.getLevel(), home.getX() + 2.5, home.getY(), home.getZ() + 0.5, 0, 0);
        helper.succeedWhen(() -> {
            standsIn(helper, lander, "eriniumspace:moon");
            standsIn(helper, deserter, "minecraft:overworld");
            helper.assertTrue(!space.shuttles().inTransit(lander.getUUID())
                    && !space.shuttles().inTransit(deserter.getUUID()), "an entry never ended");
            helper.getLevel().getServer().getPlayerList().remove(lander);
            helper.getLevel().getServer().getPlayerList().remove(deserter);
        });
    }

    /** Les deux astres d'exemple ont leur dimension, on s'y pose sur un sol et non dans le vide. */
    @GameTest(template = "empty", timeoutTicks = 600)
    public static void landingSitesAreBuiltOnSolidGround(GameTestHelper helper) {
        for (String name : new String[] {"moon", "cinder"}) {
            Body body = Definitions.universe().body(Id.parse("eriniumspace:" + name)).orElseThrow();
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.fromNamespaceAndPath("eriniumspace", name));
            ServerLevel level = helper.getLevel().getServer().getLevel(key);
            helper.assertTrue(level != null, "the dimension of " + name + " is missing");
            BlockPos pad = SpaceServer.get().shuttles().landingPad(level, body.surface());
            helper.assertTrue(level.getBlockState(pad).is(SpaceContent.LAUNCH_PAD.get()), "no pad on " + name);
            helper.assertTrue(pad.getY() > 30 && pad.getY() < 130, "the ground of " + name + " is at " + pad.getY());
            helper.assertTrue(!level.getBlockState(pad.below(8).east(9)).isAir(), name + " has no rock underfoot");
            helper.assertTrue(pad.equals(SpaceServer.get().shuttles().landingPad(level, body.surface())),
                    "a second landing built a second pad");
            Player passer = helper.makeMockSurvivalPlayer();
            BlockEvent.BreakEvent broke = new BlockEvent.BreakEvent(level, pad.below().east(2),
                    level.getBlockState(pad.below().east(2)), passer);
            MinecraftForge.EVENT_BUS.post(broke);
            helper.assertTrue(broke.isCanceled(), "the landing area of " + name + " can be dug");
            // Un pas de tir disparu revient sans rien effacer autour.
            level.setBlockAndUpdate(pad.north(), Blocks.GOLD_BLOCK.defaultBlockState());
            level.setBlockAndUpdate(pad, Blocks.AIR.defaultBlockState());
            helper.assertTrue(pad.equals(SpaceServer.get().shuttles().landingPad(level, body.surface())),
                    "the pad of " + name + " moved");
            helper.assertTrue(level.getBlockState(pad).is(SpaceContent.LAUNCH_PAD.get()), "the pad did not come back");
            helper.assertTrue(level.getBlockState(pad.north()).is(Blocks.GOLD_BLOCK), "a block was erased");
            level.setBlockAndUpdate(pad.north(), Blocks.AIR.defaultBlockState());
        }
        helper.succeed();
    }
}
