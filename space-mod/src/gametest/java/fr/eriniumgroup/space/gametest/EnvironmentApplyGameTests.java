package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceApi;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.client.LocalEnvironment;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.BreathRule;
import fr.eriniumgroup.space.api.environment.Respiration;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentExposureEvent;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.environment.EnvironmentProtection;
import fr.eriniumgroup.space.api.environment.EnvironmentRule;
import fr.eriniumgroup.space.api.environment.Exposure;
import fr.eriniumgroup.space.api.environment.Hazard;
import fr.eriniumgroup.space.api.environment.Subject;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.zones.SubjectKind;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.config.ApplyMode;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.network.SpaceNetwork;
import fr.eriniumgroup.space.server.SpaceServer;
import fr.eriniumgroup.space.server.environment.GravityApplier;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Ce que l'environnement fait aux êtres et aux objets : pesanteur, souffle, expositions et doses. Chaque essai a son
 * lot : les zones qu'il pose autour de sa structure toucheraient les voisins.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentApplyGameTests {
    private static final Id HOME = new Id(EriniumSpace.ID, "home");
    private static final Id LUNA = new Id(EriniumSpace.ID, "moon");
    private static final Id OVERWORLD = new Id("minecraft", "overworld");
    private static final Id OXYGEN = new Id(EriniumSpace.ID, "test_oxygen");
    private static final Id NEON = new Id(EriniumSpace.ID, "test_neon");
    private static final Id CARBON = new Id(EriniumSpace.ID, "test_carbon");
    private static final Id RECORDING = new Id(EriniumSpace.ID, "test_rule_recording");
    private static final Id BROKEN = new Id(EriniumSpace.ID, "test_rule_broken");
    private static final Id PROTECTION = new Id(EriniumSpace.ID, "test_protection");
    private static final ResourceKey<Level> MOON = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath(EriniumSpace.ID, "moon"));
    private static final int FAR_X = 1_000_000;
    private static final double EARTH = 9.81;
    private static final double LUNAR = 1.62;
    private static final double BASE = 0.08;

    /** Le facteur de la protection d'essai pour ce sujet ; {@code -42} : elle lève. */
    private static final Map<UUID, Double> FACTORS = new HashMap<>();
    private static final Map<UUID, List<Exposure>> RULED = new HashMap<>();
    private static final Map<UUID, List<Subject>> RULED_SUBJECTS = new HashMap<>();
    private static final List<UUID> BREAKS = new ArrayList<>();

    /** Les morts-vivants que la règle d'essai fait respirer, et les créatures à qui elle fait respirer le néon. */
    private static final Set<UUID> NEEDS_AIR = new HashSet<>();
    private static final Set<UUID> BREATHES_NEON = new HashSet<>();

    private static final Hazard SPORES = new Hazard(new Id(EriniumSpace.ID, "test_spores"));
    /** Les spores autour de chaque sujet. */
    private static final Map<UUID, Double> SPORED = new HashMap<>();

    /** Les entités que l'essai fait tomber. */
    private static final Set<UUID> FALLING = new HashSet<>();
    /** Les créatures que l'essai expose. */
    private static final Set<UUID> EXPOSED = new HashSet<>();

    static void declare(RegisterSpaceEvent event) {
        event.fallingEntities(new Id(EriniumSpace.ID, "test_falling"),
                entity -> FALLING.contains(entity.getUUID()) ? 0.04 : 0);
        event.exposedEntities(new Id(EriniumSpace.ID, "test_exposed"), creature -> EXPOSED.contains(creature.getUUID()));
        event.hazard(SPORES, (subject, here) -> SPORED.getOrDefault(subject.id(), 0.0));
        event.breathableGas(OXYGEN);
        event.breathRule(new BreathRule() {
            @Override
            public Id id() {
                return new Id(EriniumSpace.ID, "test_breath");
            }

            @Override
            public Respiration breath(LivingEntity entity, Environment environment, Respiration usual) {
                if (NEEDS_AIR.contains(entity.getUUID())) {
                    return usual.withNeedsAir(true);
                }
                return BREATHES_NEON.contains(entity.getUUID()) ? usual.withGases(Set.of(NEON)) : usual;
            }
        });
        event.environmentRule(new EnvironmentRule() {
            @Override
            public Id id() {
                return RECORDING;
            }

            @Override
            public void apply(Subject subject, Environment environment, Exposure exposure) {
                RULED.computeIfAbsent(subject.id(), id -> new ArrayList<>()).add(exposure);
                RULED_SUBJECTS.computeIfAbsent(subject.id(), id -> new ArrayList<>()).add(subject);
            }
        });
        event.environmentRule(new EnvironmentRule() {
            @Override
            public Id id() {
                return BROKEN;
            }

            @Override
            public void apply(Subject subject, Environment environment, Exposure exposure) {
                if (BREAKS.contains(subject.id())) {
                    throw new IllegalStateException("broken rule");
                }
            }
        });
        event.environmentProtection(new EnvironmentProtection() {
            @Override
            public Id id() {
                return PROTECTION;
            }

            @Override
            public double factor(Entity entity, Hazard hazard) {
                return of(entity.getUUID());
            }

            @Override
            public double factor(Subject subject, Hazard hazard) {
                return of(subject.id());
            }

            private double of(UUID who) {
                double factor = FACTORS.getOrDefault(who, 1.0);
                if (factor == -42) {
                    throw new IllegalStateException("broken protection");
                }
                return factor;
            }
        });
    }

    // Outils

    /** Une exception dans une séquence ferait tomber le serveur : tout devient un échec de l'essai. */
    static Runnable guard(Runnable action) {
        return () -> {
            try {
                action.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | AssertionError e) {
                EriniumSpace.LOGGER.error("environment apply test", e);
                throw new GameTestAssertException(String.valueOf(e));
            }
        };
    }

    static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    static SpaceService space(GameTestHelper helper) {
        return SpaceApi.require(server(helper));
    }

    static ServerLevel overworld(GameTestHelper helper) {
        return server(helper).overworld();
    }

    static CompoundTag data(String key, double value) {
        CompoundTag data = new CompoundTag();
        data.putDouble(key, value);
        return data;
    }

    private static CompoundTag air(double pressure, Id gas, double share) {
        CompoundTag data = data("pressure", pressure);
        CompoundTag composition = new CompoundTag();
        if (gas != null) {
            composition.putDouble(gas.toString(), share);
        }
        data.put("composition", composition);
        return data;
    }

    static CompoundTag vacuum() {
        return air(0, null, 0);
    }

    static Anchor inWorld(Vec3 at) {
        return new Anchor(Ref.level(OVERWORLD), Motion.fixed(at.x, at.y, at.z));
    }

    private static Anchor inSpace(double x, double y, double z) {
        return new Anchor(Ref.body(HOME), Motion.fixed(x, y, z));
    }

    /** Une zone de conditions propres de ces côtés, centrée ici, dans l'Overworld. */
    static Zone zone(GameTestHelper helper, Vec3 at, double sizeX, double sizeY, double sizeZ,
            CompoundTag data) {
        return space(helper).zones().create(EnvironmentOverride.TYPE, inWorld(at),
                ZoneShapes.box(sizeX, sizeY, sizeZ), data);
    }

    static void remove(GameTestHelper helper, Zone... zones) {
        for (Zone zone : zones) {
            if (zone != null && space(helper).zones().get(zone.id()).isPresent()) {
                space(helper).zones().remove(zone.id());
            }
        }
    }

    /** Une place à soi, loin de tout, en plein ciel : ni eau ni roche. */
    static Vec3 spot(GameTestHelper helper, int test) {
        return new Vec3(FAR_X + test * 1000 + 0.5, 200, 0.5);
    }

    /**
     * Le sol du milieu du chunk de la structure, qui tourne : la structure elle-même est sous terre, et un chunk voisin
     * ne tourne pas. Les colonnes d'essai restent à moins de 7 blocs de là, dans le chunk.
     */
    private static Vec3 surface(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos structure = helper.absolutePos(BlockPos.ZERO);
        int x = (structure.getX() & ~15) + 8;
        int z = (structure.getZ() & ~15) + 8;
        level.getChunk(x >> 4, z >> 4);
        return new Vec3(x + 0.5, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z + 0.5);
    }

    /** Un joueur d'essai en survie, qui reste où on le pose : {@code doTick} le ferait tomber hors de sa zone. */
    static ServerPlayer survivor(GameTestHelper helper, ServerLevel level, Vec3 at) {
        ServerPlayer player = TestPlayers.connected(helper);
        player.setGameMode(GameType.SURVIVAL);
        player.setNoGravity(true);
        player.teleportTo(level, at.x, at.y, at.z, 0, 0);
        return player;
    }

    static void leave(ServerPlayer... players) {
        for (ServerPlayer player : players) {
            if (player != null && player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                player.server.getPlayerList().remove(player);
            }
            if (player != null) {
                // Ce que la règle d'essai a vu garde le joueur lui-même : cent joueurs partis pesaient 250 Mio.
                RULED_SUBJECTS.remove(player.getUUID());
            }
        }
    }

    private static Mob mob(ServerLevel level, EntityType<? extends Mob> type, Vec3 at) {
        Mob mob = type.create(level);
        mob.moveTo(at.x, at.y, at.z, 0, 0);
        mob.setPersistenceRequired();
        level.addFreshEntity(mob);
        return mob;
    }

    static double weight(LivingEntity entity) {
        return entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get()).getValue();
    }

    static boolean weighsAsOnTheMoon(LivingEntity entity) {
        return Math.abs(weight(entity) - BASE * LUNAR / EARTH) < 1e-6;
    }

    static boolean weighsAsUsual(LivingEntity entity) {
        return Math.abs(weight(entity) - BASE) < 1e-9
                && entity.getAttribute(ForgeMod.ENTITY_GRAVITY.get()).getModifiers().isEmpty();
    }

    static double dose(GameTestHelper helper, UUID who) {
        return space(helper).environment().dose(who);
    }

    private static void declare(SpaceService space, Id body) {
        space.bodies().put(BodyEnvironment.KEY.set(space.universe().body(body).orElseThrow().toBuilder(),
                BodyEnvironment.builder().build()).build());
    }

    /** Les réglages d'origine : un essai tombé ne laisse rien au suivant. */
    private static void fresh() {
        Settings.reset();
        FACTORS.clear();
        RULED.clear();
        RULED_SUBJECTS.clear();
        BREAKS.clear();
    }

    /**
     * Le {@code i}-ième de deux mille objets, chacun dans son bloc : empilés, ils liraient tous la même mémoire des
     * conditions. Une épée ne se rassemble pas avec sa voisine : deux mille entités restent.
     */
    private static ItemEntity scattered(ServerLevel level, Vec3 ground, int i) {
        return new ItemEntity(level, ground.x - 7 + i % 14, ground.y + 20 + i / 196, ground.z - 7 + i / 14 % 14,
                new ItemStack(Items.WOODEN_SWORD), 0, 0, 0);
    }

    // Pesanteur

    @GameTest(template = "empty", batch = "envApplyFall", timeoutTicks = 200)
    public static void lowGravityLetsAPlayerFallSlower(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Vec3 high = ground.add(0, 40, 0);
        Vec3 control = high.add(6, 0, 0);
        Zone[] zone = new Zone[1];
        Mob[] pig = new Mob[2];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] start = new double[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground.add(0, 25, 0), 7, 60, 7, data("gravity", LUNAR));
                    pig[0] = mob(level, EntityType.PIG, high);
                    pig[1] = mob(level, EntityType.PIG, control);
                    for (Mob each : pig) {
                        each.setNoGravity(true);
                    }
                    player[0] = survivor(helper, level, high.add(2, 0, 0));
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsOnTheMoon(player[0]), "the player weighs " + weight(player[0]));
                    helper.assertTrue(weighsAsOnTheMoon(pig[0]), "the pig weighs " + weight(pig[0]));
                    helper.assertTrue(weighsAsUsual(pig[1]), "the pig outside weighs " + weight(pig[1]));
                    pig[0].setPos(high);
                    pig[1].setPos(control);
                    for (int i = 0; i < 2; i++) {
                        pig[i].setDeltaMovement(Vec3.ZERO);
                        pig[i].setNoGravity(false);
                        start[i] = pig[i].getY();
                    }
                }))
                .thenIdle(20)
                .thenExecute(guard(() -> {
                    double slow = start[0] - pig[0].getY();
                    double usual = start[1] - pig[1].getY();
                    EriniumSpace.LOGGER.info("env apply: in 20 ticks a pig falls {} blocks on the moon and {} outside",
                            slow, usual);
                    remove(helper, zone[0]);
                    pig[0].discard();
                    pig[1].discard();
                    leave(player[0]);
                    helper.assertTrue(usual > 5, "the control only falls " + usual);
                    helper.assertTrue(slow > 0.5 && slow < usual * 0.35, "falls " + slow + " against " + usual);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyFallDamage", timeoutTicks = 200)
    public static void fallDamageFollowsTheLocalGravity(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Mob[] pig = new Mob[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 7, 7, 7, data("gravity", LUNAR));
                    pig[0] = mob(level, EntityType.PIG, ground);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    float[] light = ForgeHooks.onLivingFall(pig[0], 20, 1);
                    helper.assertTrue(light != null && Math.abs(light[0] - 20 * LUNAR / EARTH) < 0.01,
                            "a fall of 20 blocks on the moon counts " + (light == null ? "nothing" : light[0]));
                    Settings.hold(SpaceConfig.GRAVITY_FALL_DAMAGE, false);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    float[] heavy = ForgeHooks.onLivingFall(pig[0], 20, 1);
                    Settings.reset();
                    remove(helper, zone[0]);
                    pig[0].discard();
                    helper.assertTrue(heavy != null && heavy[0] == 20, "with the setting off the fall counts "
                            + (heavy == null ? "nothing" : heavy[0]));
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyLeave", timeoutTicks = 200)
    public static void theModifierIsRemovedWhenTheZoneIsLeft(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 1);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 7, 7, 7, data("gravity", LUNAR));
                    player[0] = survivor(helper, overworld(helper), at);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsOnTheMoon(player[0]), "the player weighs " + weight(player[0]));
                    player[0].teleportTo(overworld(helper), at.x + 50, at.y, at.z, 0, 0);
                }))
                .thenIdle(12)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsUsual(player[0]), "out of the zone the player weighs "
                            + weight(player[0]));
                    player[0].teleportTo(overworld(helper), at.x, at.y, at.z, 0, 0);
                }))
                .thenIdle(12)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsOnTheMoon(player[0]), "back in, the player weighs " + weight(player[0]));
                    remove(helper, zone[0]);
                }))
                .thenIdle(12)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsUsual(player[0]), "the zone gone, the player weighs "
                            + weight(player[0]));
                    leave(player[0]);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyGone", timeoutTicks = 300)
    public static void theModifierIsRemovedOnDisconnectDeathAndWorldChange(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 2);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("gravity", LUNAR));
                    for (int i = 0; i < 3; i++) {
                        player[i] = survivor(helper, overworld(helper), at.add(i - 1, 0, 0));
                    }
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    for (ServerPlayer each : player) {
                        helper.assertTrue(weighsAsOnTheMoon(each), "a player weighs " + weight(each));
                    }
                    ServerPlayer gone = player[0];
                    leave(gone);
                    helper.assertTrue(weighsAsUsual(gone), "disconnected, weighs " + weight(gone));

                    ServerPlayer dead = player[1];
                    dead.kill();
                    player[1] = server(helper).getPlayerList().respawn(dead, false);
                    player[1].connection.player = player[1];
                    helper.assertTrue(weighsAsUsual(dead), "the dead body weighs " + weight(dead));
                    helper.assertTrue(weighsAsUsual(player[1]), "respawned, weighs " + weight(player[1]));

                    ServerPlayer traveller = player[2];
                    traveller.teleportTo(server(helper).getLevel(Level.NETHER), 0.5, 100, 0.5, 0, 0);
                    helper.assertTrue(weighsAsUsual(traveller), "in the Nether, weighs " + weight(traveller));
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsUsual(player[2]), "later in the Nether, weighs " + weight(player[2]));
                    remove(helper, zone[0]);
                    leave(player[1], player[2]);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyOff", timeoutTicks = 300)
    public static void noModifierRemainsWhenTheSettingIsTurnedOff(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Mob[] pig = new Mob[1];
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 9, 9, 9, data("gravity", LUNAR));
                    pig[0] = mob(level, EntityType.PIG, ground);
                    player[0] = survivor(helper, level, ground);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsOnTheMoon(pig[0]) && weighsAsOnTheMoon(player[0]), "not applied first: "
                            + weight(pig[0]) + " " + weight(player[0]));
                    Settings.hold(SpaceConfig.APPLY_GRAVITY, ApplyMode.OFF);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    boolean off = weighsAsUsual(pig[0]) && weighsAsUsual(player[0]);
                    String weights = weight(pig[0]) + " " + weight(player[0]);
                    Settings.reset();
                    remove(helper, zone[0]);
                    pig[0].discard();
                    leave(player[0]);
                    helper.assertTrue(off, "turned off, they weigh " + weights);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyObjects", timeoutTicks = 200)
    public static void aNonLivingEntityFallsWithTheLocalGravity(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Entity[][] things = new Entity[2][3];
        double[][] start = new double[2][3];
        helper.startSequence()
                .thenExecute(guard(() -> zone[0] = zone(helper, ground.add(0, 25, 0), 5, 70, 9, data("gravity", LUNAR))))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    for (int side = 0; side < 2; side++) {
                        Vec3 high = ground.add(side == 0 ? 0 : 6, 40, 0);
                        ItemEntity item = new ItemEntity(level, high.x, high.y, high.z - 2,
                                new ItemStack(Items.STICK), 0, 0, 0);
                        level.addFreshEntity(item);
                        Arrow arrow = new Arrow(level, high.x, high.y, high.z);
                        level.addFreshEntity(arrow);
                        BlockPos block = BlockPos.containing(high.x, high.y, high.z + 2);
                        things[side] = new Entity[] {item, arrow,
                                FallingBlockEntity.fall(level, block, Blocks.SAND.defaultBlockState())};
                        for (int i = 0; i < 3; i++) {
                            start[side][i] = things[side][i].getY();
                        }
                    }
                }))
                .thenIdle(20)
                .thenExecute(guard(() -> {
                    List<String> wrong = new ArrayList<>();
                    for (int i = 0; i < 3; i++) {
                        double slow = start[0][i] - things[0][i].getY();
                        double usual = start[1][i] - things[1][i].getY();
                        String name = things[0][i].getType().getDescriptionId();
                        EriniumSpace.LOGGER.info("env apply: in 20 ticks {} falls {} on the moon and {} outside", name,
                                slow, usual);
                        double ratio = slow / usual;
                        if (!(usual > 3) || Math.abs(ratio - LUNAR / EARTH) > 0.08) {
                            wrong.add(name + " falls " + slow + " against " + usual);
                        }
                        things[0][i].discard();
                        things[1][i].discard();
                    }
                    remove(helper, zone[0]);
                    helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyUpwards", timeoutTicks = 300)
    public static void negativeGravityLiftsWhatRestsOnTheGround(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        // Un sol à lui, en l'air : ce que d'autres essais ont creusé ou mouillé en bas n'y change rien.
        Vec3 ground = surface(helper).add(0, 24, 0);
        List<BlockPos> floor = BlockPos.betweenClosedStream(BlockPos.containing(ground).offset(-3, -1, -3),
                BlockPos.containing(ground).offset(3, -1, 3)).map(BlockPos::immutable).toList();
        floor.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
        Zone[] zone = new Zone[1];
        Entity[] things = new Entity[2];
        double[] rest = new double[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    ItemEntity item = new ItemEntity(level, ground.x + 2, ground.y + 0.5, ground.z,
                            new ItemStack(Items.STICK), 0, 0, 0);
                    level.addFreshEntity(item);
                    things[0] = item;
                    things[1] = mob(level, EntityType.PIG, ground.add(-2, 0, 0));
                }))
                .thenWaitUntil(() -> helper.assertTrue(things[0].onGround() && things[1].onGround(),
                        "they should rest on the ground first: item " + (things[0].getY() - ground.y) + " "
                                + things[0].onGround() + ", pig " + (things[1].getY() - ground.y) + " "
                                + things[1].onGround() + ", ticked " + things[0].tickCount))
                .thenExecute(guard(() -> {
                    rest[0] = things[0].getY();
                    rest[1] = things[1].getY();
                    zone[0] = zone(helper, ground.add(0, 10, 0), 9, 40, 9, data("gravity", -EARTH));
                }))
                .thenIdle(30)
                .thenExecute(guard(() -> {
                    double item = things[0].getY() - rest[0];
                    double pig = things[1].getY() - rest[1];
                    remove(helper, zone[0]);
                    things[0].discard();
                    things[1].discard();
                    floor.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
                    helper.assertTrue(item > 1 && pig > 1, "the item rose " + item + " from " + (rest[0] - ground.y)
                            + " and the pig " + pig + " from " + (rest[1] - ground.y));
                }))
                .thenSucceed();
    }

    /** Une flèche plantée ne doit pas accumuler de vitesse : libérée, elle tombe, elle ne s'envole pas. */
    @GameTest(template = "empty", batch = "envApplyStuck", timeoutTicks = 300)
    public static void anArrowInTheGroundIsNotPushed(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 base = surface(helper);
        BlockPos stone = BlockPos.containing(base.add(0, 20, 0));
        Zone[] zone = new Zone[1];
        Arrow[] arrow = new Arrow[1];
        double[] stuck = new double[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    level.setBlockAndUpdate(stone, Blocks.STONE.defaultBlockState());
                    zone[0] = zone(helper, base.add(0, 20, 0), 7, 40, 7, data("gravity", LUNAR));
                    arrow[0] = new Arrow(level, stone.getX() + 0.5, stone.getY() + 2.5, stone.getZ() + 0.5);
                    arrow[0].setDeltaMovement(0, -1, 0);
                    level.addFreshEntity(arrow[0]);
                }))
                .thenIdle(60)
                .thenExecute(guard(() -> {
                    stuck[0] = arrow[0].getY();
                    helper.assertTrue(stuck[0] > stone.getY() + 0.5 && stuck[0] < stone.getY() + 1.5,
                            "the arrow is not stuck in the block: " + stuck[0]);
                    level.setBlockAndUpdate(stone, Blocks.AIR.defaultBlockState());
                }))
                .thenExecuteFor(10, guard(() -> helper.assertTrue(arrow[0].getY() < stuck[0] + 0.001,
                        "the freed arrow flies up: " + arrow[0].getY() + " from " + stuck[0])))
                .thenExecute(guard(() -> {
                    double now = arrow[0].getY();
                    arrow[0].discard();
                    remove(helper, zone[0]);
                    helper.assertTrue(now < stuck[0] - 0.2, "the freed arrow does not fall: " + now);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyBudget", timeoutTicks = 400)
    public static void theSweepNeverExceedsItsBudget(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        List<ItemEntity> items = new ArrayList<>();
        int[] most = new int[1];
        Settings.hold(SpaceConfig.MAX_ENTITIES_PER_TICK, 100);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                // Le balayage lu au tick du réglage est celui d'avant : il a gardé l'ancien budget.
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground.add(0, 10, 0), 17, 60, 17, data("gravity", LUNAR));
                    for (int i = 0; i < 2000; i++) {
                        ItemEntity item = scattered(level, ground, i);
                        level.addFreshEntity(item);
                        items.add(item);
                    }
                }))
                // Rien n'est jugé avant le ménage : un essai tombé qui laisse deux mille objets fige toute la passe.
                .thenExecuteFor(40, guard(() -> most[0] = Math.max(most[0], SpaceServer.get().sweepVisits())))
                .thenExecute(guard(() -> {
                    items.forEach(Entity::discard);
                    remove(helper, zone[0]);
                    Settings.reset();
                    helper.assertTrue(most[0] == 100, "the most entities looked at in one tick is " + most[0]);
                }))
                .thenSucceed();
    }

    /** Une étiquette de type d'entité : ce qu'un mod conduit lui-même n'est pas touché. */
    @GameTest(template = "empty", batch = "envApplyTag", timeoutTicks = 200)
    public static void aTaggedTypeKeepsItsGravity(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Mob[] mobs = new Mob[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 9, 9, 9, data("gravity", LUNAR));
                    mobs[0] = mob(level, EntityType.PANDA, ground);
                    mobs[1] = mob(level, EntityType.PIG, ground);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    boolean kept = weighsAsUsual(mobs[0]);
                    boolean changed = weighsAsOnTheMoon(mobs[1]);
                    mobs[0].discard();
                    mobs[1].discard();
                    remove(helper, zone[0]);
                    helper.assertTrue(changed, "the pig is not on the moon");
                    helper.assertTrue(kept, "the tagged panda was changed");
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyDeclared", timeoutTicks = 300)
    public static void autoTurnsOnWhenABodyDeclaresItsEnvironment(GameTestHelper helper) {
        fresh();
        ServerLevel moon = server(helper).getLevel(MOON);
        ServerPlayer[] player = new ServerPlayer[1];
        SpaceService space = space(helper);
        helper.startSequence()
                .thenExecute(guard(() -> player[0] = survivor(helper, moon, new Vec3(0.5, moon.getSeaLevel(), 0.5))))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsUsual(player[0]), "nothing is declared, the player weighs "
                            + weight(player[0]));
                    declare(space, HOME);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    // Un autre astre déclare : celui-ci reste tel qu'il est.
                    double elsewhere = weight(player[0]);
                    boolean usual = weighsAsUsual(player[0]);
                    declare(space, LUNA);
                    helper.assertTrue(usual, "another body declares its environment, the player weighs " + elsewhere);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    double weighs = weight(player[0]);
                    space.bodies().reset(HOME);
                    space.bodies().reset(LUNA);
                    helper.assertTrue(weighs < BASE * 0.2, "its body declares its environment, the player weighs "
                            + weighs);
                }))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    helper.assertTrue(weighsAsUsual(player[0]), "the declaration gone, the player weighs "
                            + weight(player[0]));
                    Settings.hold(SpaceConfig.APPLY_GRAVITY, ApplyMode.ON);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(15)
                .thenExecute(guard(() -> {
                    double on = weight(player[0]);
                    Settings.reset();
                    leave(player[0]);
                    helper.assertTrue(on < BASE * 0.2, "with ON the player weighs " + on);
                }))
                .thenSucceed();
    }

    /** Là où aucune couche ne dit rien, les zéros des conditions n'atteignent personne : ni poids, ni air, ni dose. */
    @GameTest(template = "empty", batch = "envApplySilent", timeoutTicks = 300)
    public static void aPlaceNobodySpeaksOfIsLeftAsItIs(GameTestHelper helper) {
        fresh();
        ServerLevel nether = server(helper).getLevel(Level.NETHER);
        Vec3 at = spot(helper, 16);
        BlockPos pos = BlockPos.containing(at);
        ServerPlayer[] player = new ServerPlayer[1];
        Mob[] pig = new Mob[1];
        nether.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true);
        nether.getChunk(pos);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    player[0] = survivor(helper, nether, at);
                    pig[0] = mob(nether, EntityType.PIG, at.add(2, 0, 0));
                    pig[0].setNoAi(true);
                    pig[0].setNoGravity(true);
                }))
                .thenExecuteFor(40, guard(() -> player[0].doTick()))
                .thenExecute(guard(() -> {
                    String weights = weight(player[0]) + " " + weight(pig[0]);
                    boolean usual = weighsAsUsual(player[0]) && weighsAsUsual(pig[0]);
                    int air = player[0].getAirSupply();
                    UUID who = player[0].getUUID();
                    double dose = dose(helper, who);
                    List<Exposure> ruled = RULED.getOrDefault(who, List.of());
                    leave(player[0]);
                    pig[0].discard();
                    nether.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false);
                    helper.assertTrue(usual, "the player and the pig weigh " + weights);
                    helper.assertTrue(air == 300, "the air supply is " + air);
                    helper.assertTrue(dose == 0 && ruled.isEmpty(), "dose " + dose + ", heard " + ruled);
                }))
                .thenSucceed();
    }

    // Souffle

    @GameTest(template = "empty", batch = "envApplyBreath", timeoutTicks = 300)
    public static void aPlayerWithoutOxygenStopsBreathing(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 3);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, vacuum());
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(100, 0, 0));
                    player[2] = survivor(helper, overworld(helper), at.add(1, 0, 0));
                    player[2].setGameMode(GameType.CREATIVE);
                }))
                .thenExecuteFor(60, guard(() -> {
                    for (ServerPlayer each : player) {
                        each.doTick();
                    }
                }))
                .thenExecute(guard(() -> {
                    int[] air = {player[0].getAirSupply(), player[1].getAirSupply(), player[2].getAirSupply()};
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(air[0] < 260, "in the vacuum the air supply is " + air[0]);
                    helper.assertTrue(air[1] == 300, "outside the air supply is " + air[1]);
                    helper.assertTrue(air[2] == 300, "in creative the air supply is " + air[2]);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyRoom", timeoutTicks = 400)
    public static void aSealedRoomLetsThePlayerBreathe(GameTestHelper helper) {
        fresh();
        ServerLevel level = overworld(helper);
        BlockPos first = BlockPos.containing(spot(helper, 4)).atY(200);
        BlockPos middle = first.offset(2, 2, 2);
        Zone[] zone = new Zone[2];
        ServerPlayer[] player = new ServerPlayer[2];
        level.setChunkForced(first.getX() >> 4, first.getZ() >> 4, true);
        for (BlockPos pos : BlockPos.betweenClosed(first.offset(-1, -1, -1), first.offset(5, 5, 5))) {
            boolean inside = pos.getX() >= first.getX() && pos.getX() < first.getX() + 5 && pos.getY() >= first.getY()
                    && pos.getY() < first.getY() + 5 && pos.getZ() >= first.getZ() && pos.getZ() < first.getZ() + 5;
            Block block = inside ? Blocks.AIR : Blocks.STONE;
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, Vec3.atCenterOf(middle), 40, 40, 40, vacuum());
                    zone[1] = space(helper).volumes().pressurize(level, middle, Environment.builder().gravity(EARTH)
                            .pressure(101.3).temperature(293).gas(OXYGEN, 0.21).build());
                    player[0] = survivor(helper, level, Vec3.atBottomCenterOf(middle.below(2)));
                    player[1] = survivor(helper, level, Vec3.atBottomCenterOf(middle.offset(10, -2, 0)));
                }))
                .thenExecuteFor(60, guard(() -> {
                    player[0].doTick();
                    player[1].doTick();
                }))
                .thenExecute(guard(() -> {
                    int inside = player[0].getAirSupply();
                    int outside = player[1].getAirSupply();
                    leave(player);
                    remove(helper, zone);
                    level.setChunkForced(first.getX() >> 4, first.getZ() >> 4, false);
                    helper.assertTrue(inside == 300, "in the sealed room the air supply is " + inside);
                    helper.assertTrue(outside < 260, "outside it the air supply is " + outside);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyGases", timeoutTicks = 400)
    public static void onlyEnoughOfABreathableGasKeepsAPlayerAlive(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 5);
        List<CompoundTag> airs = List.of(air(101, OXYGEN, 0.21), air(101, OXYGEN, 0.05), air(101, CARBON, 1),
                air(101, NEON, 1), data("pressure", 101), air(5, OXYGEN, 1));
        Zone[] zone = new Zone[airs.size()];
        ServerPlayer[] player = new ServerPlayer[airs.size()];
        Settings.hold(SpaceConfig.BREATH_GASES, List.of(NEON.toString()));
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenExecute(guard(() -> {
                    for (int i = 0; i < airs.size(); i++) {
                        zone[i] = zone(helper, at.add(100 * i, 0, 0), 9, 9, 9, airs.get(i));
                        player[i] = survivor(helper, overworld(helper), at.add(100 * i, 0, 0));
                    }
                }))
                .thenExecuteFor(50, guard(() -> {
                    for (ServerPlayer each : player) {
                        each.doTick();
                    }
                }))
                .thenExecute(guard(() -> {
                    List<Boolean> breathes = new ArrayList<>();
                    for (ServerPlayer each : player) {
                        breathes.add(each.getAirSupply() == 300);
                    }
                    leave(player);
                    remove(helper, zone);
                    Settings.reset();
                    // Assez d'oxygène, trop peu, aucun gaz connu, un gaz du réglage, composition tue, pression trop basse.
                    helper.assertTrue(breathes.equals(List.of(true, false, false, true, true, false)),
                            "who breathes: " + breathes);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyCreatures", timeoutTicks = 300)
    public static void creaturesSuffocateButNotTheUndeadNorTheTagged(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Mob[] mobs = new Mob[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 11, 11, 11, vacuum());
                    mobs[0] = mob(level, EntityType.PIG, ground);
                    mobs[1] = mob(level, EntityType.ZOMBIE, ground);
                    mobs[2] = mob(level, EntityType.GOAT, ground);
                    for (Mob each : mobs) {
                        each.setNoAi(true);
                    }
                }))
                .thenIdle(60)
                .thenExecute(guard(() -> {
                    int[] air = {mobs[0].getAirSupply(), mobs[1].getAirSupply(), mobs[2].getAirSupply()};
                    for (Mob each : mobs) {
                        each.discard();
                    }
                    remove(helper, zone[0]);
                    helper.assertTrue(air[0] < 260, "the pig has " + air[0] + " air");
                    helper.assertTrue(air[1] == 300, "the zombie has " + air[1] + " air");
                    helper.assertTrue(air[2] == 300, "the tagged goat has " + air[2] + " air");
                }))
                .thenSucceed();
    }

    /**
     * Un mod dit qui respire et quoi : ses morts-vivants suffoquent, son extraterrestre vit du néon. L'étiquette
     * {@code eriniumspace:needs_air} fait de même sans code.
     */
    @GameTest(template = "empty", batch = "envApplyBreathRules", timeoutTicks = 300)
    public static void aModDecidesWhoBreathesAndWhat(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Vec3 above = ground.add(0, 20, 0);
        Zone[] zone = new Zone[2];
        Mob[] mobs = new Mob[5];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 11, 11, 11, vacuum());
                    zone[1] = zone(helper, above, 11, 11, 11, air(101.3, NEON, 1));
                    mobs[0] = mob(level, EntityType.ZOMBIE, ground);
                    mobs[1] = mob(level, EntityType.HUSK, ground);
                    mobs[2] = mob(level, EntityType.SKELETON, ground);
                    mobs[3] = mob(level, EntityType.PIG, above);
                    mobs[4] = mob(level, EntityType.PIG, above.add(1, 0, 0));
                    NEEDS_AIR.add(mobs[0].getUUID());
                    BREATHES_NEON.add(mobs[3].getUUID());
                    for (Mob each : mobs) {
                        each.setNoAi(true);
                        each.setNoGravity(true);
                    }
                }))
                .thenIdle(60)
                .thenExecute(guard(() -> {
                    int[] air = java.util.Arrays.stream(mobs).mapToInt(Mob::getAirSupply).toArray();
                    for (Mob each : mobs) {
                        each.discard();
                    }
                    remove(helper, zone);
                    NEEDS_AIR.clear();
                    BREATHES_NEON.clear();
                    String all = java.util.Arrays.toString(air);
                    helper.assertTrue(air[0] < 260, "the zombie the rule makes breathe: " + all);
                    helper.assertTrue(air[1] < 260, "the tagged husk: " + all);
                    helper.assertTrue(air[2] == 300, "the skeleton, which nothing changes: " + all);
                    helper.assertTrue(air[3] == 300, "the pig that breathes neon: " + all);
                    helper.assertTrue(air[4] < 260, "the pig that does not: " + all);
                }))
                .thenSucceed();
    }

    // Expositions et doses

    /**
     * Une créature désignée par un mod, ou par l'étiquette {@code eriniumspace:exposed}, est exposée et prend sa dose ;
     * les autres non.
     */
    @GameTest(template = "empty", batch = "envApplyExposed", timeoutTicks = 300)
    public static void aModExposesOtherCreatures(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        Mob[] mobs = new Mob[3];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground, 11, 11, 11, data("radiation", 3600));
                    mobs[0] = mob(level, EntityType.PIG, ground);
                    mobs[1] = mob(level, EntityType.COW, ground);
                    mobs[2] = mob(level, EntityType.LLAMA, ground);
                    EXPOSED.add(mobs[0].getUUID());
                    for (Mob each : mobs) {
                        each.setNoAi(true);
                    }
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    double[] doses = java.util.Arrays.stream(mobs).mapToDouble(mob -> dose(helper, mob.getUUID()))
                            .toArray();
                    boolean told = RULED_SUBJECTS.getOrDefault(mobs[0].getUUID(), List.of()).stream()
                            .anyMatch(subject -> subject.kind() == SubjectKind.ENTITY
                                    && subject.entity().orElse(null) == mobs[0] && subject.player().isEmpty());
                    for (Mob each : mobs) {
                        each.discard();
                    }
                    remove(helper, zone[0]);
                    EXPOSED.clear();
                    String all = java.util.Arrays.toString(doses);
                    helper.assertTrue(doses[0] > 0 && told, "the designated pig: " + all + " told " + told);
                    helper.assertTrue(doses[1] == 0, "the cow nobody designates: " + all);
                    helper.assertTrue(doses[2] > 0, "the tagged llama: " + all);
                }))
                .thenSucceed();
    }

    /**
     * Un bateau désigné par un mod et un wagonnet étiqueté pèsent comme le lieu le dit, et le client en est averti ; un
     * bateau que rien ne désigne tombe comme sur Terre.
     */
    @GameTest(template = "empty", batch = "envApplyFalling", timeoutTicks = 300)
    public static void aModMakesItsEntitiesFall(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 above = surface(helper).add(0, 20, 0);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[1];
        Entity[] things = new Entity[3];
        List<SpaceNetwork.EntityGravity> sent = new ArrayList<>();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, above, 13, 13, 13, data("gravity", 0));
                    player[0] = survivor(helper, level, above.add(0, 0, 4));
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    things[0] = EntityType.BOAT.create(level);
                    things[1] = EntityType.CHEST_MINECART.create(level);
                    things[2] = EntityType.BOAT.create(level);
                    FALLING.add(things[0].getUUID());
                    for (int i = 0; i < things.length; i++) {
                        things[i].moveTo(above.x + 3 * (i - 1), above.y, above.z, 0, 0);
                        level.addFreshEntity(things[i]);
                    }
                }))
                .thenIdle(10)
                .thenExecute(guard(() -> {
                    double[] fell = java.util.Arrays.stream(things).mapToDouble(thing -> above.y - thing.getY())
                            .toArray();
                    EmbeddedChannel channel = (EmbeddedChannel) player[0].connection.connection.channel();
                    channel.runPendingTasks();
                    Object message;
                    while ((message = channel.readOutbound()) != null) {
                        if (message instanceof ClientboundCustomPayloadPacket payload) {
                            SpaceNetwork.entityGravity(payload.getIdentifier(), payload.getData()).ifPresent(sent::add);
                        }
                    }
                    int boat = things[0].getId();
                    for (Entity thing : things) {
                        thing.discard();
                    }
                    leave(player);
                    remove(helper, zone[0]);
                    FALLING.clear();
                    String all = java.util.Arrays.toString(fell);
                    helper.assertTrue(fell[0] < 1 && fell[1] < 1, "designated and tagged fell " + all);
                    helper.assertTrue(fell[2] > 1.5, "the other boat fell " + all);
                    helper.assertTrue(sent.stream().anyMatch(one -> one.entity() == boat && one.ratio() == 0),
                            "the client was told " + sent);
                }))
                .thenSucceed();
    }

    /**
     * Un bateau qu'un joueur conduit est calculé par son client : le serveur dit la pesanteur et ne pousse pas, sans quoi
     * ses envois de vitesse troubleraient la conduite.
     */
    @GameTest(template = "empty", batch = "envApplyDriven", timeoutTicks = 300)
    public static void aDrivenBoatIsLeftToItsDriver(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 above = surface(helper).add(0, 30, 0);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[1];
        Entity[] boat = new Entity[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, above, 13, 13, 13, data("gravity", 1));
                    player[0] = survivor(helper, level, above);
                    boat[0] = EntityType.BOAT.create(level);
                    FALLING.add(boat[0].getUUID());
                    boat[0].moveTo(above.x, above.y, above.z, 0, 0);
                    level.addFreshEntity(boat[0]);
                    helper.assertTrue(player[0].startRiding(boat[0], true), "not riding");
                }))
                .thenIdle(20)
                .thenExecute(guard(() -> {
                    EmbeddedChannel channel = (EmbeddedChannel) player[0].connection.connection.channel();
                    channel.runPendingTasks();
                    List<Object> pushed = new ArrayList<>();
                    boolean told = false;
                    Object message;
                    while ((message = channel.readOutbound()) != null) {
                        if (message instanceof ClientboundSetEntityMotionPacket motion
                                && motion.getId() == boat[0].getId() && motion.getYa() != 0) {
                            pushed.add(motion.getYa());
                        }
                        if (message instanceof ClientboundCustomPayloadPacket payload) {
                            told |= SpaceNetwork.entityGravity(payload.getIdentifier(), payload.getData()).isPresent();
                        }
                    }
                    player[0].stopRiding();
                    boat[0].discard();
                    leave(player);
                    remove(helper, zone[0]);
                    FALLING.clear();
                    helper.assertTrue(told, "the driver's client was not told");
                    helper.assertTrue(pushed.isEmpty(), "the server pushed the driven boat " + pushed);
                }))
                .thenSucceed();
    }

    /** Le danger d'un mod est relevé comme ceux du moteur : protections, puis règles. */
    @GameTest(template = "empty", batch = "envApplyHazard", timeoutTicks = 300)
    public static void aModAddsItsOwnHazard(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    player[0] = survivor(helper, level, spot(helper, 40));
                    SPORED.put(player[0].getUUID(), 5.0);
                    FACTORS.put(player[0].getUUID(), 0.5);
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    List<Exposure> ruled = RULED.getOrDefault(player[0].getUUID(), List.of()).stream()
                            .filter(exposure -> exposure.hazard().equals(SPORES)).toList();
                    SPORED.clear();
                    FACTORS.clear();
                    leave(player);
                    helper.assertTrue(!ruled.isEmpty() && ruled.stream().allMatch(e -> e.value() == 2.5 && e.dose() == 0),
                            "the rules heard of the spores " + ruled);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyDose", timeoutTicks = 300)
    public static void radiationAccumulatesTheDose(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 6);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[2];
        double[] dose = new double[1];
        int[] tick = new int[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("radiation", 3600));
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(100, 0, 0));
                }))
                .thenIdle(30)
                .thenExecute(guard(() -> {
                    dose[0] = dose(helper, player[0].getUUID());
                    tick[0] = server(helper).getTickCount();
                    helper.assertTrue(dose[0] > 0, "no dose after 30 ticks");
                }))
                .thenIdle(100)
                .thenExecute(guard(() -> {
                    double got = dose(helper, player[0].getUUID()) - dose[0];
                    double expected = (server(helper).getTickCount() - tick[0]) / 20.0;
                    double outside = dose(helper, player[1].getUUID());
                    List<Exposure> ruled = RULED.getOrDefault(player[0].getUUID(), List.of());
                    UUID who = player[0].getUUID();
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(Math.abs(got - expected) <= 0.55, "1 Sv/s for " + expected + " s gave " + got);
                    helper.assertTrue(outside == 0, "outside: " + outside);
                    helper.assertTrue(!ruled.isEmpty() && ruled.stream().allMatch(e -> e.hazard() == Hazard.RADIATION
                            && e.value() == 3600) && ruled.stream().mapToDouble(Exposure::seconds).max().orElse(0) > 0,
                            "the rule heard " + ruled);
                    helper.assertTrue(ruled.get(ruled.size() - 1).dose() > 4 && dose(helper, who) > 4,
                            "the rule is not told the dose: " + ruled.get(ruled.size() - 1));
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyProtection", timeoutTicks = 300)
    public static void aProtectionLowersTheDose(GameTestHelper helper) {
        fresh();
        protection(helper, spot(helper, 7), new double[] {1, 0.5, 0}, new double[] {1, 0.5, 0});
    }

    @GameTest(template = "empty", batch = "envApplyClamp", timeoutTicks = 300)
    public static void protectionFactorIsClamped(GameTestHelper helper) {
        fresh();
        // Un facteur au-delà de 1 aggrave ; négatif, pas un nombre, sans fin, et une protection qui lève.
        protection(helper, spot(helper, 8), new double[] {1, 5, -3, Double.NaN, -42, Double.POSITIVE_INFINITY},
                new double[] {1, 5, 0, 1, 1, 1});
    }

    private static void protection(GameTestHelper helper, Vec3 at, double[] factors, double[] shares) {
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[factors.length];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 17, 9, 9, data("radiation", 3600));
                    for (int i = 0; i < factors.length; i++) {
                        player[i] = survivor(helper, overworld(helper), at.add(i, 0, 0));
                        FACTORS.put(player[i].getUUID(), factors[i]);
                    }
                }))
                .thenIdle(105)
                .thenExecute(guard(() -> {
                    List<String> wrong = new ArrayList<>();
                    double whole = dose(helper, player[0].getUUID());
                    for (int i = 1; i < factors.length; i++) {
                        double got = dose(helper, player[i].getUUID());
                        if (!(Math.abs(got - shares[i] * whole) <= 0.6 * Math.max(1, shares[i]))) {
                            wrong.add("factor " + factors[i] + " gives " + got + " of " + whole);
                        }
                    }
                    leave(player);
                    remove(helper, zone[0]);
                    FACTORS.clear();
                    helper.assertTrue(whole > 3, "no dose to compare with: " + whole);
                    helper.assertTrue(wrong.isEmpty(), String.join("; ", wrong));
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyCancel", timeoutTicks = 300)
    public static void exposureEventCanBeCancelled(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 9);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[2];
        List<EnvironmentExposureEvent> heard = new ArrayList<>();
        Consumer<EnvironmentExposureEvent> listener = event -> {
            if (player[0] != null && event.subject().id().equals(player[0].getUUID())) {
                heard.add(event);
                event.setCanceled(true);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, EnvironmentExposureEvent.class, listener);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("radiation", 3600));
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(1, 0, 0));
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> {
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    UUID cancelled = player[0].getUUID();
                    double dose = dose(helper, cancelled);
                    double other = dose(helper, player[1].getUUID());
                    boolean ruled = RULED.containsKey(cancelled);
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(!heard.isEmpty() && heard.get(0).hazard() == Hazard.RADIATION
                            && heard.get(0).value() == 3600
                            && heard.get(0).subject().kind() == SubjectKind.PLAYER
                            && heard.get(0).environment().radiation() == 3600, "heard " + heard.size() + " events");
                    helper.assertTrue(dose == 0 && !ruled, "cancelled, the dose is " + dose + ", ruled " + ruled);
                    helper.assertTrue(other > 0, "the other has no dose");
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyBrokenRule", timeoutTicks = 300)
    public static void aRuleThatThrowsIsLoggedAndDoesNotBreakTheTick(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 10);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("radiation", 3600));
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(1, 0, 0));
                    BREAKS.add(player[0].getUUID());
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> {
                    double first = dose(helper, player[0].getUUID());
                    double second = dose(helper, player[1].getUUID());
                    int heard = RULED.getOrDefault(player[0].getUUID(), List.of()).size();
                    int reports = SpaceServer.get().effectReports(BROKEN);
                    BREAKS.clear();
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(first > 1 && second > 1, "doses " + first + " " + second);
                    helper.assertTrue(heard >= 3, "the other rule heard " + heard);
                    helper.assertTrue(reports == 1, "the broken rule was logged " + reports + " times");
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyColdHeat", timeoutTicks = 300)
    public static void coldHeatAndVacuumArePublished(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 11);
        List<CompoundTag> places = List.of(data("temperature", 100), data("temperature", 400), vacuum(),
                data("temperature", 300));
        Zone[] zone = new Zone[places.size()];
        ServerPlayer[] player = new ServerPlayer[places.size()];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    for (int i = 0; i < places.size(); i++) {
                        zone[i] = zone(helper, at.add(100 * i, 0, 0), 9, 9, 9, places.get(i));
                        player[i] = survivor(helper, overworld(helper), at.add(100 * i, 0, 0));
                    }
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    List<String> heard = new ArrayList<>();
                    for (ServerPlayer each : player) {
                        List<Exposure> ruled = RULED.getOrDefault(each.getUUID(), List.of());
                        heard.add(ruled.isEmpty() ? "nothing" : ruled.get(0).hazard().id().path() + " "
                                + Math.round(ruled.get(0).value() * 100) / 100.0 + " " + ruled.get(0).dose());
                    }
                    leave(player);
                    remove(helper, zone);
                    helper.assertTrue(heard.equals(List.of("cold 173.15 0.0", "heat 76.85 0.0", "vacuum 6.3 0.0",
                            "nothing")), "heard " + heard);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyRestart")
    public static void theDoseSurvivesARestart(GameTestHelper helper) {
        fresh();
        UUID player = UUID.randomUUID();
        UUID vessel = UUID.randomUUID();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(space(helper).environment().setDose(player, 7), "the dose was not set");
                    space(helper).environment().setDose(vessel, 0.25);
                    SpaceServer.get().restartEnvironmentEffects();
                    helper.assertTrue(dose(helper, player) == 7 && dose(helper, vessel) == 0.25,
                            "read back " + dose(helper, player) + " " + dose(helper, vessel));
                    space(helper).environment().setDose(player, 5000);
                    helper.assertTrue(dose(helper, player) == 1000, "above the maximum: " + dose(helper, player));
                    space(helper).environment().setDose(player, 0);
                    space(helper).environment().setDose(vessel, 0);
                    SpaceServer.get().restartEnvironmentEffects();
                    helper.assertTrue(dose(helper, player) == 0, "a cured player keeps " + dose(helper, player));
                }))
                .thenSucceed();
    }

    /** Le mod de la règle retiré, ou l'effet coupé : la dose reste, personne ne la compte plus. */
    @GameTest(template = "empty", batch = "envApplyKept", timeoutTicks = 400)
    public static void aRemovedRuleKeepsTheDose(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 12);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] dose = new double[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, data("radiation", 3600));
                    player[0] = survivor(helper, overworld(helper), at);
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> Settings.hold(SpaceConfig.APPLY_RADIATION, ApplyMode.OFF)))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    dose[0] = dose(helper, player[0].getUUID());
                    helper.assertTrue(dose[0] > 1, "no dose: " + dose[0]);
                    SpaceServer.get().restartEnvironmentEffects();
                }))
                .thenIdle(40)
                .thenExecute(guard(() -> {
                    double now = dose(helper, player[0].getUUID());
                    Settings.reset();
                    leave(player[0]);
                    remove(helper, zone[0]);
                    helper.assertTrue(now == dose[0], "switched off, the dose went from " + dose[0] + " to " + now);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyDecay", timeoutTicks = 700)
    public static void theDoseDecaysAndStopsAtItsMaximum(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 13);
        UUID healing = UUID.randomUUID();
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[1];
        Settings.hold(SpaceConfig.DOSE_DECAY_PER_HOUR, 360.0);
        Settings.hold(SpaceConfig.MAX_DOSE, 3.0);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenExecute(guard(() -> {
                    space(helper).environment().setDose(healing, 50);
                    helper.assertTrue(dose(helper, healing) == 3, "the maximum is not held: " + dose(helper, healing));
                    zone[0] = zone(helper, at, 9, 9, 9, data("radiation", 36000));
                    player[0] = survivor(helper, overworld(helper), at);
                }))
                // Sous 400 ticks : la décroissance passe une ou deux fois, jamais trois (elle vient tous les 200).
                .thenIdle(390)
                .thenExecute(guard(() -> {
                    double decayed = dose(helper, healing);
                    double capped = dose(helper, player[0].getUUID());
                    space(helper).environment().setDose(healing, 0);
                    leave(player[0]);
                    remove(helper, zone[0]);
                    Settings.reset();
                    // 0,1 Sv/s pendant environ vingt secondes.
                    helper.assertTrue(decayed > 0.5 && decayed < 2.1, "after 20 s the dose of 3 is " + decayed);
                    helper.assertTrue(capped <= 3 && capped >= 2, "the dose of the player is " + capped);
                }))
                .thenSucceed();
    }

    @GameTest(template = "empty", batch = "envApplyVessel", timeoutTicks = 300)
    public static void aVesselHasItsOwnDose(GameTestHelper helper) {
        fresh();
        SpaceService space = space(helper);
        BlockPos ground = BlockPos.containing(spot(helper, 14));
        Zone[] zone = new Zone[2];
        Vessel[] ship = new Vessel[2];
        ServerPlayer[] player = new ServerPlayer[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = space.zones().create(EnvironmentOverride.TYPE, inSpace(7e7, 0, 0),
                            ZoneShapes.sphere(1000), data("radiation", 3600));
                    zone[1] = zone(helper, Vec3.atCenterOf(ground), 9, 9, 9, data("radiation", 7200));
                    ship[0] = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
                    ship[1] = space.vessels().request(TestDeclarations.SHIP).at(Destination.orbit(HOME)).create();
                    space.vessels().release(ship[0].id(), inSpace(7e7, 0, 0));
                    space.vessels().land(ship[1].id(), HOME, Surface.MAIN, new WorldPos(OVERWORLD,
                            new Vec3d(ground.getX() + 0.5, ground.getY(), ground.getZ() + 0.5), Quat.IDENTITY));
                    player[0] = survivor(helper, overworld(helper), Vec3.atCenterOf(ground).add(200, 0, 0));
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> {
                    double flying = dose(helper, ship[0].id());
                    double landed = dose(helper, ship[1].id());
                    double nobody = dose(helper, player[0].getUUID());
                    List<Subject> subjects = RULED_SUBJECTS.getOrDefault(ship[0].id(), List.of());
                    space.vessels().remove(ship[0].id());
                    space.vessels().remove(ship[1].id());
                    leave(player[0]);
                    remove(helper, zone);
                    helper.assertTrue(flying > 1 && landed > 2, "doses of the vessels " + flying + " " + landed);
                    helper.assertTrue(nobody == 0, "the far player has " + nobody);
                    helper.assertTrue(!subjects.isEmpty() && subjects.get(0).kind() == SubjectKind.VESSEL
                            && subjects.get(0).player().isEmpty(), "the rule heard " + subjects);
                }))
                .thenSucceed();
    }

    // Le son du vide

    /** La pression ne part que vers qui l'a demandée, et seulement quand elle change. */
    @GameTest(template = "empty", batch = "envApplyPressure", timeoutTicks = 300)
    public static void thePressureIsSentOnlyToWhoAsks(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 15);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[2];
        List<SpaceNetwork.Pressure> asked = new ArrayList<>();
        List<SpaceNetwork.Pressure> other = new ArrayList<>();
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, vacuum());
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(1, 0, 0));
                    SpaceServer.get().listenToPressure(player[0], true);
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> {
                    drain(player[0], asked);
                    drain(player[1], other);
                    player[0].teleportTo(overworld(helper), at.x + 100, at.y, at.z, 0, 0);
                }))
                .thenIdle(25)
                .thenExecute(guard(() -> {
                    drain(player[0], asked);
                    drain(player[1], other);
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(asked.size() == 2 && asked.get(0).kpa() == 0 && asked.get(0).vacuum()
                            && Float.isNaN(asked.get(1).kpa()) && !asked.get(1).vacuum(), "sent " + asked);
                    helper.assertTrue(other.isEmpty(), "sent without being asked: " + other);
                }))
                .thenSucceed();
    }

    /** Les conditions complètes, pour un affichage de casque, ne partent que vers qui les a demandées. */
    @GameTest(template = "empty", batch = "envApplySurroundings", timeoutTicks = 300)
    public static void theSurroundingsAreSentOnlyToWhoAsks(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 16);
        Zone[] zone = new Zone[1];
        ServerPlayer[] player = new ServerPlayer[2];
        List<LocalEnvironment> asked = new ArrayList<>();
        List<LocalEnvironment> other = new ArrayList<>();
        CompoundTag hot = data("temperature", 400);
        hot.putDouble("radiation", 3600);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, at, 9, 9, 9, hot);
                    player[0] = survivor(helper, overworld(helper), at);
                    player[1] = survivor(helper, overworld(helper), at.add(1, 0, 0));
                    SpaceServer.get().listenToEnvironment(player[0], true);
                }))
                .thenIdle(45)
                .thenExecute(guard(() -> {
                    surroundings(player[0], asked);
                    surroundings(player[1], other);
                    leave(player);
                    remove(helper, zone[0]);
                    helper.assertTrue(!asked.isEmpty(), "nothing sent");
                    LocalEnvironment last = asked.get(asked.size() - 1);
                    helper.assertTrue(last.temperature() == 400 && last.radiation() == 3600 && last.dose() > 0
                            && Double.isNaN(last.pressureKpa()), "sent " + last);
                    helper.assertTrue(other.isEmpty(), "sent without being asked: " + other);
                }))
                .thenSucceed();
    }

    private static void surroundings(ServerPlayer player, List<LocalEnvironment> into) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.surroundings(payload.getIdentifier(), payload.getData()).ifPresent(into::add);
            }
        }
    }

    private static void drain(ServerPlayer player, List<SpaceNetwork.Pressure> into) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundCustomPayloadPacket payload) {
                SpaceNetwork.pressure(payload.getIdentifier(), payload.getData()).ifPresent(into::add);
            }
        }
    }

    // Coût, noté et non jugé

    @GameTest(template = "empty", batch = "envApplyCost", timeoutTicks = 600)
    public static void theCostOfAHundredPlayersAndOfTheSweepIsWritten(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        Zone[] zone = new Zone[1];
        List<ServerPlayer> players = new ArrayList<>();
        List<ItemEntity> items = new ArrayList<>();
        long[] nanos = new long[3];
        int[] ticks = new int[1];
        CompoundTag everything = air(50, OXYGEN, 0.5);
        everything.putDouble("gravity", LUNAR);
        everything.putDouble("radiation", 1);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    zone[0] = zone(helper, ground.add(0, 10, 0), 25, 40, 25, everything);
                    for (int i = 0; i < 100; i++) {
                        players.add(survivor(helper, level, ground.add(i % 10, 0, i / 10)));
                    }
                }))
                .thenIdle(20)
                .thenExecuteFor(100, guard(() -> {
                    long spent = SpaceServer.get().environmentEffectsNanos();
                    nanos[0] += spent;
                    nanos[1] = Math.max(nanos[1], spent);
                    ticks[0]++;
                }))
                .thenExecute(guard(() -> {
                    players.forEach(player -> leave(player));
                    for (int i = 0; i < 2000; i++) {
                        ItemEntity item = scattered(level, ground, i);
                        level.addFreshEntity(item);
                        items.add(item);
                    }
                }))
                .thenIdle(2)
                .thenExecuteFor(8, guard(() -> nanos[2] += SpaceServer.get().environmentEffectsNanos()))
                .thenExecute(guard(() -> {
                    items.forEach(Entity::discard);
                    remove(helper, zone[0]);
                    EriniumSpace.LOGGER.info("env apply cost: 100 players, {} us a tick on average over {} ticks, worst"
                            + " {} us; 2000 falling items (512 a tick), {} us a tick",
                            nanos[0] / ticks[0] / 1000, ticks[0], nanos[1] / 1000, nanos[2] / 8 / 1000);
                }))
                .thenSucceed();
    }

    // Relecture du lot 4 : points 7, 9, 10 et 12

    private static ItemEntity thing(ServerLevel level, Vec3 at) {
        return new ItemEntity(level, at.x, at.y, at.z, new ItemStack(Items.WOODEN_SWORD), 0, 0, 0);
    }

    /** Aucune pesanteur ne lance un objet au-delà de la borne ; une vitesse déjà plus grande est laissée. */
    @GameTest(template = "empty", batch = "envEdgeBound")
    public static void aHugeGravityNeverThrowsAThingBeyondTheBound(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        ItemEntity still = thing(level, new Vec3(0, 300, 0));
        ItemEntity fast = thing(level, new Vec3(0, 300, 0));
        fast.setDeltaMovement(0, -20, 0);
        GravityApplier applier = new GravityApplier();
        for (ItemEntity each : List.of(still, fast)) {
            each.tickCount = 1;
            applier.track(each);
        }
        applier.sweep(2, entity -> OptionalDouble.of(1000));
        double one = still.getDeltaMovement().y;
        helper.assertTrue(one < 0 && one >= -10, "thrown at " + one + " blocks a tick");
        helper.assertTrue(fast.getDeltaMovement().y == -20, "a faster speed is changed: " + fast.getDeltaMovement().y);
        helper.succeed();
    }

    /** La place est redite aux clients tous les cinq ticks, quel que soit l'âge de la chose à chaque passage. */
    @GameTest(template = "empty", batch = "envEdgeSend")
    public static void theFallIsToldAgainEveryFiveTicksWhateverTheAge(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        ItemEntity item = thing(level, new Vec3(0, 300, 0));
        GravityApplier applier = new GravityApplier();
        item.tickCount = 1;
        applier.track(item);
        int told = 0;
        // Passée aux ticks 1, 6, 11 et 16 de sa vie : aucun n'est un multiple de cinq.
        for (int i = 0; i < 4; i++) {
            item.tickCount = 1 + 5 * i;
            item.hasImpulse = false;
            applier.sweep(1, entity -> OptionalDouble.of(0.165));
            told += item.hasImpulse ? 1 : 0;
        }
        helper.assertTrue(told >= 3, "told " + told + " times in 15 ticks");
        helper.succeed();
    }

    /** Une entité que le monde refuse (identifiant déjà pris) n'est pas gardée. */
    @GameTest(template = "empty", batch = "envEdgeDuplicate", timeoutTicks = 200)
    public static void anEntityTheWorldRefusesIsNotTracked(GameTestHelper helper) {
        fresh();
        ServerLevel level = helper.getLevel();
        Vec3 ground = surface(helper);
        ItemEntity[] items = {thing(level, ground.add(0, 5, 0)), thing(level, ground.add(0, 5, 0))};
        Mob[] pigs = {EntityType.PIG.create(level), EntityType.PIG.create(level)};
        helper.startSequence()
                .thenExecute(guard(() -> {
                    items[1].setUUID(items[0].getUUID());
                    pigs[1].setUUID(pigs[0].getUUID());
                    for (Mob pig : pigs) {
                        pig.moveTo(ground.x, ground.y, ground.z, 0, 0);
                        pig.setPersistenceRequired();
                    }
                    helper.assertTrue(level.addFreshEntity(items[0]) && level.addFreshEntity(pigs[0]), "not added");
                    helper.assertTrue(!level.addFreshEntity(items[1]) && !level.addFreshEntity(pigs[1]),
                            "the world accepted a duplicate");
                }))
                .thenIdle(10)
                .thenExecute(guard(() -> {
                    boolean kept = SpaceServer.get().environmentTracks(items[1]);
                    boolean keptPig = SpaceServer.get().environmentTracks(pigs[1]);
                    boolean first = SpaceServer.get().environmentTracks(items[0])
                            && SpaceServer.get().environmentTracks(pigs[0]);
                    items[0].discard();
                    pigs[0].discard();
                    helper.assertTrue(first, "the accepted ones are not tracked");
                    helper.assertTrue(!kept && !keptPig, "a refused duplicate is kept: item " + kept + ", pig " + keptPig);
                }))
                .thenSucceed();
    }

    /** La dose survit à la mort, sauf si le réglage la remet à zéro. */
    @GameTest(template = "empty", batch = "envEdgeRespawnDose", timeoutTicks = 200)
    public static void theDoseGoesBackToZeroAtRespawnWhenAsked(GameTestHelper helper) {
        fresh();
        Vec3 at = spot(helper, 40);
        ServerPlayer[] player = new ServerPlayer[1];
        double[] seen = new double[2];
        Runnable dies = () -> {
            ServerPlayer dead = player[0];
            space(helper).environment().setDose(dead.getUUID(), 5);
            dead.kill();
            player[0] = server(helper).getPlayerList().respawn(dead, false);
            player[0].connection.player = player[0];
        };
        helper.startSequence()
                .thenExecute(guard(() -> {
                    player[0] = survivor(helper, overworld(helper), at);
                    dies.run();
                    seen[0] = dose(helper, player[0].getUUID());
                    Settings.hold(SpaceConfig.RADIATION_RESET_ON_RESPAWN, true);
                }))
                .thenWaitUntil(() -> helper.assertTrue(Settings.settled(), "settings"))
                .thenIdle(2)
                .thenExecute(guard(() -> {
                    dies.run();
                    seen[1] = dose(helper, player[0].getUUID());
                    leave(player[0]);
                    Settings.reset();
                    helper.assertTrue(seen[0] == 5, "without the setting the dose is " + seen[0]);
                    helper.assertTrue(seen[1] == 0, "with the setting the dose is still " + seen[1]);
                }))
                .thenSucceed();
    }
}
