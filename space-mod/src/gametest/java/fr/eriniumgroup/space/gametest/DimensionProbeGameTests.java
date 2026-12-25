package fr.eriniumgroup.space.gametest;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.SeatResult;
import dev.axion.api.content.DefinitionRef;
import fr.eriniumgroup.space.EriniumSpace;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WritableLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import org.joml.Quaternionf;

/**
 * Les sondes du lot 3 : ce que Minecraft et Forge permettent de faire des mondes en pleine partie, essayé avant de
 * bâtir dessus (plan du lot 3, tâche 1). Chacune consigne ce qu'elle a vu dans le journal (lignes « probe … ») : ces
 * valeurs décident de la suite du lot. Un monde de sonde est créé par {@link Worlds}, jamais par le service du moteur.
 *
 * <p>Chaque sonde a sa clé de monde et son lot : elles se jouent l'une après l'autre, et chacune ferme et efface ce
 * qu'elle a créé.
 */
@GameTestHolder(EriniumSpace.ID)
@PrefixGameTestTemplate(false)
public final class DimensionProbeGameTests {
    private static final ResourceLocation ZONE = new ResourceLocation(EriniumSpace.ID, "test_zone");
    private static final ResourceLocation SKY = new ResourceLocation(EriniumSpace.ID, "test_sky");
    private static final ResourceLocation CINDER = new ResourceLocation(EriniumSpace.ID, "cinder");
    /** Le stem de cinder avec un relief marqué (celui de cinder est presque plat : neuf colonnes à la même hauteur). */
    private static final ResourceLocation SEED_PROBE = new ResourceLocation(EriniumSpace.ID, "seed_probe");
    private static final ResourceLocation FLIGHT = new ResourceLocation(EriniumSpace.ID, "test_flight");
    private static final DefinitionRef BUGGY = new DefinitionRef(new ResourceLocation("axion", "example/buggy"));
    private static final String SEAT = "conducteur";
    /** Délai au-delà duquel un monde fermé et toujours atteignable est dit retenu. */
    static final long LEAK_NANOS = 20_000_000_000L;

    /**
     * L'empreinte du terrain d'un stem bâti en code (graine 5), relevée au lancement du 24/12 à 14 h 10 et revérifiée au
     * suivant : un autre lancement doit rendre la même.
     */
    private static final String INLINE_FINGERPRINT = "71:orange_terracotta 68:orange_terracotta 67:orange_terracotta 69:orange_terracotta 70:orange_terracotta 68:orange_terracotta 68:orange_terracotta 70:orange_terracotta 68:orange_terracotta | 67:orange_terracotta 71:orange_terracotta 70:orange_terracotta 64:orange_terracotta 74:orange_terracotta 75:orange_terracotta 72:orange_terracotta 72:orange_terracotta 74:orange_terracotta | #1150077987";

    private DimensionProbeGameTests() {
    }

    /** Les champs de Minecraft ouverts par le transformateur d'accès se lisent et se remplacent, sans réflexion. */
    @GameTest(template = "empty", batch = "probeAccess", timeoutTicks = 200)
    public static void probeAccessTransformers(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ServerLevel sky = server.getLevel(Worlds.key("test_sky"));
        helper.assertTrue(sky != null, "no test_sky dimension");
        ServerLevel overworld = server.overworld();
        // Lus.
        helper.assertTrue(server.storageSource != null, "storageSource unreadable");
        helper.assertTrue(sky.biomeManager != null, "biomeManager unreadable");
        ServerLevelData serverData = sky.serverLevelData;
        WritableLevelData data = sky.levelData;
        helper.assertTrue(serverData == data, "serverLevelData and levelData should be the same object");
        // Remplacés : le jour d'un monde de data pack se règle sans toucher celui de l'Overworld.
        long overworldBefore = overworld.getDayTime();
        Worlds.Data own = new Worlds.Data(server);
        own.dayTime = 5000;
        try {
            sky.serverLevelData = own;
            sky.levelData = own;
            helper.assertTrue(sky.getDayTime() == 5000, "the datapack world reads " + sky.getDayTime());
            helper.assertTrue(overworld.getDayTime() != 5000 || overworldBefore == 5000,
                    "the Overworld follows the replaced data: " + overworld.getDayTime());
            sky.setDayTime(7000);
            helper.assertTrue(own.dayTime == 7000 && sky.getDayTime() == 7000, "the replaced data keeps what is set");
            helper.assertTrue(overworld.getDayTime() != 7000 || overworldBefore == 7000,
                    "setDayTime reached the Overworld: " + overworld.getDayTime());
        } finally {
            sky.serverLevelData = serverData;
            sky.levelData = data;
        }
        EriniumSpace.LOGGER.info("probe access: serverLevelData, levelData, biomeManager and storageSource read and "
                + "replaced without reflection; test_sky day time 5000 then 7000 while the Overworld stayed at {}",
                overworld.getDayTime());
        helper.succeed();
    }

    /** Un monde créé en pleine partie existe, charge un chunk, garde un bloc, tourne ; le temps de création est relevé. */
    @GameTest(template = "empty", batch = "probeCreate", timeoutTicks = 1200)
    public static void probeCreateWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_a");
        BlockPos gold = new BlockPos(8, 64, 8);
        BlockPos watched = new BlockPos(9, 64, 8);
        Chunks.Await await = new Chunks.Await(helper);
        long[] stamps = new long[3];
        int[] ticks = new int[1];
        Consumer<TickEvent.LevelTickEvent> counter = event -> {
            if (event.phase == TickEvent.Phase.END && event.level.dimension().equals(key)) {
                ticks[0]++;
            }
        };
        helper.startSequence()
                .thenExecute(() -> {
                    MinecraftForge.EVENT_BUS.addListener(EventPriority.NORMAL, false, TickEvent.LevelTickEvent.class, counter);
                    stamps[0] = System.nanoTime();
                    ServerLevel level = Worlds.create(server, key, ZONE, 1L);
                    stamps[1] = System.nanoTime();
                    helper.assertTrue(server.getLevel(key) == level, "server.getLevel does not return the new world");
                    helper.assertTrue(level.dimension().equals(key), "wrong key " + level.dimension());
                    level.setChunkForced(0, 0, true);
                })
                .thenWaitUntil(() -> {
                    ServerLevel level = server.getLevel(key);
                    helper.assertTrue(level != null, "the world vanished");
                    await.until(level, List.of(gold));
                    stamps[2] = stamps[2] == 0 ? System.nanoTime() : stamps[2];
                })
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    level.setBlock(gold, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    helper.assertTrue(level.getBlockState(gold).is(Blocks.GOLD_BLOCK), "the block was not kept");
                    helper.assertTrue(server.overworld().getBlockState(gold).isAir()
                            || !server.overworld().getBlockState(gold).is(Blocks.GOLD_BLOCK),
                            "the block appeared in the Overworld");
                    level.setBlock(watched, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    level.scheduleTick(watched, Blocks.GOLD_BLOCK, 2);
                    helper.assertTrue(level.getBlockTicks().hasScheduledTick(watched, Blocks.GOLD_BLOCK),
                            "the scheduled tick was not recorded");
                    ticks[0] = 0;
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    boolean consumed = !level.getBlockTicks().hasScheduledTick(watched, Blocks.GOLD_BLOCK);
                    EriniumSpace.LOGGER.info("probe create: world built in {} ms, first chunk ticking {} ms later, "
                            + "{} level ticks seen in 20 server ticks, scheduled block tick consumed {}",
                            (stamps[1] - stamps[0]) / 1_000_000.0, (stamps[2] - stamps[1]) / 1_000_000.0, ticks[0], consumed);
                    MinecraftForge.EVENT_BUS.unregister(counter);
                    level.setChunkForced(0, 0, false);
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    helper.assertTrue(ticks[0] >= 15, "the world ticked " + ticks[0] + " times in 20 ticks");
                    helper.assertTrue(consumed, "the world did not run its scheduled block tick");
                })
                .thenSucceed();
    }

    /** Deux graines, deux terrains d'un même stem ; la même graine, le même terrain. */
    @GameTest(template = "empty", batch = "probeSeed", timeoutTicks = 2400)
    public static void probeSeedPerWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level>[] keys = keys("probe_seed_1", "probe_seed_2", "probe_seed_3");
        long[] seeds = {1, 2, 1};
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8));
        Chunks.Await[] awaits = {new Chunks.Await(helper), new Chunks.Await(helper), new Chunks.Await(helper)};
        helper.startSequence()
                .thenExecute(() -> {
                    for (int i = 0; i < 3; i++) {
                        // La table se remplit avant la création : Worlds.create le fait.
                        ServerLevel level = Worlds.create(server, keys[i], SEED_PROBE, seeds[i]);
                        level.setChunkForced(0, 0, true);
                        level.setChunkForced(1, 0, true);
                    }
                })
                .thenWaitUntil(() -> {
                    for (int i = 0; i < 3; i++) {
                        awaits[i].until(server.getLevel(keys[i]), centres);
                    }
                })
                .thenExecute(() -> {
                    String[] prints = new String[3];
                    long[] reads = new long[3];
                    for (int i = 0; i < 3; i++) {
                        ServerLevel level = server.getLevel(keys[i]);
                        prints[i] = fingerprint(level);
                        reads[i] = level.getSeed();
                    }
                    EriniumSpace.LOGGER.info("probe seed: getSeed() reads {}, {}, {} (the world seed is {}), "
                            + "terrains {} | {} | {}", reads[0], reads[1], reads[2], server.getWorldData().worldGenOptions().seed(),
                            prints[0], prints[1], prints[2]);
                    for (int i = 0; i < 3; i++) {
                        ServerLevel level = server.getLevel(keys[i]);
                        level.setChunkForced(0, 0, false);
                        level.setChunkForced(1, 0, false);
                        Worlds.close(server, level);
                        Worlds.erase(server, keys[i]);
                    }
                    helper.assertTrue(reads[0] == 1 && reads[1] == 2 && reads[2] == 1,
                            "getSeed() reads " + reads[0] + ", " + reads[1] + ", " + reads[2] + " instead of 1, 2, 1");
                    helper.assertTrue(!prints[0].equals(prints[1]), "seeds 1 and 2 gave the same terrain: " + prints[0]);
                    helper.assertTrue(prints[0].equals(prints[2]), "seed 1 twice gave " + prints[0] + " then " + prints[2]);
                })
                .thenSucceed();
    }

    /**
     * Un stem bâti en code, avec des réglages de bruit qui n'ont jamais été enregistrés, engendre un chunk, et d'un
     * lancement à l'autre le même.
     */
    @GameTest(template = "empty", batch = "probeInline", timeoutTicks = 1200)
    public static void probeInlineNoiseSettings(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_inline");
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8));
        Chunks.Await await = new Chunks.Await(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    ServerLevel level = Worlds.create(server, key, inlineStem(server), 5L);
                    level.setChunkForced(0, 0, true);
                    level.setChunkForced(1, 0, true);
                })
                .thenWaitUntil(() -> await.until(server.getLevel(key), centres))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    String print = fingerprint(level);
                    BlockState deep = level.getBlockState(new BlockPos(8, 10, 8));
                    EriniumSpace.LOGGER.info("probe inline noise: terrain {}; block at y=10: {}", print,
                            BuiltInRegistries.BLOCK.getKey(deep.getBlock()));
                    level.setChunkForced(0, 0, false);
                    level.setChunkForced(1, 0, false);
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    helper.assertTrue(deep.is(Blocks.BLACKSTONE), "the in-line settings were not used: " + deep);
                    helper.assertTrue(INLINE_FINGERPRINT.equals(print),
                            "the terrain changed since the first launch: " + print);
                })
                .thenSucceed();
    }

    /** Un stem relu par son codec, deux fois : deux générateurs indépendants, deux terrains selon la graine. */
    @GameTest(template = "empty", batch = "probeCodec", timeoutTicks = 2400)
    public static void probeTwoWorldsOneStem(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level>[] keys = keys("probe_codec_a", "probe_codec_b", "probe_codec_c");
        long[] seeds = {21, 22, 21};
        List<BlockPos> centres = List.of(new BlockPos(8, 64, 8), new BlockPos(24, 64, 8));
        Chunks.Await[] awaits = {new Chunks.Await(helper), new Chunks.Await(helper), new Chunks.Await(helper)};
        helper.startSequence()
                .thenExecute(() -> {
                    LevelStem original = Worlds.stem(server, SEED_PROBE);
                    RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, server.registryAccess());
                    Tag written = LevelStem.CODEC.encodeStart(ops, original).getOrThrow(false, message -> {
                        throw new IllegalStateException(message);
                    });
                    LevelStem first = LevelStem.CODEC.parse(ops, written).getOrThrow(false, message -> {
                        throw new IllegalStateException(message);
                    });
                    LevelStem second = LevelStem.CODEC.parse(ops, written).getOrThrow(false, message -> {
                        throw new IllegalStateException(message);
                    });
                    helper.assertTrue(first.generator() != second.generator() && first.generator() != original.generator(),
                            "the codec returned the same generator twice");
                    LevelStem[] stems = {first, second, original};
                    for (int i = 0; i < 3; i++) {
                        ServerLevel level = Worlds.create(server, keys[i], stems[i], seeds[i]);
                        level.setChunkForced(0, 0, true);
                        level.setChunkForced(1, 0, true);
                    }
                })
                .thenWaitUntil(() -> {
                    for (int i = 0; i < 3; i++) {
                        awaits[i].until(server.getLevel(keys[i]), centres);
                    }
                })
                .thenExecute(() -> {
                    String[] prints = new String[3];
                    for (int i = 0; i < 3; i++) {
                        prints[i] = fingerprint(server.getLevel(keys[i]));
                    }
                    EriniumSpace.LOGGER.info("probe codec: decoded stem seed 21 {} | decoded stem seed 22 {} | registry "
                            + "stem seed 21 {}", prints[0], prints[1], prints[2]);
                    for (int i = 0; i < 3; i++) {
                        ServerLevel level = server.getLevel(keys[i]);
                        level.setChunkForced(0, 0, false);
                        level.setChunkForced(1, 0, false);
                        Worlds.close(server, level);
                        Worlds.erase(server, keys[i]);
                    }
                    helper.assertTrue(!prints[0].equals(prints[1]), "two seeds, one terrain: " + prints[0]);
                    helper.assertTrue(prints[0].equals(prints[2]),
                            "the decoded stem and the registry stem differ for one seed: " + prints[0] + " / " + prints[2]);
                })
                .thenSucceed();
    }

    /** Le jour d'un monde créé se règle sans toucher l'Overworld ; le monde garde l'heure qu'on lui donne. */
    @GameTest(template = "empty", batch = "probeTime", timeoutTicks = 400)
    public static void probeTimePerWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_time");
        long[] overworld = new long[1];
        helper.startSequence()
                .thenExecute(() -> {
                    overworld[0] = server.overworld().getDayTime();
                    Worlds.Data data = new Worlds.Data(server);
                    ServerLevel level = Worlds.create(server, key, SKY, 4L, data);
                    helper.assertTrue(level.getLevelData() == data, "the world does not use the data it was given");
                    level.setDayTime(123_456);
                    helper.assertTrue(level.getDayTime() == 123_456, "the world reads " + level.getDayTime());
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    long own = level.getDayTime();
                    long other = server.overworld().getDayTime();
                    EriniumSpace.LOGGER.info("probe time: created world day time {} after 20 ticks (set to 123456), "
                            + "Overworld {} (was {})", own, other, overworld[0]);
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    helper.assertTrue(own == 123_456, "the created world's own time moved to " + own);
                    helper.assertTrue(Math.abs(other - 123_456) > 1000, "the Overworld followed: " + other);
                })
                .thenSucceed();
    }

    /** La pluie d'un monde créé tombe chez lui, pas dans l'Overworld. */
    @GameTest(template = "empty", batch = "probeWeather", timeoutTicks = 600)
    public static void probeWeatherPerWorld(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_weather");
        boolean[] overworldRain = new boolean[1];
        float[] overworldLevel = new float[1];
        helper.startSequence()
                .thenExecute(() -> {
                    ServerLevel overworld = server.overworld();
                    overworldRain[0] = overworld.isRaining();
                    overworldLevel[0] = overworld.getRainLevel(1.0F);
                    ServerLevel level = Worlds.create(server, key, SKY, 4L, new Worlds.Data(server));
                    helper.assertTrue(!level.isRaining(), "the world starts under rain");
                    level.setWeatherParameters(0, 6000, true, false);
                    helper.assertTrue(level.getLevelData().isRaining(), "setWeatherParameters did not reach the data");
                })
                .thenIdle(100)
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    ServerLevel overworld = server.overworld();
                    float rain = level.getRainLevel(1.0F);
                    EriniumSpace.LOGGER.info("probe weather: created world rain level {} (raining {}, thundering {}) after "
                            + "100 ticks, Overworld rain level {} (was {}, raining {})", rain, level.isRaining(),
                            level.isThundering(), overworld.getRainLevel(1.0F), overworldLevel[0], overworld.isRaining());
                    boolean rains = level.isRaining();
                    boolean thunders = level.isThundering();
                    boolean elsewhere = overworld.isRaining() != overworldRain[0]
                            || overworld.getRainLevel(1.0F) != overworldLevel[0];
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    helper.assertTrue(rains && rain >= 0.99F, "no rain at home: level " + rain);
                    helper.assertTrue(!thunders, "thunder without being asked");
                    helper.assertTrue(!elsewhere, "the Overworld's rain changed");
                })
                .thenSucceed();
    }

    /**
     * Fermer un monde rend-il sa mémoire ? Un bloc posé se retrouve à la réouverture ; ce qui retient le monde fermé, s'il
     * est retenu, est consigné (le résultat, oui ou non, n'est pas un échec : il règle {@code dimensions.maxLoaded}).
     */
    @GameTest(template = "empty", batch = "probeUnload", timeoutTicks = 3000)
    public static void probeUnloadReload(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_unload");
        BlockPos gold = new BlockPos(8, 10, 8);
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        Object[] state = new Object[2];
        long[] clock = new long[2];
        helper.startSequence()
                .thenExecute(() -> {
                    ServerLevel level = Worlds.create(server, key, SKY, 9L);
                    level.setChunkForced(0, 0, true);
                })
                .thenWaitUntil(() -> first.until(server.getLevel(key), List.of(gold)))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    level.setBlock(gold, Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                    helper.assertTrue(level.getBlockState(gold).is(Blocks.GOLD_BLOCK), "the block was not set");
                    level.setChunkForced(0, 0, false);
                    state[0] = new WeakReference<>(level);
                    Worlds.close(server, level);
                    helper.assertTrue(server.getLevel(key) == null, "the closed world is still registered");
                    clock[0] = System.nanoTime();
                })
                .thenWaitUntil(() -> awaitCollected(helper, server, state, clock))
                .thenExecute(() -> {
                    @SuppressWarnings("unchecked")
                    WeakReference<ServerLevel> ref = (WeakReference<ServerLevel>) state[0];
                    boolean leaked = clock[1] < 0;
                    EriniumSpace.LOGGER.info("probe unload: closed world {}", leaked
                            ? "STILL REACHABLE after 20 s of garbage collections"
                            : "collected " + clock[1] / 1_000_000 + " ms after closing");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("probe unload: retention path {}", Retention.describe(server, ref.get()));
                    }
                    ServerLevel again = Worlds.create(server, key, SKY, 9L);
                    helper.assertTrue(again != ref.get(), "the reopened world is the closed one");
                    again.setChunkForced(0, 0, true);
                })
                .thenWaitUntil(() -> second.until(server.getLevel(key), List.of(gold)))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    BlockState read = level.getBlockState(gold);
                    EriniumSpace.LOGGER.info("probe unload: block at the reopened world: {}",
                            BuiltInRegistries.BLOCK.getKey(read.getBlock()));
                    level.setChunkForced(0, 0, false);
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    helper.assertTrue(read.is(Blocks.GOLD_BLOCK), "the block was lost: " + read);
                })
                .thenSucceed();
    }

    /**
     * Un engin AxionEngine vit, bouge et sort dans un monde créé en jeu ; fermer le monde est dit comme un
     * déchargement. Sauté sans AxionEngine.
     */
    @GameTest(template = "empty", batch = "probeAxion", timeoutTicks = 2400)
    public static void probeAxionInCreatedWorld(GameTestHelper helper) {
        if (AxionBodyGameTests.skipped(helper)) {
            return;
        }
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_axion");
        Vec3 at = new Vec3(1000.5, 150, 0.5);
        List<BlockPos> centres = new ArrayList<>();
        ChunkPos origin = new ChunkPos(BlockPos.containing(at));
        for (int x = -1; x <= 3; x++) {
            for (int z = -1; z <= 1; z++) {
                centres.add(new BlockPos((origin.x + x) * 16 + 8, 64, (origin.z + z) * 16 + 8));
            }
        }
        Chunks.Await await = new Chunks.Await(helper);
        Assembly[] craft = new Assembly[1];
        ServerPlayer[] player = new ServerPlayer[1];
        double[] start = new double[1];
        UUID[] id = new UUID[1];
        Object[] leak = new Object[1];
        long[] clock = new long[2];
        helper.startSequence()
                .thenExecute(() -> {
                    ServerLevel level = Worlds.create(server, key, FLIGHT, 3L);
                    centres.forEach(pos -> level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, true));
                })
                .thenWaitUntil(() -> await.until(server.getLevel(key), centres))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    player[0] = TestPlayers.connected(helper);
                    player[0].setGameMode(GameType.CREATIVE);
                    player[0].getAbilities().flying = true;
                    player[0].teleportTo(level, at.x, at.y, at.z + 6, 0, 0);
                    craft[0] = AxionApi.get().assemblies().spawn(level, BUGGY, at, new Quaternionf());
                    id[0] = craft[0].id();
                })
                .thenWaitUntil(() -> helper.assertTrue(craft[0].isValid() && !craft[0].seats().isEmpty()
                        && craft[0].massProperties().isPresent(), "craft not simulated yet"))
                .thenExecute(() -> {
                    SeatResult result = craft[0].seat(SEAT, player[0]);
                    helper.assertTrue(result.status() == SeatResult.Status.SEATED, "not seated: " + result.status());
                    helper.assertTrue(AxionApi.get().assemblies().byId(id[0]).isPresent(), "byId does not find the craft");
                    start[0] = craft[0].transform().position().x;
                })
                .thenExecuteFor(40, () -> craft[0].setLinearVelocity(new Vec3(10, 0, 0)))
                .thenExecute(() -> {
                    double moved = craft[0].transform().position().x - start[0];
                    EriniumSpace.LOGGER.info("probe axion world: craft moved {} blocks in 40 ticks at 10 m/s, in the "
                            + "created world: {}", moved, craft[0].entity().level() == server.getLevel(key));
                    helper.assertTrue(craft[0].entity().level() == server.getLevel(key), "the craft is not in the created world");
                    helper.assertTrue(Math.abs(moved - 20) <= 3, "moved " + moved + " blocks");
                    server.getPlayerList().remove(player[0]);
                })
                .thenIdle(5)
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    centres.forEach(pos -> level.setChunkForced(pos.getX() >> 4, pos.getZ() >> 4, false));
                    leak[0] = new WeakReference<>(level);
                    Worlds.close(server, level);
                    clock[0] = System.nanoTime();
                    Worlds.erase(server, key);
                    List<String> told = LifecycleSpy.removedCauses(id[0]);
                    boolean found = AxionApi.get().assemblies().byId(id[0]).isPresent();
                    EriniumSpace.LOGGER.info("probe axion world: after closing the world, AxionEngine said {}, byId finds "
                            + "the craft: {}, craft valid: {}", told, found, craft[0].isValid());
                    helper.assertTrue(told.contains("UNLOADED"), "removed(UNLOADED) was not said: " + told);
                    helper.assertTrue(!found, "byId still finds the craft of a closed world");
                    // Ce que le test tient lui-même ne doit pas retenir le monde fermé.
                    craft[0] = null;
                    player[0] = null;
                })
                .thenWaitUntil(() -> awaitCollected(helper, server, leak, clock))
                .thenExecute(() -> {
                    boolean leaked = clock[1] < 0;
                    EriniumSpace.LOGGER.info("probe axion world: the closed world {}", leaked
                            ? "is STILL REACHABLE after 20 s of garbage collections"
                            : "was collected " + clock[1] / 1_000_000 + " ms after closing");
                    if (leaked) {
                        EriniumSpace.LOGGER.info("probe axion world: retention path {}",
                                Retention.describe(server, ((WeakReference<?>) leak[0]).get()));
                    }
                })
                .thenSucceed();
    }

    /**
     * Un billet de chunk de Forge tient un chunk sans joueur et se retire. Il survit à la fermeture du monde (écrit avec lui)
     * mais Minecraft ne le relit pas pour un monde créé après le démarrage : c'est {@code MinecraftServer.prepareLevels} qui
     * appelle {@code ForgeChunkManager.reinstatePersistentChunks} et son validateur, une fois, au démarrage. Le moteur doit
     * donc le faire lui-même ; la sonde le fait et vérifie le validateur et le chunk.
     */
    @GameTest(template = "empty", batch = "probeTickets", timeoutTicks = 2400)
    public static void probeForgeChunkManager(GameTestHelper helper) {
        MinecraftServer server = server(helper);
        ResourceKey<Level> key = Worlds.key("probe_tickets");
        BlockPos centre = new BlockPos(8, 64, 8);
        UUID owner = UUID.randomUUID();
        List<String> validated = new CopyOnWriteArrayList<>();
        ForgeChunkManager.setForcedChunkLoadingCallback(EriniumSpace.ID, (level, tickets) ->
                validated.add(level.dimension().location() + " " + tickets.getEntityTickets().keySet().stream()
                        .filter(owner::equals).count()));
        Chunks.Await first = new Chunks.Await(helper);
        Chunks.Await second = new Chunks.Await(helper);
        helper.startSequence()
                .thenExecute(() -> {
                    ServerLevel level = Worlds.create(server, key, SKY, 6L);
                    helper.assertTrue(ForgeChunkManager.forceChunk(level, EriniumSpace.ID, owner, 0, 0, true, true),
                            "forceChunk refused");
                    helper.assertTrue(validated.isEmpty(), "the validator was called without any saved ticket: " + validated);
                })
                .thenWaitUntil(() -> first.until(server.getLevel(key), List.of(centre)))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    helper.assertTrue(ForgeChunkManager.hasForcedChunks(level), "the level does not report its ticket");
                    helper.assertTrue(level.getForcedChunks().isEmpty(), "a Forge ticket shows in /forceload's list");
                    Worlds.close(server, level);
                    helper.assertTrue(server.getLevel(key) == null, "still registered");
                    ServerLevel again = Worlds.create(server, key, SKY, 6L);
                    boolean calledByItself = !validated.isEmpty();
                    boolean held = again.isPositionEntityTicking(centre);
                    ForcedChunksSavedData saved = again.getDataStorage().get(ForcedChunksSavedData::load, "chunks");
                    helper.assertTrue(saved != null, "the ticket was not written with the world");
                    ForgeChunkManager.reinstatePersistentChunks(again, saved);
                    EriniumSpace.LOGGER.info("probe tickets: after reopening, the validator was called by Minecraft: {}, "
                            + "the chunk was already held: {}; after reinstatePersistentChunks the validator was called "
                            + "{} time(s): {}", calledByItself, held, validated.size(), validated);
                    helper.assertTrue(validated.contains(key.location() + " 1"),
                            "the validator was not called with the ticket by reinstatePersistentChunks: " + validated);
                })
                .thenWaitUntil(() -> second.until(server.getLevel(key), List.of(centre)))
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    helper.assertTrue(ForgeChunkManager.forceChunk(level, EriniumSpace.ID, owner, 0, 0, false, true),
                            "the ticket was not removed");
                })
                .thenWaitUntil(() -> {
                    ServerLevel level = server.getLevel(key);
                    spend(server);
                    helper.assertTrue(!level.isPositionEntityTicking(centre), "the chunk still ticks without its ticket");
                })
                .thenExecute(() -> {
                    ServerLevel level = server.getLevel(key);
                    EriniumSpace.LOGGER.info("probe tickets: a ticket held a chunk without a player, survived a close and "
                            + "a reopen (reinstated by the caller), and released it");
                    Worlds.close(server, level);
                    Worlds.erase(server, key);
                    // Le validateur du moteur, que cette sonde a remplacé par le sien.
                    fr.eriniumgroup.space.server.SpaceServer.registerChunkValidation();
                })
                .thenSucceed();
    }

    // ---- aides ----

    /**
     * Attend que le monde dont {@code ref[0]} (une {@link WeakReference}) tient la référence soit ramassé : un ramasse-miettes
     * par tentative, puis 50 ms réelles pour que les tâches en attente du serveur s'exécutent, jusqu'à 20 s. Rend la main
     * quand il l'est (durée dans {@code clock[1]}) ou quand le délai est passé ({@code clock[1] = -1} : le monde est retenu).
     * {@code clock[0]} : l'instant de la fermeture.
     */
    static void awaitCollected(GameTestHelper helper, MinecraftServer server, Object[] ref, long[] clock) {
        WeakReference<?> weak = (WeakReference<?>) ref[0];
        System.gc();
        if (weak.get() == null) {
            clock[1] = System.nanoTime() - clock[0];
            return;
        }
        if (System.nanoTime() - clock[0] > LEAK_NANOS) {
            clock[1] = -1;
            return;
        }
        spend(server);
        helper.fail("the closed world is still reachable");
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ResourceKey<Level>[] keys(String... names) {
        @SuppressWarnings("unchecked")
        ResourceKey<Level>[] keys = new ResourceKey[names.length];
        for (int i = 0; i < names.length; i++) {
            keys[i] = Worlds.key(names[i]);
        }
        return keys;
    }

    /** Laisse 50 ms réelles au serveur pour exécuter ses tâches en attente (chargements, écritures). */
    static void spend(MinecraftServer server) {
        long end = System.nanoTime() + Chunks.PACE_MILLIS * 1_000_000;
        while (System.nanoTime() < end) {
            boolean worked = false;
            for (ServerLevel each : server.getAllLevels()) {
                worked |= each.getChunkSource().pollTask();
            }
            if (!worked) {
                LockSupport.parkNanos(200_000);
            }
        }
    }

    /**
     * Le relief de deux chunks côte à côte : la hauteur et le bloc du dessus de neuf colonnes de chacun, puis l'empreinte
     * des 512 hauteurs.
     */
    static String fingerprint(ServerLevel level) {
        StringBuilder print = new StringBuilder();
        int[] heights = new int[512];
        for (int chunk = 0; chunk < 2; chunk++) {
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    heights[chunk * 256 + dx * 16 + dz] = level.getHeight(Heightmap.Types.WORLD_SURFACE, chunk * 16 + dx, dz);
                }
            }
            for (int dx = 2; dx <= 14; dx += 6) {
                for (int dz = 2; dz <= 14; dz += 6) {
                    int x = chunk * 16 + dx;
                    int height = heights[chunk * 256 + dx * 16 + dz];
                    BlockState top = level.getBlockState(new BlockPos(x, height - 1, dz));
                    print.append(height).append(':').append(BuiltInRegistries.BLOCK.getKey(top.getBlock()).getPath())
                            .append(' ');
                }
            }
            print.append("| ");
        }
        return print.append('#').append(java.util.Arrays.hashCode(heights)).toString();
    }

    /**
     * Le stem de {@code seed_probe}, rebâti en code avec des réglages de bruit jamais enregistrés (un autre bloc de fond),
     * sur le biome et le type de dimension de cinder.
     */
    private static LevelStem inlineStem(MinecraftServer server) {
        Registry<NoiseGeneratorSettings> settings = server.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS);
        NoiseGeneratorSettings base = settings.get(SEED_PROBE);
        if (base == null) {
            throw new IllegalStateException("no seed_probe noise settings");
        }
        NoiseGeneratorSettings own = new NoiseGeneratorSettings(base.noiseSettings(), Blocks.BLACKSTONE.defaultBlockState(),
                base.defaultFluid(), base.noiseRouter(), base.surfaceRule(), base.spawnTarget(), base.seaLevel(),
                base.disableMobGeneration(), base.aquifersEnabled(), base.oreVeinsEnabled(), base.useLegacyRandomSource());
        Holder<Biome> biome = server.registryAccess().registryOrThrow(Registries.BIOME)
                .getHolderOrThrow(ResourceKey.create(Registries.BIOME, CINDER));
        Holder<DimensionType> type = server.registryAccess().registryOrThrow(Registries.DIMENSION_TYPE)
                .getHolderOrThrow(ResourceKey.create(Registries.DIMENSION_TYPE, CINDER));
        return new LevelStem(type, new NoiseBasedChunkGenerator(new FixedBiomeSource(biome), Holder.direct(own)));
    }
}
