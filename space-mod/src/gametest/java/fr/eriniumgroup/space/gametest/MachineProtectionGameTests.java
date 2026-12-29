package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.ownership.Actions;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.MachineOwners;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.mixin.SpaceMixinPlugin;
import fr.eriniumgroup.space.server.RegionProtection;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.MinecartHopper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Lot 3, tâche 6 (L28, L59) : la protection des régions contre les machines d'autres mods (faux joueurs, trémies), l'ordre
 * avec les claims des autres mods, et la voie coopérative {@code RegionService.mayChange}. Chaque essai bâtit en hauteur,
 * sa région à lui, et la retire ; ceux qui changent l'abonnement de la protection ont leur lot.
 *
 * <p>Ce que le moteur ne retient pas (tuyaux, convoyeurs, {@code setBlock} direct d'un autre mod) n'a pas d'essai : c'est une
 * limite, dite dans {@code docs/MODDING.md}.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class MachineProtectionGameTests {
    /** Une région qui note chaque règle qu'on lui demande, pour voir laquelle a été posée. */
    static final Id WATCHED = new Id(EriniumSpace.ID, "test_watched_region");
    /** La même, dont le type accepte les machines. */
    static final Id OPEN = new Id(EriniumSpace.ID, "test_machine_friendly_region");
    /** Un groupe de joueurs : {@code Owner(GUILD, nom)}, membres dans {@link #GUILDS}. */
    static final Id GUILD = new Id(EriniumSpace.ID, "test_guild");
    private static final Id FAILING = new Id(EriniumSpace.ID, "test_machine_owner_failing");
    private static final Id RESOLVER = new Id(EriniumSpace.ID, "test_machine_owner");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final ResourceLocation SKY = new ResourceLocation(EriniumSpace.ID, "test_sky");

    /** Les règles demandées à chaque région d'essai : {@code modify:nom}, {@code interact:nom}, {@code affect:cause…}. */
    private static final Map<UUID, List<String>> ASKED = new ConcurrentHashMap<>();
    /** À qui est chaque machine, d'après le résolveur d'essai. */
    private static final Map<UUID, Owner> MACHINES = new ConcurrentHashMap<>();
    /** Les machines dont le premier résolveur lève. */
    private static final Set<UUID> BROKEN_MACHINES = Collections.newSetFromMap(new ConcurrentHashMap<>());
    /** Les membres de chaque groupe. */
    private static final Map<String, Set<UUID>> GUILDS = new ConcurrentHashMap<>();
    /** Combien de fois le résolveur d'essai a été interrogé pour chaque machine. */
    private static final Map<UUID, Integer> RESOLVED = new ConcurrentHashMap<>();

    private MachineProtectionGameTests() {
    }

    // Déclarations

    /** Appelé par {@code TestDeclarations}. */
    static void declare(RegisterSpaceEvent event) {
        event.regionType(watched(WATCHED, false));
        event.regionType(watched(OPEN, true));
        event.ownershipProvider(guild());
        event.machineOwner(failingResolver());
        event.machineOwner(resolver());
    }

    private static void log(Region region, String what) {
        ASKED.computeIfAbsent(region.id(), id -> Collections.synchronizedList(new ArrayList<>())).add(what);
    }

    private static List<String> asked(Region region) {
        return List.copyOf(ASKED.getOrDefault(region.id(), List.of()));
    }

    private static RegionType watched(Id id, boolean friendly) {
        return new RegionType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean mayModify(ServerPlayer player, Region region, Access access) {
                log(region, "modify:" + player.getGameProfile().getName());
                return RegionType.super.mayModify(player, region, access);
            }

            @Override
            public boolean mayInteract(ServerPlayer player, Region region, Access access) {
                log(region, "interact:" + player.getGameProfile().getName());
                return RegionType.super.mayInteract(player, region, access);
            }

            @Override
            public boolean mayAffect(Region region, Access access) {
                log(region, "affect:" + access.action().path() + (access.fakePlayer() ? ":fake" : "")
                        + (access.origin().isPresent() ? ":origin" : ""));
                return friendly && access.fakePlayer() || RegionType.super.mayAffect(region, access);
            }

            @Override
            public void touched(ServerLevel level, Region region, BlockPos at) {
                log(region, "touched");
            }
        };
    }

    private static OwnershipProvider guild() {
        return new OwnershipProvider() {
            @Override
            public Id id() {
                return GUILD;
            }

            @Override
            public boolean isMember(Owner owner, UUID player) {
                return GUILDS.getOrDefault(owner.key(), Set.of()).contains(player);
            }

            @Override
            public Label name(Owner owner) {
                return Label.literal(owner.key());
            }
        };
    }

    /** Un premier résolveur qui lève pour certaines machines et ne connaît pas les autres. */
    private static MachineOwners failingResolver() {
        return new MachineOwners() {
            @Override
            public Id id() {
                return FAILING;
            }

            @Override
            public Optional<Owner> ownerOf(ServerPlayer fakePlayer) {
                if (BROKEN_MACHINES.contains(fakePlayer.getUUID())) {
                    throw new IllegalStateException("this resolver is broken on purpose");
                }
                return Optional.empty();
            }
        };
    }

    private static MachineOwners resolver() {
        return new MachineOwners() {
            @Override
            public Id id() {
                return RESOLVER;
            }

            @Override
            public Optional<Owner> ownerOf(ServerPlayer fakePlayer) {
                RESOLVED.merge(fakePlayer.getUUID(), 1, Integer::sum);
                return Optional.ofNullable(MACHINES.get(fakePlayer.getUUID()));
            }
        };
    }

    // Aides

    private static RegionService regions(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer()).regions();
    }

    private static Region region(GameTestHelper helper, Id type, Owner owner, BlockPos from, BlockPos to) {
        return regions(helper).request(type).at(OVERWORLD, List.of(new Box(from.getX(), from.getY(), from.getZ(),
                to.getX(), to.getY(), to.getZ()))).owner(owner).create();
    }

    private static Region region(GameTestHelper helper, Id type, Owner owner, BlockPos at) {
        return region(helper, type, owner, at, at);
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

    private static boolean broke(ServerLevel world, BlockPos at, ServerPlayer who) {
        BlockEvent.BreakEvent event = new BlockEvent.BreakEvent(world, at, world.getBlockState(at), who);
        MinecraftForge.EVENT_BUS.post(event);
        return event.isCanceled();
    }

    private static PlayerInteractEvent.RightClickBlock click(ServerPlayer who, BlockPos at) {
        PlayerInteractEvent.RightClickBlock event = new PlayerInteractEvent.RightClickBlock(who, InteractionHand.MAIN_HAND, at,
                new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false));
        MinecraftForge.EVENT_BUS.post(event);
        return event;
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** Une machine (faux joueur) et ce qu'il faudra lui reprendre. */
    private static FakePlayer machine(GameTestHelper helper, String name) {
        return FakeMachines.machine(helper.getLevel(), UUID.randomUUID(), "[" + name + "]");
    }

    private static void drop(GameTestHelper helper, FakePlayer... machines) {
        for (FakePlayer machine : machines) {
            MACHINES.remove(machine.getUUID());
            BROKEN_MACHINES.remove(machine.getUUID());
            FakeMachines.forget(helper.getLevel().getServer(), machine.getUUID());
        }
    }

    // Les faux joueurs

    /** Un faux joueur n'a pas les droits d'un joueur : la règle des machines du type est demandée, pas celles des joueurs. */
    @GameTest(template = "empty", batch = "machines")
    public static void aFakePlayerIsJudgedAsAMachine(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 100, 1));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), inside);
        Region open = region(helper, OPEN, Owner.player(UUID.randomUUID()), inside.offset(4, 0, 0));
        ServerPlayer stranger = TestPlayers.connected(helper);
        FakePlayer machine = machine(helper, "gt_machine");
        try {
            // Un joueur ordinaire sans droit : ses règles de joueur.
            helper.assertTrue(broke(world, inside, stranger), "a stranger's break went through");
            helper.assertTrue(asked(region).contains("modify:" + stranger.getGameProfile().getName()),
                    "a player was not judged by the rule for players: " + asked(region));
            ASKED.remove(region.id());

            // Un faux joueur : la règle des machines, aucune règle de joueur.
            helper.assertTrue(broke(world, inside, machine), "a machine's break went through");
            helper.assertTrue(!RegionProtection.mayModify(machine, world, inside), "a machine may build");
            PlayerInteractEvent.RightClickBlock used = click(machine, inside);
            helper.assertTrue(used.getUseBlock() == Event.Result.DENY, "a machine used a block of the region");
            List<String> rules = asked(region);
            helper.assertTrue(rules.contains("affect:machine:fake"), "the rule for machines was not asked: " + rules);
            helper.assertTrue(rules.stream().noneMatch(rule -> rule.startsWith("modify:") || rule.startsWith("interact:")),
                    "a machine was judged by the rules for players: " + rules);

            // Un type qui accepte les machines les laisse faire, et ne leur donne pas pour autant les droits d'un joueur.
            BlockPos far = inside.offset(4, 0, 0);
            helper.assertTrue(!broke(world, far, machine), "a region that accepts machines refused one");
            helper.assertTrue(RegionProtection.mayModify(machine, world, far), "a region that accepts machines refused one");
            helper.assertTrue(broke(world, far, stranger), "a region that accepts machines opened to a stranger");
        } finally {
            regions(helper).remove(region.id());
            regions(helper).remove(open.id());
            ASKED.remove(region.id());
            ASKED.remove(open.id());
            leave(helper, stranger);
            drop(helper, machine);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "machines")
    public static void anOwnersMachineWorksWhenTheResolverSaysSo(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 104, 1));
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID outsider = UUID.randomUUID();
        GUILDS.put("gt_guild", Set.of(member));
        Region mine = region(helper, WATCHED, Owner.player(owner), inside);
        Region theirs = region(helper, WATCHED, new Owner(GUILD, "gt_guild"), inside.offset(4, 0, 0));
        BlockPos guilded = inside.offset(4, 0, 0);
        FakePlayer ownerMachine = machine(helper, "gt_owner");
        FakePlayer memberMachine = machine(helper, "gt_member");
        FakePlayer guildMachine = machine(helper, "gt_guild");
        FakePlayer outsiderMachine = machine(helper, "gt_outsider");
        try {
            MACHINES.put(ownerMachine.getUUID(), Owner.player(owner));
            MACHINES.put(memberMachine.getUUID(), Owner.player(member));
            MACHINES.put(guildMachine.getUUID(), new Owner(GUILD, "gt_guild"));
            MACHINES.put(outsiderMachine.getUUID(), Owner.player(outsider));
            helper.assertTrue(!broke(world, inside, ownerMachine), "the machine of the owner of the region was refused");
            helper.assertTrue(RegionProtection.mayModify(ownerMachine, world, inside), "mayModify refused the owner's machine");
            helper.assertTrue(click(ownerMachine, inside).getUseBlock() != Event.Result.DENY,
                    "the machine of the owner could not use a block of the region");
            helper.assertTrue(broke(world, guilded, outsiderMachine), "a machine of a stranger broke a block of a guild");
            helper.assertTrue(!broke(world, guilded, memberMachine),
                    "the machine of a member of the guild was refused on the land of the guild");
            helper.assertTrue(!broke(world, guilded, guildMachine), "the machine of the guild itself was refused");
            helper.assertTrue(broke(world, inside, memberMachine),
                    "the machine of a member of a guild worked on the land of a player");
            helper.assertTrue(broke(world, inside, outsiderMachine), "a machine of a stranger broke a block of a player");
            // Elle ne passe que pour ce que son propriétaire a le droit de faire : un type qui renvoie à ses règles de joueur
            // ne la voit pas, mais mayAffect a été demandé d'abord.
            helper.assertTrue(asked(mine).contains("affect:machine:fake"), "the type was not asked first: " + asked(mine));
        } finally {
            regions(helper).remove(mine.id());
            regions(helper).remove(theirs.id());
            ASKED.remove(mine.id());
            ASKED.remove(theirs.id());
            GUILDS.remove("gt_guild");
            drop(helper, ownerMachine, memberMachine, guildMachine, outsiderMachine);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "machines")
    public static void aStrangersMachineIsRefused(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 108, 1));
        UUID owner = UUID.randomUUID();
        Region mine = region(helper, WATCHED, Owner.player(owner), inside);
        Region nobodys = region(helper, WATCHED, null, inside.offset(4, 0, 0));
        FakePlayer unknown = machine(helper, "gt_unknown");
        FakePlayer stranger = machine(helper, "gt_stranger");
        try {
            MACHINES.put(stranger.getUUID(), Owner.player(UUID.randomUUID()));
            helper.assertTrue(broke(world, inside, unknown), "a machine nobody knows broke a block");
            helper.assertTrue(broke(world, inside, stranger), "the machine of a stranger broke a block");
            // Le résolveur a bien été interrogé : le refus vient de ce qu'il a dit, pas de son silence.
            helper.assertTrue(RESOLVED.getOrDefault(stranger.getUUID(), 0) > 0 && RESOLVED.getOrDefault(unknown.getUUID(), 0) > 0,
                    "the resolver was not asked");
            // Une région sans propriétaire n'est qu'aux opérateurs : le propriétaire d'une machine n'y change rien.
            MACHINES.put(unknown.getUUID(), Owner.player(owner));
            helper.assertTrue(broke(world, inside.offset(4, 0, 0), unknown), "a machine worked on land nobody owns");
        } finally {
            regions(helper).remove(mine.id());
            regions(helper).remove(nobodys.id());
            ASKED.remove(mine.id());
            ASKED.remove(nobodys.id());
            drop(helper, unknown, stranger);
            RESOLVED.remove(unknown.getUUID());
            RESOLVED.remove(stranger.getUUID());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "machines")
    public static void aFailingResolverDoesNotBlockTheOthers(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 112, 1));
        UUID owner = UUID.randomUUID();
        Region mine = region(helper, WATCHED, Owner.player(owner), inside);
        FakePlayer machine = machine(helper, "gt_broken");
        try {
            MACHINES.put(machine.getUUID(), Owner.player(owner));
            BROKEN_MACHINES.add(machine.getUUID());
            helper.assertTrue(!broke(world, inside, machine), "a resolver that fails kept the other resolvers from answering");
            // Et sans personne pour répondre, le refus.
            MACHINES.remove(machine.getUUID());
            helper.assertTrue(broke(world, inside, machine), "a machine nobody answers for worked");
        } finally {
            regions(helper).remove(mine.id());
            ASKED.remove(mine.id());
            drop(helper, machine);
        }
        helper.succeed();
    }

    // Les trémies

    private static HopperBlockEntity hopper(ServerLevel world, BlockPos at, Direction facing, ItemStack... stacks) {
        world.setBlock(at, Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, facing), 3);
        HopperBlockEntity hopper = (HopperBlockEntity) world.getBlockEntity(at);
        for (int i = 0; i < stacks.length; i++) {
            hopper.setItem(i, stacks[i]);
        }
        return hopper;
    }

    private static ChestBlockEntity chest(ServerLevel world, BlockPos at, ItemStack... stacks) {
        world.setBlock(at, Blocks.CHEST.defaultBlockState(), 3);
        ChestBlockEntity chest = (ChestBlockEntity) world.getBlockEntity(at);
        for (int i = 0; i < stacks.length; i++) {
            chest.setItem(i, stacks[i]);
        }
        return chest;
    }

    private static void clear(ServerLevel world, BlockPos... at) {
        for (BlockPos pos : at) {
            world.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }
    }

    /** Joue ce que le serveur fait d'une trémie à chaque tick, sans attendre ses délais. */
    private static void tick(ServerLevel world, BlockPos at, HopperBlockEntity hopper) {
        hopper.setCooldown(0);
        HopperBlockEntity.pushItemsTick(world, at, world.getBlockState(at), hopper);
    }

    @GameTest(template = "empty", batch = "machines")
    public static void aHopperDoesNotPullFromAProtectedChest(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos chestAt = helper.absolutePos(new BlockPos(1, 116, 1));
        BlockPos hopperAt = chestAt.below();
        BlockPos freeChest = chestAt.offset(6, 0, 0);
        BlockPos freeHopper = freeChest.below();
        chest(world, chestAt, new ItemStack(Items.COBBLESTONE, 8));
        chest(world, freeChest, new ItemStack(Items.COBBLESTONE, 8));
        HopperBlockEntity hopper = hopper(world, hopperAt, Direction.DOWN);
        HopperBlockEntity free = hopper(world, freeHopper, Direction.DOWN);
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), chestAt);
        try {
            // Hors des régions, une trémie prend : sans cela l'essai ne prouverait rien.
            helper.assertTrue(HopperBlockEntity.suckInItems(world, free) && !free.isEmpty(), "a hopper pulls nothing at all");
            helper.assertTrue(!HopperBlockEntity.suckInItems(world, hopper) && hopper.isEmpty(),
                    "a hopper pulled from a chest of a region");
            helper.assertTrue(asked(region).contains("affect:item_transfer:origin"),
                    "the rule for items was not asked, with the hopper as origin: " + asked(region));
            regions(helper).remove(region.id());
            helper.assertTrue(HopperBlockEntity.suckInItems(world, hopper) && !hopper.isEmpty(),
                    "once the region is gone the hopper still pulls nothing");
        } finally {
            if (regions(helper).get(region.id()).isPresent()) {
                regions(helper).remove(region.id());
            }
            ASKED.remove(region.id());
            clear(world, chestAt, hopperAt, freeChest, freeHopper);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "machines")
    public static void aHopperDoesNotPushIntoAProtectedChest(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos hopperAt = helper.absolutePos(new BlockPos(1, 120, 1));
        BlockPos chestAt = hopperAt.east();
        ChestBlockEntity chest = chest(world, chestAt);
        HopperBlockEntity hopper = hopper(world, hopperAt, Direction.EAST, new ItemStack(Items.COBBLESTONE, 8));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), chestAt);
        try {
            tick(world, hopperAt, hopper);
            helper.assertTrue(chest.isEmpty() && !hopper.isEmpty(), "a hopper pushed into a chest of a region");
            helper.assertTrue(asked(region).contains("affect:item_transfer:origin"),
                    "the rule for items was not asked, with the hopper as origin: " + asked(region));
            regions(helper).remove(region.id());
            tick(world, hopperAt, hopper);
            helper.assertTrue(!chest.isEmpty(), "once the region is gone the hopper still pushes nothing");
        } finally {
            if (regions(helper).get(region.id()).isPresent()) {
                regions(helper).remove(region.id());
            }
            ASKED.remove(region.id());
            clear(world, hopperAt, chestAt);
        }
        helper.succeed();
    }

    /** Dans la même région, la trémie d'un joueur sert comme avant : les deux sens. */
    @GameTest(template = "empty", batch = "machines")
    public static void aHopperInsideTheSameRegionStillWorks(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos top = helper.absolutePos(new BlockPos(1, 124, 1));
        BlockPos hopperAt = top.below();
        BlockPos sideHopper = top.offset(3, 0, 0);
        BlockPos sideChest = sideHopper.east();
        ChestBlockEntity source = chest(world, top, new ItemStack(Items.COBBLESTONE, 8));
        HopperBlockEntity hopper = hopper(world, hopperAt, Direction.DOWN);
        ChestBlockEntity target = chest(world, sideChest);
        HopperBlockEntity side = hopper(world, sideHopper, Direction.EAST, new ItemStack(Items.COBBLESTONE, 8));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), top.offset(-1, -1, -1),
                sideChest.offset(1, 1, 1));
        try {
            helper.assertTrue(HopperBlockEntity.suckInItems(world, hopper) && !hopper.isEmpty(),
                    "a hopper of the region no longer pulls from a chest of the region");
            tick(world, sideHopper, side);
            helper.assertTrue(!target.isEmpty(), "a hopper of the region no longer pushes into a chest of the region");
            helper.assertTrue(!source.isEmpty(), "the source chest was not left with the rest");
        } finally {
            regions(helper).remove(region.id());
            ASKED.remove(region.id());
            clear(world, top, hopperAt, sideHopper, sideChest);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "machines")
    public static void aHopperMinecartIsJudgedToo(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos chestAt = helper.absolutePos(new BlockPos(1, 128, 1));
        chest(world, chestAt, new ItemStack(Items.COBBLESTONE, 8));
        // Le wagonnet sous le coffre : sa case « au-dessus » est celle du coffre.
        MinecartHopper cart = new MinecartHopper(world, chestAt.getX() + 0.5, chestAt.getY() - 1, chestAt.getZ() + 0.5);
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), chestAt);
        try {
            helper.assertTrue(!cart.suckInItems() && cart.isEmpty(), "a hopper minecart pulled from a chest of a region");
            helper.assertTrue(asked(region).contains("affect:item_transfer:origin"),
                    "the rule for items was not asked for the minecart: " + asked(region));
            regions(helper).remove(region.id());
            helper.assertTrue(cart.suckInItems() && !cart.isEmpty(),
                    "once the region is gone the minecart still pulls nothing");
        } finally {
            if (regions(helper).get(region.id()).isPresent()) {
                regions(helper).remove(region.id());
            }
            ASKED.remove(region.id());
            clear(world, chestAt);
        }
        helper.succeed();
    }

    // L'ordre avec les autres mods

    /** Un mod qui autorise de force, avant nous, ne lève pas un refus de région : le nôtre vient après et pose DENY. */
    @GameTest(template = "empty", batch = "machines")
    public static void aThirdPartyAllowDoesNotLiftARegionRefusal(GameTestHelper helper) {
        BlockPos inside = helper.absolutePos(new BlockPos(1, 132, 1));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), inside);
        ServerPlayer stranger = TestPlayers.connected(helper);
        Consumer<PlayerInteractEvent.RightClickBlock> allow = event -> {
            event.setUseBlock(Event.Result.ALLOW);
            event.setUseItem(Event.Result.ALLOW);
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, PlayerInteractEvent.RightClickBlock.class, allow);
        try {
            PlayerInteractEvent.RightClickBlock refused = click(stranger, inside);
            helper.assertTrue(refused.getUseBlock() == Event.Result.DENY && refused.getUseItem() == Event.Result.DENY,
                    "a third-party allow lifted the refusal of a region: " + refused.getUseBlock() + " " + refused.getUseItem());
            // Où personne ne refuse, le mot du tiers reste : l'essai écoutait bien.
            PlayerInteractEvent.RightClickBlock free = click(stranger, inside.offset(8, 0, 0));
            helper.assertTrue(free.getUseBlock() == Event.Result.ALLOW, "the third-party listener did not run");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(allow);
            regions(helper).remove(region.id());
            ASKED.remove(region.id());
            leave(helper, stranger);
        }
        helper.succeed();
    }

    /** Un événement qu'un autre mod a annulé n'est pas rejoué : le refus ou la revendication de l'autre l'emporte. */
    @GameTest(template = "empty", batch = "machines")
    public static void aThirdPartyCancelWins(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos inside = helper.absolutePos(new BlockPos(1, 136, 1));
        UUID ownerId = UUID.randomUUID();
        Region region = region(helper, WATCHED, Owner.player(ownerId), inside);
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        Consumer<BlockEvent.BreakEvent> claim = event -> event.setCanceled(true);
        try {
            // Sans le tiers, le propriétaire casse, et la région est interrogée : l'absence d'appel qui suit veut dire quelque chose.
            helper.assertTrue(!broke(world, inside, owner), "the owner was refused on their own region");
            helper.assertTrue(asked(region).contains("modify:" + owner.getGameProfile().getName()),
                    "the region was not asked about the owner: " + asked(region));
            ASKED.remove(region.id());
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, BlockEvent.BreakEvent.class, claim);
            helper.assertTrue(broke(world, inside, owner), "the break cancelled by a claim went through");
            helper.assertTrue(asked(region).isEmpty(), "the region was asked about an event another mod had cancelled: "
                    + asked(region));
        } finally {
            MinecraftForge.EVENT_BUS.unregister(claim);
            regions(helper).remove(region.id());
            ASKED.remove(region.id());
            leave(helper, owner);
        }
        helper.succeed();
    }

    /** La priorité des écouteurs du moteur est un réglage : elle change qui a le dernier mot sur un résultat de Forge. */
    @GameTest(template = "empty", batch = "machinesPriority")
    public static void priorityIsConfigurable(GameTestHelper helper) {
        BlockPos inside = helper.absolutePos(new BlockPos(1, 140, 1));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), inside);
        ServerPlayer stranger = TestPlayers.connected(helper);
        // Un autre mod, au rang normal, qui autorise de force.
        Consumer<PlayerInteractEvent.RightClickBlock> allow = event -> event.setUseBlock(Event.Result.ALLOW);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, PlayerInteractEvent.RightClickBlock.class, allow);
        try {
            subscribeAt(EventPriority.HIGHEST);
            helper.assertTrue(RegionProtection.priority() == EventPriority.HIGHEST,
                    "the priority was not taken: " + RegionProtection.priority());
            // Le moteur passe avant : l'autorisation de l'autre mod, qui vient après, lève son refus.
            helper.assertTrue(click(stranger, inside).getUseBlock() == Event.Result.ALLOW,
                    "with the highest priority the engine still had the last word");
            subscribeAt(EventPriority.LOWEST);
            helper.assertTrue(RegionProtection.priority() == EventPriority.LOWEST,
                    "the priority was not taken: " + RegionProtection.priority());
            helper.assertTrue(click(stranger, inside).getUseBlock() == Event.Result.DENY,
                    "with the lowest priority the engine did not have the last word");
            // Un réglage qui change en cours de route ne double rien : un seul jeu d'écouteurs.
            RegionProtection.subscribe();
            RegionProtection.subscribe();
            helper.assertTrue(broke(helper.getLevel(), inside, stranger), "a stranger broke a block");
            helper.assertTrue(asked(region).stream().filter(rule -> rule.startsWith("modify:")).count() == 1,
                    "the break was judged more than once: " + asked(region));
        } finally {
            MinecraftForge.EVENT_BUS.unregister(allow);
            subscribeAt(EventPriority.NORMAL);
            regions(helper).remove(region.id());
            ASKED.remove(region.id());
            leave(helper, stranger);
        }
        helper.assertTrue(RegionProtection.priority() == EventPriority.NORMAL, "the default priority was not restored");
        helper.succeed();
    }

    /**
     * Règle la priorité et réabonne la protection. Forge relit le fichier de réglages sur un autre fil : une relecture
     * peut rendre l'ancienne valeur entre le changement et sa lecture ({@link Settings}), d'où la reprise, bornée.
     */
    private static void subscribeAt(EventPriority wanted) {
        for (int tries = 0; tries < 100; tries++) {
            Settings.hold(SpaceConfig.PROTECTION_PRIORITY, wanted);
            RegionProtection.subscribe();
            if (RegionProtection.priority() == wanted) {
                return;
            }
        }
    }

    // La voie coopérative

    @GameTest(template = "empty", batch = "machines")
    public static void aModMayAskBeforeActing(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        RegionService regions = regions(helper);
        BlockPos inside = helper.absolutePos(new BlockPos(1, 144, 1));
        UUID ownerId = UUID.randomUUID();
        Region region = region(helper, WATCHED, Owner.player(ownerId), inside);
        ServerPlayer owner = TestPlayers.connected(helper, ownerId);
        ServerPlayer stranger = TestPlayers.connected(helper);
        FakePlayer owned = machine(helper, "gt_asks");
        FakePlayer unknown = machine(helper, "gt_asks_unknown");
        Consumer<RegionProtectionEvent> lift = event -> {
            if (event.access().player().filter(player -> player == stranger).isPresent()) {
                event.setAllowed(true);
            }
        };
        try {
            MACHINES.put(owned.getUUID(), Owner.player(ownerId));
            helper.assertTrue(regions.mayChange(world, inside, Actions.BUILD, owner), "the owner may not build");
            helper.assertTrue(!regions.mayChange(world, inside, Actions.BUILD, stranger), "a stranger may build");
            helper.assertTrue(!regions.mayChange(world, inside, Actions.INTERACT, stranger), "a stranger may use");
            helper.assertTrue(regions.mayChange(world, inside.offset(8, 0, 0), Actions.BUILD, stranger),
                    "building outside every region was refused");
            // Une machine : ce que ferait son faux joueur, quelle que soit la cause demandée.
            helper.assertTrue(regions.mayChange(world, inside, RegionType.MACHINE, owned), "the owner's machine was refused");
            helper.assertTrue(regions.mayChange(world, inside, Actions.BUILD, owned), "the owner's machine was refused");
            helper.assertTrue(!regions.mayChange(world, inside, Actions.BUILD, unknown), "an unknown machine may build");
            helper.assertTrue(!regions.mayChange(world, inside, Actions.INTERACT, unknown), "an unknown machine may use");
            // Sans acteur : la règle des mécanismes, qui veut une origine à l'intérieur.
            helper.assertTrue(!regions.mayChange(world, inside, RegionType.MACHINE, null), "a machine with no origin may build");
            helper.assertTrue(!regions.mayChange(world, inside, RegionType.MACHINE, null, inside.offset(8, 0, 0)),
                    "a machine from outside may build");
            helper.assertTrue(regions.mayChange(world, inside, RegionType.MACHINE, null, inside),
                    "a machine of the region was refused");
            // Même événement que la protection : un mod qui renverse la réponse la renverse aussi pour la voie coopérative.
            MinecraftForge.EVENT_BUS.addListener(lift);
            helper.assertTrue(regions.mayChange(world, inside, Actions.BUILD, stranger),
                    "RegionProtectionEvent was not published for the cooperative way");
        } finally {
            MinecraftForge.EVENT_BUS.unregister(lift);
            regions.remove(region.id());
            ASKED.remove(region.id());
            leave(helper, owner, stranger);
            drop(helper, owned, unknown);
        }
        helper.succeed();
    }

    // Les injections facultatives

    /** Une injection qui n'a pas pris (un autre mod a remplacé le code) est dite au journal, avec ce qui se perd. */
    @GameTest(template = "empty", batch = "machines")
    public static void anInjectionThatDidNotApplyIsReported(GameTestHelper helper) {
        ClassNode bare = new ClassNode(Opcodes.ASM9);
        MethodNode untouched = new MethodNode(Opcodes.ASM9);
        untouched.name = "pushItemsTick";
        untouched.instructions.add(new InsnNode(Opcodes.RETURN));
        bare.methods.add(untouched);
        List<String> missing = SpaceMixinPlugin.missing("HopperBlockEntityMixin", bare);
        helper.assertTrue(missing.equals(List.of("eriniumspace$eject", "eriniumspace$suck")),
                "a hopper mixin that did not apply was not reported: " + missing);

        ClassNode patched = new ClassNode(Opcodes.ASM9);
        MethodNode changed = new MethodNode(Opcodes.ASM9);
        changed.name = "pushItemsTick";
        // Mixin renomme ses gestionnaires (handler$zzz000$…) : seul le suffixe se retrouve.
        changed.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/Hopper",
                "handler$zzz000$eriniumspace$eject", "()V", false));
        changed.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "net/minecraft/Hopper",
                "handler$zzz000$eriniumspace$suck", "()V", false));
        patched.methods.add(changed);
        helper.assertTrue(SpaceMixinPlugin.missing("HopperBlockEntityMixin", patched).isEmpty(),
                "an injection that applied was reported missing");
        helper.assertTrue(SpaceMixinPlugin.missing("FireBlockMixin", patched)
                .equals(List.of("eriniumspace$burn", "eriniumspace$from", "eriniumspace$spread")),
                "the injections of the fire mixin are no longer watched");
        helper.assertTrue(SpaceMixinPlugin.missing("DispenserMixin", bare).isEmpty(),
                "a mixin that has no optional injection reported one");
        helper.succeed();
    }

    // Mesure : ce que coûte le contrôle d'une trémie qui n'a rien à faire

    /** Une valeur, pas un objectif : le temps d'une question « puis-je ? » d'une trémie, hors de toute région. */
    @GameTest(template = "empty", batch = "machinesMeasure", timeoutTicks = 400)
    public static void measureTheCheckOfAnIdleHopper(GameTestHelper helper) {
        ServerLevel world = helper.getLevel();
        BlockPos at = helper.absolutePos(new BlockPos(1, 148, 1));
        Region region = region(helper, WATCHED, Owner.player(UUID.randomUUID()), at.offset(40, 0, 0));
        try {
            int rounds = 200_000;
            long best = Long.MAX_VALUE;
            for (int pass = 0; pass < 5; pass++) {
                long start = System.nanoTime();
                for (int i = 0; i < rounds; i++) {
                    RegionProtection.mayMoveItems(world, at, at.above());
                }
                best = Math.min(best, System.nanoTime() - start);
            }
            EriniumSpace.LOGGER.info("machine protection: a hopper check outside every region costs {} ns (best of 5 x {} calls, {} regions)",
                    best / rounds, rounds, regions(helper).all().size());
        } finally {
            regions(helper).remove(region.id());
            ASKED.remove(region.id());
        }
        helper.succeed();
    }

    // La mémoire : ce qu'un faux joueur retient d'un monde fermé

    /**
     * Un faux joueur, construit dans un monde créé en jeu puis jugé par la protection, retient le monde une fois fermé tant
     * qu'on ne lui a pas repris ce qu'il laisse (succès écoutés, {@code PlayerList}, connexion factice de Forge) : relevé
     * par AxionEngine (ADR-226), mesuré ici, pas supposé. Le moteur ne construit aucun faux joueur, c'est la règle des
     * mods de machines ; l'essai dit ce qui se passe, vérifie que la reprise suffit et que la voie du moteur ne retient rien
     * de plus.
     */
    @GameTest(template = "empty", batch = "machinesMemory", timeoutTicks = 2400)
    public static void aFakePlayerKeepsAClosedWorldUntilItIsGivenBack(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceKey<Level> key = Worlds.key("machine_memory");
        List<BlockPos> centre = List.of(new BlockPos(8, 64, 8));
        Chunks.Await await = new Chunks.Await(helper);
        UUID[] machine = new UUID[1];
        String[] problem = new String[1];
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ServerLevel level = Worlds.create(server, key, SKY, 41L);
                    level.setChunkForced(0, 0, true);
                }))
                .thenWaitUntil(guard(() -> await.until(server.getLevel(key), centre)))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    FakePlayer fake = FakeMachines.machine(level, UUID.randomUUID(), "[gt_leak]");
                    machine[0] = fake.getUUID();
                    // La voie du moteur : jugé comme machine, par une région de ce monde.
                    Region region = SpaceApi.require(server).regions().request(WATCHED)
                            .at(new Id("eriniumspace", "machine_memory"), List.of(new Box(8, 10, 8, 8, 10, 8)))
                            .owner(Owner.player(UUID.randomUUID())).create();
                    boolean refused = !RegionProtection.mayModify(fake, level, new BlockPos(8, 10, 8));
                    boolean asked = asked(region).contains("affect:machine:fake");
                    SpaceApi.require(server).regions().remove(region.id());
                    ASKED.remove(region.id());
                    if (!refused || !asked) {
                        // Dit à la fin : le monde doit être fermé et rendu quoi qu'il arrive.
                        problem[0] = "the machine was not judged in the created world: refused " + refused + ", asked " + asked;
                    }
                    level.setChunkForced(0, 0, false);
                    leak[0] = new WeakReference<>(level);
                    Worlds.close(server, level);
                    clock[0] = System.nanoTime();
                }))
                .thenWaitUntil(guard(() -> {
                    // Huit secondes de ticks avec le faux joueur tel quel : un monde fermé sans faux joueur met quelques secondes
                    // à partir (essai témoin), il faut donc attendre au moins autant avant de dire qu'il est retenu.
                    WeakReference<?> weak = (WeakReference<?>) leak[0];
                    System.gc();
                    if (weak.get() != null && System.nanoTime() - clock[0] < 8_000_000_000L) {
                        DimensionProbeGameTests.spend(server);
                        helper.fail("observing");
                    }
                }))
                .thenExecute(guard(() -> {
                    WeakReference<?> weak = (WeakReference<?>) leak[0];
                    boolean held = weak.get() != null;
                    EriniumSpace.LOGGER.info("machine protection: the closed world {} 8 s after its close with its fake player left as it is",
                            held ? "is STILL REACHABLE" : "was collected");
                    if (held) {
                        EriniumSpace.LOGGER.info("machine protection: retention path {}", Retention.describe(server, weak.get()));
                    }
                    FakeMachines.forget(server, machine[0]);
                    clock[0] = System.nanoTime();
                }))
                .thenWaitUntil(guard(() -> DimensionProbeGameTests.awaitCollected(helper, server, leak, clock)))
                .thenExecute(guard(() -> {
                    boolean leaked = clock[1] < 0;
                    EriniumSpace.LOGGER.info("machine protection: the closed world {} once the fake player was given back",
                            leaked ? "is STILL REACHABLE after 20 s" : "was collected " + clock[1] / 1_000_000 + " ms after");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("machine protection: retention path {}",
                                Retention.describe(server, ((WeakReference<?>) leak[0]).get()));
                        throw new GameTestAssertException("the closed world is still reachable after the fake player was given back");
                    }
                    Worlds.erase(server, key);
                    if (problem[0] != null) {
                        throw new GameTestAssertException(problem[0]);
                    }
                }))
                .thenSucceed();
    }

    /** Un monde fermé qui n'a jamais eu de faux joueur est ramassé : la mesure témoin de l'essai précédent. */
    @GameTest(template = "empty", batch = "machinesMemory", timeoutTicks = 1500)
    public static void aClosedWorldWithoutAFakePlayerIsCollected(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ResourceKey<Level> key = Worlds.key("machine_witness");
        List<BlockPos> centre = List.of(new BlockPos(8, 64, 8));
        Chunks.Await await = new Chunks.Await(helper);
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ServerLevel level = Worlds.create(server, key, SKY, 43L);
                    level.setChunkForced(0, 0, true);
                }))
                .thenWaitUntil(guard(() -> await.until(server.getLevel(key), centre)))
                .thenExecute(guard(() -> {
                    ServerLevel level = server.getLevel(key);
                    level.setChunkForced(0, 0, false);
                    leak[0] = new WeakReference<>(level);
                    Worlds.close(server, level);
                    clock[0] = System.nanoTime();
                }))
                .thenWaitUntil(guard(() -> DimensionProbeGameTests.awaitCollected(helper, server, leak, clock)))
                .thenExecute(guard(() -> {
                    helper.assertTrue(clock[1] >= 0, "a closed world that never had a fake player is still reachable");
                    EriniumSpace.LOGGER.info("machine protection: a closed world with no fake player was collected {} ms after its close",
                            clock[1] / 1_000_000);
                    Worlds.erase(server, key);
                }))
                .thenSucceed();
    }
}
