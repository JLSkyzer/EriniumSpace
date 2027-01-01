package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.mixin.ChunkMapAccessor;
import fr.eriniumgroup.space.mixin.ChunkStorageAccessor;
import fr.eriniumgroup.space.mixin.EntitySectionManagerAccessor;
import fr.eriniumgroup.space.mixin.EntityStorageAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.IOWorker;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Ce qu'un monde a écrit d'un seul morceau dans ses fichiers de région : de quoi le rendre illisible, puis le remettre. Le
 * reste du fichier n'est pas touché.
 *
 * @param file  le fichier de région
 * @param place où commence ce qui a été abîmé
 * @param whole ce qu'il y avait là
 */
record StoredChunk(Path file, long place, byte[] whole) {
    static final String BLOCKS = "region";
    static final String ENTITIES = "entities";

    /** Ni ce morceau ni ses entités ne sont plus en mémoire, et ils sont partis vers le disque. */
    static boolean gone(ServerLevel level, ChunkPos at) {
        ChunkMapAccessor map = (ChunkMapAccessor) level.getChunkSource().chunkMap;
        return map.eriniumspace$visible(at.toLong()) == null && map.eriniumspace$pendingUnloads().get(at.toLong()) == null
                && !level.areEntitiesLoaded(at.toLong());
    }

    static IOWorker entities(ServerLevel level) {
        return ((EntityStorageAccessor) ((EntitySectionManagerAccessor) ((ServerLevelAccessor) level)
                .eriniumspace$entities()).eriniumspace$storage()).eriniumspace$worker();
    }

    /** Le monde tient une entité de ce morceau, en mémoire ou sur le disque. */
    static boolean hasEntities(ServerLevel level, ChunkPos at) {
        return ((EntitySectionManagerAccessor) ((ServerLevelAccessor) level).eriniumspace$entities()).eriniumspace$sections()
                .getExistingSectionsInChunk(at.toLong()).anyMatch(part -> !part.isEmpty())
                || entities(level).loadAsync(at).join()
                .filter(saved -> !saved.getList("Entities", Tag.TAG_COMPOUND).isEmpty()).isPresent();
    }

    /** Achevé quand tout ce qui est parti vers le disque y est. */
    static CompletableFuture<Void> written(ServerLevel level) {
        return CompletableFuture.allOf(((ChunkStorageAccessor) level.getChunkSource().chunkMap).eriniumspace$worker()
                .synchronize(true), entities(level).synchronize(true));
    }

    private static Path file(ServerLevel level, String folder, ChunkPos at) {
        return DimensionType.getStorageFolder(level.dimension(), level.getServer().getWorldPath(LevelResource.ROOT))
                .resolve(folder).resolve("r." + at.getRegionX() + "." + at.getRegionZ() + ".mca");
    }

    /** Écrit un fichier d'entités où ce morceau est illisible, là où ce monde n'en a encore aucun. */
    static void scribble(ServerLevel level, ChunkPos at) {
        ByteBuffer region = ByteBuffer.allocate(3 * 4096);
        region.putInt(4 * (at.getRegionLocalX() + 32 * at.getRegionLocalZ()), 2 << 8 | 1);
        region.putInt(2 * 4096, 100).put(2 * 4096 + 4, (byte) 2);
        Arrays.fill(region.array(), 2 * 4096 + 5, 2 * 4096 + 105, (byte) 0x55);
        Path file = file(level, ENTITIES, at);
        try {
            Files.createDirectories(file.getParent());
            Files.write(file, region.array(), StandardOpenOption.CREATE_NEW);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Rend illisible ce qui est écrit de ce morceau : il ne se décompresse plus. */
    static StoredChunk damage(ServerLevel level, String folder, ChunkPos at) {
        Path file = file(level, folder, at);
        try (RandomAccessFile region = new RandomAccessFile(file.toFile(), "rw")) {
            region.seek(4L * (at.getRegionLocalX() + 32L * at.getRegionLocalZ()));
            int sector = region.readInt() >>> 8;
            if (sector == 0) {
                throw new IllegalStateException("chunk " + at + " was never written to " + file);
            }
            // Après la longueur (quatre octets) et la sorte de compression (un octet).
            StoredChunk stored = new StoredChunk(file, sector * 4096L + 5, new byte[16]);
            region.seek(stored.place);
            region.readFully(stored.whole);
            region.seek(stored.place);
            region.write(stored.noise());
            return stored;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Vrai si ce fichier, celui d'ici qu'on a déplacé, est resté tel qu'on l'a abîmé. */
    boolean stillDamaged(Path moved) {
        try (RandomAccessFile region = new RandomAccessFile(moved.toFile(), "r")) {
            byte[] now = new byte[whole.length];
            region.seek(place);
            region.readFully(now);
            return Arrays.equals(now, noise());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private byte[] noise() {
        byte[] noise = new byte[whole.length];
        Arrays.fill(noise, (byte) 0x55);
        return noise;
    }

    /** Remet ce qui avait été abîmé. */
    void restore() {
        try (RandomAccessFile region = new RandomAccessFile(file.toFile(), "rw")) {
            region.seek(place);
            region.write(whole);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
