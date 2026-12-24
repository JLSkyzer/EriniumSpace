package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.event.DimensionCreateEvent;
import fr.eriniumgroup.space.api.event.DimensionRemoveEvent;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.storage.CachedStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;

/**
 * La vie des mondes que le moteur crée en cours de partie (L03, L58, L63) : créer, décharger, recharger, retirer. Le jour
 * et la météo sont ceux de {@link Levels}, dont le registre est partagé.
 *
 * <p><b>Jamais dans la pile de l'appelant.</b> Chaque demande se range dans {@link Deferred} et s'exécute à la fin du tick
 * (fait 8 du plan : Minecraft parcourt la liste de ses mondes pendant un tick, et {@code getAllLevels()} est une vue vivante
 * lue par d'autres). Au démarrage, {@link #resume} agit tout de suite : aucun tick n'a commencé.
 *
 * <p><b>Écrit avant d'agir.</b> L'enregistrement de la phase ({@link Phase}) est écrit <i>et</i> atteint le disque avant
 * l'étape qu'il annonce : création ({@code CREATING}) avant de construire, retrait ({@code REMOVING}, avec le nom du
 * dossier qu'on va mettre de côté) avant de fermer. Un arrêt brutal laisse donc un enregistrement que {@link #resume}
 * sait achever : jamais un monde à moitié, ni deux fois le même, ni un dossier perdu.
 *
 * <p><b>Que garde ce service ?</b> Un monde créé garde son stem (écrit par le codec de Minecraft : type de dimension,
 * générateur), sa graine, ses lois et son état propre dans {@link DimensionRegistry} ; ses blocs et entités sont dans son
 * dossier, comme ceux de tout monde. Un monde de data pack n'est jamais déchargé ni retiré : il est dans le fichier du
 * monde de Minecraft, qui ne se relirait plus sans lui.
 */
final class DimensionServiceImpl implements DimensionService {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");

    private final SpaceServer space;
    private final MinecraftServer server;
    private final Levels levels;
    private final Worlds worlds;
    private final Deferred deferred = new Deferred();

    DimensionServiceImpl(SpaceServer space, Levels levels) {
        this.space = space;
        this.server = space.server();
        this.levels = levels;
        this.worlds = new Worlds(server);
    }

    private DimensionRegistry registry() {
        return levels.registry();
    }

    private CachedStore store() {
        return space.simulation().store();
    }

    // Le jour, la météo, ce qu'on sait des mondes : Levels

    @Override
    public void setClock(ResourceKey<Level> key, @Nullable Id clock, CompoundTag params) {
        levels.setClock(key, clock, params);
    }

    @Override
    public void setWeather(ResourceKey<Level> key, @Nullable Id weather, CompoundTag params) {
        levels.setWeather(key, weather, params);
    }

    @Override
    public Optional<DimensionInfo> info(ResourceKey<Level> key) {
        return levels.info(key);
    }

    @Override
    public List<DimensionInfo> all() {
        return levels.all();
    }

    // Les demandes

    /** À la fin du tick du serveur : ce qui a été demandé s'exécute. */
    void runDeferred() {
        deferred.run();
    }

    /** Le serveur s'arrête : ce qui attend est annulé. */
    void shutdown() {
        deferred.close();
    }

    @Override
    public CompletableFuture<ServerLevel> create(ResourceKey<Level> key, LevelStem stem, long seed) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stem, "stem");
        // Le stem est copié ici : il s'écrit tel qu'il est au moment de l'appel, et refusé tout de suite s'il ne s'écrit pas.
        CompoundTag written = Worlds.encode(server, stem);
        return deferred.post(() -> createNow(key, stem, written, seed));
    }

    @Override
    public CompletableFuture<Optional<ServerLevel>> load(ResourceKey<Level> key) {
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> loadNow(key));
    }

    @Override
    public CompletableFuture<Boolean> unload(ResourceKey<Level> key) {
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> unloadNow(key));
    }

    @Override
    public CompletableFuture<Boolean> remove(ResourceKey<Level> key) {
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> removeNow(key));
    }

    // Créer

    private ServerLevel createNow(ResourceKey<Level> key, LevelStem stem, CompoundTag written, long seed) {
        Id id = Convert.id(key.location());
        DimensionRegistry registry = registry();
        DimensionRecord before = registry.get(id).orElse(null);
        ServerLevel loaded = server.getLevel(key);
        if (before == null && loaded != null || before != null && before.origin() == Origin.DATAPACK) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE,
                    "world " + key.location() + " is a datapack world: Minecraft loads it, the engine does not create it");
        }
        if (before != null && before.phase() == Phase.REMOVING) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE,
                    "world " + key.location() + " is being removed");
        }
        if (before != null && before.phase() != Phase.REMOVED) {
            // Un monde que le moteur a déjà : le même stem et la même graine le rouvrent, autre chose est refusé.
            if (before.seed() != seed || !written.equals(Convert.tag(before.stem()))) {
                throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "world " + key.location()
                        + " was created with another " + (before.seed() != seed ? "seed" : "stem")
                        + ": remove it first to create it again");
            }
            return loaded != null ? loaded : reopen(before);
        }
        // Un monde neuf (ou dont la clé a été retirée).
        long created = registry.all().stream().filter(r -> r.origin() == Origin.CREATED && r.phase() != Phase.REMOVED)
                .count();
        if (created >= SpaceConfig.MAX_CREATED.get()) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                    "dimensions.maxCreated (" + SpaceConfig.MAX_CREATED.get() + ") is reached");
        }
        checkRoomToLoad();
        if (hasFiles(worlds.folder(key))) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "the folder of world " + key.location()
                    + " holds files the engine does not know: it is not mixed with a new world (remove it by hand)");
        }
        ModCalls.publish(new DimensionCreateEvent(key, stem, seed));
        DimensionRecord record = new DimensionRecord(id, Origin.CREATED, Phase.CREATING, seed,
                Convert.bytes(written), null, null, new byte[0], "", space.simulation().clock().time());
        // Sur le disque avant le monde : un arrêt brutal le laisse achever.
        try {
            durably(() -> registry.put(record));
        } catch (UncheckedIOException e) {
            undo(registry, id, before);
            throw e;
        }
        try {
            return open(record.withPhase(Phase.LOADED), Worlds.decode(server, written));
        } catch (RuntimeException | Error e) {
            // Rien n'a été construit : la clé reste libre, comme avant.
            EriniumSpace.LOGGER.error("World {} could not be created", key.location(), e);
            undo(registry, id, before);
            throw new IllegalStateException("Minecraft could not build world " + key.location() + ": " + e.getMessage(),
                    e);
        }
    }

    /** Remet l'enregistrement d'avant (ou aucun). */
    private void undo(DimensionRegistry registry, Id id, @Nullable DimensionRecord before) {
        if (before == null) {
            registry.remove(id);
        } else {
            registry.put(before);
        }
    }

    // Ouvrir

    /** Rouvre un monde que le moteur a créé, déchargé ou resté fermé. */
    private ServerLevel reopen(DimensionRecord record) {
        ResourceKey<Level> key = Convert.levelKey(record.key());
        ServerLevel loaded = server.getLevel(key);
        if (loaded != null) {
            return loaded;
        }
        checkRoomToLoad();
        LevelStem stem;
        try {
            stem = Worlds.decode(server, Convert.tag(record.stem()));
        } catch (RuntimeException e) {
            throw new IllegalStateException("world " + key.location() + " cannot be opened: " + e.getMessage(), e);
        }
        try {
            return open(record, stem);
        } catch (RuntimeException | Error e) {
            EriniumSpace.LOGGER.error("World {} could not be opened", key.location(), e);
            throw new IllegalStateException("Minecraft could not build world " + key.location() + ": " + e.getMessage(),
                    e);
        }
    }

    /** Construit le monde de cet enregistrement, et l'écrit chargé. */
    private ServerLevel open(DimensionRecord record, LevelStem stem) {
        ResourceKey<Level> key = Convert.levelKey(record.key());
        BlockPos spawn = new BlockPos(0, stem.generator().getSeaLevel() + 1, 0);
        ServerLevel level = worlds.open(key, stem, record.seed(), levels.dataFor(record, spawn));
        DimensionRecord current = registry().get(record.key()).orElse(record);
        if (current.phase() != Phase.LOADED) {
            registry().put(current.withPhase(Phase.LOADED));
        }
        return level;
    }

    private Optional<ServerLevel> loadNow(ResourceKey<Level> key) {
        ServerLevel loaded = server.getLevel(key);
        DimensionRecord record = registry().get(Convert.id(key.location())).orElse(null);
        if (loaded != null) {
            return Optional.of(loaded);
        }
        if (record == null || record.origin() != Origin.CREATED || record.phase() == Phase.REMOVED
                || record.phase() == Phase.REMOVING) {
            return Optional.empty();
        }
        return Optional.of(reopen(record));
    }

    /** @throws SpaceRefusedException si {@code dimensions.maxLoaded} mondes créés sont déjà chargés */
    private void checkRoomToLoad() {
        long open = registry().all().stream()
                .filter(r -> r.origin() == Origin.CREATED && server.getLevel(Convert.levelKey(r.key())) != null).count();
        if (open >= SpaceConfig.MAX_LOADED.get()) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                    "dimensions.maxLoaded (" + SpaceConfig.MAX_LOADED.get() + ") is reached: unload a world first");
        }
    }

    // Décharger

    /**
     * Ce qui retient un monde ouvert, ou {@code null} s'il peut se décharger. Les prises de chunks (tâche 5) et les travaux
     * de pose (tâche 8) s'ajoutent ici.
     */
    @Nullable
    private String busy(ServerLevel level) {
        if (!level.players().isEmpty()) {
            return level.players().size() + " player(s) are in it";
        }
        int craft = AxionBridge.assembliesIn(level);
        if (craft > 0) {
            return craft + " AxionEngine craft are in it";
        }
        return null;
    }

    private boolean unloadNow(ResourceKey<Level> key) {
        Id id = Convert.id(key.location());
        DimensionRecord record = registry().get(id).orElse(null);
        if (record == null || record.origin() != Origin.CREATED || record.phase() == Phase.REMOVING
                || record.phase() == Phase.REMOVED) {
            return false;
        }
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            if (record.phase() != Phase.UNLOADED) {
                registry().put(record.withPhase(Phase.UNLOADED));
            }
            return true;
        }
        String busy = busy(level);
        if (busy != null) {
            EriniumSpace.LOGGER.info("World {} stays loaded: {}", key.location(), busy);
            return false;
        }
        closeWorld(level);
        registry().get(id).ifPresent(now -> registry().put(now.withPhase(Phase.UNLOADED)));
        return true;
    }

    /**
     * Sauvegarde puis ferme. Si la sauvegarde échoue le monde reste ouvert ; si la fermeture échoue il est retiré quand
     * même et l'échec est rendu. Le monde est sauvegardé <i>avant</i> que son enregistrement change de phase : l'état propre
     * du monde s'écrit à sa sauvegarde ({@code LevelEvent.Save}).
     */
    private void closeWorld(ServerLevel level) {
        Worlds.save(level);
        try {
            worlds.close(level);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Retirer

    private boolean removeNow(ResourceKey<Level> key) {
        Id id = Convert.id(key.location());
        DimensionRecord record = registry().get(id).orElse(null);
        if (record == null || record.origin() != Origin.CREATED || record.phase() == Phase.REMOVED) {
            return false;
        }
        ServerLevel level = server.getLevel(key);
        if (record.phase() != Phase.REMOVING) {
            String why = level == null ? null : busy(level);
            if (why == null && space.regions().refersToDimension(id)) {
                why = "a region is in it";
            }
            if (why == null && space.vessels().refersToDimension(id)) {
                why = "a vehicle is in it";
            }
            if (why != null) {
                throw new SpaceRefusedException(SpaceRefusedException.IN_USE,
                        "world " + key.location() + " cannot be removed: " + why);
            }
            ModCalls.publish(new DimensionRemoveEvent(key));
            // Le nom du dossier de côté s'écrit avec la phase : une reprise sait où il est allé.
            DimensionRecord removing = record.withPhase(Phase.REMOVING).withAside(asideName(id));
            durably(() -> registry().put(removing));
            record = removing;
        }
        if (level != null) {
            closeWorld(level);
        }
        finishRemoval(registry().get(id).orElse(record));
        return true;
    }

    /** Met le dossier de côté s'il est là, puis écrit le monde retiré. */
    private void finishRemoval(DimensionRecord record) {
        ResourceKey<Level> key = Convert.levelKey(record.key());
        Path folder = worlds.folder(key);
        Path aside = server.getWorldPath(LevelResource.ROOT).resolve(record.aside());
        if (Files.isDirectory(folder)) {
            try {
                Files.createDirectories(aside.getParent());
                move(folder, aside);
            } catch (IOException e) {
                throw new UncheckedIOException("the folder of world " + key.location() + " cannot be set aside, "
                        + "the removal will be finished at the next start", e);
            }
        }
        LevelSeeds.forget(key);
        durably(() -> registry().put(registry().get(record.key()).orElse(record).withPhase(Phase.REMOVED)));
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to);
        }
    }

    /** Où le dossier d'un monde retiré va : sous le dossier du moteur, jamais effacé, jamais pris pour une dimension. */
    private String asideName(Id id) {
        String stamp = LocalDateTime.now().format(STAMP);
        Path root = server.getWorldPath(LevelResource.ROOT);
        String base = "eriniumspace/removed/" + id.namespace() + "/" + id.path() + "-" + stamp;
        String name = base;
        for (int n = 2; Files.exists(root.resolve(name)); n++) {
            name = base + "-" + n;
        }
        return name;
    }

    // Au démarrage

    /**
     * Reprend ce que l'arrêt a laissé : un monde chargé est rouvert, un monde dont la création a été interrompue est achevé,
     * un retrait interrompu est terminé (dossier mis de côté). Un seul monde par clé, jamais deux : un monde déjà ouvert
     * n'est pas rouvert. Un monde qu'on ne peut pas rouvrir (un mod ou un type disparu) reste tel que l'enregistrement le
     * dit et le journal l'explique. À appeler avant le premier tick, ou par un essai qui rejoue un démarrage.
     */
    void resume() {
        for (DimensionRecord record : registry().all()) {
            if (record.origin() != Origin.CREATED) {
                continue;
            }
            try {
                switch (record.phase()) {
                    case CREATING, LOADED -> {
                        if (server.getLevel(Convert.levelKey(record.key())) == null) {
                            EriniumSpace.LOGGER.info("World {} is {}: opening it", record.key(),
                                    record.phase() == Phase.CREATING ? "being created (interrupted)" : "loaded at the stop");
                            ServerLevel level = openRecorded(record);
                            if (level == null) {
                                EriniumSpace.LOGGER.error("World {} stays closed", record.key());
                            }
                        }
                    }
                    case REMOVING -> {
                        EriniumSpace.LOGGER.info("World {} is being removed (interrupted): finishing", record.key());
                        ServerLevel level = server.getLevel(Convert.levelKey(record.key()));
                        if (level != null) {
                            closeWorld(level);
                        }
                        finishRemoval(record);
                    }
                    case UNLOADED, REMOVED -> {
                    }
                }
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("World {} cannot be resumed from its phase {}: it is left as it is",
                        record.key(), record.phase(), e);
            }
        }
    }

    /** Ouvre sans les limites : ce qui était ouvert à l'arrêt l'est au démarrage. */
    @Nullable
    private ServerLevel openRecorded(DimensionRecord record) {
        ResourceKey<Level> key = Convert.levelKey(record.key());
        LevelStem stem = Worlds.decode(server, Convert.tag(record.stem()));
        ServerLevel level = open(record, stem);
        return server.getLevel(key) == level ? level : null;
    }

    private void durably(Runnable work) {
        store().batch(true, work);
    }

    private static boolean hasFiles(Path folder) {
        if (!Files.isDirectory(folder)) {
            return false;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            return files.anyMatch(Files::isRegularFile);
        } catch (IOException e) {
            // Dans le doute il y a des fichiers : on ne mêle pas un monde neuf à ce qu'on ne sait pas lire.
            return true;
        }
    }
}
