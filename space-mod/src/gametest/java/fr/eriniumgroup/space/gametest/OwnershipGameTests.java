package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.ownership.OwnershipService;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/** La propriété par groupes, et ce que Rank y change quand il est là. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class OwnershipGameTests {
    private static final Id HOME = Id.parse("eriniumspace:home");
    private static final Id MOON = Id.parse("eriniumspace:moon");

    private static Vessel ship(SpaceService space, Owner owner) {
        return space.vessels().request(TestDeclarations.SHIP).owner(owner).at(Destination.orbit(HOME)).create();
    }

    @GameTest(template = "empty", batch = "ownership")
    public static void aTeamMemberCommandsAndAStrangerDoesNot(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = SpaceApi.require(server);
        OwnershipService ownership = space.ownership();
        VesselService vessels = space.vessels();
        ServerPlayer member = TestPlayers.connected(helper);
        ServerPlayer stranger = TestPlayers.connected(helper);
        Scoreboard scoreboard = server.getScoreboard();
        PlayerTeam team = scoreboard.addPlayerTeam("crew" + (helper.getLevel().getGameTime() % 100000));
        scoreboard.addPlayerToTeam(member.getScoreboardName(), team);
        Owner group = Owner.team(team.getName());

        Vessel ship = ship(space, group);
        helper.assertTrue(!ownership.isOperator(member), "a plain player is an operator");
        helper.assertTrue(ownership.may(group, member.getUUID(), Actions.PILOT), "the member has no right");
        helper.assertTrue(!ownership.may(group, stranger.getUUID(), Actions.PILOT), "a stranger has a right");
        helper.assertTrue(ownership.ownersOf(member.getUUID()).contains(group)
                && ownership.ownersOf(member.getUUID()).contains(Owner.player(member.getUUID())), "owners missing");
        helper.assertTrue(vessels.mayCommand(member, ship.id()) && !vessels.mayCommand(stranger, ship.id()),
                "wrong commanders");
        helper.assertTrue(vessels.mayBoard(member, ship.id(), CrewMember.PASSENGER)
                && !vessels.mayBoard(stranger, ship.id(), CrewMember.PASSENGER), "wrong boarders");

        // La cession change les droits.
        vessels.transfer(ship.id(), Owner.player(stranger.getUUID()));
        helper.assertTrue(!vessels.mayCommand(member, ship.id()) && vessels.mayCommand(stranger, ship.id()),
                "the transfer changed nothing");
        // Un fournisseur qui lève, ou absent, refuse.
        Owner broken = new Owner(TestDeclarations.BROKEN, "x");
        helper.assertTrue(!ownership.may(broken, member.getUUID(), Actions.PILOT), "a throwing rule allowed");
        helper.assertTrue(!ownership.may(new Owner(Id.parse("gone:guild"), "x"), member.getUUID(), Actions.PILOT),
                "an unknown provider allowed");
        helper.assertTrue(ownership.name(group).fallback() != null, "no name");

        vessels.remove(ship.id());
        scoreboard.removePlayerTeam(team);
        server.getPlayerList().remove(member);
        server.getPlayerList().remove(stranger);
        helper.succeed();
    }

    /** Avec Erinium Rank Renewed ({@code -PrankOn}) : une limite de rang à zéro refuse la création. */
    @GameTest(template = "empty", batch = "ownership_rank")
    public static void aRankLimitOfZeroRefusesAVehicle(GameTestHelper helper) {
        if (!ModList.get().isLoaded("erinium_rank_renewed")) {
            helper.succeed();
            return;
        }
        MinecraftServer server = helper.getLevel().getServer();
        SpaceService space = SpaceApi.require(server);
        ServerPlayer player = TestPlayers.connected(helper);
        Owner owner = Owner.player(player.getUUID());
        space.vessels().remove(ship(space, owner).id());
        // Un rang par défaut : le serveur d'essai n'a pas le registre des profils qu'il faut pour viser un joueur.
        command(helper, "rank create spacegt 5");
        try {
            command(helper, "rank set spacegt default true");
            command(helper, "rank perm set spacegt eriniumspace.vessel.max 0");
            String refusal = "";
            try {
                ship(space, owner);
            } catch (SpaceRefusedException e) {
                refusal = e.reason().path();
            }
            helper.assertTrue(refusal.equals("limit_reached"), "the rank limit was ignored: " + refusal);
            command(helper, "rank perm set spacegt eriniumspace.region.max 0");
            BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
            refusal = "";
            try {
                space.regions().request(RegionGameTests.PLAIN)
                        .at(new Id("minecraft", "overworld"),
                                List.of(new Box(at.getX(), at.getY(), at.getZ(), at.getX(), at.getY(), at.getZ())))
                        .owner(owner).create();
            } catch (SpaceRefusedException e) {
                refusal = e.reason().path();
            }
            helper.assertTrue(refusal.equals("limit_reached"), "the region limit of the rank was ignored: " + refusal);
            helper.assertTrue(!space.ownership().isOperator(player), "an operator without the permission");
            command(helper, "rank perm set spacegt eriniumspace.admin true");
            helper.assertTrue(space.ownership().isOperator(player), "eriniumspace.admin is ignored");
        } finally {
            command(helper, "rank delete spacegt");
            server.getPlayerList().remove(player);
        }
        helper.succeed();
    }

    private static void command(GameTestHelper helper, String command) {
        MinecraftServer server = helper.getLevel().getServer();
        int done = 0;
        try {
            // Par le répartiteur : une commande qui lève dit pourquoi.
            done = server.getCommands().getDispatcher().execute(command, server.createCommandSourceStack());
        } catch (Exception e) {
            EriniumSpace.LOGGER.error("Command {} failed", command, e);
        }
        helper.assertTrue(done > 0, "command failed: " + command);
    }
}
