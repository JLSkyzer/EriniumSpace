package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.OverlapRule;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.server.RegionProtection;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Les règles de protection qu'un mod impose : joueurs et monstres protégés, dégâts refusés, chevauchement décidé par un
 * mod, opérateurs soumis comme les autres.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class ProtectionRulesGameTests {
    /** Protège tout le monde, monstres et joueurs compris. */
    static final Id SANCTUARY = new Id(EriniumSpace.ID, "test_sanctuary_region");
    /** Personne n'y est blessé, sauf par {@code /kill} et le vide. */
    static final Id PEACE = new Id(EriniumSpace.ID, "test_peace_region");
    /** Les opérateurs y ont besoin des droits comme les autres. */
    static final Id NO_OPERATOR = new Id(EriniumSpace.ID, "test_no_operator_region");
    static final Id NO_OPERATOR_SHIP = new Id(EriniumSpace.ID, "test_no_operator_ship");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");

    static void declare(RegisterSpaceEvent event) {
        event.regionType(type(SANCTUARY));
        event.regionType(type(PEACE));
        event.regionType(type(NO_OPERATOR));
        event.vesselType(new VesselType() {
            @Override
            public Id id() {
                return NO_OPERATOR_SHIP;
            }

            @Override
            public boolean operatorsBypass(ServerPlayer player, Vessel vessel) {
                return false;
            }
        });
        event.overlapRule(new OverlapRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_overlap_by_name");
            }

            @Override
            public Optional<Boolean> mayOverlap(Region region, Region other) {
                String one = region.name().fallback();
                String two = other.name().fallback();
                if (one.startsWith("gt overlay") && two.startsWith("gt overlay")) {
                    return Optional.of(true);
                }
                if (one.startsWith("gt apart") && two.startsWith("gt apart")) {
                    return Optional.of(false);
                }
                return Optional.empty();
            }
        });
    }

    private static RegionType type(Id id) {
        return new RegionType() {
            @Override
            public Id id() {
                return id;
            }

            @Override
            public boolean protects(Region region, net.minecraft.world.entity.Entity entity) {
                return id.equals(SANCTUARY) || RegionType.super.protects(region, entity);
            }

            @Override
            public boolean mayHarm(Region region, Access access) {
                return !id.equals(PEACE)
                        || access.damage().orElseThrow().is(DamageTypeTags.BYPASSES_INVULNERABILITY);
            }

            @Override
            public boolean operatorsBypass(ServerPlayer player, Region region) {
                return !id.equals(NO_OPERATOR);
            }
        };
    }

    private static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(helper.getLevel().getServer());
    }

    /** Une région de cette sorte, d'un propriétaire absent, sur ces blocs de l'essai. */
    private static Region region(GameTestHelper helper, Id type, BlockPos from, BlockPos to) {
        BlockPos min = helper.absolutePos(from);
        BlockPos max = helper.absolutePos(to);
        return space(helper).regions().request(type)
                .at(OVERWORLD, List.of(new Box(Math.min(min.getX(), max.getX()), Math.min(min.getY(), max.getY()),
                        Math.min(min.getZ(), max.getZ()), Math.max(min.getX(), max.getX()),
                        Math.max(min.getY(), max.getY()), Math.max(min.getZ(), max.getZ()))))
                .owner(Owner.player(UUID.randomUUID())).create();
    }

    private static <T extends Mob> T mob(GameTestHelper helper, EntityType<T> type, BlockPos at) {
        T mob = helper.spawn(type, at);
        mob.setNoAi(true);
        mob.setNoGravity(true);
        return mob;
    }

    private static boolean attackRefused(ServerPlayer player, LivingEntity target) {
        AttackEntityEvent event = new AttackEntityEvent(player, target);
        MinecraftForge.EVENT_BUS.post(event);
        return event.isCanceled();
    }

    private static void leave(GameTestHelper helper, ServerPlayer... players) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
    }

    /** Par défaut un monstre se frappe partout ; un type qui le protège, et un joueur avec lui, est écouté. */
    @GameTest(template = "empty", batch = "protection_rules", timeoutTicks = 100)
    public static void aTypeMayProtectPlayersAndMonsters(GameTestHelper helper) {
        BlockPos floor = new BlockPos(1, 2, 1);
        ServerPlayer stranger = TestPlayers.connected(helper);
        ServerPlayer other = TestPlayers.connected(helper);
        BlockPos at = helper.absolutePos(floor);
        other.teleportTo(helper.getLevel(), at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        var zombie = mob(helper, EntityType.ZOMBIE, floor);
        Region usual = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        boolean plainZombie = attackRefused(stranger, zombie);
        boolean plainPlayer = attackRefused(stranger, other);
        space(helper).regions().remove(usual.id());
        Region sanctuary = region(helper, SANCTUARY, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        boolean safeZombie = attackRefused(stranger, zombie);
        boolean safePlayer = attackRefused(stranger, other);
        space(helper).regions().remove(sanctuary.id());
        zombie.discard();
        leave(helper, stranger, other);
        helper.assertTrue(!plainZombie && !plainPlayer, "a plain region protects monsters or players: zombie "
                + plainZombie + ", player " + plainPlayer);
        helper.assertTrue(safeZombie && safePlayer, "the sanctuary protects nobody: zombie " + safeZombie + ", player "
                + safePlayer);
        helper.succeed();
    }

    /** Une explosion dehors blesse le monstre d'une région, pas celui d'une région qui le protège. */
    @GameTest(template = "empty", batch = "protection_rules", timeoutTicks = 100)
    public static void anExplosionSparesWhatTheTypeProtects(GameTestHelper helper) {
        BlockPos floor = new BlockPos(1, 2, 1);
        var zombie = mob(helper, EntityType.ZOMBIE, floor);
        ServerLevel level = helper.getLevel();
        Vec3 beside = zombie.position().add(2.5, 0.5, 0);
        Region sanctuary = region(helper, SANCTUARY, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        level.explode(null, beside.x, beside.y, beside.z, 2, Level.ExplosionInteraction.NONE);
        float spared = zombie.getHealth();
        space(helper).regions().remove(sanctuary.id());
        Region usual = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        zombie.invulnerableTime = 0;
        level.explode(null, beside.x, beside.y, beside.z, 2, Level.ExplosionInteraction.NONE);
        float hurt = zombie.getHealth();
        space(helper).regions().remove(usual.id());
        float full = zombie.getMaxHealth();
        zombie.discard();
        helper.assertTrue(spared == full, "the protected zombie was hurt: " + spared);
        helper.assertTrue(hurt < full, "the unprotected zombie was not hurt: " + hurt);
        helper.succeed();
    }

    /** Ce qui n'est pas vivant, et le porte-armure, ne subit rien non plus là où le type refuse tout dégât. */
    @GameTest(template = "empty", batch = "protection_rules", timeoutTicks = 100)
    public static void aTypeMayKeepObjectsFromDamage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = new BlockPos(1, 2, 1);
        List<net.minecraft.world.entity.Entity> things = List.of(helper.spawn(EntityType.BOAT, at),
                helper.spawn(EntityType.MINECART, at), helper.spawn(EntityType.END_CRYSTAL, at),
                helper.spawn(EntityType.ARMOR_STAND, at),
                helper.spawnItem(net.minecraft.world.item.Items.STICK, 1.5f, 2, 1.5f));
        things.forEach(thing -> thing.setNoGravity(true));
        List<String> asked = new ArrayList<>();
        Consumer<RegionProtectionEvent> listener = event -> {
            if (event.access().action().equals(RegionType.HARM)
                    && event.access().target().filter(things::contains).isPresent()) {
                asked.add(event.allowed() ? "allowed" : "refused");
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        Region peace = region(helper, PEACE, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        List<Boolean> hit = things.stream().map(thing -> thing.hurt(level.damageSources().generic(), 1000)).toList();
        boolean kept = things.stream().allMatch(net.minecraft.world.entity.Entity::isAlive);
        space(helper).regions().remove(peace.id());
        MinecraftForge.EVENT_BUS.unregister(listener);
        // Hors de la région, les mêmes coups les détruisent : c'est bien elle qui les gardait.
        things.forEach(thing -> thing.hurt(level.damageSources().genericKill(), 1000));
        things.forEach(thing -> thing.hurt(level.damageSources().generic(), 1000));
        boolean gone = things.stream().noneMatch(net.minecraft.world.entity.Entity::isAlive);
        things.forEach(net.minecraft.world.entity.Entity::discard);
        helper.assertTrue(kept && hit.stream().noneMatch(Boolean::booleanValue), "damaged in a peaceful region: " + hit
                + ", kept " + kept);
        helper.assertTrue(asked.size() == things.size() && asked.stream().allMatch("refused"::equals),
                "RegionProtectionEvent said " + asked);
        helper.assertTrue(gone, "nothing harms them outside the region either");
        helper.succeed();
    }

    /** Un type peut refuser tout dégât : monstres, chutes, joueurs ; hors de sa région rien ne change. */
    @GameTest(template = "empty", batch = "protection_rules", timeoutTicks = 100)
    public static void aTypeMayRefuseEveryHarm(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        var pig = mob(helper, EntityType.PIG, new BlockPos(1, 2, 1));
        ServerPlayer player = TestPlayers.connected(helper);
        player.setGameMode(GameType.SURVIVAL);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        player.teleportTo(level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        List<String> asked = new ArrayList<>();
        Consumer<RegionProtectionEvent> listener = event -> {
            if (event.access().action().equals(RegionType.HARM) && event.access().target().orElse(null) == pig) {
                asked.add(event.allowed() ? "allowed" : "refused");
            }
        };
        MinecraftForge.EVENT_BUS.addListener(listener);
        Region peace = region(helper, PEACE, new BlockPos(0, 0, 0), new BlockPos(2, 4, 2));
        boolean hit = pig.hurt(level.damageSources().generic(), 1);
        pig.invulnerableTime = 0;
        boolean fall = ForgeHooks.onPlayerAttack(player, level.damageSources().fall(), 3);
        boolean kill = ForgeHooks.onPlayerAttack(player, level.damageSources().genericKill(), 3);
        space(helper).regions().remove(peace.id());
        boolean outside = pig.hurt(level.damageSources().generic(), 1);
        MinecraftForge.EVENT_BUS.unregister(listener);
        pig.discard();
        leave(helper, player);
        helper.assertTrue(!hit && !fall, "harmed in a peaceful region: pig " + hit + ", fall " + fall);
        helper.assertTrue(kill, "/kill was refused although the type lets it through");
        helper.assertTrue(outside, "nothing harms outside the region either");
        helper.assertTrue(asked.equals(List.of("refused")), "RegionProtectionEvent said " + asked);
        helper.succeed();
    }

    /** Une règle d'un mod décide du chevauchement avant les types, dans les deux sens. */
    @GameTest(template = "empty", batch = "protection_rules", timeoutTicks = 100)
    public static void aModRuleDecidesOverlaps(GameTestHelper helper) {
        RegionService regions = space(helper).regions();
        BlockPos at = helper.absolutePos(new BlockPos(1, 1, 1));
        List<Box> box = List.of(new Box(at.getX(), at.getY(), at.getZ(), at.getX() + 1, at.getY() + 1, at.getZ() + 1));
        Region first = regions.request(RegionGameTests.PLAIN).at(OVERWORLD, box).name(Label.literal("gt overlay 1"))
                .create();
        Region second = regions.request(RegionGameTests.PLAIN).at(OVERWORLD, box).name(Label.literal("gt overlay 2"))
                .create();
        regions.remove(second.id());
        regions.remove(first.id());
        Region shared = regions.request(RegionGameTests.SHARED).at(OVERWORLD, box).name(Label.literal("gt apart 1"))
                .create();
        String refused = "";
        try {
            regions.remove(regions.request(RegionGameTests.SHARED).at(OVERWORLD, box)
                    .name(Label.literal("gt apart 2")).create().id());
        } catch (SpaceRefusedException e) {
            refused = e.reason().path();
        }
        regions.remove(shared.id());
        helper.assertTrue(refused.equals("overlap"), "the rule did not keep two shared regions apart: " + refused);
        helper.succeed();
    }

    /**
     * Un opérateur passe d'ordinaire ; un type, ou le réglage {@code permissions.operator_bypass}, le soumet aux droits :
     * blocs, véhicules, poste de commande.
     */
    @GameTest(template = "empty", batch = "protection_bypass", timeoutTicks = 200)
    public static void operatorsMayBeHeldToTheRights(GameTestHelper helper) {
        Settings.reset();
        ServerLevel level = helper.getLevel();
        ServerPlayer operator = TestPlayers.connected(helper);
        level.getServer().getPlayerList().getOps()
                .add(new ServerOpListEntry(operator.getGameProfile(), 4, false));
        BlockPos inside = helper.absolutePos(new BlockPos(1, 1, 1));
        SpaceService space = space(helper);
        Owner absent = Owner.player(UUID.randomUUID());
        UUID ship = space.vessels().request(TestDeclarations.SHIP).owner(absent)
                .at(Destination.orbit(Id.parse("eriniumspace:home"))).create().id();
        UUID strict = space.vessels().request(NO_OPERATOR_SHIP).owner(absent)
                .at(Destination.orbit(Id.parse("eriniumspace:home"))).create().id();
        UUID[] regions = new UUID[1];
        List<String> problems = new ArrayList<>();
        Runnable done = () -> {
            space.vessels().remove(ship);
            space.vessels().remove(strict);
            level.getServer().getPlayerList().getOps().remove(operator.getGameProfile());
            leave(helper, operator);
        };
        regions[0] = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2)).id();
        if (!RegionProtection.mayModify(operator, level, inside)) {
            problems.add("the operator is refused by a plain region");
        }
        space.regions().remove(regions[0]);
        regions[0] = region(helper, NO_OPERATOR, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2)).id();
        if (RegionProtection.mayModify(operator, level, inside)) {
            problems.add("the operator passes a type that refuses operators");
        }
        space.regions().remove(regions[0]);
        if (!space.vessels().mayCommand(operator, ship) || space.vessels().mayCommand(operator, strict)) {
            problems.add("vessels: plain " + space.vessels().mayCommand(operator, ship) + ", strict "
                    + space.vessels().mayCommand(operator, strict));
        }
        helper.startSequence()
                .thenExecute(() -> Settings.hold(SpaceConfig.OPERATOR_BYPASS, false))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings not taken yet"))
                .thenIdle(2)
                .thenExecute(() -> {
                    regions[0] = region(helper, RegionGameTests.PLAIN, new BlockPos(0, 0, 0), new BlockPos(2, 2, 2))
                            .id();
                    if (RegionProtection.mayModify(operator, level, inside)) {
                        problems.add("operator_bypass false: the operator still builds");
                    }
                    space.regions().remove(regions[0]);
                    if (space.vessels().mayCommand(operator, ship)
                            || space.vessels().mayBoard(operator, ship, CrewMember.PASSENGER)) {
                        problems.add("operator_bypass false: the operator still commands or boards");
                    }
                    if (space.ownership().allows(operator, Optional.of(absent), new Id("eriniumspace", "build"))) {
                        problems.add("operator_bypass false: ownership().allows still lets the operator");
                    }
                    Settings.release(SpaceConfig.OPERATOR_BYPASS);
                    done.run();
                    helper.assertTrue(problems.isEmpty(), String.join("; ", problems));
                })
                .thenSucceed();
    }
}
