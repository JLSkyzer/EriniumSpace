package fr.eriniumgroup.space.server;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;

/**
 * Les données d'un monde qui ont leur état propre : l'heure du jour, la météo et le point d'apparition.
 *
 * <p>{@code DerivedLevelData}, que Minecraft donne à tout monde autre que l'Overworld, lit ceux de l'Overworld et ignore
 * les écritures : un jour ou une pluie qu'on y règle ne se retient pas (lu au bytecode, essayé par la sonde du lot 3).
 * Celles-ci gardent ce qu'on leur écrit. Le reste (règles de jeu, difficulté, bordure, minuteries) reste celui de
 * l'Overworld.
 *
 * <p>Le jour et la météo ne sont propres que tant que le moteur les pilote ({@link #clocked}, {@link #weathered}) : sinon
 * ils se lisent dans l'Overworld comme avant, et les écritures de Minecraft sont ignorées. Un monde dont la loi
 * disparaît (mod retiré) ou lève retrouve ainsi l'heure de Minecraft sans qu'on touche à l'objet.
 */
final class EngineLevelData extends DerivedLevelData {
    private boolean clocked;
    private boolean weathered;
    private long dayTime;
    private boolean raining;
    private boolean thundering;
    private int rainTime;
    private int thunderTime;
    private int clearTime;
    private int spawnX;
    private int spawnY;
    private int spawnZ;
    private float spawnAngle;

    EngineLevelData(WorldData world, ServerLevelData wrapped) {
        super(world, wrapped);
    }

    /** Des données qui reprennent l'état de celles qu'elles remplacent, pour que rien ne saute au remplacement. */
    static EngineLevelData over(MinecraftServer server, ServerLevelData previous) {
        EngineLevelData data = new EngineLevelData(server.getWorldData(), server.getWorldData().overworldData());
        data.dayTime = previous.getDayTime();
        data.raining = previous.isRaining();
        data.thundering = previous.isThundering();
        data.rainTime = previous.getRainTime();
        data.thunderTime = previous.getThunderTime();
        data.clearTime = previous.getClearWeatherTime();
        data.spawnX = previous.getXSpawn();
        data.spawnY = previous.getYSpawn();
        data.spawnZ = previous.getZSpawn();
        data.spawnAngle = previous.getSpawnAngle();
        return data;
    }

    boolean clocked() {
        return clocked;
    }

    boolean weathered() {
        return weathered;
    }

    /** Vrai : le jour est celui qu'on écrit ici ; faux : celui de l'Overworld. */
    void clocked(boolean value) {
        clocked = value;
    }

    /** Vrai : la météo est celle qu'on écrit ici ; faux : celle de l'Overworld. */
    void weathered(boolean value) {
        weathered = value;
    }

    // Le jour

    @Override
    public long getDayTime() {
        return clocked ? dayTime : super.getDayTime();
    }

    @Override
    public void setDayTime(long time) {
        if (clocked) {
            dayTime = time;
        }
    }

    /** Écrit le jour même quand le monde n'est pas encore piloté (reprise de l'état sauvegardé). */
    void restoreDayTime(long time) {
        dayTime = time;
    }

    // La météo

    @Override
    public boolean isRaining() {
        return weathered ? raining : super.isRaining();
    }

    @Override
    public void setRaining(boolean value) {
        if (weathered) {
            raining = value;
        }
    }

    @Override
    public boolean isThundering() {
        return weathered ? thundering : super.isThundering();
    }

    @Override
    public void setThundering(boolean value) {
        if (weathered) {
            thundering = value;
        }
    }

    @Override
    public int getRainTime() {
        return weathered ? rainTime : super.getRainTime();
    }

    @Override
    public void setRainTime(int time) {
        if (weathered) {
            rainTime = time;
        }
    }

    @Override
    public int getThunderTime() {
        return weathered ? thunderTime : super.getThunderTime();
    }

    @Override
    public void setThunderTime(int time) {
        if (weathered) {
            thunderTime = time;
        }
    }

    @Override
    public int getClearWeatherTime() {
        return weathered ? clearTime : super.getClearWeatherTime();
    }

    @Override
    public void setClearWeatherTime(int time) {
        if (weathered) {
            clearTime = time;
        }
    }

    // Le point d'apparition, propre au monde dès que le moteur a pris ses données

    @Override
    public int getXSpawn() {
        return spawnX;
    }

    @Override
    public int getYSpawn() {
        return spawnY;
    }

    @Override
    public int getZSpawn() {
        return spawnZ;
    }

    @Override
    public float getSpawnAngle() {
        return spawnAngle;
    }

    @Override
    public void setXSpawn(int value) {
        spawnX = value;
    }

    @Override
    public void setYSpawn(int value) {
        spawnY = value;
    }

    @Override
    public void setZSpawn(int value) {
        spawnZ = value;
    }

    @Override
    public void setSpawnAngle(float value) {
        spawnAngle = value;
    }

    @Override
    public void setSpawn(BlockPos pos, float angle) {
        spawnX = pos.getX();
        spawnY = pos.getY();
        spawnZ = pos.getZ();
        spawnAngle = angle;
    }

    // Sauvegarde

    private static final int FORMAT = 1;

    /** L'état propre, tel qu'il s'écrit avec le monde. */
    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Format", FORMAT);
        tag.putLong("DayTime", dayTime);
        tag.putBoolean("Raining", raining);
        tag.putBoolean("Thundering", thundering);
        tag.putInt("RainTime", rainTime);
        tag.putInt("ThunderTime", thunderTime);
        tag.putInt("ClearWeatherTime", clearTime);
        tag.putInt("SpawnX", spawnX);
        tag.putInt("SpawnY", spawnY);
        tag.putInt("SpawnZ", spawnZ);
        tag.putFloat("SpawnAngle", spawnAngle);
        return tag;
    }

    /**
     * Reprend un état sauvegardé. Ce qui manque garde sa valeur ; un format plus récent n'est pas lu.
     *
     * @throws IllegalArgumentException si l'état vient d'un moteur plus récent
     */
    void load(CompoundTag tag) {
        if (tag.getInt("Format") > FORMAT) {
            throw new IllegalArgumentException("level data written by a newer engine (format " + tag.getInt("Format")
                    + ")");
        }
        if (tag.contains("DayTime")) {
            dayTime = tag.getLong("DayTime");
        }
        if (tag.contains("Raining")) {
            raining = tag.getBoolean("Raining");
            thundering = tag.getBoolean("Thundering");
            rainTime = tag.getInt("RainTime");
            thunderTime = tag.getInt("ThunderTime");
            clearTime = tag.getInt("ClearWeatherTime");
        }
        if (tag.contains("SpawnX")) {
            spawnX = tag.getInt("SpawnX");
            spawnY = tag.getInt("SpawnY");
            spawnZ = tag.getInt("SpawnZ");
            spawnAngle = tag.getFloat("SpawnAngle");
        }
    }
}
