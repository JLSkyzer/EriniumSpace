package fr.eriniumgroup.space.config;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * {@code serverconfig/eriniumspace-server.toml} : réglages d'un monde, envoyés aux clients. Rien n'est lu avant que
 * Forge ne l'ait chargé, à l'approche du démarrage du serveur. Chaque clé est décrite dans
 * {@code docs/CONFIGURATION.md}.
 */
public final class SpaceConfig {
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue ENABLED;

    public static final ForgeConfigSpec.ConfigValue<String> STORAGE_BACKEND;
    public static final ForgeConfigSpec.IntValue FLUSH_SECONDS;
    public static final ForgeConfigSpec.IntValue BACKUP_INTERVAL_MINUTES;
    public static final ForgeConfigSpec.IntValue BACKUPS_KEPT;

    public static final ForgeConfigSpec.IntValue EVENT_HISTORY;
    public static final ForgeConfigSpec.IntValue EVENT_CATCH_UP;
    public static final ForgeConfigSpec.IntValue EVENT_MAX_ACTIVE;
    public static final ForgeConfigSpec.IntValue EVENT_MAX_CHAIN_DEPTH;
    public static final ForgeConfigSpec.IntValue EVENT_MAX_PENDING;
    public static final ForgeConfigSpec.IntValue EVENT_TICK_SECONDS;
    public static final ForgeConfigSpec.IntValue EVENT_RESTART_GRACE;
    public static final ForgeConfigSpec.IntValue EVENT_SCENARIO_RETRY;

    public static final ForgeConfigSpec.IntValue DEFAULT_SPEED;
    public static final ForgeConfigSpec.IntValue MINIMUM_VOYAGE_SECONDS;
    public static final ForgeConfigSpec.IntValue PLAYER_TRANSIT_TICKS;
    public static final ForgeConfigSpec.IntValue OPERATOR_LEVEL;
    public static final ForgeConfigSpec.ConfigValue<String> DEFAULT_OWNER;

    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue VESSELS_PER_OWNER;
    public static final ForgeConfigSpec.IntValue RESEAT_SECONDS;
    /** 0 : sans limite. */
    public static final ForgeConfigSpec.DoubleValue DOCK_REACH;
    public static final ForgeConfigSpec.IntValue LINK_WATCH_TICKS;
    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue REGIONS_PER_OWNER;

    public static final ForgeConfigSpec.DoubleValue MAX_CLOCK_RATE;
    public static final ForgeConfigSpec.ConfigValue<String> CLOCK_POLICY;

    public static final ForgeConfigSpec.BooleanValue PROTECTION;
    public static final ForgeConfigSpec.EnumValue<EventPriority> PROTECTION_PRIORITY;

    public static final ForgeConfigSpec.IntValue CLOCK_TICKS;
    public static final ForgeConfigSpec.IntValue WEATHER_TICKS;
    public static final ForgeConfigSpec.BooleanValue SLEEP_SKIPS_CLOCKED_NIGHTS;
    public static final ForgeConfigSpec.IntValue MAX_CREATED;
    public static final ForgeConfigSpec.IntValue MAX_LOADED;
    public static final ForgeConfigSpec.IntValue UNLOAD_IDLE_SECONDS;
    public static final ForgeConfigSpec.DoubleValue SURFACE_PREPARE_FACTOR;
    public static final ForgeConfigSpec.IntValue SURFACE_WATCH_TICKS;
    public static final ForgeConfigSpec.IntValue SURFACE_RETRY_SECONDS;
    public static final ForgeConfigSpec.BooleanValue SURFACE_EVICT_WHEN_FULL;
    public static final ForgeConfigSpec.IntValue SURFACE_EVICT_GRACE_SECONDS;
    public static final ForgeConfigSpec.BooleanValue SURFACE_RECLAIM_UNVISITED;

    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue HOLD_MAX_PER_OWNER;
    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue HOLD_MAX_TOTAL;
    public static final ForgeConfigSpec.BooleanValue HOLD_ALLOW_TICKING;
    public static final ForgeConfigSpec.IntValue HOLD_LAID_PER_TICK;

    public static final ForgeConfigSpec.IntValue METEOR_MAX_ACTIVE;
    public static final ForgeConfigSpec.IntValue METEOR_MAX_PER_AREA;
    public static final ForgeConfigSpec.IntValue METEOR_AREA_CHUNKS;
    public static final ForgeConfigSpec.DoubleValue METEOR_CRAFT_HIT_RADIUS;
    public static final ForgeConfigSpec.DoubleValue METEOR_IMPULSE_EFFICIENCY;
    public static final ForgeConfigSpec.IntValue METEOR_FLIGHT_SECONDS;
    public static final ForgeConfigSpec.DoubleValue METEOR_MAX_SPEED;
    public static final ForgeConfigSpec.DoubleValue METEOR_DENSITY_PER_KPA;
    public static final ForgeConfigSpec.DoubleValue METEOR_UNSAID_GRAVITY;
    public static final ForgeConfigSpec.DoubleValue METEOR_UNSAID_PRESSURE;
    public static final ForgeConfigSpec.DoubleValue METEOR_DRAG;
    public static final ForgeConfigSpec.DoubleValue METEOR_ABLATION;
    public static final ForgeConfigSpec.DoubleValue METEOR_BURNED_BELOW;
    public static final ForgeConfigSpec.DoubleValue METEOR_CRATER_SCALE;
    public static final ForgeConfigSpec.IntValue METEOR_CRATER_MAX_RADIUS;
    public static final ForgeConfigSpec.IntValue METEOR_CRATER_BLOCKS_PER_TICK;
    public static final ForgeConfigSpec.IntValue METEOR_CRATER_RETRY_SECONDS;
    public static final ForgeConfigSpec.BooleanValue METEOR_DESTROY_BLOCK_ENTITIES;
    public static final ForgeConfigSpec.BooleanValue METEOR_ANNOUNCE;
    public static final ForgeConfigSpec.IntValue METEOR_ANNOUNCE_TICKS;
    public static final ForgeConfigSpec.IntValue STRUCTURES_MAX_VOLUME;
    public static final ForgeConfigSpec.IntValue STRUCTURES_MAX_ENTITIES;
    public static final ForgeConfigSpec.IntValue STRUCTURES_MAX_FILE_BYTES;
    public static final ForgeConfigSpec.IntValue STRUCTURES_NANOS_PER_TICK;
    public static final ForgeConfigSpec.IntValue STRUCTURES_BLOCKS_PER_TICK;
    public static final ForgeConfigSpec.IntValue STRUCTURES_JOBS_PER_OWNER;
    public static final ForgeConfigSpec.IntValue STRUCTURES_MAX_QUEUED;

    /** Vide : au hasard à la création du monde. */
    public static final ForgeConfigSpec.ConfigValue<String> UNIVERSE_SEED;
    /** Les générateurs nommés, séparés par des virgules ; vide : seuls ceux qui servent d'eux-mêmes. */
    public static final ForgeConfigSpec.ConfigValue<String> PROCEDURAL_GENERATOR;
    /** Les générateurs écartés. */
    public static final ForgeConfigSpec.ConfigValue<String> PROCEDURAL_EXCLUDED_GENERATORS;
    public static final ForgeConfigSpec.DoubleValue PROCEDURAL_CELL_LIGHT_YEARS;
    /** 0 : le moteur ne réalise rien tout seul. */
    public static final ForgeConfigSpec.IntValue PROCEDURAL_AUTO_RADIUS;
    /** 0 : sans limite. */
    public static final ForgeConfigSpec.IntValue PROCEDURAL_MAX_CELLS;
    public static final ForgeConfigSpec.IntValue PROCEDURAL_CELLS_PER_TICK;

    public static final ForgeConfigSpec.IntValue OBJECT_SECTOR_SIZE;
    public static final ForgeConfigSpec.IntValue SYNC_INTERVAL_TICKS;
    public static final ForgeConfigSpec.IntValue REQUESTS_PER_SECOND;
    public static final ForgeConfigSpec.IntValue DESTINATION_LISTS_PER_SECOND;
    public static final ForgeConfigSpec.IntValue FLIGHT_SYNC_TICKS;

    public static final ForgeConfigSpec.DoubleValue RECENTER_RADIUS;
    public static final ForgeConfigSpec.DoubleValue RECENTER_HEIGHT;
    public static final ForgeConfigSpec.DoubleValue JOIN_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue SPLIT_DISTANCE;
    public static final ForgeConfigSpec.DoubleValue MAX_STEP;
    public static final ForgeConfigSpec.BooleanValue HOLD_UNMANNED;
    public static final ForgeConfigSpec.DoubleValue NEARBY_RADIUS;
    public static final ForgeConfigSpec.DoubleValue PRELOAD_SECONDS;
    public static final ForgeConfigSpec.DoubleValue ENTRY_FACTOR;
    public static final ForgeConfigSpec.DoubleValue ENTRY_SPEED;
    public static final ForgeConfigSpec.BooleanValue LEVEL_ON_ENTRY;
    public static final ForgeConfigSpec.IntValue TAKEOFF_TICKS;
    public static final ForgeConfigSpec.DoubleValue TAKEOFF_HEIGHT;
    public static final ForgeConfigSpec.IntValue LANDING_TICKS;
    /** 0 : personne n'est repris. */
    public static final ForgeConfigSpec.IntValue RECALL_SECONDS;
    public static final ForgeConfigSpec.IntValue ENVIRONMENT_SAMPLE_TICKS;
    public static final ForgeConfigSpec.EnumValue<ApplyMode> APPLY_GRAVITY;
    public static final ForgeConfigSpec.EnumValue<ApplyMode> APPLY_BREATHING;
    public static final ForgeConfigSpec.EnumValue<ApplyMode> APPLY_TEMPERATURE;
    public static final ForgeConfigSpec.EnumValue<ApplyMode> APPLY_RADIATION;
    public static final ForgeConfigSpec.BooleanValue AXION_PUSH;
    public static final ForgeConfigSpec.IntValue AXION_MAX_ZONES;
    public static final ForgeConfigSpec.DoubleValue AXION_MOVE_THRESHOLD;
    public static final ForgeConfigSpec.IntValue AXION_ZONE_CHANGES;
    public static final ForgeConfigSpec.ConfigValue<String> SOLAR_LAW;
    public static final ForgeConfigSpec.DoubleValue SOLAR_ACTIVITY;
    public static final ForgeConfigSpec.DoubleValue SOLAR_PERIOD;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> SOLAR_STARS;
    public static final ForgeConfigSpec.DoubleValue SOLAR_RADIATION_GAIN;
    public static final ForgeConfigSpec.DoubleValue SOLAR_TEMPERATURE;
    public static final ForgeConfigSpec.BooleanValue WEATHER_AXION;
    public static final ForgeConfigSpec.BooleanValue AXION_HIDDEN_ZONES;
    public static final ForgeConfigSpec.DoubleValue AXION_DENSITY_PER_KPA;
    public static final ForgeConfigSpec.BooleanValue AXION_ATMOSPHERE_DRAG;
    public static final ForgeConfigSpec.BooleanValue AXION_RADIAL_GRAVITY;
    public static final ForgeConfigSpec.IntValue AXION_RADIAL_SAMPLE_TICKS;
    public static final ForgeConfigSpec.IntValue MAX_SUBJECTS_PER_TICK;
    public static final ForgeConfigSpec.IntValue MAX_ENTITIES_PER_TICK;
    public static final ForgeConfigSpec.BooleanValue GRAVITY_FALL_DAMAGE;
    public static final ForgeConfigSpec.DoubleValue GRAVITY_MAX_SPEED;
    public static final ForgeConfigSpec.BooleanValue RADIATION_RESET_ON_RESPAWN;
    public static final ForgeConfigSpec.BooleanValue ALTITUDE_STRETCH;
    public static final ForgeConfigSpec.DoubleValue ALTITUDE_CLEARANCE_NEAR;
    public static final ForgeConfigSpec.DoubleValue ALTITUDE_CLEARANCE_FAR;
    public static final ForgeConfigSpec.DoubleValue ALTITUDE_TOLERANCE;
    public static final ForgeConfigSpec.DoubleValue MIN_OXYGEN_KPA;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> BREATH_GASES;
    public static final ForgeConfigSpec.DoubleValue COLD_BELOW_KELVIN;
    public static final ForgeConfigSpec.DoubleValue HEAT_ABOVE_KELVIN;
    public static final ForgeConfigSpec.DoubleValue VACUUM_BELOW_KPA;
    public static final ForgeConfigSpec.DoubleValue DOSE_DECAY_PER_HOUR;
    public static final ForgeConfigSpec.DoubleValue MAX_DOSE;
    public static final ForgeConfigSpec.ConfigValue<java.util.List<? extends String>> ENVIRONMENT_DISABLED;
    public static final ForgeConfigSpec.BooleanValue GRAVITY_FALLOFF;
    public static final ForgeConfigSpec.DoubleValue DEEP_SPACE_KELVIN;
    public static final ForgeConfigSpec.DoubleValue LUMINOSITY_SCALE;
    public static final ForgeConfigSpec.DoubleValue STAR_DOSE;
    public static final ForgeConfigSpec.IntValue ZONES_PER_OWNER;
    public static final ForgeConfigSpec.IntValue ZONES_TOTAL;
    public static final ForgeConfigSpec.IntValue VOLUME_MAX_BLOCKS;
    public static final ForgeConfigSpec.IntValue VOLUME_RECHECK_SECONDS;
    public static final ForgeConfigSpec.IntValue VOLUME_MIN_RECHECK_TICKS;
    public static final ForgeConfigSpec.IntValue VOLUME_BLOCKS_PER_TICK;
    public static final ForgeConfigSpec.DoubleValue VOLUME_LEAK_PER_SECOND;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = builder.comment("false: the space features stay idle. Saved data is left untouched.")
                .define("enabled", true);

        builder.push("storage");
        STORAGE_BACKEND = builder.comment("Where space data is kept. If the backend named here is not registered or "
                + "cannot be opened, the server does not start.").define("backend", "eriniumspace:files");
        FLUSH_SECONDS = builder.comment("Real seconds between two grouped writes.")
                .defineInRange("flushSeconds", 30, 1, 3600);
        BACKUP_INTERVAL_MINUTES = builder.comment("Minutes between automatic backups, 0 to disable them.")
                .defineInRange("backupIntervalMinutes", 30, 0, 10_080);
        BACKUPS_KEPT = builder.defineInRange("backupsKept", 6, 1, 1000);
        builder.pop();

        builder.push("events");
        EVENT_HISTORY = builder.comment("Ended space events kept.").defineInRange("history", 200, 0, 100_000);
        EVENT_CATCH_UP = builder.comment("After a long stop, occurrences recreated per event type, "
                + "the current one included. A data pack may set its own for a type (catch_up).")
                .defineInRange("catchUp", 20, 1, fr.eriniumgroup.space.core.events.EventOverride.MOST_CAUGHT_UP);
        EVENT_MAX_ACTIVE = builder.comment("Space events running at once, 0 for no limit.")
                .defineInRange("maxActive", 16, 0, 100_000);
        EVENT_MAX_CHAIN_DEPTH = builder.comment("How many events one chain may bring after the first.")
                .defineInRange("maxChainDepth", 8, 0, 1000);
        EVENT_MAX_PENDING = builder.comment("Chained events waiting for their time.")
                .defineInRange("maxPending", 256, 1, 100_000);
        EVENT_TICK_SECONDS = builder.comment("Real seconds between two checks of the running events: their while",
                "conditions and their onTick.").defineInRange("tickSeconds", 1, 1, 3600);
        EVENT_RESTART_GRACE = builder.comment("Real seconds after a start during which the while conditions of the",
                "events that began before it are not judged, so that players have time to come back.")
                .defineInRange("restartGraceSeconds", 30, 0, 3600);
        EVENT_SCENARIO_RETRY = builder.comment("Real seconds a scenario waits before trying again a step that was refused: a",
                "condition of its event type false, events.maxActive reached, or its start cancelled by a mod.",
                "0: tried again at every check.").defineInRange("scenarioRetrySeconds", 30, 0, 86_400);
        builder.pop();

        builder.push("travel");
        DEFAULT_SPEED = builder.comment("Metres per universe second of a voyage.")
                .defineInRange("defaultSpeed", 8000, 1, 1_000_000_000);
        MINIMUM_VOYAGE_SECONDS = builder.comment("Duration of the shortest voyage, in universe seconds.")
                .defineInRange("minimumSeconds", 30, 0, 86_400);
        builder.pop();

        builder.push("transit");
        PLAYER_TRANSIT_TICKS = builder.comment("Server ticks a change of world with a player waits at least, the time the",
                "client veil takes to cover the screen. A mod can ask for more or less for one passage.")
                .defineInRange("playerMinimumTicks", 44, 0, 72_000);
        builder.pop();

        builder.push("vessels");
        RESEAT_SECONDS = builder.comment("Seconds a player who was seated has to be seated again after rejoining,",
                "before leaving the crew. 0 keeps them aboard for ever.").defineInRange("reseatSeconds", 15, 0, 3600);
        DOCK_REACH = builder.comment("Blocks between two vessels beyond which a dock is refused as unreachable, so that",
                "two craft in different cells of the flight zone never couple. 0 for no limit.")
                .defineInRange("dockReach", 64.0, 0.0, 30_000_000.0);
        LINK_WATCH_TICKS = builder.comment("Ticks between two readings of the docked vessels, which tell the mods about",
                "a dock found again after a reload (VesselLinkEvent.Restored).")
                .defineInRange("linkWatchTicks", 10, 1, 1200);
        builder.pop();

        builder.push("permissions");
        OPERATOR_LEVEL = builder.comment("Minecraft permission level that counts as operator for everything space: "
                + "acting on what others own and using the administration commands.")
                .defineInRange("operator_level", 2, 0, 4);
        DEFAULT_OWNER = builder.comment("Ownership provider of what a player creates, for example "
                + "eriniumspace:player or eriniumspace:team. A player the provider gives nothing keeps it.")
                .define("default_owner", "eriniumspace:player");
        builder.pop();

        builder.push("limits");
        VESSELS_PER_OWNER = builder.comment("Vehicles one owner may have, 0 for no limit.")
                .defineInRange("vesselsPerOwner", 0, 0, 1_000_000);
        REGIONS_PER_OWNER = builder.comment("Regions one owner may have, 0 for no limit.")
                .defineInRange("regionsPerOwner", 0, 0, 1_000_000);
        builder.pop();

        builder.push("objects");
        OBJECT_SECTOR_SIZE = builder.comment("Edge in metres of the sectors free objects are sorted in for searches. "
                + "It only changes how fast searches are.").defineInRange("sectorSize", 1024, 16, 1 << 24);
        builder.pop();

        builder.push("clients");
        SYNC_INTERVAL_TICKS = builder.comment("Ticks between two updates of what each player sees.")
                .defineInRange("syncIntervalTicks", 20, 1, 1200);
        REQUESTS_PER_SECOND = builder.comment("Request packets read per player and second.")
                .defineInRange("requestsPerSecond", 20, 1, 1000);
        DESTINATION_LISTS_PER_SECOND = builder.comment("Destination lists computed per player and second.")
                .defineInRange("destinationListsPerSecond", 4, 1, 1000);
        FLIGHT_SYNC_TICKS = builder.comment("Ticks between two updates of the pose of a flying vessel sent to its crew.")
                .defineInRange("flightSyncTicks", 2, 1, 200);
        builder.pop();

        builder.comment("Flight zones (data/<ns>/eriniumspace/flight/*.json). A zone these distances do not fit is",
                "refused, with the reason in the log.").push("flight");
        RECENTER_RADIUS = builder.comment("Blocks a group of craft may drift sideways from the origin of its cell",
                "before it is brought back.").defineInRange("recenterRadius", 1500d, 16, 1e7);
        RECENTER_HEIGHT = builder.comment("Blocks the lowest craft of a group may be under or over the height of its",
                "cell before the group is brought back to that height, without moving it sideways. Less is",
                "used where the floor of the flight dimension is closer than that under the cells.")
                .defineInRange("recenterHeight", 1500d, 8, 2000);
        JOIN_DISTANCE = builder.comment("Metres of space under which two craft fly in the same cell, as far apart in",
                "blocks as in metres. Must be under splitDistance.").defineInRange("joinDistance", 1000d, 1, 1e6);
        SPLIT_DISTANCE = builder.comment("Metres over which two craft of a cell leave it for cells of their own.",
                "Must be under the 'near' of the zone.").defineInRange("splitDistance", 1500d, 2, 1e6);
        MAX_STEP = builder.comment("Longest path of one tick counted as flight, in blocks, for a craft whose speed",
                "does not say more: a longer jump is a teleport and moves nothing in space. A fast craft is allowed",
                "the path its own speed makes (1.5 times, and 2 blocks), so the speed limit of the physics engine",
                "never turns it into a teleport.").defineInRange("maxStep", 64d, 1, 10_000);
        HOLD_UNMANNED = builder.comment("Hold still a craft nobody is aboard or near, in its flight zone.")
                .define("holdUnmanned", true);
        NEARBY_RADIUS = builder.comment("Blocks around a craft within which a player keeps it flying.")
                .defineInRange("nearbyRadius", 256d, 0, 1e6);
        PRELOAD_SECONDS = builder.comment("Seconds of its way ahead of a flying craft whose chunks are asked for in",
                "advance; 0 asks for none. A craft that enters chunks not ready yet stops until they are.")
                .defineInRange("preloadSeconds", 2d, 0, 30);
        ENTRY_FACTOR = builder.comment("A flying craft closer to the centre of a body with a surface than this many",
                "times its radius enters its atmosphere.").defineInRange("entryFactor", 1.2d, 1, 100);
        ENTRY_SPEED = builder.comment("Fastest downward speed, in metres per second, a craft keeps on arriving on a",
                "surface from space.").defineInRange("entrySpeed", 20d, 0, 10_000);
        LEVEL_ON_ENTRY = builder.comment("Put a craft level, keeping its heading, as it arrives on a surface.")
                .define("levelOnEntry", true);
        TAKEOFF_TICKS = builder.comment("Ticks without ground contact before a craft can be said to take off.")
                .defineInRange("takeoffTicks", 10, 1, 12_000);
        TAKEOFF_HEIGHT = builder.comment("Blocks a craft must gain over its last place on the ground to take off.")
                .defineInRange("takeoffHeight", 2d, 0, 10_000);
        LANDING_TICKS = builder.comment("Ticks of ground contact after a flight before a craft has landed.")
                .defineInRange("landingTicks", 10, 1, 12_000);
        RECALL_SECONDS = builder.comment("Seconds a player may stay in a flight zone without being seated or carried",
                "by a craft before being put back aboard, or sent to their respawn point. 0 never does it.")
                .defineInRange("recallSeconds", 2, 0, 3600);
        builder.pop();

        builder.push("clock");
        MAX_CLOCK_RATE = builder.comment("Highest number of universe seconds per real second.")
                .defineInRange("maxRate", 100_000d, 0d, 1e9);
        CLOCK_POLICY = builder.comment("Universe time while the server is stopped: eriniumspace:elapsed, "
                + "eriniumspace:paused, or a policy a mod registers.").define("policy", "eriniumspace:elapsed");
        builder.pop();

        builder.push("protection");
        PROTECTION = builder.comment("Keep closed parcel spaces (dimensions of eriniumspace/spaces/*.json) to "
                + "operators outside regions.")
                .define("enabled", true);
        PROTECTION_PRIORITY = builder.comment("Priority of the engine's listeners on Forge's events (breaking, placing, using,",
                "pistons, explosions, ...): HIGHEST, HIGH, NORMAL, LOW or LOWEST. Read when the server starts.",
                "A listener that runs earlier decides first; one that cancels an event stops the listeners after it",
                "(the engine ignores an event another mod has cancelled), and the last one to set an allow or deny",
                "result has the last word. NORMAL: the engine runs after the mods that registered before it.",
                "LOWEST: after everyone, so a region's refusal cannot be lifted by another mod's allow.")
                .defineEnum("priority", EventPriority.NORMAL);
        builder.pop();

        builder.push("dimensions");
        CLOCK_TICKS = builder.comment("Server ticks between two readings of the clock of each world that has one.",
                "Time that runs at another pace than Minecraft's reaches clients every 20 ticks, whatever this is.")
                .defineInRange("clockTicks", 1, 1, 1200);
        WEATHER_TICKS = builder.comment("Server ticks between two readings of the weather law of each world that has one.")
                .defineInRange("weatherTicks", 100, 1, 12_000);
        SLEEP_SKIPS_CLOCKED_NIGHTS = builder.comment("Let sleeping skip the night in a world whose time follows a clock.",
                "False: the engine keeps setting the time, so the night would come back at once.")
                .define("sleepSkipsClockedNights", false);
        MAX_CREATED = builder.comment("Most worlds the engine may have created during play, counting the unloaded ones and",
                "not the removed ones. Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxCreated", 64, 0, 100_000);
        MAX_LOADED = builder.comment("Most created worlds loaded at once (datapack worlds are not counted: Minecraft",
                "loads them). Refused beyond: limit_reached. Each loaded world costs memory, and its chunks cost ticks.",
                "Not measured on a real server: a starting value.")
                .defineInRange("maxLoaded", 16, 0, 1000);
        UNLOAD_IDLE_SECONDS = builder.comment("Seconds a surface world the engine created may stay loaded with nothing holding it",
                "(no player, chunk hold, AxionEngine craft, construction job, passage, or vehicle landed on it or travelling to",
                "it) before the engine unloads it: saved and closed, its files kept, opened again on demand.",
                "0: never unloaded by the engine (an operator or a mod still can). Worlds of keep_loaded surfaces and",
                "datapack worlds are never unloaded. Not measured on a real server: a starting value.")
                .defineInRange("unloadIdleSeconds", 600, 0, 1_000_000);
        builder.pop();

        builder.push("surfaces");
        SURFACE_PREPARE_FACTOR = builder.comment("A flying vehicle closer to the centre of a body than this many times its radius",
                "makes the engine prepare the world of the body's surface if it is not loaded yet (a template or provider",
                "surface; created on demand). It must be at least entryFactor to be ready before the descent starts.",
                "The world then takes a few ticks to appear: raise it for a fast vehicle. Not measured: a starting value.")
                .defineInRange("prepareFactor", 3d, 1, 1000);
        SURFACE_WATCH_TICKS = builder.comment("Server ticks between two looks of the engine at the worlds of surfaces: which vehicle",
                "approaches a body, which world is idle, which declared law is still to be laid. 20 is one second.")
                .defineInRange("watchTicks", 20, 1, 12_000);
        SURFACE_RETRY_SECONDS = builder.comment("Seconds before the engine asks again for a surface world whose creation failed",
                "(the limit was reached, the template or the provider mod is missing...). Not measured: a starting value.")
                .defineInRange("retrySeconds", 30, 1, 86_400);
        SURFACE_EVICT_WHEN_FULL = builder.comment("When a surface world must be created or opened and dimensions.maxLoaded is",
                "reached, unload the surface world the engine made that nothing holds and that has been idle the longest",
                "(never one held by a player, chunk hold, craft, construction job, passage or vehicle, nor a keep_loaded or",
                "datapack world), instead of refusing with limit_reached. False: refuse, as before.")
                .define("evictWhenFull", true);
        SURFACE_EVICT_GRACE_SECONDS = builder.comment("Seconds a surface world must have been idle before eviction or reclaim may",
                "take it: a world just prepared for an approaching vehicle is not taken back at once. 0: no grace.")
                .defineInRange("evictGraceSeconds", 30, 0, 1_000_000);
        SURFACE_RECLAIM_UNVISITED = builder.comment("When a surface world must be created and dimensions.maxCreated is reached,",
                "REMOVE the world of a surface that nothing ever held (no player, vehicle, chunk hold or construction job,",
                "since its creation was recorded), where nobody placed or broke a block, instead of refusing with",
                "limit_reached. Such a world is made again identically from its template and seed. Its folder is set aside",
                "under eriniumspace/removed/, never deleted. Never a MODIFIED or visited world, nor one a region, vehicle",
                "or chunk hold refers to. DESTRUCTIVE: false by default.")
                .define("reclaimUnvisited", false);
        builder.pop();

        builder.push("chunks");
        HOLD_MAX_PER_OWNER = builder.comment("Most chunks one owner may hold loaded without a player (ChunkHoldService), counted",
                "in chunks and not in holds, 0 for no limit. Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxPerOwner", 256, 0, 10_000_000);
        HOLD_MAX_TOTAL = builder.comment("Most chunks held loaded without a player, all owners together, 0 for no limit.",
                "Refused beyond: limit_reached. A held chunk that ticks costs its tick. Not measured: a starting value.")
                .defineInRange("maxTotal", 1024, 0, 100_000_000);
        HOLD_ALLOW_TICKING = builder.comment("false: a hold that gives its chunks their full chunk ticks (random ticks, spawning) with no player near",
                "is refused (not_allowed); holds that only keep chunks loaded stay possible.").define("allowTicking", true);
        HOLD_LAID_PER_TICK = builder.comment("Chunk tickets laid per server tick for the holds asked for. Forge loads a chunk",
                "completely the moment its ticket is laid, so a big hold laid at once would freeze the tick.",
                "Not measured on a real server: a starting value.")
                .defineInRange("laidPerTick", 4, 1, 10_000);
        builder.pop();

        builder.push("structures");
        STRUCTURES_MAX_VOLUME = builder.comment("Most places (blocks of the box, air and empty ones included) a capture or an import",
                "may cover. Refused beyond: too_large. The format itself holds 67 108 864. Not measured: a starting value.")
                .defineInRange("maxVolume", 1_000_000, 1, 1 << 26);
        STRUCTURES_MAX_ENTITIES = builder.comment("Most entities a plan may hold, captured or imported. Refused beyond:",
                "too_large. Not measured: a starting value.").defineInRange("maxEntities", 1000, 0, 100_000);
        STRUCTURES_MAX_FILE_BYTES = builder.comment("Biggest plan file, or structure file to import, in bytes (a structure",
                "file is also read no further than this many bytes once unpacked). Refused beyond: too_large.",
                "Not measured: a starting value (64 MiB).").defineInRange("maxFileBytes", 64 << 20, 1024, Integer.MAX_VALUE);
        STRUCTURES_NANOS_PER_TICK = builder.comment("Nanoseconds of each server tick that captures, placements and moves may spend together (shared between the jobs",
                "running), so that a big zone is handled over many ticks. Not measured: a starting value (2 ms).")
                .defineInRange("nanosPerTick", 2_000_000, 100_000, 50_000_000);
        STRUCTURES_BLOCKS_PER_TICK = builder.comment("Most places a placement or a move writes in one server tick (each job, whatever",
                "structures.nanosPerTick leaves it). Not measured: a starting value.")
                .defineInRange("blocksPerTick", 4096, 1, 1_000_000);
        STRUCTURES_JOBS_PER_OWNER = builder.comment("Most placements and moves one player may have going at once, 0 for no limit.",
                "Refused beyond: limit_reached. Code that asks without a player is not counted. Not measured: a starting value.")
                .defineInRange("jobsPerOwner", 4, 0, 10_000);
        STRUCTURES_MAX_QUEUED = builder.comment("Most placements and moves going at once, all owners together, 0 for no limit.",
                "Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxQueued", 16, 0, 100_000);
        builder.pop();

        builder.push("universe");
        UNIVERSE_SEED = builder.comment("Seed of the universe, written when the world is created: an integer, or any text (reduced",
                "to a seed). Empty: drawn at random. It is only read for a world that has none yet; a world keeps the seed",
                "it was born with, because the bodies a generator makes depend on it.").define("seed", "");
        builder.pop();

        builder.push("procedural");
        PROCEDURAL_GENERATOR = builder.comment("Identifiers of the system generators that make new cells of the galaxy (declared by",
                "mods), separated by commas: each adds its systems to the cell. A mod's generator may also serve by itself.",
                "Empty: only those; with none, nothing is generated. Naming a generator no mod declares keeps the cells already",
                "made; it generates nothing until the mod is back.").define("generator", "");
        PROCEDURAL_EXCLUDED_GENERATORS = builder.comment("Generators that must not make new cells, separated by commas: the way",
                "to switch off a generator that serves by itself.").define("excludedGenerators", "");
        PROCEDURAL_CELL_LIGHT_YEARS = builder.comment("Side of a cell of the galaxy grid, in light years. The value of the first day is",
                "kept for a world that has cells: changing it later would move every cell.")
                .defineInRange("cellLightYears", 20.0, 0.001, 1e9);
        PROCEDURAL_AUTO_RADIUS = builder.comment("Cells around the system of each player and of each destination of a vehicle that the",
                "engine makes by itself, one second after they are seen. 0: only when a mod asks. Not measured: a starting value.")
                .defineInRange("autoRadius", 1, 0, 10);
        PROCEDURAL_MAX_CELLS = builder.comment("Most cells the universe may keep, 0 for no limit. Cells beyond are not generated.",
                "Not measured: a starting value.").defineInRange("maxCells", 4096, 0, 1_000_000);
        PROCEDURAL_CELLS_PER_TICK = builder.comment("Cells generated per server tick. The universe is rebuilt once per tick that",
                "generated any, whatever this is. Not measured: a starting value.").defineInRange("cellsPerTick", 1, 1, 1000);
        builder.pop();

        builder.push("environment");
        ENVIRONMENT_SAMPLE_TICKS = builder.comment("Ticks for which the environment of a block is remembered. Changes of regions,",
                "bodies and these settings are seen at once.").defineInRange("sampleTicks", 10, 1, 1200);
        ENVIRONMENT_DISABLED = builder.comment("Layers that are skipped: identifiers of environment providers, and",
                "eriniumspace:body, eriniumspace:solar, eriniumspace:region or eriniumspace:zone for those of the engine.")
                .defineListAllowEmpty(java.util.List.of("disabledProviders"), java.util.List::of,
                        value -> value instanceof String);
        builder.comment("Which effects of the environment are applied to living things and objects. OFF: never. AUTO: only",
                "what someone declared (a zone, a region or a mod's provider says it, or a body carries",
                "eriniumspace:environment). ON: everything the engine knows, the gravity of bodies included.")
                .push("apply");
        APPLY_GRAVITY = builder.defineEnum("gravity", ApplyMode.AUTO);
        APPLY_BREATHING = builder.defineEnum("breathing", ApplyMode.AUTO);
        APPLY_TEMPERATURE = builder.defineEnum("temperature", ApplyMode.AUTO);
        APPLY_RADIATION = builder.defineEnum("radiation", ApplyMode.AUTO);
        builder.pop();
        builder.comment("What AxionEngine is told about the environment, for its craft.").push("axion");
        AXION_PUSH = builder.comment("Gravity and air of the worlds and the environment zones are given to AxionEngine.",
                "false: flight worlds keep no gravity and no air, every other world keeps AxionEngine's settings.")
                .define("push", true);
        AXION_MAX_ZONES = builder.comment("Most environment zones given to AxionEngine in one world, the closest to a craft",
                "first. AxionEngine takes 64 per world, the zones of other mods included.")
                .defineInRange("maxZones", 48, 0, 4096);
        AXION_MOVE_THRESHOLD = builder.comment("A zone that moved less than this many blocks is not sent again.")
                .defineInRange("moveThreshold", 1.0, 0.0, 1000.0);
        AXION_ZONE_CHANGES = builder.comment("Most zones sent in one refresh of a world (every environment.sampleTicks).",
                "The rest waits for the next one. Not measured: a starting value.")
                .defineInRange("maxChangesPerRefresh", 16, 1, 4096);
        AXION_HIDDEN_ZONES = builder.comment("Also give AxionEngine the zones hidden from players (data 'visible' not true).",
                "AxionEngine sends the zones it has to clients: their place and gravity can then be read by a modified",
                "client.").define("hiddenZones", false);
        AXION_DENSITY_PER_KPA = builder.comment("Air density (kg/m3) of one kilopascal. Default: 1.225 kg/m3 at 101.325 kPa.")
                .defineInRange("densityPerKpa", 1.225 / 101.325, 0.0, 100.0);
        AXION_ATMOSPHERE_DRAG = builder.comment("A craft in a flight world is braked by the air of the body that dominates it, as",
                "the same air brakes it on a surface. Above the atmosphere nothing changes. Needs push.")
                .define("atmosphereDrag", true);
        AXION_RADIAL_GRAVITY = builder.comment("A craft in a flight world is pulled toward the body that dominates it, as",
                "gravity says (apply.gravity). AxionEngine has no radial gravity: a force is pushed every tick.")
                .define("radialGravity", true);
        AXION_RADIAL_SAMPLE_TICKS = builder.comment("Ticks between two computations of the radial gravity of a craft. The force",
                "itself is given every tick.").defineInRange("radialSampleTicks", 5, 1, 200);
        builder.pop();
        MAX_SUBJECTS_PER_TICK = builder.comment("Most players, vessels and creatures the engine looks at in one tick. More than this many",
                "are looked at less often than every sampleTicks.").defineInRange("maxSubjectsPerTick", 256, 1, 100_000);
        builder.push("gravity");
        GRAVITY_FALLOFF = builder.comment("Gravity falls with the square of the distance to the centre of the body.")
                .define("altitudeFalloff", true);
        MAX_ENTITIES_PER_TICK = builder.comment("Most falling items, arrows and blocks whose weight is corrected in one tick, 0 for none.")
                .defineInRange("maxEntitiesPerTick", 512, 0, 100_000);
        GRAVITY_FALL_DAMAGE = builder.comment("Fall damage follows the local gravity: a fall on a light world hurts less.")
                .define("fallDamage", true);
        GRAVITY_MAX_SPEED = builder.comment("Blocks per tick beyond which the correction of weight never pushes the vertical speed",
                "of a falling item, arrow or block. A speed already faster is kept.")
                .defineInRange("maxSpeed", 10.0, 0.0, 1000.0);
        builder.pop();
        builder.push("altitude");
        ALTITUDE_STRETCH = builder.comment("Where a body declares an altitude law, a craft on its surface travels the metres of one",
                "block of its height: it is told its own distance scale (AxionEngine), on every axis. Its speed does not",
                "change.").define("stretch", true);
        ALTITUDE_CLEARANCE_NEAR = builder.comment("Within this many blocks of the ground or of another craft, a stretched craft moves at",
                "one metre per block.").defineInRange("clearanceNear", 16.0, 0.0, 1e6);
        ALTITUDE_CLEARANCE_FAR = builder.comment("From this many blocks away from everything, the full stretch of its height applies;",
                "between the two it fades. At least one block more than clearanceNear.")
                .defineInRange("clearanceFar", 64.0, 1.0, 1e6);
        ALTITUDE_TOLERANCE = builder.comment("A craft is told its new scale when it changed by more than this share, 0 for every",
                "change.").defineInRange("tolerance", 0.01, 0.0, 0.5);
        builder.pop();
        builder.push("breath");
        MIN_OXYGEN_KPA = builder.comment("Below this pressure of breathable gas, in kilopascals, creatures do not breathe.")
                .defineInRange("minOxygenKpa", 10.0, 0.0, 1e12);
        BREATH_GASES = builder.comment("Gases creatures breathe, besides those mods declare. With none at all, only the total",
                "pressure counts.").defineListAllowEmpty(java.util.List.of("gases"), java.util.List::of,
                value -> value instanceof String);
        builder.pop();
        builder.push("vacuum");
        VACUUM_BELOW_KPA = builder.comment("Below this pressure, in kilopascals, a player or a vessel is exposed to vacuum.")
                .defineInRange("belowKpa", 6.3, 0.0, 1e12);
        builder.pop();
        DEEP_SPACE_KELVIN = builder.comment("Temperature of a place in space that is in no atmosphere, in kelvins.")
                .defineInRange("deepSpaceKelvin", 2.7, 0, 1e9);
        builder.push("thermal");
        LUMINOSITY_SCALE = builder.comment("Power of a body of luminosity 1, as a share of that of the Sun (3.828e26 W). It drives the",
                "temperature of the bodies that declare none. A universe with compressed distances lowers it.")
                .defineInRange("luminosityScale", 1.0, 0, 1e12);
        COLD_BELOW_KELVIN = builder.comment("Below this temperature, in kelvins, a player or a vessel is exposed to cold.")
                .defineInRange("coldBelowKelvin", 273.15, 0, 1e9);
        HEAT_ABOVE_KELVIN = builder.comment("Above this temperature, in kelvins, a player or a vessel is exposed to heat.")
                .defineInRange("heatAboveKelvin", 323.15, 0, 1e9);
        builder.pop();
        builder.push("radiation");
        STAR_DOSE = builder.comment("Dose rate that a star of luminosity 1 gives at one metre, in sieverts per hour; it falls with",
                "the square of the distance. 0: stars send nothing, only the declared background counts.")
                .defineInRange("starDoseAtOneMetre", 0.0, 0, 1e30);
        DOSE_DECAY_PER_HOUR = builder.comment("Sieverts every accumulated dose loses per hour the server runs.")
                .defineInRange("decayPerHour", 0.0, 0.0, 1e12);
        MAX_DOSE = builder.comment("A dose grows no further than this many sieverts.").defineInRange("maxDose", 1000.0, 0.0, 1e12);
        RADIATION_RESET_ON_RESPAWN = builder.comment("true: the dose of a player goes back to zero when they come back from death.")
                .define("resetOnRespawn", false);
        builder.pop();
        builder.push("zones");
        ZONES_PER_OWNER = builder.comment("Most zones one owner may have among those made in the game, 0 for no limit.")
                .defineInRange("maxPerOwner", 256, 0, 1_000_000);
        ZONES_TOTAL = builder.comment("Most zones made in the game, all owners together, 0 for no limit. Zones of data packs are",
                "not counted.").defineInRange("maxTotal", 4096, 0, 1_000_000);
        builder.pop();
        builder.push("volume");
        VOLUME_MAX_BLOCKS = builder.comment("Most blocks of air a sealed volume may have: beyond, it is not sealed. Also the most",
                "cells of a zone of shape eriniumspace:cells.").defineInRange("maxBlocks", 20_000, 1, 1_000_000);
        VOLUME_RECHECK_SECONDS = builder.comment("A pressurized volume is checked again after this many seconds.")
                .defineInRange("recheckSeconds", 5, 1, 86_400);
        VOLUME_MIN_RECHECK_TICKS = builder.comment("A volume where a block was broken or placed is checked again, but no sooner",
                "than this many ticks after its last check.").defineInRange("minRecheckTicks", 10, 1, 72_000);
        VOLUME_BLOCKS_PER_TICK = builder.comment("Blocks of volumes checked in one tick. A volume started is finished; the",
                "others wait for the next ticks.").defineInRange("blocksPerTick", 20_000, 1, 10_000_000);
        VOLUME_LEAK_PER_SECOND = builder.comment("Kilopascals a leaking volume moves towards the pressure around it, every",
                "second. 0 keeps its pressure.").defineInRange("leakPerSecond", 10.0, 0.0, 1e12);
        builder.pop();
        builder.pop();
        builder.push("weather");
        WEATHER_AXION = builder.comment("The wind, rain and wet ground that mods declare (free values eriniumspace:wind_x/y/z,",
                "eriniumspace:rain, eriniumspace:wet) are given to AxionEngine, for its craft. Needs",
                "environment.axion.push.").define("axionEngine", true);
        builder.comment("The activity of stars: 0 is quiet, 1 the strongest storm. It raises the radiation of the star at",
                "the places it lights.").push("solar");
        SOLAR_LAW = builder.comment("The law that gives the activity of a star: eriniumspace:fixed, eriniumspace:seeded_cycle,",
                "or one a mod registers. A law that does not exist: eriniumspace:fixed, the setting is kept.")
                .define("law", "eriniumspace:fixed", value -> value instanceof String);
        SOLAR_ACTIVITY = builder.comment("Activity given by eriniumspace:fixed.").defineInRange("activity", 0.0, 0.0, 1.0);
        SOLAR_PERIOD = builder.comment("Seconds of universe time between two draws of eriniumspace:seeded_cycle.")
                .defineInRange("period", 7200.0, 1.0, 1e12);
        SOLAR_STARS = builder.comment("Stars with their own law or numbers, one line each:",
                "\"namespace:star law=namespace:law period=3600 activity=0.5\"; what a line leaves out is taken above.")
                .defineListAllowEmpty(java.util.List.of("stars"), java.util.List::of, value -> value instanceof String);
        SOLAR_RADIATION_GAIN = builder.comment("At full activity, the radiation a star sends is multiplied by 1 plus this.")
                .defineInRange("radiationGain", 1.0, 0.0, 1000.0);
        SOLAR_TEMPERATURE = builder.comment("Kelvins added at full activity to the temperature of the places the star lights.")
                .defineInRange("temperatureKelvins", 0.0, -1000.0, 1000.0);
        builder.pop();
        builder.pop();

        builder.push("meteors");
        METEOR_MAX_ACTIVE = builder.comment("Meteors in flight at once, the whole server. 0: none can be spawned.")
                .defineInRange("maxActive", 8, 0, 1024);
        METEOR_MAX_PER_AREA = builder.comment("Meteors in flight at once around one place (see areaChunks).")
                .defineInRange("maxPerChunkRadius", 3, 1, 1024);
        METEOR_AREA_CHUNKS = builder.comment("The radius, in chunks, of \"one place\" for maxPerChunkRadius.")
                .defineInRange("areaChunks", 8, 1, 4096);
        METEOR_CRAFT_HIT_RADIUS = builder.comment("A meteor passing this close to the place of a vessel hits it, in blocks.")
                .defineInRange("craftHitRadius", 4.0, 0.0, 256.0);
        METEOR_IMPULSE_EFFICIENCY = builder.comment("The share of the momentum (mass x speed) a hit vessel receives. ",
                "No damage is ever done: that is for a mod listening to MeteorVehicleHitEvent.")
                .defineInRange("impulseEfficiency", 1.0, 0.0, 1000.0);
        METEOR_FLIGHT_SECONDS = builder.comment("A meteor still flying after this is given up.")
                .defineInRange("maxFlightSeconds", 120, 1, 86_400);
        METEOR_MAX_SPEED = builder.comment("The fastest a meteor may be asked or become, in metres per second.")
                .defineInRange("maxSpeed", 2000.0, 1.0, 20_000.0);
        METEOR_DENSITY_PER_KPA = builder.comment("Air density, in kg/m3, for each kilopascal of pressure.")
                .defineInRange("densityPerKpa", 1.225 / 101.325, 0.0, 100.0);
        METEOR_UNSAID_GRAVITY = builder.comment("Gravity, in m/s2, where nothing says one (a world the engine knows nothing of).")
                .defineInRange("unsaidGravity", 9.80665, 0.0, 1000.0);
        METEOR_UNSAID_PRESSURE = builder.comment("Air pressure, in kPa, where nothing says one. 0: no air there.")
                .defineInRange("unsaidPressureKpa", 101.325, 0.0, 100_000.0);
        METEOR_DRAG = builder.comment("Drag coefficient of a meteor.").defineInRange("dragCoefficient", 1.0, 0.0, 100.0);
        METEOR_ABLATION = builder.comment("Kilograms burnt off per joule of drag work. 0: no ablation.")
                .defineInRange("ablationKgPerJoule", 2.0e-5, 0.0, 1.0);
        METEOR_BURNED_BELOW = builder.comment("A meteor lighter than this, in kg, is burnt up.")
                .defineInRange("burnedBelowKg", 1.0, 0.0, 1.0e12);
        METEOR_CRATER_SCALE = builder.comment("Blocks of crater radius per cube root of joule, divided by the cube root",
                "of the hardness of the ground hit.").defineInRange("craterScale", 0.04, 0.0, 100.0);
        METEOR_CRATER_MAX_RADIUS = builder.comment("The widest crater, in blocks of radius. 0: no crater is dug.")
                .defineInRange("maxCraterRadius", 16, 0, 64);
        METEOR_CRATER_BLOCKS_PER_TICK = builder.comment("Blocks of a crater written per tick at most.",
                "0: only the budget of constructions (structures.blocksPerTick).")
                .defineInRange("craterBlocksPerTick", 0, 0, 1_000_000);
        METEOR_CRATER_RETRY_SECONDS = builder.comment("A crater that cannot be placed yet (chunk not loaded, a vessel",
                "or another construction there) is retried this long, then given up.")
                .defineInRange("craterRetrySeconds", 30, 0, 3600);
        METEOR_DESTROY_BLOCK_ENTITIES = builder.comment("Whether a crater may remove blocks that hold data (chests,",
                "machines). Their content is lost. false: they are left in the crater.")
                .define("destroyBlockEntities", false);
        METEOR_ANNOUNCE = builder.comment("Tell the players of a world where each meteor is, so a mod can draw its",
                "trail from far.").define("announce", true);
        METEOR_ANNOUNCE_TICKS = builder.comment("Ticks between two positions sent for an announced meteor.")
                .defineInRange("announceTicks", 20, 1, 1200);
        builder.pop();

        SPEC = builder.build();
    }

    private SpaceConfig() {
    }
}
