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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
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
    /** Ce qui est encore revenu après autant de retraits de suite reviendrait toujours : on cesse de le retirer. */
    private static final int CLEARINGS = 10;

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
    public void setSeed(ResourceKey<Level> key, long seed, boolean evenWithTerrain) {
        onServerThread();
        levels.setSeed(key, seed, evenWithTerrain);
    }

    @Override
    public void setStem(ResourceKey<Level> key, LevelStem stem, boolean evenIfBlocksAreLost) {
        onServerThread();
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stem, "stem");
        CompoundTag written = Worlds.encode(server, stem);
        DimensionRecord record = registry().get(Convert.id(key.location())).orElse(null);
        if (record == null || record.origin() != Origin.CREATED || record.phase() != Phase.UNLOADED) {
            throw new IllegalArgumentException("world " + key.location() + " is not a created world that is unloaded");
        }
        if (!evenIfBlocksAreLost) {
            DimensionType before = Worlds.decode(server, Convert.tag(record.stem())).type().value();
            DimensionType after = stem.type().value();
            if (after.minY() > before.minY() || after.minY() + after.height() < before.minY() + before.height()) {
                throw new IllegalStateException("the new type of world " + key.location() + " covers y " + after.minY()
                        + " to " + (after.minY() + after.height()) + ", less than " + before.minY() + " to "
                        + (before.minY() + before.height()) + ": blocks outside would be lost");
            }
        }
        durably(() -> registry().put(record.withStem(Convert.bytes(written))));
    }

    @Override
    public WorldBorder ownBorder(ResourceKey<Level> key) {
        onServerThread();
        return levels.ownBorder(key);
    }

    @Override
    public void shareBorder(ResourceKey<Level> key) {
        onServerThread();
        levels.shareBorder(key);
    }

    @Override
    public void setGameRule(ResourceKey<Level> key, GameRules.Key<?> rule, @Nullable String value) {
        onServerThread();
        levels.setGameRule(key, rule, value);
    }

    @Override
    public void setDifficulty(ResourceKey<Level> key, @Nullable Difficulty difficulty) {
        onServerThread();
        levels.setDifficulty(key, difficulty);
    }

    @Override
    public Optional<LevelStem> stem(ResourceKey<Level> key) {
        onServerThread();
        DimensionRecord record = registry().get(Convert.id(key.location())).orElse(null);
        if (record == null || record.origin() != Origin.CREATED) {
            return server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).getOptional(key.location());
        }
        if (record.phase() == Phase.REMOVED || record.stem().length == 0) {
            return Optional.empty();
        }
        try {
            return Optional.of(Worlds.decode(server, Convert.tag(record.stem())));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.warn("Space worlds: the stem of {} cannot be read: {}", key.location(), e.getMessage());
            return Optional.empty();
        }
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

    /** Les quatre demandes se font sur le fil du serveur : ce qui les range, les exécute et les compte n'est pas partagé. */
    private void onServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    @Override
    public CompletableFuture<ServerLevel> create(ResourceKey<Level> key, LevelStem stem, long seed) {
        onServerThread();
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(stem, "stem");
        // Les arguments qui ne peuvent jamais convenir sont refusés ici, par une exception de l'appel (une erreur de
        // programmation, pas un état du serveur) : une clé sans dossier à elle, un type de dimension non déclaré, un stem
        // qui ne s'écrit pas. Le stem est copié ici : il s'écrit tel qu'il est au moment de l'appel.
        worlds.checkKey(key);
        CompoundTag written = Worlds.encode(server, stem);
        return deferred.post(() -> createNow(key, stem, written, seed));
    }

    @Override
    public CompletableFuture<Optional<ServerLevel>> load(ResourceKey<Level> key) {
        onServerThread();
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> loadNow(key));
    }

    @Override
    public CompletableFuture<Boolean> unload(ResourceKey<Level> key) {
        onServerThread();
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> unloadNow(key));
    }

    /**
     * Comme {@link #unload}, mais {@code stillWanted} est relu au moment de décharger, à la fin du tick : s'il rend faux le monde
     * reste ouvert et le futur rend {@code false}. Le demandeur y remet ce que ce service ne sait pas (un véhicule posé entre-temps,
     * une demande de monde dans le même tick).
     */
    CompletableFuture<Boolean> unloadIf(ResourceKey<Level> key, BooleanSupplier stillWanted) {
        onServerThread();
        Objects.requireNonNull(key, "key");
        return deferred.post(() -> unloadNow(key, stillWanted));
    }

    @Override
    public CompletableFuture<Boolean> remove(ResourceKey<Level> key) {
        onServerThread();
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
        // Au plafond, le moteur reprend d'abord le monde d'une surface que personne n'a jamais vue, si le réglage le permet.
        while (createdCount() >= SpaceConfig.MAX_CREATED.get() && space.surfaces().reclaimOne()) {
            // un monde de moins à chaque tour
        }
        if (createdCount() >= SpaceConfig.MAX_CREATED.get()) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                    "dimensions.maxCreated (" + SpaceConfig.MAX_CREATED.get() + ") is reached");
        }
        checkRoomToLoad();
        checkNoNesting(key);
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
            // Rien n'a été construit (Worlds.open ferme ce qu'il avait ouvert) : la clé reste libre, comme avant.
            EriniumSpace.LOGGER.error("World {} could not be created", key.location(), e);
            undo(registry, id, before);
            throw new IllegalStateException("Minecraft could not build world " + key.location() + ": " + e.getMessage(),
                    e);
        }
    }

    /**
     * Remet l'enregistrement d'avant (ou aucun), <b>sur le disque</b> comme l'écriture qu'il défait : un retour en arrière
     * qui resterait en mémoire laisserait {@code CREATING} sur le disque, et le prochain démarrage achèverait une création
     * que l'appelant a vue échouer. Si l'écriture échoue, le journal le dit et c'est cette reprise qui s'en chargera.
     */
    private void undo(DimensionRegistry registry, Id id, @Nullable DimensionRecord before) {
        try {
            durably(() -> {
                if (before == null) {
                    registry.remove(id);
                } else {
                    registry.put(before);
                }
            });
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("The record of world {} could not be put back on disk: the next start will "
                    + "finish the creation that failed", id, e);
        }
    }

    /**
     * Refuse une clé dont le dossier contient celui d'un autre monde, ou y est contenu ({@code ns:a} et {@code ns:a/b}) :
     * deux mondes ne partagent aucun fichier. Les mondes retirés (dossier mis de côté) ne comptent pas.
     *
     * @throws SpaceRefusedException {@code IN_USE} si un autre monde est imbriqué avec celui-ci
     */
    private void checkNoNesting(ResourceKey<Level> key) {
        Path mine = worlds.normalizedFolder(key);
        Path dimensions = server.getWorldPath(LevelResource.ROOT).resolve("dimensions").toAbsolutePath().normalize();
        Set<ResourceKey<Level>> others = new LinkedHashSet<>();
        registry().all().stream().filter(r -> r.phase() != Phase.REMOVED).forEach(r -> others.add(Convert.levelKey(r.key())));
        server.getAllLevels().forEach(level -> others.add(level.dimension()));
        for (ResourceKey<Level> other : others) {
            if (other.equals(key)) {
                continue;
            }
            Path theirs = worlds.normalizedFolder(other);
            // Les trois dimensions de Minecraft ont leur dossier à la racine du monde : elles ne sont pas sous dimensions/.
            if (theirs.startsWith(dimensions) && (mine.startsWith(theirs) || theirs.startsWith(mine))) {
                throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "the folder of world " + key.location()
                        + " is inside the folder of world " + other.location() + " or holds it: two worlds never share files");
            }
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

    /**
     * Construit le monde de cet enregistrement, et l'écrit chargé, <b>sur le disque</b>. Si cette écriture échoue le monde
     * est refermé : le disque dirait encore « en création » ou « déchargé » d'un monde ouvert, et la reprise, le comptage et
     * un arrêt brutal se fieraient à un enregistrement qui ment.
     */
    private ServerLevel open(DimensionRecord record, LevelStem stem) {
        ResourceKey<Level> key = Convert.levelKey(record.key());
        BlockPos spawn = new BlockPos(0, stem.generator().getSeaLevel() + 1, 0);
        ServerLevel level = worlds.open(key, stem, record.seed(), levels.dataFor(record, spawn));
        // Ses prises de chunks, d'un passage précédent, se reposent.
        space.holds().opened(level);
        DimensionRecord current = registry().get(record.key()).orElse(record);
        if (current.phase() != Phase.LOADED) {
            try {
                durably(() -> registry().put(current.withPhase(Phase.LOADED)));
            } catch (RuntimeException | Error e) {
                try {
                    worlds.close(level);
                } catch (IOException | RuntimeException | Error closing) {
                    e.addSuppressed(closing);
                }
                throw e;
            }
        }
        return level;
    }

    /**
     * Rouvre tout de suite le monde que le moteur a créé et déchargé, pour un joueur qui s'y connecte : Minecraft lit sa
     * dimension dans ses données avant de le placer, et l'enverrait au point d'apparition de l'Overworld si le monde n'était pas
     * là. À la connexion seulement (hors du parcours des mondes) ; un monde que le moteur n'a pas créé, retiré, ou qui ne peut pas
     * s'ouvrir est rendu vide, et le joueur est traité comme celui d'une dimension disparue.
     */
    Optional<ServerLevel> reopenNow(ResourceKey<Level> key) {
        try {
            Optional<ServerLevel> level = loadNow(key);
            level.ifPresent(opened -> space.surfaces().touch(Convert.dimension(opened)));
            return level;
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.warn("World {} cannot be opened for a player who was in it: {}", key.location(),
                    e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Un joueur qui meurt peut renaître dans le monde de son lit ou de son point d'ancrage ; si le moteur l'a déchargé, Minecraft
     * le replacerait au point d'apparition du monde : on le rouvre pendant l'écran de mort, à la fin du tick.
     */
    void reopenForRespawn(ServerPlayer player) {
        ResourceKey<Level> wanted = player.getRespawnDimension();
        if (player.getRespawnPosition() == null || wanted.equals(Level.OVERWORLD) || server.getLevel(wanted) != null) {
            return;
        }
        deferred.post(() -> reopenNow(wanted));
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

    /** Les mondes créés qui ne sont pas retirés, chargés ou non. */
    long createdCount() {
        return registry().all().stream().filter(r -> r.origin() == Origin.CREATED && r.phase() != Phase.REMOVED).count();
    }

    /** Les mondes créés qui sont chargés en ce moment. */
    long loadedCount() {
        return registry().all().stream()
                .filter(r -> r.origin() == Origin.CREATED && server.getLevel(Convert.levelKey(r.key())) != null).count();
    }

    /**
     * Au plafond, le moteur décharge d'abord le monde de surface oisif depuis le plus longtemps, si le réglage le permet.
     *
     * @throws SpaceRefusedException si {@code dimensions.maxLoaded} mondes créés sont déjà chargés et qu'aucun ne peut partir
     */
    private void checkRoomToLoad() {
        while (loadedCount() >= SpaceConfig.MAX_LOADED.get() && space.surfaces().makeRoom()) {
            // un monde de moins à chaque tour
        }
        long open = loadedCount();
        if (open >= SpaceConfig.MAX_LOADED.get()) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                    "dimensions.maxLoaded (" + SpaceConfig.MAX_LOADED.get() + ") is reached: unload a world first");
        }
    }

    // Décharger

    /**
     * Ce qui retient un monde ouvert, ou {@code null} s'il peut se décharger : un joueur, un engin d'AxionEngine (ou
     * AxionEngine qui ne sait pas dire s'il y en a : dans le doute le monde reste), un passage en cours qui en part ou y
     * arrive, une parcelle à vider (pas une mise de côté, qui le retiendrait pour toujours). Les prises de chunks (tâche 5) et les travaux de pose (tâche 8)
     * s'ajoutent ici.
     */
    @Nullable
    private String busy(ServerLevel level, boolean forRemoval) {
        if (!level.players().isEmpty()) {
            return level.players().size() + " player(s) are in it";
        }
        int craft = AxionBridge.assembliesIn(level);
        if (craft == AxionBridge.UNKNOWN) {
            return "AxionEngine does not say which craft are in it";
        }
        if (craft > 0) {
            return craft + " AxionEngine craft are in it";
        }
        if (space.transits().involves(level.dimension())) {
            return "a passage to or from it is under way";
        }
        if (space.regions().erasesIn(Convert.dimension(level))) {
            return "a freed parcel of it is being emptied";
        }
        if (space.structureLocks().anyIn(Convert.dimension(level))) {
            return "a construction job holds a zone of it";
        }
        int held = forRemoval ? 0 : space.holds().heldIn(Convert.dimension(level));
        if (held > 0) {
            return held + " chunk hold(s) keep it loaded (release them, or remove the world)";
        }
        return null;
    }

    /** Ce qui retient ce monde ouvert, ou {@code null} : la raison que donne {@code unload}, lue sans rien décharger. */
    @Nullable
    String busyReason(ServerLevel level) {
        return busy(level, false);
    }

    private boolean unloadNow(ResourceKey<Level> key) {
        return unloadNow(key, () -> true);
    }

    /** Décharge si rien ne le retient et si {@code stillWanted} le veut encore ; sinon le monde reste ouvert. */
    boolean unloadNow(ResourceKey<Level> key, BooleanSupplier stillWanted) {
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
        String busy = busy(level, false);
        if (busy != null) {
            EriniumSpace.LOGGER.info("World {} stays loaded: {}", key.location(), busy);
            return false;
        }
        if (!stillWanted.getAsBoolean()) {
            EriniumSpace.LOGGER.info("World {} stays loaded: it is needed again", key.location());
            return false;
        }
        List<Entity> unsavable = unsavable(level);
        if (!unsavable.isEmpty()) {
            EriniumSpace.LOGGER.warn("World {} stays loaded: it has entities in a chunk whose stored entities cannot be read. "
                    + "Minecraft never writes such a chunk, and would wait for it for ever when it saves the whole world (at the "
                    + "stop of the server too). Move them elsewhere or kill them: {}", key.location(), named(unsavable));
            return false;
        }
        try {
            closeWorld(level);
        } finally {
            // Une fermeture qui échoue retire quand même le monde : c'est lui qui dit sa phase, pas la fermeture.
            if (server.getLevel(key) == null) {
                registry().get(id).ifPresent(now -> registry().put(now.withPhase(Phase.UNLOADED)));
            }
        }
        return true;
    }

    /**
     * Ce que Minecraft ne saura pas écrire de ce monde ({@link Worlds#unsavable}), une fois vidé ce qui devait l'être. Une entité
     * qu'on retire peut en laisser d'autres au même endroit : on recompte après chaque retrait, {@link #CLEARINGS} fois au plus.
     */
    private List<Entity> unsavable(ServerLevel level) {
        List<Entity> unsavable = Worlds.unsavable(level);
        for (int clearing = 0; clearing < CLEARINGS && space.regions().eraseEntities(level, unsavable); clearing++) {
            unsavable = Worlds.unsavable(level);
        }
        return unsavable;
    }

    private static String named(List<Entity> entities) {
        String named = entities.stream().limit(10).map(entity -> EntityType.getKey(entity.getType()) + " " + entity.getUUID()
                + " in chunk " + entity.chunkPosition()).collect(Collectors.joining(", "));
        return entities.size() <= 10 ? named : named + " and " + (entities.size() - 10) + " more";
    }

    /**
     * Sauvegarde puis ferme. Si la sauvegarde échoue le monde reste ouvert ; si la fermeture échoue il est retiré quand
     * même et l'échec est rendu. Le monde est sauvegardé <i>avant</i> que son enregistrement change de phase : l'état propre
     * du monde s'écrit à sa sauvegarde ({@code LevelEvent.Save}). Rien ne doit y rester d'{@linkplain #unsavable impossible à
     * écrire}.
     */
    private void closeWorld(ServerLevel level) {
        space.regions().closing(level);
        Worlds.save(level);
        try {
            worlds.close(level);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // Retirer

    /**
     * Ferme un monde qu'on retire, avec ou sans ce que Minecraft ne sait pas écrire : ce monde s'en va de toute façon. Son
     * fichier illisible reste tel quel dans le dossier mis de côté.
     *
     * @throws IllegalStateException si un mod y fait revenir une entité chaque fois qu'on en sort une : le monde reste ouvert,
     *                               le fermer figerait le serveur
     */
    private void closeRemoved(ServerLevel level) {
        List<Entity> unsavable = unsavable(level);
        for (int clearing = 0; !unsavable.isEmpty(); clearing++) {
            if (clearing == CLEARINGS) {
                throw new IllegalStateException("world " + level.dimension().location() + " cannot be closed: each time the "
                        + "entities Minecraft cannot write are taken out of it, others appear: " + named(unsavable));
            }
            EriniumSpace.LOGGER.warn("World {} is removed without these entities, which Minecraft cannot write, because those "
                    + "stored in the same chunk cannot be read: {}", level.dimension().location(), named(unsavable));
            // Comme Minecraft d'un morceau qui se décharge : rien ne tombe, et aucun mod ne peut s'y opposer.
            unsavable.forEach(entity -> entity.setRemoved(Entity.RemovalReason.UNLOADED_TO_CHUNK));
            unsavable = Worlds.unsavable(level);
        }
        closeWorld(level);
    }

    private boolean removeNow(ResourceKey<Level> key) {
        return removeNow(key, () -> true);
    }

    /** Retire si rien ne s'y oppose et si {@code stillWanted} le veut encore (jugé avant tout effet) ; faux sinon. */
    boolean removeNow(ResourceKey<Level> key, BooleanSupplier stillWanted) {
        Id id = Convert.id(key.location());
        DimensionRecord record = registry().get(id).orElse(null);
        if (record == null || record.origin() != Origin.CREATED || record.phase() == Phase.REMOVED) {
            return false;
        }
        if (record.phase() != Phase.REMOVING && !stillWanted.getAsBoolean()) {
            return false;
        }
        ServerLevel level = server.getLevel(key);
        // Les refus se jugent à chaque appel, même pour un retrait repris après un échec (sauvegarde, déplacement) : le
        // monde est resté ouvert entre-temps, un joueur ou une région a pu y venir.
        String why = level == null ? null : busy(level, true);
        if (why == null && space.regions().refersToDimension(id)) {
            why = "a region is in it";
        }
        if (why == null && space.vessels().refersToDimension(id)) {
            why = "a vehicle is in it";
        }
        if (why == null && space.zones().refersToDimension(id)) {
            why = "a zone or a pressurized volume is fixed in it (remove it first)";
        }
        if (why == null && space.regions().erasesIn(id)) {
            why = "a freed parcel of it is being emptied";
        }
        if (why != null) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE,
                    "world " + key.location() + " cannot be removed: " + why);
        }
        if (record.phase() != Phase.REMOVING) {
            ModCalls.publish(new DimensionRemoveEvent(key));
            // Le nom du dossier de côté s'écrit avec la phase : une reprise sait où il est allé.
            DimensionRecord removing = record.withPhase(Phase.REMOVING).withAside(asideName(id));
            durably(() -> registry().put(removing));
            record = removing;
        }
        closeAndFinish(level, registry().get(id).orElse(record));
        return true;
    }

    /** Ferme ce monde s'il est ouvert, puis achève son retrait : une fermeture qui échoue l'a retiré quand même, et est rendue. */
    private void closeAndFinish(@Nullable ServerLevel level, DimensionRecord record) {
        RuntimeException failure = null;
        if (level != null) {
            try {
                closeRemoved(level);
            } catch (RuntimeException e) {
                if (server.getLevel(level.dimension()) != null) {
                    throw e;
                }
                failure = e;
            }
        }
        try {
            finishRemoval(registry().get(record.key()).orElse(record));
        } catch (RuntimeException e) {
            if (failure != null) {
                e.addSuppressed(failure);
            }
            throw e;
        }
        if (failure != null) {
            throw failure;
        }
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
        // Ses prises de chunks s'en vont avec lui : leurs billets étaient dans le dossier qu'on vient de mettre de côté.
        space.holds().releaseWorld(record.key());
        space.regions().removed(record.key());
        space.vessels().worldRemoved(record.key());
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
                        closeAndFinish(server.getLevel(Convert.levelKey(record.key())), record);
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
