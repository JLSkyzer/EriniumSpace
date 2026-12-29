package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.api.dimensions.DimensionInfo;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.DimensionRegistry;
import fr.eriniumgroup.space.core.dimensions.Law;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.registration.Registry;
import fr.eriniumgroup.space.core.storage.Records;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * Le jour, la météo et la graine propres à chaque monde (L02, L03), pour les mondes que Minecraft a créés au démarrage.
 *
 * <p>Un monde a un enregistrement ({@link DimensionRecord}) dès qu'on lui donne une loi ou une graine. Au démarrage, les
 * graines des enregistrements sont posées dans {@link LevelSeeds} <b>avant</b> que les mondes se construisent
 * ({@link #installSeeds}) ; à la fin du démarrage, les données de chaque monde qui a une loi ou un état propre sont
 * remplacées par des {@link EngineLevelData} ({@link #tick} le refait pour un monde qui arrive plus tard). Un monde sans
 * enregistrement n'est jamais touché.
 *
 * <p>L'Overworld est à part : ses données portent l'heure de jeu et la sauvegarde, et les autres mondes en dérivent. Quand
 * on lui demande une loi, le moteur ne les remplace pas, il y écrit le jour ({@link #hold}) et la météo.
 *
 * <p>Ce que le moteur pilote est toujours ce que dit l'enregistrement : le jour et la météo se recalculent à chaque
 * passage d'après lui, sans état gardé à côté (un lot abandonné qui annule l'enregistrement est suivi au tick suivant).
 * Une loi absente (mod retiré), plus récente que le mod, ou qui lève laisse le monde à l'heure et à la météo de Minecraft ;
 * l'enregistrement n'est jamais réécrit pour autant.
 */
final class Levels {
    /** Une erreur de loi se journalise une fois par minute et par monde. */
    private static final long LOG_EVERY_TICKS = 1200;

    /** Ce que dit l'enregistrement d'un monde, résolu : les lois trouvées et leurs paramètres lus. */
    private static final class Pilot {
        final DimensionRecord record;
        @Nullable
        final LevelClock clock;
        final CompoundTag clockParams;
        @Nullable
        final LevelWeather weather;
        final CompoundTag weatherParams;
        long nextClock;
        long nextWeather;
        /** Vrai tant que la dernière lecture de l'horloge a réussi ; {@link #time} est alors le jour du monde. */
        boolean clocked;
        long time;
        long clockLogged = Long.MIN_VALUE;
        long weatherLogged = Long.MIN_VALUE;

        Pilot(DimensionRecord record, @Nullable LevelClock clock, CompoundTag clockParams,
                @Nullable LevelWeather weather, CompoundTag weatherParams) {
            this.record = record;
            this.clock = clock;
            this.clockParams = clockParams;
            this.weather = weather;
            this.weatherParams = weatherParams;
        }
    }

    private final SpaceServer space;
    private final MinecraftServer server;
    private DimensionRegistry registry;
    private boolean overworldWatched;
    private final Map<Id, Pilot> pilots = new HashMap<>();
    /** Le nom de chaque monde en {@link Id}, écrit une fois : un {@code Id} se vérifie à la construction, et on le lit à chaque tick. */
    private final Map<ResourceKey<Level>, Id> ids = new HashMap<>();
    /** Les mondes dont l'état sauvegardé vient d'un moteur plus récent : on ne l'écrase pas. */
    private final Set<ResourceKey<Level>> newerData = new HashSet<>();
    /** Ce qu'on a déjà dit une fois au journal. */
    private final Set<String> said = new HashSet<>();

    Levels(SpaceServer space, DimensionRegistry registry) {
        this.space = space;
        this.server = space.server();
        this.registry = registry;
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space worlds: {}", problem));
    }

    DimensionRegistry registry() {
        return registry;
    }

    private Id id(ServerLevel level) {
        return ids.computeIfAbsent(level.dimension(), key -> Convert.id(key.location()));
    }

    // Graines, avant la construction des mondes

    /** Pose dans {@link LevelSeeds} la graine de chaque monde enregistré, lue sur le support avant que Minecraft ne les construise. */
    static void installSeeds(Records store) {
        DimensionRegistry registry = new DimensionRegistry(store);
        Map<ResourceKey<Level>, Long> seeds = new HashMap<>();
        registry.all().stream().filter(record -> record.phase() != Phase.REMOVED)
                .filter(record -> Convert.levelKey(record.key()) != Level.OVERWORLD)
                .forEach(record -> seeds.put(Convert.levelKey(record.key()), record.seed()));
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space worlds: {}", problem));
        LevelSeeds.install(seeds);
    }

    // Réglages demandés par l'API

    void setClock(ResourceKey<Level> key, @Nullable Id clock, CompoundTag params) {
        ServerLevel level = loaded(key);
        Law law = law(clock, EriniumSpace.registrations().levelClocks, "level clock", params);
        DimensionRecord record = recordOf(level).withClock(law);
        registry.put(record);
        drive(level, record, server.getTickCount(), true);
    }

    void setWeather(ResourceKey<Level> key, @Nullable Id weather, CompoundTag params) {
        ServerLevel level = loaded(key);
        if (weather != null && !level.dimensionType().hasSkyLight()) {
            throw new IllegalArgumentException("world " + key.location() + " has no sky: Minecraft makes no weather there");
        }
        Law law = law(weather, EriniumSpace.registrations().levelWeathers, "level weather", params);
        DimensionRecord record = recordOf(level).withWeather(law);
        registry.put(record);
        drive(level, record, server.getTickCount(), true);
    }

    /**
     * Pose la loi du jour qu'une surface déclare à son monde, ou retire celle qu'elle ne déclare plus, si le monde n'en a
     * pas ou porte celle que la déclaration d'avant ({@code before}) avait posée : celle qu'un opérateur ou un mod lui a
     * donnée d'une autre main n'est pas écrasée.
     *
     * @throws IllegalArgumentException si le monde n'est pas chargé, ou si la loi n'est pas déclarée
     */
    void applyClock(ResourceKey<Level> key, @Nullable LawRef law, @Nullable LawRef before) {
        ServerLevel level = loaded(key);
        Law current = registry.get(id(level)).map(DimensionRecord::clock).orElse(null);
        if (current != null && !laid(current, before)) {
            return;
        }
        if (law != null) {
            setClock(key, law.id(), params(law));
        } else if (current != null) {
            setClock(key, null, new CompoundTag());
        }
    }

    /** Comme {@link #applyClock} pour la météo. */
    void applyWeather(ResourceKey<Level> key, @Nullable LawRef law, @Nullable LawRef before) {
        ServerLevel level = loaded(key);
        Law current = registry.get(id(level)).map(DimensionRecord::weather).orElse(null);
        if (current != null && !laid(current, before)) {
            return;
        }
        if (law != null) {
            setWeather(key, law.id(), params(law));
        } else if (current != null) {
            setWeather(key, null, new CompoundTag());
        }
    }

    /** Vrai si la loi que le monde porte est celle qu'une déclaration avait posée, avec les mêmes paramètres. */
    private static boolean laid(Law current, @Nullable LawRef declared) {
        if (declared == null || !current.id().equals(declared.id())) {
            return false;
        }
        try {
            return Convert.tag(current.params()).equals(params(declared));
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Les paramètres d'une loi écrits en JSON dans une définition, en données de Minecraft. */
    private static CompoundTag params(LawRef law) {
        try {
            net.minecraft.nbt.Tag tag = com.mojang.serialization.JsonOps.INSTANCE.convertTo(net.minecraft.nbt.NbtOps.INSTANCE,
                    com.google.gson.JsonParser.parseString(law.paramsJson()));
            if (tag instanceof CompoundTag compound) {
                return compound;
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("the parameters of law " + law.id() + " are not readable: " + e.getMessage(), e);
        }
        throw new IllegalArgumentException("the parameters of law " + law.id() + " are not an object");
    }

    /**
     * Change la graine d'un monde que Minecraft a créé, pour le prochain démarrage : un monde se construit avec sa graine
     * et ne s'en défait plus. Refusé s'il a déjà du terrain.
     *
     * @throws IllegalArgumentException si le monde n'est pas chargé ou est l'Overworld, dont la graine est celle de la
     *                                  partie
     * @throws IllegalStateException    s'il a déjà du terrain
     */
    void setSeed(ResourceKey<Level> key, long seed) {
        ServerLevel level = loaded(key);
        if (key == Level.OVERWORLD) {
            throw new IllegalArgumentException("the Overworld keeps the seed of the game");
        }
        if (generated(level)) {
            throw new IllegalStateException("world " + key.location() + " already has terrain: its seed cannot change");
        }
        registry.put(recordOf(level).withSeed(seed));
    }

    /** Vrai si le monde a déjà du terrain, en mémoire ou sur le disque. */
    private boolean generated(ServerLevel level) {
        if (level.getChunkSource().getLoadedChunksCount() > 0) {
            return true;
        }
        java.nio.file.Path region = server.storageSource.getDimensionPath(level.dimension()).resolve("region");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.isDirectory(region)
                ? java.nio.file.Files.list(region) : java.util.stream.Stream.empty()) {
            return files.findAny().isPresent();
        } catch (java.io.IOException e) {
            // Dans le doute le terrain existe : on ne change pas la graine d'un monde qu'on ne sait pas lire.
            return true;
        }
    }

    private ServerLevel loaded(ResourceKey<Level> key) {
        ServerLevel level = server.getLevel(key);
        if (level == null) {
            throw new IllegalArgumentException("no loaded world " + key.location());
        }
        return level;
    }

    private static <T extends DataType> Law law(@Nullable Id id, Registry<T> registry, String what, CompoundTag params) {
        if (id == null) {
            return null;
        }
        T type = registry.get(id).orElseThrow(() -> new IllegalArgumentException("no " + what + " named " + id));
        return new Law(id, type.dataVersion(), Convert.bytes(params));
    }

    private DimensionRecord recordOf(ServerLevel level) {
        return registry.get(id(level)).orElseGet(() -> new DimensionRecord(id(level),
                Origin.DATAPACK, Phase.LOADED, level.getSeed(), new byte[0], null, null, new byte[0], "",
                space.simulation().clock().time()));
    }

    // Ce que le moteur sait des mondes

    Optional<DimensionInfo> info(ResourceKey<Level> key) {
        DimensionRecord record = registry.get(Convert.id(key.location())).orElse(null);
        ServerLevel level = server.getLevel(key);
        if (record == null) {
            return level == null ? Optional.empty() : Optional.of(unrecorded(level));
        }
        return Optional.of(describe(record, level));
    }

    List<DimensionInfo> all() {
        Map<ResourceKey<Level>, DimensionInfo> found = new java.util.TreeMap<ResourceKey<Level>, DimensionInfo>(
                java.util.Comparator.comparing((ResourceKey<Level> key) -> key.location().toString()));
        for (ServerLevel level : server.getAllLevels()) {
            found.put(level.dimension(), unrecorded(level));
        }
        for (DimensionRecord record : registry.all()) {
            ResourceKey<Level> key = Convert.levelKey(record.key());
            found.put(key, describe(record, server.getLevel(key)));
        }
        return new ArrayList<>(found.values());
    }

    private static DimensionInfo unrecorded(ServerLevel level) {
        return new DimensionInfo(level.dimension(), DimensionInfo.Origin.DATAPACK, DimensionInfo.Phase.LOADED,
                level.getSeed(), Optional.empty(), Optional.empty());
    }

    private static DimensionInfo describe(DimensionRecord record, @Nullable ServerLevel level) {
        return new DimensionInfo(Convert.levelKey(record.key()),
                DimensionInfo.Origin.valueOf(record.origin().name()), DimensionInfo.Phase.valueOf(record.phase().name()),
                level == null ? record.seed() : level.getSeed(), Optional.ofNullable(record.clock()).map(Law::id),
                Optional.ofNullable(record.weather()).map(Law::id));
    }

    // À chaque tick

    /** Pilote le jour et la météo des mondes qui ont une loi, et rend leur monde à ceux qui n'en ont plus. */
    void tick(long now) {
        for (ServerLevel level : server.getAllLevels()) {
            DimensionRecord record = registry.get(id(level)).orElse(null);
            if (record != null && needsData(record)) {
                drive(level, record, now, false);
            } else {
                strength(level, -1, -1);
                if (level.dimension() == Level.OVERWORLD) {
                    pilots.remove(id(level));
                } else if (level.serverLevelData instanceof EngineLevelData data) {
                    data.clocked(false);
                    data.weathered(false);
                }
            }
        }
    }

    /** Vrai si le monde doit avoir des données propres : une loi à suivre, ou un état à reprendre. */
    private static boolean needsData(DimensionRecord record) {
        return record.clock() != null || record.weather() != null || record.levelData().length > 0;
    }

    /**
     * @param force pilote tout de suite, sans attendre la prochaine échéance (un réglage qui vient d'être fait)
     */
    private void drive(ServerLevel level, DimensionRecord record, long now, boolean force) {
        Pilot pilot = pilot(record);
        if (force) {
            pilot.nextClock = 0;
            pilot.nextWeather = 0;
        }
        EngineLevelData data = level.dimension() == Level.OVERWORLD ? null : adopt(level, record);
        if (data != null) {
            install(level, data);
            if (data.ownDifficulty() != null) {
                // Changer la difficulté du serveur repose les réapparitions de tous les mondes : on les repose ici.
                spawning(level);
            }
        }
        double universeTime = space.simulation().clock().time();
        if (pilot.clock == null) {
            clocked(pilot, data, false);
        } else if (now >= pilot.nextClock) {
            pilot.nextClock = now + SpaceConfig.CLOCK_TICKS.get();
            try {
                long time = pilot.clock.dayTime(level, universeTime, pilot.clockParams);
                pilot.time = Math.max(0, time);
                clocked(pilot, data, true);
                if (data != null) {
                    data.restoreDayTime(pilot.time);
                } else {
                    level.setDayTime(pilot.time);
                }
            } catch (RuntimeException e) {
                clocked(pilot, data, false);
                failed(pilot, true, now, record, e);
            }
        }
        if (pilot.weather == null || !level.dimensionType().hasSkyLight()) {
            weathered(data, false);
            strength(level, -1, -1);
        } else if (now >= pilot.nextWeather) {
            int period = SpaceConfig.WEATHER_TICKS.get();
            pilot.nextWeather = now + period;
            try {
                LevelWeather.Conditions weather = pilot.weather.at(level, universeTime, pilot.weatherParams);
                if (weather == null) {
                    throw new IllegalStateException("the weather law returned nothing");
                }
                weathered(data, true);
                // Deux périodes de minuterie : la prochaine pose arrive avant qu'elle ne s'éteigne.
                float rain = force(weather.rain());
                float thunder = force(weather.thunder());
                level.setWeatherParameters(0, 2 * period, rain > 0, thunder > 0);
                strength(level, rain, thunder);
            } catch (RuntimeException e) {
                weathered(data, false);
                strength(level, -1, -1);
                failed(pilot, false, now, record, e);
            }
        }
    }

    private static float force(float value) {
        return value > 0 ? Math.min(value, 1) : 0;
    }

    private static void strength(ServerLevel level, float rain, float thunder) {
        ((WeatherStrength) level).eriniumspace$strength(rain, thunder);
    }

    private static void clocked(Pilot pilot, @Nullable EngineLevelData data, boolean value) {
        pilot.clocked = value;
        if (data != null) {
            data.clocked(value);
        }
    }

    private static void weathered(@Nullable EngineLevelData data, boolean value) {
        if (data != null) {
            data.weathered(value);
        }
    }

    /** Vrai si le jour de ce monde est celui d'une horloge du moteur. */
    boolean clocked(ServerLevel level) {
        Pilot pilot = pilots.get(id(level));
        return pilot != null && pilot.clocked;
    }

    /**
     * Après le tick de l'Overworld : Minecraft vient d'avancer son jour, l'horloge qu'on lui a donnée le reprend. Les
     * autres mondes ont leurs propres données, que Minecraft n'avance pas.
     */
    void hold(ServerLevel overworld) {
        Pilot pilot = pilots.get(id(overworld));
        if (pilot != null && pilot.clocked) {
            overworld.setDayTime(pilot.time);
        }
    }

    private void failed(Pilot pilot, boolean clock, long now, DimensionRecord record, RuntimeException e) {
        long logged = clock ? pilot.clockLogged : pilot.weatherLogged;
        if (now - logged < LOG_EVERY_TICKS && logged != Long.MIN_VALUE) {
            return;
        }
        if (clock) {
            pilot.clockLogged = now;
        } else {
            pilot.weatherLogged = now;
        }
        EriniumSpace.LOGGER.error("World {}: the {} {} failed, it keeps the {} of Minecraft", record.key(),
                clock ? "clock" : "weather", (clock ? record.clock() : record.weather()).id(),
                clock ? "time" : "weather", e);
    }

    /** Ce que dit cet enregistrement, résolu une fois tant qu'il ne change pas. */
    private Pilot pilot(DimensionRecord record) {
        Pilot known = pilots.get(record.key());
        if (known != null && known.record == record) {
            return known;
        }
        Resolved<LevelClock> clock = resolve(record, record.clock(), EriniumSpace.registrations().levelClocks, "clock");
        Resolved<LevelWeather> weather = resolve(record, record.weather(), EriniumSpace.registrations().levelWeathers,
                "weather");
        Pilot pilot = new Pilot(record, clock.type, clock.params, weather.type, weather.params);
        pilots.put(record.key(), pilot);
        return pilot;
    }

    private record Resolved<T>(@Nullable T type, CompoundTag params) {
    }

    private <T extends DataType> Resolved<T> resolve(DimensionRecord record, @Nullable Law law, Registry<T> registry,
            String what) {
        if (law == null) {
            return new Resolved<>(null, new CompoundTag());
        }
        T type = registry.get(law.id()).orElse(null);
        if (type == null) {
            tellOnce(record.key() + "/" + what + "/missing", "World {}: the {} {} is not declared (is its mod missing?), "
                    + "the world keeps the {} of Minecraft and the setting is kept", record.key(), what, law.id(),
                    what.equals("clock") ? "time" : "weather");
            return new Resolved<>(null, new CompoundTag());
        }
        if (law.version() > type.dataVersion()) {
            tellOnce(record.key() + "/" + what + "/newer", "World {}: the {} {} was set by a newer version of its mod "
                    + "(data {} over {}): left as it is, the world keeps the {} of Minecraft", record.key(), what,
                    law.id(), law.version(), type.dataVersion(), what.equals("clock") ? "time" : "weather");
            return new Resolved<>(null, new CompoundTag());
        }
        try {
            CompoundTag params = Convert.tag(law.params());
            if (law.version() < type.dataVersion()) {
                params = type.upgrade(params, law.version());
            }
            return new Resolved<>(type, params);
        } catch (RuntimeException e) {
            tellOnce(record.key() + "/" + what + "/params", "World {}: the parameters of the {} {} cannot be read: {}",
                    record.key(), what, law.id(), String.valueOf(e));
            return new Resolved<>(null, new CompoundTag());
        }
    }

    private void tellOnce(String once, String message, Object... arguments) {
        if (said.add(once)) {
            EriniumSpace.LOGGER.warn(message, arguments);
        }
    }

    /** Les données propres de ce monde, prises à la place de celles de Minecraft la première fois. */
    private EngineLevelData adopt(ServerLevel level, DimensionRecord record) {
        if (level.serverLevelData instanceof EngineLevelData own) {
            return own;
        }
        EngineLevelData own = EngineLevelData.over(server, level.serverLevelData);
        byte[] saved = record.levelData();
        if (saved.length > 0) {
            try {
                own.load(Convert.tag(saved));
            } catch (RuntimeException e) {
                newerData.add(level.dimension());
                tellOnce(record.key() + "/level-data", "World {}: its saved state is not read and is kept as it is: {}",
                        record.key(), e.getMessage());
            }
        }
        level.serverLevelData = own;
        level.levelData = own;
        return own;
    }

    // Sauvegarde

    /** Le monde se sauvegarde : son état propre s'écrit avec son enregistrement. */
    void saved(ServerLevel level) {
        if (!(level.serverLevelData instanceof EngineLevelData data) || newerData.contains(level.dimension())) {
            return;
        }
        DimensionRecord record = registry.get(id(level)).orElse(null);
        if (record == null) {
            return;
        }
        byte[] state = Convert.bytes(data.save());
        if (!Arrays.equals(state, record.levelData())) {
            registry.put(record.withLevelData(state));
        }
    }

    /**
     * Les données d'un monde que le moteur crée ou rouvre : propres à lui dès sa construction, reprises de ce que son
     * enregistrement a gardé (heure, météo, point d'apparition). Un état écrit par un moteur plus récent n'est pas lu, ni
     * jamais réécrit ({@link #saved}).
     *
     * @param spawn le point d'apparition d'un monde qui n'a encore rien gardé
     */
    EngineLevelData dataFor(DimensionRecord record, net.minecraft.core.BlockPos spawn) {
        EngineLevelData data = EngineLevelData.over(server,
                new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData()));
        data.setSpawn(spawn, 0f);
        byte[] saved = record.levelData();
        ResourceKey<Level> key = Convert.levelKey(record.key());
        newerData.remove(key);
        if (saved.length > 0) {
            try {
                data.load(Convert.tag(saved));
            } catch (RuntimeException e) {
                newerData.add(key);
                tellOnce(record.key() + "/level-data", "World {}: its saved state is not read and is kept as it is: {}",
                        record.key(), e.getMessage());
            }
        }
        return data;
    }

    // Bordure, règles de jeu et difficulté d'un monde

    WorldBorder ownBorder(ResourceKey<Level> key) {
        ServerLevel level = notOverworld(key);
        EngineLevelData data = adopt(level, recordOf(level));
        if (data.border() == null) {
            WorldBorder own = new WorldBorder();
            own.applySettings(level.getWorldBorder().createSettings());
            data.border(own);
        }
        install(level, data);
        keep(level);
        return data.border();
    }

    void shareBorder(ResourceKey<Level> key) {
        ServerLevel level = notOverworld(key);
        if (level.serverLevelData instanceof EngineLevelData data && data.border() != null) {
            uninstall(level, data);
            data.border(null);
            keep(level);
            level.players().forEach(player -> send(player, level.getWorldBorder()));
        }
    }

    void setGameRule(ResourceKey<Level> key, GameRules.Key<?> rule, @Nullable String value) {
        ServerLevel level = notOverworld(key);
        Objects.requireNonNull(rule, "rule");
        if (value != null) {
            OwnRules.check(rule, value);
        } else if (!(level.serverLevelData instanceof EngineLevelData)) {
            return;
        }
        adopt(level, recordOf(level)).rule(rule.getId(), value);
        keep(level);
    }

    void setDifficulty(ResourceKey<Level> key, @Nullable Difficulty difficulty) {
        ServerLevel level = notOverworld(key);
        if (difficulty == null && !(level.serverLevelData instanceof EngineLevelData)) {
            return;
        }
        adopt(level, recordOf(level)).difficulty(difficulty);
        keep(level);
        spawning(level);
    }

    /** Ce que {@code MinecraftServer.updateMobSpawningFlags} fait pour la difficulté du serveur, pour celle de ce monde. */
    private void spawning(ServerLevel level) {
        boolean wanted = !(server instanceof DedicatedServer dedicated) || dedicated.getProperties().spawnMonsters;
        level.setSpawnSettings(wanted && level.getDifficulty() != Difficulty.PEACEFUL, server.isSpawningAnimals());
    }

    private ServerLevel notOverworld(ResourceKey<Level> key) {
        ServerLevel level = loaded(key);
        if (key == Level.OVERWORLD) {
            throw new IllegalArgumentException("the Overworld keeps the border, rules and difficulty of the game");
        }
        return level;
    }

    /** L'enregistrement et l'état propre du monde, écrits tout de suite. */
    private void keep(ServerLevel level) {
        registry.put(recordOf(level));
        saved(level);
    }

    /** Met la bordure à lui à sa place dans le monde, et la fait suivre à ses joueurs. */
    private void install(ServerLevel level, EngineLevelData data) {
        WorldBorder own = data.border();
        if (own == null || level.getWorldBorder() == own) {
            return;
        }
        data.shared(level.getWorldBorder());
        own.setAbsoluteMaxSize(server.getAbsoluteMaxWorldSize());
        level.worldBorder = own;
        own.addListener(changes(() -> {
            if (level.getWorldBorder() == own) {
                keep(level);
                level.players().forEach(player -> send(player, own));
            }
        }));
        if (!overworldWatched) {
            overworldWatched = true;
            // Minecraft envoie la bordure de l'Overworld à tous les joueurs quand elle change : ceux d'un monde qui a la
            // sienne la reçoivent de nouveau, après.
            server.overworld().getWorldBorder().addListener(changes(() -> server.getPlayerList().getPlayers()
                    .forEach(this::sendBorder)));
        }
        level.players().forEach(player -> send(player, own));
    }

    private void uninstall(ServerLevel level, EngineLevelData data) {
        if (data.border() != null && level.getWorldBorder() == data.border()) {
            level.worldBorder = data.shared();
        }
    }

    /** La bordure du monde du joueur, si elle est à lui (Minecraft n'envoie que celle de l'Overworld). */
    void sendBorder(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (level.serverLevelData instanceof EngineLevelData data && data.border() != null) {
            send(player, level.getWorldBorder());
        }
    }

    private static void send(ServerPlayer player, WorldBorder border) {
        player.connection.send(new ClientboundInitializeBorderPacket(border));
    }

    private static BorderChangeListener changes(Runnable changed) {
        return new BorderChangeListener() {
            @Override
            public void onBorderSizeSet(WorldBorder border, double size) {
                changed.run();
            }

            @Override
            public void onBorderSizeLerping(WorldBorder border, double from, double to, long time) {
                changed.run();
            }

            @Override
            public void onBorderCenterSet(WorldBorder border, double x, double z) {
                changed.run();
            }

            @Override
            public void onBorderSetWarningTime(WorldBorder border, int seconds) {
                changed.run();
            }

            @Override
            public void onBorderSetWarningBlocks(WorldBorder border, int blocks) {
                changed.run();
            }

            @Override
            public void onBorderSetDamagePerBlock(WorldBorder border, double damage) {
                changed.run();
            }

            @Override
            public void onBorderSetDamageSafeZOne(WorldBorder border, double blocks) {
                changed.run();
            }
        };
    }

    // Pour les essais

    /**
     * Comme un redémarrage : les mondes retrouvent les données que Minecraft leur donne, ce qui était résolu est oublié,
     * et les enregistrements sont relus ; le tick suivant reprend ceux qui ont une loi ou un état.
     */
    void restart() {
        for (ServerLevel level : server.getAllLevels()) {
            if (level.serverLevelData instanceof EngineLevelData data) {
                uninstall(level, data);
                if (data.ownDifficulty() != null) {
                    level.setSpawnSettings(server.isSpawningMonsters(), server.isSpawningAnimals());
                }
                ServerLevelData plain = new DerivedLevelData(server.getWorldData(), server.getWorldData().overworldData());
                level.serverLevelData = plain;
                level.levelData = plain;
            }
        }
        pilots.clear();
        newerData.clear();
        registry = new DimensionRegistry(space.simulation().store());
    }
}
