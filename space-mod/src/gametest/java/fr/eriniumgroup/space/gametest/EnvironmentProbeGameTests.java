package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.ForgeMod;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingBreatheEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

/**
 * Lot 4, tâche 1 : ce que Minecraft et Forge font vraiment, mesuré avant d'écrire la moindre règle d'environnement.
 * Chaque sonde juge un fait (le plan du lot 4 dit ce qu'on en attend) et écrit dans le journal la valeur lue, ligne
 * {@code env probe …}. Elles restent comme essais de non-régression à chaque changement de Forge ou de Minecraft.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class EnvironmentProbeGameTests {
    /** Hauteur de départ des chutes libres (au-dessus de tout relief du monde d'essai). */
    private static final double TOP = 150;
    private static final AttributeModifier.Operation ADDITION = AttributeModifier.Operation.ADDITION;

    private EnvironmentProbeGameTests() {
    }

    /** P1 : l'attribut de gravité des créatures change la chute, part au client du joueur, et se retire. */
    @GameTest(template = "empty", batch = "envProbeGravity", timeoutTicks = 600)
    public static void probeEntityGravityAttributeChangesTheFall(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        Attribute gravity = ForgeMod.ENTITY_GRAVITY.get();
        UUID id = UUID.fromString("5b3c1d2e-0000-4000-8000-00000000e171");
        Zombie[] zombies = new Zombie[3];
        double[] fell = new double[3];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] playerStart = new double[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    for (int i = 0; i < 3; i++) {
                        Zombie zombie = EntityType.ZOMBIE.create(level);
                        zombie.moveTo(origin.x + 4 * i, TOP, origin.z, 0, 0);
                        // Un casque : un zombie en plein jour brûle, et le feu change la chute.
                        zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                        zombie.setPersistenceRequired();
                        if (i == 2) {
                            zombie.setNoAi(true);
                        }
                        level.addFreshEntity(zombie);
                        zombies[i] = zombie;
                        fell[i] = zombie.getY();
                    }
                    zombies[1].getAttribute(gravity).addTransientModifier(new AttributeModifier(id, "probe", -0.07, ADDITION));
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.SURVIVAL);
                    player[0].teleportTo(level, origin.x, TOP, origin.z + 4, 0, 0);
                    drain(player[0]);
                    playerStart[0] = player[0].getY();
                    player[0].getAttribute(gravity).addTransientModifier(new AttributeModifier(id, "probe", -0.07, ADDITION));
                }))
                .thenIdle(20)
                .thenExecute(guard(() -> {
                    for (int i = 0; i < 3; i++) {
                        fell[i] = fell[i] - zombies[i].getY();
                    }
                    EriniumSpace.LOGGER.info("env probe P1: in 20 ticks a zombie falls {} blocks, with the gravity attribute at"
                            + " 0.01 it falls {}, a zombie without AI falls {}; the connected test player moved {} blocks"
                            + " (the server does not move a player: its client does); base gravity {}", fell[0], fell[1],
                            fell[2], playerStart[0] - player[0].getY(), zombies[0].getAttribute(gravity).getBaseValue());
                    helper.assertTrue(fell[0] > 5, "the free fall of a zombie is only " + fell[0] + " blocks");
                    helper.assertTrue(fell[1] < fell[0] * 0.3, "the modified zombie falls " + fell[1] + " blocks against "
                            + fell[0]);
                    List<Packet<?>> packets = drain(player[0]);
                    ClientboundUpdateAttributesPacket sent = attributesOf(packets, player[0], gravity);
                    boolean carried = sent != null && sent.getValues().stream()
                            .filter(snapshot -> snapshot.getAttribute() == gravity)
                            .anyMatch(snapshot -> snapshot.getModifiers().stream().anyMatch(m -> id.equals(m.getId())));
                    EriniumSpace.LOGGER.info("env probe P1: syncable={}, the attribute update with our modifier reached the"
                            + " player's client: {} ({} packets read)",
                            player[0].getAttributes().getSyncableAttributes().stream().anyMatch(i -> i.getAttribute() == gravity),
                            carried, packets.size());
                    helper.assertTrue(carried, "the gravity modifier is not in a packet sent to the player's client ("
                            + packets.size() + " packets)");
                    for (Zombie zombie : zombies) {
                        zombie.getAttribute(gravity).removeModifier(id);
                    }
                    player[0].getAttribute(gravity).removeModifier(id);
                })).thenIdle(10)
                .thenExecute(guard(() -> {
                    double back = zombies[1].getAttribute(gravity).getValue();
                    List<Packet<?>> packets = drain(player[0]);
                    ClientboundUpdateAttributesPacket sent = attributesOf(packets, player[0], gravity);
                    boolean cleared = sent != null && sent.getValues().stream().filter(s -> s.getAttribute() == gravity)
                            .noneMatch(s -> s.getModifiers().stream().anyMatch(m -> id.equals(m.getId())));
                    EriniumSpace.LOGGER.info("env probe P1: after removeModifier the value is {} (zombie) and {} (player), the"
                            + " client was told: {}", back, player[0].getAttribute(gravity).getValue(), cleared);
                    for (Zombie zombie : zombies) {
                        zombie.discard();
                    }
                    player[0].server.getPlayerList().remove(player[0]);
                    helper.assertTrue(Math.abs(back - 0.08) < 1e-9, "the gravity is " + back + " after removeModifier");
                    helper.assertTrue(cleared, "the client was not told the modifier is gone");
                })).thenSucceed();
    }

    /** P2 : {@code LivingBreatheEvent} à chaque tic, ce qu'il laisse régler, et l'effet de {@code setCanBreathe(false)}. */
    @GameTest(template = "empty", batch = "envProbeBreath", timeoutTicks = 900)
    public static void probeLivingBreatheEventFiresEveryTick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        ChunkPos chunk = new ChunkPos(BlockPos.containing(origin));
        level.getChunk(chunk.x, chunk.z);
        int x = chunk.getMiddleBlockX();
        int z = chunk.getMiddleBlockZ();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        Zombie[] zombie = new Zombie[1];
        ServerPlayer[] player = new ServerPlayer[1];
        int[] fired = new int[2];
        int[] defaults = new int[2];
        boolean[] flags = new boolean[2];
        boolean[] block = new boolean[1];
        boolean[] done = new boolean[1];
        int[] air = new int[8];
        float[] health = new float[4];
        Consumer<LivingBreatheEvent> listener = event -> {
            if (done[0]) {
                return;
            }
            LivingEntity who = event.getEntity();
            int index = who == zombie[0] ? 0 : who == player[0] ? 1 : -1;
            if (index < 0) {
                return;
            }
            fired[index]++;
            if (fired[index] == 1) {
                defaults[0] = event.getConsumeAirAmount();
                defaults[1] = event.getRefillAirAmount();
                flags[0] = event.canBreathe();
                flags[1] = event.canRefillAir();
            }
            if (block[0]) {
                event.setCanBreathe(false);
            }
        };
        MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, LivingBreatheEvent.class, listener);
        helper.startSequence()
                .thenExecute(guard(() -> {
                    Zombie created = EntityType.ZOMBIE.create(level);
                    created.moveTo(x + 0.5, ground, z + 0.5, 0, 0);
                    created.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                    created.setPersistenceRequired();
                    level.addFreshEntity(created);
                    zombie[0] = created;
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.SURVIVAL);
                    player[0].teleportTo(level, x + 3.5, ground, z + 0.5, 0, 0);
                }))
                .thenExecuteFor(20, guard(() -> player[0].doTick()))
                .thenExecute(guard(() -> {
                    EriniumSpace.LOGGER.info("env probe P2: in 20 ticks LivingBreatheEvent fired {} times for a zombie and {}"
                            + " for a player (driven by the probe: the server does not tick a simulated player) on dry land; defaults consume={} refill={} canBreathe={} canRefillAir={}",
                            fired[0], fired[1], defaults[0], defaults[1], flags[0], flags[1]);
                    helper.assertTrue(fired[0] >= 19 && fired[1] >= 19, "the event fired " + fired[0] + " and " + fired[1]
                            + " times in 20 ticks");
                    block[0] = true;
                }))
                .thenExecuteFor(100, guard(() -> player[0].doTick()))
                .thenExecute(guard(() -> {
                    air[0] = zombie[0].getAirSupply();
                    air[1] = player[0].getAirSupply();
                    health[0] = zombie[0].getHealth();
                    health[1] = player[0].getHealth();
                }))
                .thenExecuteFor(200, guard(() -> player[0].doTick()))
                .thenExecute(guard(() -> {
                    air[2] = zombie[0].getAirSupply();
                    air[3] = player[0].getAirSupply();
                }))
                .thenExecuteFor(60, guard(() -> player[0].doTick()))
                .thenExecute(guard(() -> {
                    air[4] = zombie[0].getAirSupply();
                    air[5] = player[0].getAirSupply();
                    health[2] = zombie[0].getHealth();
                    health[3] = player[0].getHealth();
                    done[0] = true;
                    MinecraftForge.EVENT_BUS.unregister(listener);
                    EriniumSpace.LOGGER.info("env probe P2: with setCanBreathe(false) the air supply (max {}) of the zombie/player"
                            + " is {}/{} after 100 ticks, {}/{} after 300, {}/{} after 360; health {}/{} after 100 ticks,"
                            + " {}/{} after 360 (full {})", zombie[0].getMaxAirSupply(), air[0], air[1], air[2], air[3],
                            air[4], air[5], health[0], health[1], health[2], health[3], zombie[0].getMaxHealth());
                    boolean zombieAlive = zombie[0].isAlive();
                    zombie[0].discard();
                    player[0].server.getPlayerList().remove(player[0]);
                    helper.assertTrue(air[0] < 300 && air[1] < 300, "the air supply did not fall: " + air[0] + ", " + air[1]);
                    helper.assertTrue(health[2] < zombie[0].getMaxHealth() || !zombieAlive, "no drowning damage on the zombie");
                    helper.assertTrue(health[3] < 20f, "no drowning damage on the player: " + health[3]);
                }))
                .thenSucceed();
    }

    /** P3 : la gravité des objets, flèches et blocs qui tombent est en dur ; on la compense ; ce que coûte le balayage. */
    @GameTest(template = "empty", batch = "envProbeNonLiving", timeoutTicks = 800)
    public static void probeNonLivingGravityIsHardcodedAndCompensable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        double[] pull = {0.04, 0.05, 0.04};
        String[] names = {"item", "arrow", "falling block"};
        Entity[] free = new Entity[3];
        Entity[] held = new Entity[3];
        double[] start = new double[6];
        List<Entity> crowd = new ArrayList<>();
        List<Long> costs = new ArrayList<>();
        long[] median = new long[2];
        int[] visited = new int[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    for (int i = 0; i < 3; i++) {
                        free[i] = nonLiving(level, i, origin.x + 4 * i, TOP, origin.z);
                        held[i] = nonLiving(level, i, origin.x + 4 * i, TOP, origin.z + 4);
                        start[i] = free[i].getY();
                        start[3 + i] = held[i].getY();
                    }
                }))
                .thenExecuteFor(20, guard(() -> {
                    for (int i = 0; i < 3; i++) {
                        // La gravité qu'on veut est le cinquième de celle de Minecraft : on rend les quatre cinquièmes.
                        held[i].setDeltaMovement(held[i].getDeltaMovement().add(0, pull[i] * 0.8, 0));
                    }
                }))
                .thenExecute(guard(() -> {
                    StringBuilder text = new StringBuilder();
                    for (int i = 0; i < 3; i++) {
                        double fell = start[i] - free[i].getY();
                        double compensated = start[3 + i] - held[i].getY();
                        text.append(names[i]).append(" falls ").append(fell).append(" blocks free, ").append(compensated)
                                .append(" with a compensation of 80% of its gravity; ");
                        helper.assertTrue(fell > 3, names[i] + " falls only " + fell + " blocks free");
                        helper.assertTrue(compensated < fell * 0.45, names[i] + " falls " + compensated
                                + " blocks compensated against " + fell + " free");
                    }
                    EriniumSpace.LOGGER.info("env probe P3: in 20 ticks {}", text);
                    for (int i = 0; i < 3; i++) {
                        free[i].discard();
                        held[i].discard();
                    }
                    // Le balayage : toutes les entités du monde, une écriture par entité qui n'est pas vivante.
                    for (int i = 0; i < 512; i++) {
                        crowd.add(motionless(level, origin, i));
                    }
                }))
                .thenExecuteFor(40, guard(() -> costs.add(sweep(level, visited, 0))))
                .thenExecute(guard(() -> {
                    median[0] = median(costs);
                    costs.clear();
                    for (int i = 512; i < 2000; i++) {
                        crowd.add(motionless(level, origin, i));
                    }
                }))
                .thenExecuteFor(40, guard(() -> costs.add(sweep(level, visited, 1))))
                .thenExecute(guard(() -> {
                    median[1] = median(costs);
                    crowd.forEach(Entity::discard);
                    EriniumSpace.LOGGER.info("env probe P3: a sweep over every entity of the world (writing the motion of the"
                            + " non-living ones) costs a median of {} ns with {} entities in the world ({} us), and {} ns with"
                            + " {} entities ({} us), 40 sweeps each, on the server thread", median[0], visited[0],
                            median[0] / 1000, median[1], visited[1], median[1] / 1000);
                    helper.assertTrue(median[0] > 0 && median[1] > 0, "the sweep was not measured");
                }))
                .thenSucceed();
    }

    /** P8a : un bloc qui tombe, sans gravité, à vitesse posée à chaque tic : trajet exact, et il ne pose pas de bloc. */
    @GameTest(template = "empty", batch = "envProbeMeteorFall", timeoutTicks = 600)
    public static void probeFallingBlockCanBeAMeteor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        ChunkPos chunk = new ChunkPos(BlockPos.containing(origin));
        level.getChunk(chunk.x, chunk.z);
        int x = chunk.getMiddleBlockX();
        int z = chunk.getMiddleBlockZ();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        double[] speeds = {3, 10};
        FallingBlockEntity[] meteor = new FallingBlockEntity[3];
        BlockPos[] landing = new BlockPos[3];
        double[] lastY = new double[3];
        int[] gone = {-1, -1, -1};
        int[] age = new int[1];
        double[] flown = new double[2];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    helper.assertTrue(level.isPositionEntityTicking(new BlockPos(x, ground, z)), "the chunk does not tick");
                    for (int i = 0; i < 3; i++) {
                        int column = x - 4 + 4 * i;
                        landing[i] = new BlockPos(column, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column, z), z);
                        // Relief naturel : un sol de pierre sous chaque lieu d'arrivée et une colonne vide au-dessus, pour que le
                        // témoin vanille se pose toujours au même endroit et que rien ne gêne la chute.
                        // Sur toute la profondeur que sand() regarde : le relief tiré au sort peut avoir son propre sable.
                        for (int dy = 1; dy <= 3; dy++) {
                            level.setBlock(landing[i].below(dy), Blocks.STONE.defaultBlockState(), 3);
                        }
                        for (int dy = 0; dy <= 64; dy++) {
                            level.setBlock(landing[i].above(dy), Blocks.AIR.defaultBlockState(), 2);
                        }
                        meteor[i] = FallingBlockEntity.fall(level, new BlockPos(column, ground + 60, z),
                                Blocks.SAND.defaultBlockState());
                        // Les deux premiers sont des météores (sans gravité, sans pose) ; le troisième est le témoin vanille :
                        // gravité normale, rien changé, il doit poser son sable (sinon la sonde ne peut pas voir une pose).
                        if (i < 2) {
                            meteor[i].setNoGravity(true);
                            meteor[i].disableDrop();
                            meteor[i].dropItem = false;
                            meteor[i].setDeltaMovement(0, -speeds[i], 0);
                        }
                        lastY[i] = meteor[i].getY();
                    }
                    flown[0] = meteor[0].getY();
                }))
                .thenWaitUntil(guard(() -> {
                    age[0]++;
                    for (int i = 0; i < 3; i++) {
                        if (meteor[i] != null && !meteor[i].isRemoved()) {
                            lastY[i] = meteor[i].getY();
                            if (i < 2) {
                                meteor[i].setDeltaMovement(0, -speeds[i], 0);
                            }
                        } else if (gone[i] < 0) {
                            gone[i] = age[0];
                        }
                    }
                    helper.assertTrue(gone[0] >= 0 && gone[1] >= 0 && gone[2] >= 0, "meteors still falling: " + Arrays.toString(gone)
                            + " last y " + Arrays.toString(lastY) + " ground " + ground);
                }))
                .thenIdle(3)
                .thenExecute(guard(() -> {
                    List<ItemEntity> items = level.getEntitiesOfClass(ItemEntity.class, new AABB(x - 12, ground - 2, z - 6, x + 12,
                            ground + 70, z + 6));
                    String placed0 = sand(level, landing[0]);
                    String placed1 = sand(level, landing[1]);
                    String placed2 = sand(level, landing[2]);
                    EriniumSpace.LOGGER.info("env probe P8a: from {} blocks above the ground at 3 and 10 blocks per tick the"
                            + " meteors (disableDrop) were removed after {} and {} ticks, last seen at y {} and {} (ground y {}, measured at the middle column);"
                            + " sand found in the column of the landing place afterwards: '{}' and '{}'; the vanilla control (normal gravity, nothing changed) left '{}' after"
                            + " {} ticks; {} item entities near", 60, gone[0], gone[1], lastY[0], lastY[1], ground, placed0,
                            placed1, placed2, gone[2], items.size());
                    items.forEach(Entity::discard);
                    for (int i = 0; i < 3; i++) {
                        for (int dy = -3; dy <= 3; dy++) {
                            BlockPos at = landing[i].above(dy);
                            if (level.getBlockState(at).is(Blocks.SAND)) {
                                level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
                            }
                        }
                    }
                    helper.assertTrue(placed0.isEmpty() && placed1.isEmpty(), "a meteor placed a block: '" + placed0 + "', '"
                            + placed1 + "'");
                    helper.assertTrue(!placed2.isEmpty() || !items.isEmpty(), "the vanilla control left nothing: this probe could"
                            + " not have seen a placed block");
                    helper.assertTrue(lastY[0] - ground < 20 && lastY[1] - ground < 20, "a meteor was last seen far above the"
                            + " ground: " + Arrays.toString(lastY));
                }))
                .thenSucceed();
    }

    /** P8b : un client voit-il la météorite ? Paquets reçus par un joueur proche, vitesse posée seule ou avec {@code hurtMarked}. */
    @GameTest(template = "empty", batch = "envProbeMeteorTrack", timeoutTicks = 900)
    public static void probeFallingBlockMeteorIsTrackedByClients(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        ChunkPos chunk = new ChunkPos(BlockPos.containing(origin));
        level.getChunk(chunk.x, chunk.z);
        int x = chunk.getMiddleBlockX();
        int z = chunk.getMiddleBlockZ();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        List<ChunkPos> forced = new ArrayList<>();
        List<BlockPos> centres = new ArrayList<>();
        for (int cx = -2; cx <= 2; cx++) {
            for (int cz = -1; cz <= 1; cz++) {
                forced.add(new ChunkPos(chunk.x + cx, chunk.z + cz));
                centres.add(new BlockPos((chunk.x + cx) * 16 + 8, ground, (chunk.z + cz) * 16 + 8));
            }
        }
        Chunks.Await await = new Chunks.Await(helper);
        FallingBlockEntity[] meteor = new FallingBlockEntity[2];
        ServerPlayer[] observer = new ServerPlayer[1];
        int[] ticksWithAPacket = new int[2];
        int[][] counts = new int[2][4];
        int[] adds = new int[2];
        int[] tick = new int[1];
        double[] start = new double[2];
        double[] reach = new double[2];
        helper.startSequence()
                .thenExecute(guard(() -> forced.forEach(each -> level.setChunkForced(each.x, each.z, true))))
                .thenWaitUntil(guard(() -> await.until(level, centres)))
                .thenExecute(guard(() -> {
                    observer[0] = TestPlayers.connected(helper);
                    observer[0].setGameMode(GameType.CREATIVE);
                    observer[0].getAbilities().flying = true;
                    observer[0].teleportTo(level, x + 0.5, ground + 40, z + 0.5, 0, 0);
                    for (int i = 0; i < 2; i++) {
                        meteor[i] = FallingBlockEntity.fall(level, new BlockPos(x - 30, ground + 40, z - 4 + 8 * i),
                                Blocks.SAND.defaultBlockState());
                        meteor[i].setNoGravity(true);
                        meteor[i].disableDrop();
                        meteor[i].dropItem = false;
                        start[i] = meteor[i].getX();
                    }
                }))
                .thenIdle(5)
                .thenExecute(guard(() -> {
                    for (Packet<?> packet : drain(observer[0])) {
                        for (int i = 0; i < 2; i++) {
                            if (kind(packet, level, meteor[i]) == 4) {
                                adds[i]++;
                            }
                        }
                    }
                }))
                .thenExecuteFor(40, guard(() -> {
                    tick[0]++;
                    // 20 tics vers l'est à 3 blocs par tic, 20 retour : l'engin reste dans les chunks tenus.
                    double vx = tick[0] <= 20 ? 3 : -3;
                    boolean[] got = new boolean[2];
                    for (Packet<?> packet : drain(observer[0])) {
                        for (int i = 0; i < 2; i++) {
                            int kind = kind(packet, level, meteor[i]);
                            if (kind == 4) {
                                adds[i]++;
                            } else if (kind >= 0) {
                                counts[i][kind]++;
                                got[i] = true;
                            }
                        }
                    }
                    for (int i = 0; i < 2; i++) {
                        if (got[i]) {
                            ticksWithAPacket[i]++;
                        }
                        meteor[i].setDeltaMovement(vx, 0, 0);
                        if (i == 1) {
                            meteor[i].hurtMarked = true;
                        }
                        reach[i] = Math.max(reach[i], meteor[i].getX() - start[i]);
                    }
                }))
                .thenExecute(guard(() -> {
                    EriniumSpace.LOGGER.info("env probe P8b: over 40 ticks (20 east then 20 west at 3 blocks per tick; tracking range"
                            + " {} chunks, update interval {} ticks) an observer received: velocity set alone: add {}, relative"
                            + " moves {}, teleports {}, motions {}, removals {}, packets in {} of 40 ticks, farthest east {}"
                            + " blocks; with hurtMarked each tick: add {}, relative moves {}, teleports {}, motions {}, removals"
                            + " {}, packets in {} of 40 ticks, farthest east {} blocks",
                            EntityType.FALLING_BLOCK.clientTrackingRange(), EntityType.FALLING_BLOCK.updateInterval(), adds[0],
                            counts[0][0], counts[0][1], counts[0][2], counts[0][3], ticksWithAPacket[0], reach[0], adds[1],
                            counts[1][0], counts[1][1], counts[1][2], counts[1][3], ticksWithAPacket[1], reach[1]);
                    boolean tracked = adds[0] + adds[1] > 0;
                    int best = Math.max(ticksWithAPacket[0], ticksWithAPacket[1]);
                    meteor[0].discard();
                    meteor[1].discard();
                    observer[0].server.getPlayerList().remove(observer[0]);
                    forced.forEach(each -> level.setChunkForced(each.x, each.z, false));
                    helper.assertTrue(tracked, "the observer never learned of the meteors: it does not track them");
                    helper.assertTrue(best >= 20, "the observer got a position packet in only " + best + " of 40 ticks");
                }))
                .thenSucceed();
    }

    /** P8c : une météorite qui traverse des chunks chargés sans les forcer : jusqu'où va-t-elle ? */
    @GameTest(template = "empty", batch = "envProbeMeteorChunks", timeoutTicks = 600)
    public static void probeFallingBlockMeteorCrossesLoadedChunks(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Vec3 origin = helper.absoluteVec(new Vec3(0.5, 0, 0.5));
        ChunkPos chunk = new ChunkPos(BlockPos.containing(origin));
        level.getChunk(chunk.x, chunk.z);
        int x = chunk.getMiddleBlockX();
        int z = chunk.getMiddleBlockZ();
        int ground = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        FallingBlockEntity[] meteor = new FallingBlockEntity[1];
        double[] at = new double[3];
        int[] ticking = new int[1];
        helper.startSequence()
                .thenExecute(guard(() -> {
                    meteor[0] = FallingBlockEntity.fall(level, new BlockPos(x, ground + 80, z), Blocks.SAND.defaultBlockState());
                    meteor[0].setNoGravity(true);
                    meteor[0].disableDrop();
                    meteor[0].dropItem = false;
                    at[0] = meteor[0].getX();
                }))
                .thenExecuteFor(60, guard(() -> {
                    meteor[0].setDeltaMovement(3, 0, 0);
                    if (level.isPositionEntityTicking(meteor[0].blockPosition())) {
                        ticking[0]++;
                    }
                }))
                .thenExecute(guard(() -> {
                    at[1] = meteor[0].getX();
                    boolean alive = !meteor[0].isRemoved();
                    boolean now = level.isPositionEntityTicking(meteor[0].blockPosition());
                    EriniumSpace.LOGGER.info("env probe P8c: pushed at 3 blocks per tick for 60 ticks (180 blocks asked) a meteor"
                            + " moved {} blocks (chunk {} to chunk {}), still there: {}, its position ticks now: {}, the position"
                            + " ticked at {} of the 60 ticks", at[1] - at[0], chunk.x, meteor[0].chunkPosition().x, alive, now,
                            ticking[0]);
                    meteor[0].discard();
                    helper.assertTrue(at[1] - at[0] >= 16, "the meteor moved only " + (at[1] - at[0]) + " blocks: it crossed no"
                            + " chunk border");
                }))
                .thenSucceed();
    }

    /** 0 mouvement relatif, 1 téléportation, 2 vitesse, 3 retrait, 4 apparition, -1 sans rapport avec l'entité. */
    /** Le sable posé dans la colonne d'un lieu d'arrivée (3 blocs de chaque côté du sol), vide s'il n'y en a pas. */
    private static String sand(ServerLevel level, BlockPos landing) {
        StringBuilder found = new StringBuilder();
        for (int dy = -3; dy <= 3; dy++) {
            if (level.getBlockState(landing.above(dy)).is(Blocks.SAND)) {
                found.append("sand at ground").append(dy >= 0 ? "+" : "").append(dy).append(' ');
            }
        }
        return found.toString().trim();
    }

    private static int kind(Packet<?> packet, ServerLevel level, Entity entity) {
        int id = entity.getId();
        if (packet instanceof ClientboundMoveEntityPacket move) {
            Entity moved = move.getEntity(level);
            return moved != null && moved.getId() == id ? 0 : -1;
        }
        if (packet instanceof ClientboundTeleportEntityPacket teleport) {
            return teleport.getId() == id ? 1 : -1;
        }
        if (packet instanceof ClientboundSetEntityMotionPacket motion) {
            return motion.getId() == id ? 2 : -1;
        }
        if (packet instanceof ClientboundRemoveEntitiesPacket removal) {
            return removal.getEntityIds().contains(id) ? 3 : -1;
        }
        if (packet instanceof ClientboundAddEntityPacket add) {
            return add.getId() == id ? 4 : -1;
        }
        return -1;
    }

    private static Entity nonLiving(ServerLevel level, int kind, double x, double y, double z) {
        Entity entity;
        if (kind == 0) {
            ItemEntity item = new ItemEntity(level, x, y, z, new ItemStack(Items.STONE));
            item.setNeverPickUp();
            entity = item;
            entity.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(entity);
        } else if (kind == 1) {
            entity = new Arrow(level, x, y, z);
            entity.setDeltaMovement(Vec3.ZERO);
            level.addFreshEntity(entity);
        } else {
            FallingBlockEntity block = FallingBlockEntity.fall(level, BlockPos.containing(x, y, z), Blocks.SAND.defaultBlockState());
            block.disableDrop();
            block.dropItem = false;
            block.setDeltaMovement(Vec3.ZERO);
            entity = block;
        }
        return entity;
    }

    private static Entity motionless(ServerLevel level, Vec3 origin, int index) {
        Arrow arrow = new Arrow(level, origin.x + index % 4, 160 + index / 16, origin.z + (index / 4) % 4);
        arrow.setNoGravity(true);
        arrow.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(arrow);
        return arrow;
    }

    /** Le balayage d'un tic : chaque entité du monde est lue, celles qui ne vivent pas sont réécrites. */
    private static long sweep(ServerLevel level, int[] visited, int slot) {
        long begin = System.nanoTime();
        int count = 0;
        for (Entity entity : level.getAllEntities()) {
            count++;
            if (!(entity instanceof LivingEntity)) {
                entity.setDeltaMovement(entity.getDeltaMovement());
            }
        }
        long took = System.nanoTime() - begin;
        visited[slot] = count;
        return took;
    }

    private static long median(List<Long> values) {
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Long::compare);
        return sorted.get(sorted.size() / 2);
    }

    private static ClientboundUpdateAttributesPacket attributesOf(List<Packet<?>> packets, ServerPlayer player, Attribute wanted) {
        ClientboundUpdateAttributesPacket found = null;
        for (Packet<?> packet : packets) {
            if (packet instanceof ClientboundUpdateAttributesPacket update && update.getEntityId() == player.getId()
                    && update.getValues().stream().anyMatch(snapshot -> snapshot.getAttribute() == wanted)) {
                found = update;
            }
        }
        return found;
    }

    /** Les paquets envoyés au joueur depuis la dernière lecture, les paquets groupés défaits. */
    private static List<Packet<?>> drain(ServerPlayer player) {
        EmbeddedChannel channel = (EmbeddedChannel) player.connection.connection.channel();
        channel.runPendingTasks();
        List<Packet<?>> packets = new ArrayList<>();
        Object message;
        while ((message = channel.readOutbound()) != null) {
            if (message instanceof ClientboundBundlePacket bundle) {
                for (Packet<?> inside : bundle.subPackets()) {
                    packets.add(inside);
                }
            } else if (message instanceof Packet<?> packet) {
                packets.add(packet);
            }
        }
        return packets;
    }

    /** Une exception qui n'est pas une assertion remonterait jusqu'à la boucle du serveur : on la rend en échec d'essai. */
    private static Runnable guard(Runnable step) {
        return () -> {
            try {
                step.run();
            } catch (GameTestAssertException e) {
                throw e;
            } catch (RuntimeException | Error e) {
                throw new GameTestAssertException("probe step failed: " + e);
            }
        };
    }
}
