package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.mixin.ChunkMapAccessor;
import fr.eriniumgroup.space.mixin.ChunkStorageAccessor;
import fr.eriniumgroup.space.mixin.EntitySectionManagerAccessor;
import fr.eriniumgroup.space.mixin.EntityStorageAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Attend que ce qu'un monde sauvegarde soit <b>sur le disque</b> avant de clore ce qui protège d'une coupure de courant : les
 * journaux des constructions finies et les notes des passages.
 *
 * <p>L'événement de sauvegarde de Minecraft est posté <em>avant</em> que rien ne soit écrit, les chunks partent ensuite sur un
 * autre fil, et une sauvegarde automatique laisse de côté un chunk écrit il y a moins de dix secondes. À la fin du tick, les
 * chunks changés sont donc écrits, puis les fils d'écriture des chunks et des entités vident leur file et forcent le disque ;
 * ce n'est qu'après que les journaux qui attendaient à ce moment-là sont clos. Rien n'est fait quand rien n'attend.
 */
final class DiskSync {
    private final SpaceServer space;
    /** Les mondes sauvegardés pendant ce tick. */
    private final Set<ServerLevel> saved = new LinkedHashSet<>();
    /** Les mondes dont le disque n'a pas encore tout reçu. */
    private final List<Id> writing = new ArrayList<>();

    DiskSync(SpaceServer space) {
        this.space = space;
    }

    /** Un monde vient d'annoncer sa sauvegarde. */
    void saved(ServerLevel level) {
        saved.add(level);
    }

    /** La fin d'un tick : ce que les mondes annoncés ont en mémoire part au disque. */
    void tick() {
        if (saved.isEmpty()) {
            return;
        }
        List<ServerLevel> levels = List.copyOf(saved);
        saved.clear();
        for (ServerLevel level : levels) {
            SpaceServer.guard("disk write of " + level.dimension().location(), () -> write(level));
        }
    }

    private void write(ServerLevel level) {
        Id dimension = Convert.dimension(level);
        Set<UUID> jobs = space.awaitingJobs(dimension);
        Map<UUID, Set<Id>> notes = space.awaitingNotes(dimension);
        if (jobs.isEmpty() && notes.isEmpty()) {
            return;
        }
        // Un monde fermé entre-temps a tout écrit en se fermant.
        if (level.getServer().getLevel(level.dimension()) != level) {
            space.onDisk(dimension, jobs, notes);
            return;
        }
        writing.add(dimension);
        flushed(level).whenComplete((done, error) -> {
            if (error != null) {
                EriniumSpace.LOGGER.error("The world {} could not be written to disk: what protects it is kept", dimension,
                        error);
                return;
            }
            level.getServer().execute(() -> {
                writing.remove(dimension);
                space.onDisk(dimension, jobs, notes);
            });
        });
    }

    /** Écrit les chunks changés et attend que les chunks et les entités soient sur le disque. */
    private static CompletableFuture<Void> flushed(ServerLevel level) {
        ServerChunkCache chunks = level.getChunkSource();
        ChunkMapAccessor map = (ChunkMapAccessor) chunks.chunkMap;
        for (ChunkHolder holder : map.eriniumspace$chunks()) {
            LevelChunk chunk = holder.getFullChunk();
            if (chunk != null && chunk.isUnsaved()) {
                map.eriniumspace$save(chunk);
            }
        }
        CompletableFuture<Void> written = ((ChunkStorageAccessor) chunks.chunkMap).eriniumspace$worker().synchronize(true);
        Object entities = ((EntitySectionManagerAccessor) ((ServerLevelAccessor) level).eriniumspace$entities())
                .eriniumspace$storage();
        // Un rangement d'entités remplacé par un autre mod écrit comme il l'entend.
        return entities instanceof EntityStorageAccessor storage
                ? CompletableFuture.allOf(written, storage.eriniumspace$worker().synchronize(true)) : written;
    }

    /** Le serveur s'est arrêté : les mondes sont fermés, donc écrits ; ce qui les attendait est clos. */
    void stopped() {
        Set<Id> dimensions = new LinkedHashSet<>(writing);
        saved.forEach(level -> dimensions.add(Convert.dimension(level)));
        writing.clear();
        saved.clear();
        dimensions.forEach(dimension -> space.onDisk(dimension, space.awaitingJobs(dimension),
                space.awaitingNotes(dimension)));
    }
}
