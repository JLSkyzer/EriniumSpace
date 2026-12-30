package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.server.permission.PermissionAPI;
import net.minecraftforge.server.permission.nodes.PermissionNode;

/** Les plafonds qu'un mod décide par propriétaire, et les permissions de Forge du moteur. */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class OwnerLimitGameTests {
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    /** Un joueur dont la règle d'essai ne laisse qu'un chunk tenu et aucune pose. */
    private static final UUID LIMITED = UUID.fromString("7a1e0f7c-51c4-4f55-9b8a-2b0d4f7a9c31");

    static void declare(RegisterSpaceEvent event) {
        event.ownerLimit(new Id(EriniumSpace.ID, "test_owner_limit"), (server, kind, owner) -> {
            if (owner.equals(Owner.team("gt_one_each"))
                    && (kind.equals(OwnerLimit.VESSELS) || kind.equals(OwnerLimit.ZONES))) {
                return OptionalInt.of(1);
            }
            if (kind.equals(OwnerLimit.REGIONS)) {
                if (owner.equals(Owner.team("gt_no_region"))) {
                    return OptionalInt.of(0);
                }
                if (owner.equals(Owner.team("gt_any_region"))) {
                    return OptionalInt.of(-1);
                }
            }
            if (owner.equals(Owner.player(LIMITED))) {
                if (kind.equals(OwnerLimit.CHUNKS)) {
                    return OptionalInt.of(1);
                }
                if (kind.equals(OwnerLimit.STRUCTURE_JOBS)) {
                    return OptionalInt.of(0);
                }
            }
            return OptionalInt.empty();
        });
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    private static boolean overLimit(Runnable action) {
        try {
            action.run();
            return false;
        } catch (SpaceRefusedException refused) {
            return refused.reason().equals(SpaceRefusedException.LIMIT_REACHED);
        }
    }

    /** Véhicules et zones : la règle d'un mod l'emporte sur un réglage sans limite. */
    @GameTest(template = "empty", batch = "ownerLimits", timeoutTicks = 100)
    public static void vesselsAndZonesFollowTheRule(GameTestHelper helper) {
        SpaceService space = space(helper);
        Owner owner = Owner.team("gt_one_each");
        Id home = Id.parse("eriniumspace:home");
        UUID vessel = space.vessels().request(TestDeclarations.SHIP).owner(owner).at(Destination.orbit(home)).create()
                .id();
        boolean secondVessel = overLimit(() -> space.vessels().remove(space.vessels().request(TestDeclarations.SHIP)
                .owner(owner).at(Destination.orbit(home)).create().id()));
        UUID other = space.vessels().request(TestDeclarations.SHIP).owner(Owner.team("gt_free"))
                .at(Destination.orbit(home)).create().id();
        boolean transfer = overLimit(() -> space.vessels().transfer(other, owner));
        space.vessels().remove(vessel);
        space.vessels().remove(other);
        var zone = space.zones().create(owner, ZoneGameTests.COUNTING, ZoneGameTests.inSpace(7.5e7, 0, 0),
                ZoneShapes.sphere(1), new CompoundTag());
        boolean secondZone = overLimit(() -> space.zones().remove(space.zones().create(owner, ZoneGameTests.COUNTING,
                ZoneGameTests.inSpace(7.5e7, 50, 0), ZoneShapes.sphere(1), new CompoundTag()).id()));
        space.zones().remove(zone.id());
        helper.assertTrue(secondVessel && transfer && secondZone, "over the rule: vessel " + secondVessel
                + ", transfer " + transfer + ", zone " + secondZone);
        helper.succeed();
    }

    /** Régions : zéro interdit tout, un nombre négatif passe par-dessus le réglage du serveur. */
    @GameTest(template = "empty", batch = "ownerLimitSettings", timeoutTicks = 100)
    public static void aRuleMayForbidOrLiftARegionLimit(GameTestHelper helper) {
        SpaceService space = space(helper);
        BlockPos at = helper.absolutePos(new BlockPos(0, 1, 0));
        Settings.hold(SpaceConfig.REGIONS_PER_OWNER, 1);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(() -> {
                    List<UUID> made = new ArrayList<>();
                    boolean none = overLimit(() -> made.add(region(space, at, 0, Owner.team("gt_no_region"))));
                    made.add(region(space, at, 1, Owner.team("gt_any_region")));
                    boolean lifted = !overLimit(() -> made.add(region(space, at, 2, Owner.team("gt_any_region"))));
                    made.add(region(space, at, 3, Owner.team("gt_usual")));
                    boolean usual = overLimit(() -> made.add(region(space, at, 4, Owner.team("gt_usual"))));
                    made.forEach(space.regions()::remove);
                    Settings.release(SpaceConfig.REGIONS_PER_OWNER);
                    helper.assertTrue(none && lifted && usual, "forbidden " + none + ", lifted " + lifted
                            + ", setting still applies " + usual);
                })
                .thenSucceed();
    }

    private static UUID region(SpaceService space, BlockPos at, int up, Owner owner) {
        return space.regions().request(RegionGameTests.PLAIN)
                .at(OVERWORLD, List.of(new Box(at.getX(), at.getY() + up, at.getZ(), at.getX(), at.getY() + up,
                        at.getZ())))
                .owner(owner).create().id();
    }

    /** Chunks tenus et poses de constructions : la règle y est aussi. */
    @GameTest(template = "empty", batch = "ownerLimits", timeoutTicks = 200)
    public static void chunkHoldsAndStructureJobsFollowTheRule(GameTestHelper helper) {
        SpaceService space = space(helper);
        BlockPos from = helper.absolutePos(new BlockPos(0, 1, 0));
        int chunkX = from.getX() >> 4;
        int chunkZ = from.getZ() >> 4;
        boolean tooWide = overLimit(() -> space.chunks().request(OVERWORLD)
                .chunks(chunkX, chunkZ, chunkX + 1, chunkZ).owner(LIMITED).hold());
        space.chunks().request(OVERWORLD).chunks(chunkX, chunkZ, chunkX, chunkZ).owner(LIMITED).hold();
        boolean second = overLimit(() -> space.chunks().request(OVERWORLD)
                .chunks(chunkX + 1, chunkZ, chunkX + 1, chunkZ).owner(LIMITED).hold());
        space.chunks().releaseAll(LIMITED);
        Id plan = new Id("test", "limits/" + UUID.randomUUID().toString().substring(0, 8));
        var capture = space.structures().capture(plan, OVERWORLD).box(new Box(from.getX(), from.getY(), from.getZ(),
                from.getX() + 1, from.getY(), from.getZ() + 1)).withEntities(false).submit();
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(capture.result().isDone(), "capture still running"))
                .thenExecute(() -> {
                    ServerPlayer player = TestPlayers.connected(helper, LIMITED);
                    boolean job = overLimit(() -> space.structures().place(plan).at(OVERWORLD, from.above(3))
                            .actor(player).submit().cancel());
                    helper.getLevel().getServer().getPlayerList().remove(player);
                    space.structures().delete(plan);
                    helper.assertTrue(tooWide && second && job, "over the rule: two chunks " + tooWide
                            + ", a second hold " + second + ", a placement " + job);
                })
                .thenSucceed();
    }

    /** Les nœuds de Forge existent, et personne n'en a sans gestionnaire de permissions. */
    @GameTest(template = "empty", batch = "ownerLimits", timeoutTicks = 100)
    public static void forgePermissionNodesAreDeclared(GameTestHelper helper) {
        List<String> nodes = PermissionAPI.getRegisteredNodes().stream().map(PermissionNode::getNodeName).toList();
        ServerPlayer player = TestPlayers.connected(helper);
        boolean operator = space(helper).ownership().isOperator(player);
        helper.getLevel().getServer().getPlayerList().remove(player);
        helper.assertTrue(nodes.containsAll(List.of("eriniumspace.admin", "eriniumspace.command.zone",
                        "eriniumspace.command.structure", "eriniumspace.limit.vessels",
                        "eriniumspace.limit.structure_jobs")),
                "missing permission nodes: " + nodes);
        helper.assertTrue(!operator, "a player is an operator although nobody granted anything");
        helper.succeed();
    }
}
