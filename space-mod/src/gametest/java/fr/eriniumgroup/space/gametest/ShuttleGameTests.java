package fr.eriniumgroup.space.gametest;

import com.mojang.authlib.GameProfile;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.content.SpaceContent;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.stations.Station;
import fr.eriniumgroup.space.core.time.UniverseClock;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.Vessel;
import fr.eriniumgroup.space.server.Definitions;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.Stations;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ShuttleGameTests {

    /** Un joueur avec un vrai canal réseau, ce que le joueur simulé du jeu n'a pas. */
    private static ServerPlayer connectedPlayer(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = new ServerPlayer(server, helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "traveller"));
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, player);
        return player;
    }

    private static void arrive(GameTestHelper helper, ServerPlayer player, String where) {
        SpaceServer space = SpaceServer.get();
        Vessel vessel = space.simulation().vessels().ownedBy(player.getUUID()).orElseThrow();
        helper.assertTrue(vessel.travelling(), "the shuttle did not leave for " + where);
        UniverseClock clock = space.simulation().clock();
        clock.advance((vessel.voyage().arrival() - clock.time()) / clock.rate() + 1);
        helper.assertTrue(space.simulation().vessels().arrive(clock.time()).size() == 1, "no arrival at " + where);
    }

    private static void standsIn(GameTestHelper helper, ServerPlayer player, String dimension) {
        helper.assertTrue(player.level().dimension().location().toString().equals(dimension),
                "expected to be in " + dimension + ", is in " + player.level().dimension().location());
    }

    /** Du pas de tir de l'Overworld à la lune, à une station fondée là-bas, puis retour au même pas de tir. */
    @GameTest(template = "empty", timeoutTicks = 600, batch = "shuttle")
    public static void aWholeJourneyByShuttle(GameTestHelper helper) {
        SpaceServer space = SpaceServer.get();
        ServerPlayer player = connectedPlayer(helper);
        BlockPos home = helper.absolutePos(new BlockPos(1, 1, 1));
        helper.getLevel().setBlockAndUpdate(home, SpaceContent.LAUNCH_PAD.get().defaultBlockState());

        space.shuttles().padUsed(player, helper.getLevel(), home);
        standsIn(helper, player, "eriniumspace:space");
        Vessel vessel = space.shuttles().boarded(player).orElseThrow();
        helper.assertTrue(player.level().getBlockState(player.blockPosition().offset(0, 0, -2))
                .is(SpaceContent.NAV_CONSOLE.get()), "there is no console in the cabin");

        Destination moon = new Destination.Orbit(Id.parse("eriniumspace:moon"));
        helper.assertTrue(space.shuttles().map(player, vessel).stream()
                .anyMatch(e -> e.target().equals(moon) && e.seconds() > 0), "the map does not offer the moon");
        space.shuttles().travel(player, moon);
        space.shuttles().airlockUsed(player);
        standsIn(helper, player, "eriniumspace:space");
        arrive(helper, player, "the moon");
        space.shuttles().airlockUsed(player);
        standsIn(helper, player, "eriniumspace:moon");

        BlockPos moonPad = space.shuttles().landingPad((ServerLevel) player.level(),
                Definitions.universe().body(Id.parse("eriniumspace:moon")).orElseThrow().surface());
        space.shuttles().padUsed(player, (ServerLevel) player.level(), moonPad);
        standsIn(helper, player, "eriniumspace:space");

        Station station = space.shuttles().foundStation(player, "journey " + player.getUUID().toString()
                .substring(0, 8));
        helper.assertTrue(station.anchor().body().toString().equals("eriniumspace:moon"), "wrong body");
        space.shuttles().airlockUsed(player);
        BlockPos dock = Stations.dock(station.parcel());
        helper.assertTrue(player.blockPosition().closerThan(dock, 3), "the airlock did not lead to the dock");
        space.shuttles().padUsed(player, (ServerLevel) player.level(), dock.offset(2, 1, 0));
        helper.assertTrue(space.shuttles().boarded(player).isPresent(), "could not board again at the station");

        space.shuttles().travel(player, new Destination.Orbit(Id.parse("eriniumspace:home")));
        arrive(helper, player, "home");
        space.shuttles().airlockUsed(player);
        standsIn(helper, player, "minecraft:overworld");
        helper.assertTrue(player.blockPosition().closerThan(home, 3), "not back at the departure pad");

        space.stations().delete(station);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.succeed();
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
        }
        helper.succeed();
    }
}
