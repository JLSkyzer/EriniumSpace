package fr.eriniumgroup.space.server;

import com.google.common.collect.ImmutableList;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.mixin.EntitySectionManagerAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import it.unimi.dsi.fastutil.longs.LongIterator;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import net.minecraft.Util;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.ForcedChunksSavedData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.entity.ChunkEntities;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.world.ForgeChunkManager;
import net.minecraftforge.event.level.LevelEvent;

/**
 * Ouvre et ferme un monde en pleine partie : la recette de {@code MinecraftServer.createLevels} (ouverture) et de
 * {@code stopServer} (fermeture), que Minecraft ne propose qu'au démarrage et à l'arrêt. Établie par les sondes du lot 3
 * (tâche 1) ; ne touche pas aux enregistrements du moteur, que {@link DimensionServiceImpl} tient.
 *
 * <p>Ne s'appelle jamais dans la pile d'un tick de Minecraft : un monde ajouté ou retiré pendant qu'il parcourt la liste de
 * ses mondes la casserait, et {@code getAllLevels()} est une vue vivante lue ailleurs (arrêt, sauvegardes, mods). Le service
 * l'appelle à la fin du tick, ou au démarrage avant tout tick.
 */
final class Worlds {
    /** Un écouteur de progression muet : un monde ouvert en jeu n'a pas d'écran de chargement. */
    private static final ChunkProgressListener SILENT = new ChunkProgressListener() {
        @Override
        public void updateSpawnPos(ChunkPos pos) {
        }

        @Override
        public void onStatusChange(ChunkPos pos, ChunkStatus status) {
        }

        @Override
        public void start() {
        }

        @Override
        public void stop() {
        }
    };

    private final MinecraftServer server;
    /**
     * Les écouteurs de bordure que chaque monde ouvert a posés sur celle de l'Overworld, à retirer à sa fermeture : celle
     * de l'Overworld garde ses écouteurs, donc le monde fermé, tant qu'on ne le fait pas (mesuré par les sondes).
     */
    private final Map<ResourceKey<Level>, BorderChangeListener> borders = new HashMap<>();

    Worlds(MinecraftServer server) {
        this.server = server;
    }

    /** Le dossier des fichiers d'un monde. */
    Path folder(ResourceKey<Level> key) {
        return server.storageSource.getDimensionPath(key);
    }

    /** Le dossier qui contient ceux de toutes les dimensions d'un espace de noms, sous le monde. */
    private Path dimensionsOf(String namespace) {
        return server.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve(namespace).toAbsolutePath()
                .normalize();
    }

    /** Le dossier d'un monde, absolu et normalisé : ce qui se compare à celui d'un autre. */
    Path normalizedFolder(ResourceKey<Level> key) {
        return folder(key).toAbsolutePath().normalize();
    }

    /**
     * Refuse une clé dont le dossier ne serait pas un dossier à elle, sous {@code dimensions/<espace de noms>/}. Un
     * identifiant de Minecraft admet des segments vides, {@code .} et {@code ..} : {@code ns:../x} sortirait du dossier des
     * dimensions, {@code ns:a//b} et {@code ns:a/b} donneraient le même dossier, et {@code ns:a.} (Windows retire le point
     * final) aussi que {@code ns:a}.
     *
     * @throws IllegalArgumentException si le chemin ou l'espace de noms a un segment vide, {@code .}, {@code ..} ou qui
     *                                  finit par un point, ou si le dossier calculé sort de {@code dimensions/<espace>/}
     */
    void checkKey(ResourceKey<Level> key) {
        String namespace = key.location().getNamespace();
        checkSegment(key, namespace);
        for (String segment : key.location().getPath().split("/", -1)) {
            checkSegment(key, segment);
        }
        Path base = dimensionsOf(namespace);
        Path folder = normalizedFolder(key);
        if (!folder.startsWith(base) || folder.equals(base)) {
            throw new IllegalArgumentException("world " + key.location() + " has no folder of its own under "
                    + "dimensions/" + namespace + ": " + folder);
        }
    }

    private static void checkSegment(ResourceKey<Level> key, String segment) {
        if (segment.isEmpty() || segment.endsWith(".")) {
            throw new IllegalArgumentException("world " + key.location() + " is not a name a folder can have: a segment "
                    + "between '/' (or the namespace) is empty, '.', '..' or ends with a dot (\"" + segment + "\")");
        }
    }

    // Le stem, tel qu'il s'écrit

    /**
     * Le stem tel que Minecraft l'écrit : le type de dimension par son nom (il doit être déclaré), le générateur en entier.
     *
     * @throws IllegalArgumentException si le type n'est pas déclaré ou si le stem ne s'écrit pas
     */
    static CompoundTag encode(MinecraftServer server, LevelStem stem) {
        if (stem.type().unwrapKey().isEmpty()) {
            throw new IllegalArgumentException("the dimension type of a created world must be declared (by a data pack "
                    + "or a mod): registries reach the clients when they connect");
        }
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, server.registryAccess());
        Tag written = LevelStem.CODEC.encodeStart(ops, stem).getOrThrow(false, message -> {
            throw new IllegalArgumentException("the stem cannot be written: " + message);
        });
        if (written instanceof CompoundTag tag) {
            return tag;
        }
        throw new IllegalArgumentException("the stem was written as " + written.getType().getName());
    }

    /**
     * Un stem neuf, de générateur à lui, relu de ce que {@link #encode} a écrit. Deux relectures donnent deux
     * générateurs indépendants (sonde {@code probeTwoWorldsOneStem}).
     *
     * @throws IllegalStateException si Minecraft ne le relit plus (un biome ou un type disparu avec son mod)
     */
    static LevelStem decode(MinecraftServer server, CompoundTag written) {
        RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, server.registryAccess());
        return LevelStem.CODEC.parse(ops, written).getOrThrow(false, message -> {
            throw new IllegalStateException("the stem cannot be read again: " + message);
        });
    }

    // Ouvrir

    /**
     * Construit un monde, l'ajoute à ceux du serveur et dit {@code LevelEvent.Load}, comme {@code createLevels} le fait au
     * démarrage. La graine est posée dans {@link LevelSeeds} <b>avant</b> la construction : Minecraft la lit pendant celle-ci.
     * Remet ensuite en place ce que {@code prepareLevels} remet au démarrage : les chunks que {@code /forceload} tenait, et
     * les billets de {@code ForgeChunkManager}, que Minecraft ne relit pas pour un monde ouvert après le démarrage (sonde
     * {@code probeForgeChunkManager} : ni le validateur ni les billets ne reviennent d'eux-mêmes).
     *
     * <p>Tout ou rien : si l'ouverture échoue après que le monde est dans la liste de Minecraft (un écouteur de
     * {@code LevelEvent.Load} qui lève, les chunks tenus qui ne se remettent pas), le monde est fermé comme à un
     * déchargement (écouteur de bordure, graine, liste de Minecraft, {@code LevelEvent.Unload}, fichiers) avant que l'erreur
     * ne remonte : rien ne reste ouvert derrière un appelant qui croit que rien n'a été construit.
     *
     * @param data les données du monde, propres à lui (son état se retient)
     * @throws IllegalStateException    si le monde existe déjà
     * @throws IllegalArgumentException si la clé n'a pas de dossier à elle ({@link #checkKey})
     */
    ServerLevel open(ResourceKey<Level> key, LevelStem stem, long seed, ServerLevelData data) {
        if (server.getLevel(key) != null) {
            throw new IllegalStateException("world " + key.location() + " already exists");
        }
        checkKey(key);
        LevelSeeds.put(key, seed);
        ServerLevel level;
        try {
            level = new ServerLevel(server, Util.backgroundExecutor(), server.storageSource, data, key, stem, SILENT,
                    false, BiomeManager.obfuscateSeed(seed), ImmutableList.of(), false,
                    server.overworld().getRandomSequences());
        } catch (RuntimeException | Error e) {
            LevelSeeds.forget(key);
            throw e;
        }
        try {
            // Ce que MinecraftServer.updateMobSpawningFlags fait aux mondes du démarrage et à chaque changement de difficulté
            // (spawn-monsters, spawn-animals, difficulté paisible) : un monde ouvert plus tard ne les reçoit que de nous.
            level.setSpawnSettings(server.isSpawningMonsters(), server.isSpawningAnimals());
            BorderChangeListener border = new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder());
            borders.put(key, border);
            server.overworld().getWorldBorder().addListener(border);
            server.forgeGetWorldMap().put(key, level);
            server.markWorldsDirty();
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
            reinstateForcedChunks(level);
        } catch (RuntimeException | Error e) {
            try {
                close(level);
            } catch (IOException | RuntimeException | Error closing) {
                e.addSuppressed(closing);
            }
            throw e;
        }
        return level;
    }

    /** Ce que {@code MinecraftServer.prepareLevels} fait de chaque monde, pour un monde ouvert plus tard. */
    private static void reinstateForcedChunks(ServerLevel level) {
        ForcedChunksSavedData saved = level.getDataStorage().get(ForcedChunksSavedData::load, ForcedChunksSavedData.FILE_ID);
        if (saved == null) {
            return;
        }
        LongIterator forced = saved.getChunks().iterator();
        while (forced.hasNext()) {
            level.getChunkSource().updateChunkForced(new ChunkPos(forced.nextLong()), true);
        }
        ForgeChunkManager.reinstatePersistentChunks(level, saved);
    }

    // Fermer

    /**
     * Les entités que Minecraft ne saura pas écrire : en mémoire dans un morceau dont celles du disque ne se lisent pas. Il ne
     * l'écrit jamais, pour ne pas les perdre, et {@code PersistentEntitySectionManager.saveAll}, par où passent {@link #save} et
     * {@link #close}, attend ce morceau <b>sans fin</b> : ni l'une ni l'autre ne s'appellent tant qu'il en reste.
     *
     * <p>Lit au passage tout ce que le monde avait à lire, prend ce qu'il lisait déjà, et relit ce qui avait échoué : un fichier
     * remis en état suffit.
     */
    static List<Entity> unsavable(ServerLevel level) {
        EntitySectionManagerAccessor entities =
                (EntitySectionManagerAccessor) ((ServerLevelAccessor) level).eriniumspace$entities();
        Map<Long, CompletableFuture<? extends ChunkEntities<?>>> reads = new HashMap<>();
        Set<Long> unread = new HashSet<>();
        boolean came;
        do {
            reads.clear();
            for (long at : entities.eriniumspace$sections().getAllChunksWithExistingSections()) {
                if (!level.areEntitiesLoaded(at) && !unread.contains(at)) {
                    reads.put(at, entities.eriniumspace$storage().loadEntities(new ChunkPos(at)));
                }
            }
            // Ce qui est lu se décode sur ce fil : attendre ces lectures le bloquerait, c'est cet appel qui les achève.
            entities.eriniumspace$storage().flush(false);
            // Ce que le monde avait déjà demandé est arrivé avant : il le prend d'abord.
            came = !entities.eriniumspace$read().isEmpty();
            entities.eriniumspace$takeRead();
            reads.forEach((at, read) -> {
                if (level.areEntitiesLoaded(at)) {
                    return;
                }
                if (read.isDone() && !read.isCompletedExceptionally()) {
                    entities.eriniumspace$read().add(read.join());
                    entities.eriniumspace$takeRead();
                } else {
                    unread.add(at);
                }
            });
            // Une entité qui entre peut se trouver dans un autre morceau que celui qui la rangeait, ou en faire venir d'autres.
        } while (came || !reads.isEmpty());
        List<Entity> unsavable = new ArrayList<>();
        for (long at : unread) {
            entities.eriniumspace$sections().getExistingSectionsInChunk(at).flatMap(EntitySection::getEntities)
                    .forEach(entity -> unsavable.add((Entity) entity));
        }
        return unsavable;
    }

    /**
     * Sauvegarde le monde. À faire d'abord, seule : si elle lève, le monde reste ouvert et rien n'est perdu. Il ne doit y rester
     * rien d'{@linkplain #unsavable impossible à écrire}.
     */
    static void save(ServerLevel level) {
        level.save(null, true, false);
    }

    /**
     * Dit {@code LevelEvent.Unload} (AxionEngine l'écoute), ferme le monde, le retire de la liste des mondes, retire son
     * écouteur de bordure de l'Overworld et sa graine : l'ordre de {@code stopServer}. À appeler après {@link #save}.
     * Un monde dont la fermeture échoue est retiré quand même (à moitié fermé, il vaut moins qu'absent) et l'erreur est
     * rendue. <b>Un écouteur d'{@code Unload} qui lève n'empêche pas la fermeture</b> : les fichiers du monde sont fermés
     * quoi qu'il arrive (sinon ils resteraient tenus ouverts, et le dossier ne pourrait plus être mis de côté), puis
     * l'erreur de l'écouteur est rendue (celle de la fermeture, s'il y en a une aussi, lui est ajoutée en
     * {@linkplain Throwable#addSuppressed supprimée}).
     *
     * @throws IOException si la fermeture des fichiers échoue
     */
    void close(ServerLevel level) throws IOException {
        ResourceKey<Level> key = level.dimension();
        Throwable failure = null;
        try {
            try {
                MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
            } catch (RuntimeException | Error e) {
                failure = e;
            }
            try {
                level.close();
            } catch (IOException | RuntimeException | Error e) {
                if (failure == null) {
                    failure = e;
                } else {
                    failure.addSuppressed(e);
                }
            }
        } finally {
            server.forgeGetWorldMap().remove(key);
            server.markWorldsDirty();
            BorderChangeListener border = borders.remove(key);
            if (border != null) {
                server.overworld().getWorldBorder().removeListener(border);
            } else {
                EriniumSpace.LOGGER.warn("World {} had no border listener to remove: it was not opened by the engine",
                        key.location());
            }
            LevelSeeds.forget(key);
        }
        if (failure instanceof IOException e) {
            throw e;
        } else if (failure instanceof RuntimeException e) {
            throw e;
        } else if (failure instanceof Error e) {
            throw e;
        }
    }
}
