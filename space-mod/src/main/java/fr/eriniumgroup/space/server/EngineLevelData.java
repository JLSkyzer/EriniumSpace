package fr.eriniumgroup.space.server;

import com.mojang.serialization.Dynamic;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;
import net.minecraft.world.level.storage.WorldData;

/**
 * Les données d'un monde qui ont leur état propre : l'heure du jour, la météo, le point d'apparition, et, si on les lui a
 * donnés, sa bordure, des règles de jeu et une difficulté.
 *
 * <p>{@code DerivedLevelData}, que Minecraft donne à tout monde autre que l'Overworld, lit ceux de l'Overworld et ignore
 * les écritures : un jour ou une pluie qu'on y règle ne se retient pas (lu au bytecode, essayé par la sonde du lot 3).
 * Celles-ci gardent ce qu'on leur écrit. Le reste (règles de jeu, difficulté et bordure non réglées, minuteries) reste
 * celui de l'Overworld.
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

    /** La bordure à lui ({@code null} : celle de l'Overworld), et celle que le monde avait, à lui rendre. */
    private WorldBorder border;
    private WorldBorder shared;
    private final Map<String, String> rules = new TreeMap<>();
    private Difficulty difficulty;
    private OwnRules ownRules;
    private final WorldData world;

    EngineLevelData(WorldData world, ServerLevelData wrapped) {
        super(world, wrapped);
        this.world = world;
    }

    // La bordure

    WorldBorder border() {
        return border;
    }

    void border(WorldBorder value) {
        border = value;
    }

    WorldBorder shared() {
        return shared;
    }

    void shared(WorldBorder value) {
        shared = value;
    }

    // Les règles de jeu et la difficulté

    @Override
    public GameRules getGameRules() {
        return ownRules == null ? super.getGameRules() : ownRules;
    }

    /** {@code null} rend la règle à l'Overworld. */
    void rule(String name, String value) {
        keepRules();
        if (value == null) {
            rules.remove(name);
        } else {
            rules.put(name, value);
        }
        ownRules = rules.isEmpty() ? null : new OwnRules(rules, world::getGameRules);
    }

    /** Ce qu'un mod a écrit par l'objet des règles est repris avant de le refaire ou de l'écrire. */
    private void keepRules() {
        if (ownRules == null) {
            return;
        }
        rules.replaceAll((name, value) -> {
            String written = ownRules.written(name);
            return written == null ? value : written;
        });
    }

    @Override
    public Difficulty getDifficulty() {
        return difficulty == null ? super.getDifficulty() : difficulty;
    }

    Difficulty ownDifficulty() {
        return difficulty;
    }

    void difficulty(Difficulty value) {
        difficulty = value;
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
        if (border != null) {
            CompoundTag written = new CompoundTag();
            border.createSettings().write(written);
            tag.put("Border", written);
        }
        keepRules();
        if (!rules.isEmpty()) {
            CompoundTag written = new CompoundTag();
            rules.forEach(written::putString);
            tag.put("GameRules", written);
        }
        if (difficulty != null) {
            tag.putString("Difficulty", difficulty.getKey());
        }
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
        if (tag.contains("Border")) {
            border = new WorldBorder();
            border.applySettings(WorldBorder.Settings.read(new Dynamic<>(NbtOps.INSTANCE, tag.getCompound("Border")),
                    WorldBorder.DEFAULT_SETTINGS));
        }
        CompoundTag written = tag.getCompound("GameRules");
        written.getAllKeys().forEach(name -> rules.put(name, written.getString(name)));
        ownRules = rules.isEmpty() ? null : new OwnRules(rules, world::getGameRules);
        difficulty = tag.contains("Difficulty") ? Difficulty.byName(tag.getString("Difficulty")) : null;
    }
}
