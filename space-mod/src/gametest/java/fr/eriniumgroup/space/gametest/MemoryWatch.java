package fr.eriniumgroup.space.gametest;

import com.sun.management.HotSpotDiagnosticMXBean;
import fr.eriniumgroup.space.EriniumSpace;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.management.ManagementFactory;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import javax.management.JMException;
import javax.management.ObjectName;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestTicker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ThreadedLevelLightEngine;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * La mémoire vivante au fil d'une passe, sur demande : {@code -Pmemory=<n>} ({@code eriniumspace.memory}). À chaque
 * changement de lot, un ramassage complet, puis une ligne dans {@code memory/live.tsv} (dossier du jeu) : le lot fini, les
 * Mio vivants, et ce qui est encore en mémoire face à ce qui devrait l'être (mondes, joueurs, chunks, entités). Tous les
 * {@code n} lots, un histogramme des classes ({@code memory/histo-<lot>.txt}). Sans la propriété, rien n'est fait.
 *
 * <p>« Tenu » : un objet que le jeu a lâché (monde fermé, joueur parti, chunk déchargé, entité retirée) et que le
 * ramassage complet n'a pas pris. Un chunk en attente d'écriture compte comme tenu : quelques centaines n'ont rien d'anormal,
 * un nombre qui ne fait que monter, si.
 *
 * <p>{@code -PmemorySeconds=<s>} ({@code eriniumspace.memory.seconds}) : aussi une ligne toutes les {@code s} secondes à
 * l'intérieur d'un lot, notée « lot... ». {@code pipeline} dit ce que la chaîne des chunks de Minecraft n'a pas fini,
 * monde par monde : porteurs de chunk / déchargements en attente / tâches de lumière en attente. {@code tickets} dit qui
 * tient les chunks : les billets de chaque monde, par type.
 *
 * <p>{@code -Pdump=<lot>} ou {@code -Pdump=<Mio>} ({@code eriniumspace.dump}) : vide le tas dans {@code memory/heap.hprof}, à la
 * fin de ce lot, ou la première fois que la mémoire vivante passe ce nombre. À supprimer une fois lu.
 *
 * <p>Chacune des trois suffit à mettre le suivi en marche ; les histogrammes ne viennent qu'avec {@code -Pmemory}.
 *
 * <p>Sans aucune propriété, une seule chose : un lot qui tient plus de {@link #MANY} chunks est dit au journal, une fois. Une
 * passe morte par manque de mémoire nomme ainsi le lot qui l'a remplie.
 */
@Mod.EventBusSubscriber(modid = EriniumSpace.ID)
public final class MemoryWatch {
    private static final int EVERY = Integer.getInteger("eriniumspace.memory", 0);
    private static final long SECONDS = Long.getLong("eriniumspace.memory.seconds", 0);
    private static final String DUMP = System.getProperty("eriniumspace.dump", "");
    private static final boolean WATCHING = EVERY > 0 || SECONDS > 0 || !DUMP.isEmpty();
    /** Les chunks tenus à la fois au-delà desquels un lot est dit : 1,3 Gio environ dans un monde haut de 2416 blocs. */
    private static final int MANY = 15_000;
    private static final Path FOLDER = Path.of("memory");
    private static final List<WeakReference<ServerLevel>> LEVELS = new ArrayList<>();
    private static final List<WeakReference<Entity>> PLAYERS = new ArrayList<>();
    private static final List<WeakReference<Entity>> ENTITIES = new ArrayList<>();
    private static final List<WeakReference<LevelChunk>> CHUNKS = new ArrayList<>();
    private static String batch = "";
    private static int batches;
    private static long last;
    private static boolean dumped;
    private static String crowded = "";

    private MemoryWatch() {
    }

    @SubscribeEvent
    public static void level(LevelEvent.Load event) {
        if (WATCHING && event.getLevel() instanceof ServerLevel level) {
            LEVELS.add(new WeakReference<>(level));
        }
    }

    @SubscribeEvent
    public static void entity(EntityJoinLevelEvent event) {
        if (WATCHING && !event.getLevel().isClientSide) {
            (event.getEntity() instanceof ServerPlayer ? PLAYERS : ENTITIES).add(new WeakReference<>(event.getEntity()));
        }
    }

    @SubscribeEvent
    public static void chunk(ChunkEvent.Load event) {
        if (WATCHING && event.getChunk() instanceof LevelChunk chunk && !event.getLevel().isClientSide()) {
            // Ce rendez-vous peut venir d'un autre fil que celui du serveur.
            synchronized (CHUNKS) {
                CHUNKS.add(new WeakReference<>(chunk));
            }
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            return;
        }
        String now = playing();
        crowd(event.getServer(), now);
        if (!WATCHING) {
            return;
        }
        boolean inside = now.equals(batch) && SECONDS > 0 && System.nanoTime() - last > SECONDS * 1_000_000_000;
        if (now.isEmpty() || now.equals(batch) && !inside) {
            return;
        }
        String done = batch.isEmpty() ? "(start)" : inside ? batch + "..." : batch;
        batch = now;
        note(event.getServer(), done);
        last = System.nanoTime();
    }

    /** Après le dernier lot, plus aucun ne commence : le sien s'écrit ici. */
    @SubscribeEvent
    public static void stopping(ServerStoppingEvent event) {
        if (WATCHING && !batch.isEmpty()) {
            note(event.getServer(), batch);
            batch = "";
        }
    }

    private static void note(MinecraftServer server, String done) {
        try {
            write(server, done);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (JMException | ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void crowd(MinecraftServer server, String now) {
        int chunks = 0;
        for (ServerLevel level : server.getAllLevels()) {
            chunks += level.getChunkSource().getLoadedChunksCount();
        }
        if (chunks > MANY && !now.equals(crowded)) {
            crowded = now;
            EriniumSpace.LOGGER.warn("Test batch {} holds {} chunks at once: a whole run may end out of memory", now, chunks);
        }
    }

    /** Le lot qui se joue, vide entre deux. */
    private static String playing() {
        try {
            for (Object info : (Collection<?>) Chunks.read(GameTestTicker.class, GameTestTicker.SINGLETON, "testInfos")) {
                return ((GameTestInfo) info).getTestFunction().getBatchName();
            }
            return "";
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void write(MinecraftServer server, String done) throws IOException, JMException,
            ReflectiveOperationException {
        Files.createDirectories(FOLDER);
        long start = System.nanoTime();
        System.gc();
        long used = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed() >> 20;
        long pause = (System.nanoTime() - start) / 1_000_000;
        int loaded = 0;
        int open = 0;
        StringBuilder worlds = new StringBuilder();
        StringBuilder pipeline = new StringBuilder();
        StringBuilder tickets = new StringBuilder();
        for (ServerLevel level : server.getAllLevels()) {
            int chunks = level.getChunkSource().getLoadedChunksCount();
            loaded += chunks;
            open++;
            if (chunks > 0) {
                worlds.append(level.dimension().location().getPath()).append('=').append(chunks).append(' ');
            }
            ChunkMap map = level.getChunkSource().chunkMap;
            int holders = size(ChunkMap.class, map, "updatingChunkMap");
            int unloads = size(ChunkMap.class, map, "pendingUnloads");
            int lights = size(ThreadedLevelLightEngine.class, level.getChunkSource().getLightEngine(), "lightTasks");
            if (holders + unloads + lights > 0) {
                pipeline.append(level.dimension().location().getPath()).append('=').append(holders).append('/')
                        .append(unloads).append('/').append(lights).append(' ');
            }
            Map<String, Integer> types = new TreeMap<>();
            for (Object here : ((Map<?, ?>) Chunks.read(DistanceManager.class, map.getDistanceManager(), "tickets")).values()) {
                ((Collection<?>) here).forEach(each -> types.merge(((Ticket<?>) each).getType().toString(), 1, Integer::sum));
            }
            if (!types.isEmpty()) {
                tickets.append(level.dimension().location().getPath()).append(types.toString().replace(" ", "")).append(' ');
            }
        }
        Path file = FOLDER.resolve("live.tsv");
        if (batches == 0) {
            Files.writeString(file, "n\tbatch\tlive_mib\tgc_ms\tlevels_open\tlevels_held\tplayers_online\tplayers_held"
                    + "\tchunks_loaded\tchunks_held\tentities_held\tworlds\tpipeline\ttickets\n");
        }
        List<LevelChunk> chunks;
        synchronized (CHUNKS) {
            CHUNKS.removeIf(ref -> ref.get() == null);
            chunks = CHUNKS.stream().map(WeakReference::get).filter(java.util.Objects::nonNull).toList();
        }
        // « loaded » de Forge suit le chunk : faux dès qu'il est déchargé.
        long chunksHeld = chunks.stream().filter(chunk -> !loaded(chunk)).count();
        String line = String.format(Locale.ROOT, "%d\t%s\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%d\t%s\t%s\t%s%n", batches, done, used,
                pause, open, held(LEVELS, level -> server.getLevel(level.dimension()) != level),
                server.getPlayerList().getPlayers().size(),
                held(PLAYERS, player -> !server.getPlayerList().getPlayers().contains(player)), loaded, chunksHeld,
                held(ENTITIES, Entity::isRemoved), worlds.toString().strip(), pipeline.toString().strip(),
                tickets.toString().strip());
        Files.writeString(file, line, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        if (EVERY > 0 && batches % EVERY == 0) {
            String histogram = (String) ManagementFactory.getPlatformMBeanServer().invoke(
                    new ObjectName("com.sun.management:type=DiagnosticCommand"), "gcClassHistogram",
                    new Object[] {new String[0]}, new String[] {String[].class.getName()});
            Files.writeString(FOLDER.resolve("histo-" + batches + "-" + done.replaceAll("\\W", "_") + ".txt"), histogram);
        }
        if (!dumped && (DUMP.matches("\\d+") ? used > Long.parseLong(DUMP) : done.equals(DUMP))) {
            dumped = true;
            Path dump = FOLDER.resolve("heap.hprof").toAbsolutePath();
            Files.deleteIfExists(dump);
            ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class).dumpHeap(dump.toString(), true);
        }
        batches++;
    }

    private static int size(Class<?> type, Object from, String field) throws ReflectiveOperationException {
        Object value = Chunks.read(type, from, field);
        return value instanceof Map<?, ?> map ? map.size() : ((Collection<?>) value).size();
    }

    private static boolean loaded(LevelChunk chunk) {
        try {
            Field field = LevelChunk.class.getDeclaredField("loaded");
            field.setAccessible(true);
            return field.getBoolean(chunk);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> long held(List<WeakReference<T>> all, Predicate<T> gone) {
        all.removeIf(ref -> ref.get() == null);
        return all.stream().map(WeakReference::get).filter(each -> each != null && gone.test(each)).count();
    }
}
