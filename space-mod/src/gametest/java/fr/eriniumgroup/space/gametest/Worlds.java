package fr.eriniumgroup.space.gametest;

import com.google.common.collect.ImmutableList;
import fr.eriniumgroup.space.server.LevelSeeds;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.level.LevelEvent;

/**
 * La recette de {@code MinecraftServer.createLevels} pour créer, puis fermer, un monde en pleine partie. Aide d'essai :
 * le service de mondes du moteur (tâche 4) fait la même chose en production ; celle-ci reste pour les sondes, qui ne
 * doivent pas dépendre du service qu'elles servent à décider.
 *
 * <p>Ce que cette recette ne fait pas, volontairement : elle ne dit rien au journal du moteur, ne garde aucun
 * enregistrement, ne diffère rien. Un essai l'appelle au milieu d'un tick, ce qu'un service ne fera jamais
 * (fait 8 du plan : un monde se crée à la fin du tick).
 */
final class Worlds {
    /** Les écouteurs de bordure posés sur celle de l'Overworld, à retirer à la fermeture du monde. */
    private static final Map<ResourceKey<Level>, BorderChangeListener> BORDERS = new HashMap<>();

    /** Un écouteur de progression muet : un monde créé en jeu n'a pas d'écran de chargement. */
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

    private Worlds() {
    }

    static ResourceKey<Level> key(String name) {
        return ResourceKey.create(Registries.DIMENSION, new ResourceLocation("eriniumspace", name));
    }

    /** Le stem d'un monde de data pack. */
    static LevelStem stem(MinecraftServer server, ResourceLocation id) {
        LevelStem stem = server.registryAccess().registryOrThrow(Registries.LEVEL_STEM).get(id);
        if (stem == null) {
            throw new IllegalArgumentException("no stem " + id);
        }
        return stem;
    }

    /** Crée un monde du stem d'un monde de data pack, avec sa graine ; ses données copient celles de l'Overworld. */
    static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, ResourceLocation stem, long seed) {
        return create(server, key, stem(server, stem), seed);
    }

    static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, ResourceLocation stem, long seed,
            ServerLevelData data) {
        return create(server, key, stem(server, stem), seed, data);
    }

    static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, LevelStem stem, long seed) {
        return create(server, key, stem, seed, new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData()));
    }

    /**
     * Crée un monde avec les données données. La graine est posée dans {@link LevelSeeds} <b>avant</b> la construction :
     * Minecraft la lit pendant celle-ci.
     */
    static ServerLevel create(MinecraftServer server, ResourceKey<Level> key, LevelStem stem, long seed, ServerLevelData data) {
        if (server.getLevel(key) != null) {
            throw new IllegalStateException("world " + key.location() + " already exists");
        }
        LevelSeeds.put(key, seed);
        ServerLevel level;
        try {
            level = new ServerLevel(server, Util.backgroundExecutor(), server.storageSource, data, key, stem, SILENT, false,
                    BiomeManager.obfuscateSeed(seed), ImmutableList.of(), false, server.overworld().getRandomSequences());
        } catch (RuntimeException | Error e) {
            LevelSeeds.forget(key);
            throw e;
        }
        BorderChangeListener border = new BorderChangeListener.DelegateBorderChangeListener(level.getWorldBorder());
        server.overworld().getWorldBorder().addListener(border);
        BORDERS.put(key, border);
        server.forgeGetWorldMap().put(key, level);
        server.markWorldsDirty();
        MinecraftForge.EVENT_BUS.post(new LevelEvent.Load(level));
        return level;
    }

    /** Sauvegarde, dit {@code LevelEvent.Unload}, ferme, retire : l'ordre de {@code MinecraftServer.stopServer}. */
    static void close(MinecraftServer server, ServerLevel level) {
        ResourceKey<Level> key = level.dimension();
        try {
            level.save(null, true, false);
            MinecraftForge.EVENT_BUS.post(new LevelEvent.Unload(level));
            level.close();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            server.forgeGetWorldMap().remove(key);
            server.markWorldsDirty();
            BorderChangeListener border = BORDERS.remove(key);
            if (border != null) {
                server.overworld().getWorldBorder().removeListener(border);
            }
            LevelSeeds.forget(key);
        }
    }

    /** Efface le dossier d'un monde fermé. */
    static void erase(MinecraftServer server, ResourceKey<Level> key) {
        Path folder = server.storageSource.getDimensionPath(key);
        if (!Files.isDirectory(folder)) {
            return;
        }
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path each : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(each);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Des données de monde qui gardent leur état : {@code DerivedLevelData} délègue ses lecteurs à l'Overworld et laisse ses
     * écrivains vides, si bien qu'un jour ou une pluie qu'on y règle ne se retient pas. Celles-ci gardent le jour, la
     * météo et le point d'apparition ; le reste (règles de jeu, difficulté, bordure) reste celui de l'Overworld.
     */
    static final class Data extends DerivedLevelData {
        long dayTime;
        boolean raining;
        boolean thundering;
        int rainTime;
        int thunderTime;
        int clearTime;
        int x;
        int y = 1;
        int z;
        float angle;

        Data(WorldData world, ServerLevelData wrapped) {
            super(world, wrapped);
        }

        Data(MinecraftServer server) {
            this(server.getWorldData(), server.getWorldData().overworldData());
        }

        @Override
        public long getDayTime() {
            return dayTime;
        }

        @Override
        public void setDayTime(long time) {
            dayTime = time;
        }

        @Override
        public boolean isRaining() {
            return raining;
        }

        @Override
        public void setRaining(boolean value) {
            raining = value;
        }

        @Override
        public int getRainTime() {
            return rainTime;
        }

        @Override
        public void setRainTime(int time) {
            rainTime = time;
        }

        @Override
        public boolean isThundering() {
            return thundering;
        }

        @Override
        public void setThundering(boolean value) {
            thundering = value;
        }

        @Override
        public int getThunderTime() {
            return thunderTime;
        }

        @Override
        public void setThunderTime(int time) {
            thunderTime = time;
        }

        @Override
        public int getClearWeatherTime() {
            return clearTime;
        }

        @Override
        public void setClearWeatherTime(int time) {
            clearTime = time;
        }

        @Override
        public int getXSpawn() {
            return x;
        }

        @Override
        public int getYSpawn() {
            return y;
        }

        @Override
        public int getZSpawn() {
            return z;
        }

        @Override
        public float getSpawnAngle() {
            return angle;
        }

        @Override
        public void setXSpawn(int value) {
            x = value;
        }

        @Override
        public void setYSpawn(int value) {
            y = value;
        }

        @Override
        public void setZSpawn(int value) {
            z = value;
        }

        @Override
        public void setSpawnAngle(float value) {
            angle = value;
        }

        @Override
        public void setSpawn(BlockPos pos, float spawnAngle) {
            x = pos.getX();
            y = pos.getY();
            z = pos.getZ();
            angle = spawnAngle;
        }
    }
}
