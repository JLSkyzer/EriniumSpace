package fr.eriniumgroup.space.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * {@code serverconfig/eriniumspace-server.toml} : réglages d'un monde, envoyés aux clients. Rien n'est lu avant que
 * Forge ne l'ait chargé, à l'approche du démarrage du serveur. Chaque clé est décrite dans
 * {@code docs/CONFIGURATION.md}.
 */
public final class SpaceConfig {
    public static final ForgeConfigSpec SPEC;
    private static final Map<String, Setting<?>> SETTINGS = new LinkedHashMap<>();
    public static final Setting<Boolean> ENABLED;
    public static final Setting<Boolean> KEEP_AWAKE;
    public static final Setting<java.util.List<? extends String>> COMMANDS_DISABLED;

    public static final Setting<String> STORAGE_BACKEND;
    public static final Setting<Integer> FLUSH_SECONDS;
    public static final Setting<Integer> BACKUP_INTERVAL_MINUTES;
    public static final Setting<Integer> BACKUPS_KEPT;

    public static final Setting<Integer> EVENT_HISTORY;
    public static final Setting<Integer> EVENT_CATCH_UP;
    public static final Setting<Integer> EVENT_MAX_ACTIVE;
    public static final Setting<Integer> EVENT_MAX_CHAIN_DEPTH;
    public static final Setting<Integer> EVENT_MAX_PENDING;
    public static final Setting<Integer> EVENT_TICK_SECONDS;
    public static final Setting<Integer> EVENT_RESTART_GRACE;
    public static final Setting<Integer> EVENT_SCENARIO_RETRY;
    public static final Setting<Integer> EVENT_CHECK_TICKS;

    public static final Setting<Integer> DEFAULT_SPEED;
    public static final Setting<Integer> MINIMUM_VOYAGE_SECONDS;
    public static final Setting<Integer> PLAYER_TRANSIT_TICKS;
    public static final Setting<Integer> OPERATOR_LEVEL;
    public static final Setting<Boolean> OPERATOR_BYPASS;
    public static final Setting<String> DEFAULT_OWNER;

    /** 0 : sans limite. */
    public static final Setting<Integer> VESSELS_PER_OWNER;
    public static final Setting<Integer> RESEAT_SECONDS;
    /** 0 : sans limite. */
    public static final Setting<Double> DOCK_REACH;
    public static final Setting<Integer> LINK_WATCH_TICKS;
    /** 0 : sans limite. */
    public static final Setting<Integer> REGIONS_PER_OWNER;
    public static final Setting<Integer> REGION_CELLS_PER_SIDE;

    public static final Setting<Double> MAX_CLOCK_RATE;
    public static final Setting<String> CLOCK_POLICY;

    public static final Setting<Boolean> PROTECTION;
    public static final Setting<EventPriority> PROTECTION_PRIORITY;
    public static final Setting<Boolean> GUARD_DIRECT_CHANGES;

    public static final Setting<Integer> CLOCK_TICKS;
    public static final Setting<Integer> WEATHER_TICKS;
    public static final Setting<Boolean> SLEEP_SKIPS_CLOCKED_NIGHTS;
    public static final Setting<Integer> MAX_CREATED;
    public static final Setting<Integer> MAX_LOADED;
    public static final Setting<Integer> UNLOAD_IDLE_SECONDS;
    public static final Setting<Double> SURFACE_PREPARE_FACTOR;
    public static final Setting<Integer> SURFACE_WATCH_TICKS;
    public static final Setting<Integer> SURFACE_RETRY_SECONDS;
    public static final Setting<Boolean> SURFACE_EVICT_WHEN_FULL;
    public static final Setting<Integer> SURFACE_EVICT_GRACE_SECONDS;
    public static final Setting<Boolean> SURFACE_RECLAIM_UNVISITED;

    /** 0 : sans limite. */
    public static final Setting<Integer> HOLD_MAX_PER_OWNER;
    /** 0 : sans limite. */
    public static final Setting<Integer> HOLD_MAX_TOTAL;
    public static final Setting<Boolean> HOLD_ALLOW_TICKING;
    public static final Setting<Integer> HOLD_LAID_PER_TICK;

    public static final Setting<Integer> METEOR_MAX_ACTIVE;
    public static final Setting<Integer> METEOR_MAX_PER_AREA;
    public static final Setting<Integer> METEOR_AREA_CHUNKS;
    public static final Setting<Double> METEOR_CRAFT_HIT_RADIUS;
    public static final Setting<Boolean> METEOR_CRAFT_DAMAGE;
    public static final Setting<Double> METEOR_IMPULSE_EFFICIENCY;
    public static final Setting<Integer> METEOR_FLIGHT_SECONDS;
    public static final Setting<Double> METEOR_MAX_SPEED;
    public static final Setting<Double> METEOR_DENSITY_PER_KPA;
    public static final Setting<Double> METEOR_UNSAID_GRAVITY;
    public static final Setting<Double> METEOR_UNSAID_PRESSURE;
    public static final Setting<Double> METEOR_DRAG;
    public static final Setting<Double> METEOR_ABLATION;
    public static final Setting<Double> METEOR_BURNED_BELOW;
    public static final Setting<Double> METEOR_CRATER_SCALE;
    public static final Setting<Integer> METEOR_CRATER_MAX_RADIUS;
    public static final Setting<Integer> METEOR_CRATER_BLOCKS_PER_TICK;
    public static final Setting<Integer> METEOR_CRATER_RETRY_SECONDS;
    public static final Setting<Boolean> METEOR_DESTROY_BLOCK_ENTITIES;
    public static final Setting<Boolean> METEOR_ANNOUNCE;
    public static final Setting<Integer> METEOR_ANNOUNCE_TICKS;
    public static final Setting<Boolean> METEOR_STOP_AT_ENTITIES;
    public static final Setting<fr.eriniumgroup.space.api.meteors.MeteorSpec.UnloadedChunks> METEOR_UNLOADED_CHUNKS;
    public static final Setting<Integer> STRUCTURES_MAX_VOLUME;
    public static final Setting<Integer> STRUCTURES_MAX_DATA_BYTES;
    public static final Setting<Integer> STRUCTURES_MAX_ENTITIES;
    public static final Setting<Integer> STRUCTURES_MAX_FILE_BYTES;
    public static final Setting<Integer> STRUCTURES_NANOS_PER_TICK;
    public static final Setting<Integer> STRUCTURES_BLOCKS_PER_TICK;
    public static final Setting<Integer> STRUCTURES_JOBS_PER_OWNER;
    public static final Setting<Integer> STRUCTURES_MAX_QUEUED;
    public static final Setting<Integer> STRUCTURES_CHUNK_WAIT_TICKS;

    /** Vide : au hasard à la création du monde. */
    public static final Setting<String> UNIVERSE_SEED;
    /** Les générateurs nommés, séparés par des virgules ; vide : seuls ceux qui servent d'eux-mêmes. */
    public static final Setting<String> PROCEDURAL_GENERATOR;
    /** Les générateurs écartés. */
    public static final Setting<String> PROCEDURAL_EXCLUDED_GENERATORS;
    public static final Setting<Double> PROCEDURAL_CELL_LIGHT_YEARS;
    /** 0 : le moteur ne réalise rien tout seul. */
    public static final Setting<Integer> PROCEDURAL_AUTO_RADIUS;
    /** 0 : sans limite. */
    public static final Setting<Integer> PROCEDURAL_MAX_CELLS;
    public static final Setting<Integer> PROCEDURAL_CELLS_PER_TICK;

    public static final Setting<String> SPATIAL_INDEX;
    public static final Setting<Integer> SPATIAL_REFRESH_TICKS;
    public static final Setting<Integer> OBJECT_SECTOR_SIZE;
    /** 0 : personne ne réveille de secteur, seules les prises le font. */
    public static final Setting<Double> SECTOR_ACTIVE_RADIUS;
    public static final Setting<Integer> SECTOR_IDLE_SECONDS;
    /** 0 : sans limite. */
    public static final Setting<Integer> SECTOR_NANOS_PER_TICK;
    /** 0 : jamais. */
    public static final Setting<Integer> SECTOR_CLIMB_AFTER_TICKS;
    /** 0 : sans limite. */
    public static final Setting<Integer> SECTOR_FILL_PER_TICK;
    /** 0 : jamais. */
    public static final Setting<Double> SECTOR_RECLAIM_HOURS;
    /** 0 : à chaque tick. */
    public static final Setting<Integer> SECTOR_RECLAIM_CHECK_SECONDS;
    /** 0 : sans limite. */
    public static final Setting<Integer> ERASE_NANOS_PER_TICK;
    /** 0 : sans limite. */
    public static final Setting<Integer> ERASE_CHUNKS_PER_TICK;
    /** 0 : sans limite. */
    public static final Setting<Integer> ERASE_CHUNKS_HELD;
    /** 0 : attendre sans fin. */
    public static final Setting<Integer> ERASE_WAIT_SECONDS;
    /** 0 : jamais avant que le serveur ou le monde se rouvre. */
    public static final Setting<Integer> ERASE_RETRY_SECONDS;
    /** Le moteur regarde-t-il ce qui se heurte. */
    public static final Setting<Boolean> COLLISIONS_ENABLED;
    /** Ticks entre deux regards d'une chose que personne ne voit. */
    public static final Setting<Integer> COLLISIONS_IDLE_TICKS;
    /** Secondes d'univers pendant lesquelles une chose va en ligne droite. */
    public static final Setting<Double> COLLISIONS_MAX_STEP_SECONDS;
    public static final Setting<Integer> COLLISIONS_MAX_PIECES;
    public static final Setting<Integer> COLLISIONS_MAX_PAIRS;
    /** Réponses de suite qui font repartir une même chose du passé. */
    public static final Setting<Integer> COLLISIONS_MAX_BOUNCES;
    /** De combien un mod peut se tromper sur la vitesse de ce qu'il place, avant qu'un déplacement soit un saut. */
    public static final Setting<Double> COLLISIONS_PATH_TOLERANCE;
    public static final Setting<Double> COLLISIONS_AXION_MIN_SPEED;
    public static final Setting<Double> COLLISIONS_AXION_MIN_IMPULSE;
    public static final Setting<Integer> COLLISIONS_AXION_REARM_TICKS;
    /** La part du rayon à dépasser pour qu'une approche soit finie. */
    public static final Setting<Double> PROXIMITY_EXIT_MARGIN;
    /** Le moteur applique les dégâts que demandent les mods, par lieu. */
    public static final Setting<Boolean> DAMAGE_ENABLED;
    /** Points d'une frappe donnée en énergie, par mégajoule. */
    public static final Setting<Double> DAMAGE_POINTS_PER_MEGAJOULE;
    /** Ce qui multiplie toute frappe après les règles des mods, par lieu. */
    public static final Setting<Double> DAMAGE_MULTIPLIER;
    /** Débris d'une destruction, au plus ; zéro : sans limite. */
    public static final Setting<Integer> DAMAGE_MAX_DEBRIS;
    /** Frappes qu'une frappe peut entraîner à son tour, au plus ; zéro : sans limite. */
    public static final Setting<Integer> DAMAGE_MAX_CHAIN;
    public static final Setting<Integer> DAMAGE_MAX_DEPTH;
    public static final Setting<PartLink> DAMAGE_AXION_LINK;
    public static final Setting<Integer> DAMAGE_AXION_SAMPLE_TICKS;
    public static final Setting<Integer> SYNC_INTERVAL_TICKS;
    public static final Setting<Integer> REQUESTS_PER_SECOND;
    public static final Setting<Integer> DESTINATION_LISTS_PER_SECOND;
    public static final Setting<Integer> MAX_REQUEST_BYTES;
    public static final Setting<Integer> FLIGHT_SYNC_TICKS;
    public static final Setting<Integer> CLOCK_SYNC_TICKS;
    public static final Setting<Double> MAX_EXTRAPOLATION_SECONDS;
    public static final Setting<Integer> MINIATURE_TICKS;
    public static final Setting<Integer> TRANSIT_TIMEOUT_SECONDS;
    public static final Setting<Integer> PASSAGE_TIMEOUT_SECONDS;
    public static final Setting<Integer> PASSAGE_RETRY_TICKS;
    public static final Setting<Boolean> DOCKED_MOVE_TOGETHER;
    public static final Setting<Integer> TRIP_CHECK_TICKS;
    public static final Setting<Integer> VESSEL_WATCH_TICKS;
    /** 0 : on le cherche sans fin. */
    public static final Setting<Integer> BODY_SEARCH_TICKS;

    public static final Setting<Double> RECENTER_RADIUS;
    public static final Setting<Double> RECENTER_HEIGHT;
    public static final Setting<Double> JOIN_DISTANCE;
    public static final Setting<Double> SPLIT_DISTANCE;
    public static final Setting<Double> MAX_STEP;
    public static final Setting<Boolean> HOLD_UNMANNED;
    public static final Setting<Double> NEARBY_RADIUS;
    public static final Setting<Double> PRELOAD_SECONDS;
    public static final Setting<Integer> PRELOAD_BLOCKS;
    public static final Setting<TrajectoryLoading> TRAJECTORY_LOADING;
    public static final Setting<Integer> TRAJECTORY_TICKS;
    public static final Setting<Double> ENTRY_FACTOR;
    public static final Setting<Double> ENTRY_SPEED;
    public static final Setting<Boolean> LEVEL_ON_ENTRY;
    public static final Setting<Integer> TAKEOFF_TICKS;
    public static final Setting<Double> TAKEOFF_HEIGHT;
    public static final Setting<Integer> LANDING_TICKS;
    /** 0 : personne n'est repris. */
    public static final Setting<Integer> RECALL_SECONDS;
    public static final Setting<Integer> ENVIRONMENT_SAMPLE_TICKS;
    public static final Setting<ApplyMode> APPLY_GRAVITY;
    public static final Setting<ApplyMode> APPLY_BREATHING;
    public static final Setting<ApplyMode> APPLY_TEMPERATURE;
    public static final Setting<ApplyMode> APPLY_RADIATION;
    public static final Setting<Boolean> AXION_PUSH;
    public static final Setting<Integer> AXION_MAX_ZONES;
    public static final Setting<Double> AXION_MOVE_THRESHOLD;
    public static final Setting<Integer> AXION_ZONE_CHANGES;
    public static final Setting<String> SOLAR_LAW;
    public static final Setting<Double> SOLAR_ACTIVITY;
    public static final Setting<Double> SOLAR_PERIOD;
    public static final Setting<java.util.List<? extends String>> SOLAR_STARS;
    public static final Setting<Double> SOLAR_RADIATION_GAIN;
    public static final Setting<Double> SOLAR_TEMPERATURE;
    public static final Setting<Boolean> WEATHER_AXION;
    public static final Setting<Boolean> AXION_HIDDEN_ZONES;
    public static final Setting<Double> AXION_DENSITY_PER_KPA;
    public static final Setting<Boolean> AXION_ATMOSPHERE_DRAG;
    public static final Setting<Boolean> AXION_RADIAL_GRAVITY;
    public static final Setting<Integer> AXION_RADIAL_SAMPLE_TICKS;
    public static final Setting<Double> AXION_RADIAL_LEAD_TICKS;
    public static final Setting<Boolean> AXION_LOCAL_GRAVITY;
    public static final Setting<Integer> MAX_SUBJECTS_PER_TICK;
    public static final Setting<Integer> MAX_ENTITIES_PER_TICK;
    public static final Setting<Boolean> GRAVITY_FALL_DAMAGE;
    public static final Setting<Double> GRAVITY_MAX_SPEED;
    public static final Setting<Boolean> RADIATION_RESET_ON_RESPAWN;
    public static final Setting<Boolean> ALTITUDE_STRETCH;
    public static final Setting<Double> ALTITUDE_CLEARANCE_NEAR;
    public static final Setting<Double> ALTITUDE_CLEARANCE_FAR;
    public static final Setting<Double> ALTITUDE_TOLERANCE;
    public static final Setting<Double> MIN_OXYGEN_KPA;
    public static final Setting<java.util.List<? extends String>> BREATH_GASES;
    public static final Setting<Double> COLD_BELOW_KELVIN;
    public static final Setting<Double> HEAT_ABOVE_KELVIN;
    public static final Setting<Double> VACUUM_BELOW_KPA;
    public static final Setting<Double> DOSE_DECAY_PER_HOUR;
    public static final Setting<Double> MAX_DOSE;
    public static final Setting<java.util.List<? extends String>> ENVIRONMENT_DISABLED;
    public static final Setting<Boolean> GRAVITY_FALLOFF;
    public static final Setting<Double> DEEP_SPACE_KELVIN;
    public static final Setting<String> TEMPERATURE_LAW;
    public static final Setting<String> SUNLIGHT_LAW;
    public static final Setting<String> STARLIGHT_LAW;
    public static final Setting<String> LEAK_LAW;
    public static final Setting<String> REFILL_RULE;
    public static final Setting<Double> LUMINOSITY_SCALE;
    public static final Setting<Double> STAR_DOSE;
    public static final Setting<Integer> ZONES_PER_OWNER;
    public static final Setting<Integer> ZONES_TOTAL;
    public static final Setting<Integer> VOLUME_MAX_BLOCKS;
    public static final Setting<Integer> VOLUME_RECHECK_SECONDS;
    public static final Setting<Integer> VOLUME_MIN_RECHECK_TICKS;
    public static final Setting<Integer> VOLUME_BLOCKS_PER_TICK;
    public static final Setting<Boolean> VOLUME_WATCH_MOVES;
    public static final Setting<Double> VOLUME_LEAK_PER_SECOND;

    static {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        ENABLED = global(builder.comment("false: the space features stay idle. Saved data is left untouched.")
                .define("enabled", true));
        KEEP_AWAKE = global(builder.comment("true: the engine runs even when no mod or data pack declares anything for it (a mod that",
                "only uses the API in play can also ask with RegisterSpaceEvent.keepAwake).")
                .define("keepAwake", false));

        builder.push("storage");
        STORAGE_BACKEND = global(builder.comment("Where space data is kept. If the backend named here is not registered or "
                + "cannot be opened, the server does not start.").define("backend", "eriniumspace:files"));
        FLUSH_SECONDS = global(builder.comment("Real seconds between two grouped writes.")
                .defineInRange("flushSeconds", 30, 1, 3600));
        BACKUP_INTERVAL_MINUTES = global(builder.comment("Minutes between automatic backups, 0 to disable them.")
                .defineInRange("backupIntervalMinutes", 30, 0, 10_080));
        BACKUPS_KEPT = global(builder.defineInRange("backupsKept", 6, 1, 1000));
        builder.pop();

        builder.push("events");
        EVENT_HISTORY = global(builder.comment("Ended space events kept.").defineInRange("history", 200, 0, 100_000));
        EVENT_CATCH_UP = global(builder.comment("After a long stop, occurrences recreated per event type, "
                + "the current one included. A data pack may set its own for a type (catch_up).")
                .defineInRange("catchUp", 20, 1, fr.eriniumgroup.space.core.events.EventOverride.MOST_CAUGHT_UP));
        EVENT_MAX_ACTIVE = global(builder.comment("Space events running at once, 0 for no limit.")
                .defineInRange("maxActive", 16, 0, 100_000));
        EVENT_MAX_CHAIN_DEPTH = global(builder.comment("How many events one chain may bring after the first.")
                .defineInRange("maxChainDepth", 8, 0, 1000));
        EVENT_MAX_PENDING = global(builder.comment("Chained events waiting for their time.")
                .defineInRange("maxPending", 256, 1, 100_000));
        EVENT_TICK_SECONDS = global(builder.comment("Real seconds between two checks of the running events: their while",
                "conditions and their onTick.").defineInRange("tickSeconds", 1, 1, 3600));
        EVENT_RESTART_GRACE = global(builder.comment("Real seconds after a start during which the while conditions of the",
                "events that began before it are not judged, so that players have time to come back.")
                .defineInRange("restartGraceSeconds", 30, 0, 3600));
        EVENT_SCENARIO_RETRY = global(builder.comment("Real seconds a scenario waits before trying again a step that was refused: a",
                "condition of its event type false, events.maxActive reached, or its start cancelled by a mod.",
                "0: tried again at every check.").defineInRange("scenarioRetrySeconds", 30, 0, 86_400));
        EVENT_CHECK_TICKS = global(builder.comment("Ticks between two checks of the space events: starting what is due, ending what is",
                "over, following chains and advancing scenarios.").defineInRange("checkTicks", 20, 1, 72_000));
        builder.pop();

        builder.push("travel");
        DEFAULT_SPEED = global(builder.comment("Metres per universe second of a voyage.")
                .defineInRange("defaultSpeed", 8000, 1, 1_000_000_000));
        MINIMUM_VOYAGE_SECONDS = global(builder.comment("Duration of the shortest voyage, in universe seconds.")
                .defineInRange("minimumSeconds", 30, 0, 86_400));
        builder.pop();

        builder.push("transit");
        PLAYER_TRANSIT_TICKS = global(builder.comment("Server ticks a change of world with a player waits at least, the time the",
                "client veil takes to cover the screen. A mod can ask for more or less for one passage.")
                .defineInRange("playerMinimumTicks", 44, 0, 72_000));
        TRANSIT_TIMEOUT_SECONDS = global(builder.comment("Real seconds a change of world waits for the chunks it arrives in before",
                "it is cancelled. Raise it for a world generation that is slow.")
                .defineInRange("timeoutSeconds", 30, 1, Integer.MAX_VALUE));
        builder.pop();

        builder.push("vessels");
        RESEAT_SECONDS = global(builder.comment("Seconds a player who was seated has to be seated again after rejoining,",
                "before leaving the crew. 0 keeps them aboard for ever.").defineInRange("reseatSeconds", 15, 0, 3600));
        DOCK_REACH = global(builder.comment("Blocks between two vessels beyond which a dock is refused as unreachable, so that",
                "two craft in different cells of the flight zone never couple. 0 for no limit.")
                .defineInRange("dockReach", 64.0, 0.0, 30_000_000.0));
        LINK_WATCH_TICKS = global(builder.comment("Ticks between two readings of the docked vessels, which tell the mods about",
                "a dock found again after a reload (VesselLinkEvent.Restored).")
                .defineInRange("linkWatchTicks", 10, 1, 1200));
        PASSAGE_TIMEOUT_SECONDS = global(builder.comment("Real seconds a craft with nobody aboard waits for the chunks it changes",
                "world to before the passage is given up.").defineInRange("passageTimeoutSeconds", 30, 1, Integer.MAX_VALUE));
        PASSAGE_RETRY_TICKS = global(builder.comment("Ticks before a passage that failed is tried again.")
                .defineInRange("passageRetryTicks", 100, 1, Integer.MAX_VALUE));
        DOCKED_MOVE_TOGETHER = global(builder.comment("Whether the craft docked to a vessel go with it when it lands, moves or",
                "changes world, still docked. false: their docking is undone and they stay where they are.",
                "A listener of VesselTowEvent decides otherwise for each.").define("dockedMoveTogether", true));
        TRIP_CHECK_TICKS = global(builder.comment("Ticks between two looks for voyages that are over.")
                .defineInRange("tripCheckTicks", 5, 1, 1200));
        VESSEL_WATCH_TICKS = global(builder.comment("Ticks between two looks at the craft, their take-offs and landings, the ways in",
                "and out of atmospheres, the passages, the objects and the regions.")
                .defineInRange("watchTicks", 10, 1, 1200));
        BODY_SEARCH_TICKS = global(builder.comment("Ticks a lasting body is looked for, where it was last seen and with that place",
                "loaded, before it is said missing; or before a repaired vessel gets a new one, also when the world of the old one",
                "or the mod that made it is no longer there. 0: looked for without end, nothing is said nor replaced.")
                .defineInRange("bodySearchTicks", 100, 0, Integer.MAX_VALUE));
        builder.pop();

        builder.push("permissions");
        OPERATOR_LEVEL = global(builder.comment("Minecraft permission level that counts as operator for everything space: "
                + "acting on what others own and using the administration commands.")
                .defineInRange("operator_level", 2, 0, 4));
        OPERATOR_BYPASS = global(builder.comment("Operators act on regions and vessels without the owner's rights: break, use,",
                "place structures, command, board, leave a region that keeps players in. false: they need the",
                "rights like anyone. A region or vessel type can also refuse them on its own (operatorsBypass).")
                .define("operator_bypass", true));
        DEFAULT_OWNER = global(builder.comment("Ownership provider of what a player creates, for example "
                + "eriniumspace:player or eriniumspace:team. A player the provider gives nothing keeps it.")
                .define("default_owner", "eriniumspace:player"));
        COMMANDS_DISABLED = global(builder.comment("Subcommands of /space that nobody may run (for example \"time\", \"meteor\"), or \"*\"",
                "for the whole command: a server or a mod that has its own.")
                .defineListAllowEmpty(java.util.List.of("disabled_commands"), java.util.List::of,
                        value -> value instanceof String));
        builder.pop();

        builder.push("limits");
        VESSELS_PER_OWNER = global(builder.comment("Vehicles one owner may have, 0 for no limit.")
                .defineInRange("vesselsPerOwner", 0, 0, 1_000_000));
        REGIONS_PER_OWNER = global(builder.comment("Regions one owner may have, 0 for no limit.")
                .defineInRange("regionsPerOwner", 0, 0, 1_000_000));
        REGION_CELLS_PER_SIDE = global(builder.comment("Most parcels one region may take along x, and along z (inSpace).")
                .defineInRange("regionCellsPerSide", 64, 1, 4096));
        builder.pop();

        builder.push("spatial");
        SPATIAL_INDEX = global(builder.comment("How space is sorted for searches: eriniumspace:frames, eriniumspace:linear "
                + "(looks at everything: right for a few things, or to check another), or one a mod declares. "
                + "Read when the server starts.").define("index", "eriniumspace:frames"));
        SPATIAL_REFRESH_TICKS = global(builder.comment("Ticks for which the place of a moving thing stays sorted. More: "
                + "less work each tick, but searches look at more things. 0: every moving thing is sorted again at the "
                + "first search of each tick. It never changes what a search finds.")
                .defineInRange("refreshTicks", 20, 0, Integer.MAX_VALUE));
        builder.pop();

        builder.push("objects");
        OBJECT_SECTOR_SIZE = global(builder.comment("Edge in metres of the sectors, the cubes space is cut into around every "
                + "body and system. A world keeps the size it had when its first sector was filled. Searches do not use it.")
                .defineInRange("sectorSize", 1024, 16, 1 << 24));
        builder.pop();

        builder.push("sectors");
        SECTOR_ACTIVE_RADIUS = global(builder.comment("How far around each player, and each craft with a player aboard, the "
                + "sectors of space are active, in metres. 0: they wake nothing up, only the holds of mods do.")
                .defineInRange("activeRadius", 8192.0, 0, Double.MAX_VALUE));
        SECTOR_IDLE_SECONDS = global(builder.comment("Seconds a sector stays active after everyone has left. 0: none.")
                .defineInRange("idleSeconds", 30, 0, Integer.MAX_VALUE));
        SECTOR_NANOS_PER_TICK = global(builder.comment("Nanoseconds of each server tick for the work of space that no world "
                + "holds: for now, filling sectors, taking them back, and looking for what meets what. What does not "
                + "fit waits for the next tick; at least one work is done per tick. 0: no limit of time; a tick still ends, after "
                + "about 65,536 sectors asked about and as many things looked at to take sectors back. Not measured: a "
                + "starting value (2 ms).")
                .defineInRange("nanosPerTick", 2_000_000, 0, Integer.MAX_VALUE));
        SECTOR_CLIMB_AFTER_TICKS = global(builder.comment("Ticks after which a waiting work goes up one rank (players, "
                + "interactions, events, physics, background), so that nothing waits for ever. Behind an endless "
                + "work for players, the meetings of things (physics) thus wait up to three times this: none is lost, and "
                + "each is told with the moment it really took place. 0: it never does.")
                .defineInRange("climbAfterTicks", 20, 0, Integer.MAX_VALUE));
        SECTOR_FILL_PER_TICK = global(builder.comment("Sectors filled per tick, at most. 0: no limit but nanosPerTick.")
                .defineInRange("fillPerTick", 2, 0, Integer.MAX_VALUE));
        SECTOR_RECLAIM_HOURS = global(builder.comment("Hours of the universe without activity after which what a mod put in a "
                + "sector is taken back, if nobody touched any of it, if nothing holds on to it and if the mod agrees. It is "
                + "made again the next time someone comes. 0: never.")
                .defineInRange("reclaimUntouchedHours", 0.0, 0, Double.MAX_VALUE));
        SECTOR_RECLAIM_CHECK_SECONDS = global(builder.comment("Seconds between two searches of the sectors to take back, when "
                + "reclaimUntouchedHours is on. One that a mod or anything else keeps is looked at again at the next search. "
                + "0: at every tick.")
                .defineInRange("reclaimCheckSeconds", 60, 0, Integer.MAX_VALUE));
        builder.pop();

        builder.comment("The parcels of removed regions are emptied before they serve again: one at a time, the smallest "
                + "first.").push("regions");
        ERASE_NANOS_PER_TICK = global(builder.comment("Nanoseconds of each server tick to empty parcels. At least one chunk is "
                + "looked at per tick. 0: no limit of time, a whole parcel is looked at in one tick: a region of several cells "
                + "covers what lies between them too, from tens of thousands of chunks (2 x 2 cells) to millions (10 x 10). "
                + "Such a tick lasts seconds or minutes, and a dedicated server stops itself after max-tick-time (60 s), then "
                + "starts the same parcel again. Only for a server whose regions have one cell.")
                .defineInRange("eraseNanosPerTick", 2_000_000, 0, Integer.MAX_VALUE));
        ERASE_CHUNKS_PER_TICK = global(builder.comment("Chunks emptied per tick, at most. 0: no limit but the time.")
                .defineInRange("eraseChunksPerTick", 2, 0, Integer.MAX_VALUE));
        ERASE_CHUNKS_HELD = global(builder.comment("Chunks held loaded at once while Minecraft reads their entities, at most. 0: "
                + "no limit, every chunk of the parcel that was ever made may be loaded at once.")
                .defineInRange("eraseChunksHeld", 32, 0, Integer.MAX_VALUE));
        ERASE_WAIT_SECONDS = global(builder.comment("Seconds (of 20 server ticks) a parcel may wait for chunks that do not come, "
                + "or that fill again each time they are emptied, without anything else moving in it, before it is set aside: a "
                + "damaged file, most often. Only its own turns count, and neither a smaller parcel passing before it nor a "
                + "player passing through it starts the count of a chunk again, unless it came. The others then go "
                + "on. A parcel set aside is given to nobody, /space check names it, and it is tried again (eraseRetrySeconds). "
                + "0: wait for ever, and every other parcel waits too. Not measured: a starting value.")
                .defineInRange("eraseWaitSeconds", 120, 0, Integer.MAX_VALUE));
        ERASE_RETRY_SECONDS = global(builder.comment("Seconds (of 20 server ticks) before a parcel set aside is tried again, from "
                + "its first chunk, when no other one waits; of several, the one tried longest ago goes first. 0: only when the "
                + "server starts or when its world is opened again, which always try it. Not measured: a starting value.")
                .defineInRange("eraseRetrySeconds", 600, 0, Integer.MAX_VALUE));
        builder.pop();

        builder.comment("Meetings of the things of space. Nothing is looked at until a mod says that its things meet or "
                + "watch for others.").push("collisions");
        COLLISIONS_ENABLED = global(builder.comment("Tell the mods when two things meet. false: nothing meets anything; the "
                + "approaches (proximity) are still told.").define("enabled", true));
        COLLISIONS_IDLE_TICKS = global(builder.comment("Ticks between two looks of a thing that nobody can see: each look "
                + "covers all the time since the last, so nothing is missed, only told later. A thing in an active sector and "
                + "a craft with a body look at every tick. 0 or 1: all do.")
                .defineInRange("idleTicks", 20, 0, Integer.MAX_VALUE));
        COLLISIONS_MAX_STEP_SECONDS = global(builder.comment("Seconds of the universe a look takes at once, at most: during "
                + "them a thing goes in a straight line. A longer look is cut in pieces. 0: never cut.")
                .defineInRange("maxStepSeconds", 60.0, 0, Double.MAX_VALUE));
        COLLISIONS_MAX_PIECES = global(builder.comment("Pieces of a look, at most: beyond, they are longer than maxStepSeconds "
                + "and what they find is told as coarse. 0: no limit.")
                .defineInRange("maxPieces", 64, 0, Integer.MAX_VALUE));
        COLLISIONS_MAX_PAIRS = global(builder.comment("Pairs of things judged per tick, at most, besides the time the work of "
                + "space may take (sectors.nanosPerTick). The others wait for the next tick, and lose nothing. 0: no limit.")
                .defineInRange("maxPairsPerTick", 4096, 0, Integer.MAX_VALUE));
        COLLISIONS_MAX_BOUNCES = global(builder.comment("Times in a row one thing goes back to the moment of a meeting before it "
                + "catches up with the present, at most: one that bounces more often than that in a single look goes on from where "
                + "it touched last, but from now. 0: no limit but the precision of the clock (two things that meet again "
                + "at the very moment they parted go on from now), so it always ends; but two things that bounce fast on "
                + "each other then take all the time of sectors.nanosPerTick, and make a very long tick if that is 0 "
                + "too, or if the lifetime of one of them ends.")
                .defineInRange("maxBounces", 20, 0, Integer.MAX_VALUE));
        COLLISIONS_PATH_TOLERANCE = global(builder.comment("A vessel a mod drives itself, or whose body is a mod's own: how far "
                + "it may be from where its speed was taking it, as a part of the way that speed makes seen from the body that "
                + "dominates there, and still have gone there by a way, on which it meets things. Further, it has jumped. The "
                + "mod may say it itself, and this is then not used. 0: all it does not say is a jump.")
                .defineInRange("pathTolerance", 2.0, 0, Double.MAX_VALUE));
        builder.comment("Two craft with a body at the same place of the same world: AxionEngine sees them meet.")
                .push("axion");
        COLLISIONS_AXION_MIN_SPEED = global(builder.comment("Speed of approach, in metres per second, under which their touch "
                + "is not told. 0: all are told.").defineInRange("minSpeed", 0.5, 0, Double.MAX_VALUE));
        COLLISIONS_AXION_MIN_IMPULSE = global(builder.comment("Impulse, in newton seconds, under which their touch is not "
                + "told. 0: all are told.").defineInRange("minImpulse", 0.0, 0, Double.MAX_VALUE));
        COLLISIONS_AXION_REARM_TICKS = global(builder.comment("Ticks two craft must spend without touching before they can meet "
                + "again. 0: each tick of touch is a new meeting.")
                .defineInRange("rearmTicks", 10, 0, Integer.MAX_VALUE));
        builder.pop();
        builder.pop();

        builder.push("proximity");
        PROXIMITY_EXIT_MARGIN = global(builder.comment("Part of the distance asked for that a thing must go beyond it to have "
                + "left, so that it does not come and go at the edge. 0: none.")
                .defineInRange("exitMargin", 0.05, 0, 1000));
        builder.pop();

        builder.comment("Points, hits and destruction of the things of space. Nothing has points until a mod gives it some.")
                .push("damage");
        DAMAGE_ENABLED = placed(builder.comment("Let mods hurt things through the engine. false: every hit is refused, repairs "
                + "still work.").define("enabled", true));
        DAMAGE_POINTS_PER_MEGAJOULE = global(builder.comment("Points taken by a hit given as an energy, for each megajoule. 0: an "
                + "energy takes nothing; a hit given in points is not concerned.")
                .defineInRange("pointsPerMegajoule", 1.0, 0, Double.MAX_VALUE));
        DAMAGE_MULTIPLIER = placed(builder.comment("What the points of every hit are multiplied by, once the rules of the mods "
                + "have spoken. 0: nothing is hurt.").defineInRange("multiplier", 1.0, 0, Double.MAX_VALUE));
        DAMAGE_MAX_DEBRIS = global(builder.comment("Debris one destroyed thing leaves, at most: the first ones the mod names. 0: "
                + "no limit.").defineInRange("maxDebris", 32, 0, Integer.MAX_VALUE));
        DAMAGE_MAX_CHAIN = global(builder.comment("Hits one hit may set off in turn, at most, side by side or one after the "
                + "other: the next ones are refused, and the log says so. It keeps two mods that hit each other back without "
                + "end from stopping the server. 0: no limit.")
                .defineInRange("maxChain", 10_000, 0, Integer.MAX_VALUE));
        // Mesuré le 01/01 : 177 destructions emboîtées tiennent dans la pile du serveur, 193 non. 64 en prennent un tiers, et
        // laissent le reste au code des mods.
        DAMAGE_MAX_DEPTH = global(builder.comment("Hits going on one inside the other, at most, past the first one: when a rule "
                + "or a listener asked before something is done hits in turn. A further one is refused, and the log says so. Each "
                + "uses up the stack of the server thread: some 180 destructions inside one another overflow it. What mods do",
                "once they are told of a break or a destruction is not inside it, and is not counted. 0: no limit.")
                .defineInRange("maxDepth", 64, 0, Integer.MAX_VALUE));
        builder.comment("Components of a vessel that stand for parts of its craft in AxionEngine (or in the body of a mod).")
                .push("axion");
        DAMAGE_AXION_LINK = global(builder.comment("AUTO: while the craft is in a world, the health of a part is that of the "
                + "component that names it. OFF: components are never linked, only the points of the engine count, and a "
                + "meteor does not hurt the craft itself.").defineEnum("link", PartLink.AUTO));
        DAMAGE_AXION_SAMPLE_TICKS = global(builder.comment("Ticks between two readings of the health of the parts. 0: read only "
                + "when something asks for the points of the vessel or changes them, when its craft leaves the world and when "
                + "the world is saved. A craft that loses its last vital part is then not destroyed before that, and a part "
                + "does not follow a component that recharges by itself.").defineInRange("sampleTicks", 10, 0, 72_000));
        builder.pop();
        builder.pop();

        builder.push("clients");
        SYNC_INTERVAL_TICKS = global(builder.comment("Ticks between two updates of what each player sees.")
                .defineInRange("syncIntervalTicks", 20, 1, 1200));
        REQUESTS_PER_SECOND = global(builder.comment("Request packets read per player and second.")
                .defineInRange("requestsPerSecond", 20, 1, 1000));
        DESTINATION_LISTS_PER_SECOND = global(builder.comment("Destination lists computed per player and second.")
                .defineInRange("destinationListsPerSecond", 4, 1, 1000));
        MAX_REQUEST_BYTES = global(builder.comment("Largest request the server rebuilds from a client's parts, in bytes."
                        + " Raise it if your destination keys are huge.")
                .defineInRange("maxRequestBytes", 1 << 20, 32768, Integer.MAX_VALUE));
        FLIGHT_SYNC_TICKS = global(builder.comment("Ticks between two updates of the pose of a flying vessel sent to its crew.")
                .defineInRange("flightSyncTicks", 2, 1, 200));
        CLOCK_SYNC_TICKS = global(builder.comment("Ticks between two sendings of the universe time to the clients.")
                .defineInRange("clockSyncTicks", 20, 1, 72_000));
        MAX_EXTRAPOLATION_SECONDS = global(builder.comment("Real seconds a client keeps the orbits and the poses moving without news from",
                "the server, before they stop instead of drifting. Raise it with clockSyncTicks.")
                .defineInRange("maxExtrapolationSeconds", 3.0, 0.0, 1.0e9));
        MINIATURE_TICKS = global(builder.comment("Ticks between two rebuildings of the miniatures of the mirrored regions.")
                .defineInRange("miniatureTicks", 100, 1, 72_000));
        builder.pop();

        builder.comment("Flight zones (data/<ns>/eriniumspace/flight/*.json). A zone these distances do not fit is",
                "refused, with the reason in the log.").push("flight");
        RECENTER_RADIUS = global(builder.comment("Blocks a group of craft may drift sideways from the origin of its cell",
                "before it is brought back.").defineInRange("recenterRadius", 1500d, 16, 1e7));
        RECENTER_HEIGHT = global(builder.comment("Blocks the lowest craft of a group may be under or over the height of its",
                "cell before the group is brought back to that height, without moving it sideways. Less is",
                "used where the floor of the flight dimension is closer than that under the cells.")
                .defineInRange("recenterHeight", 1500d, 8, 2000));
        JOIN_DISTANCE = global(builder.comment("Metres of space under which two craft fly in the same cell, as far apart in",
                "blocks as in metres. Must be under splitDistance.").defineInRange("joinDistance", 1000d, 1, 1e6));
        SPLIT_DISTANCE = global(builder.comment("Metres over which two craft of a cell leave it for cells of their own.",
                "Must be under the 'near' of the zone.").defineInRange("splitDistance", 1500d, 2, 1e6));
        MAX_STEP = global(builder.comment("Longest path of one tick counted as flight, in blocks, for a craft whose speed",
                "does not say more: a longer jump is a teleport and moves nothing in space. A fast craft is allowed",
                "the path its own speed makes (1.5 times, and 2 blocks), so the speed limit of the physics engine",
                "never turns it into a teleport.").defineInRange("maxStep", 64d, 1, 10_000));
        HOLD_UNMANNED = global(builder.comment("Hold still a craft nobody is aboard or near, in its flight zone.")
                .define("holdUnmanned", true));
        NEARBY_RADIUS = global(builder.comment("Blocks around a craft within which a player keeps it flying.")
                .defineInRange("nearbyRadius", 256d, 0, 1e6));
        PRELOAD_SECONDS = global(builder.comment("Seconds of its way ahead of a flying craft whose chunks are asked for in",
                "advance. A craft that enters chunks not ready yet stops until they are. A tenth of a second more",
                "always comes on top, even with 0: AxionEngine wants these chunks ready before it lets a craft go on.")
                .defineInRange("preloadSeconds", 2d, 0, 3600));
        PRELOAD_BLOCKS = global(builder.comment("Blocks of its way asked for in advance at most, whatever preloadSeconds",
                "says; the tenth of a second is not counted. More costs chunks: memory and time.")
                .defineInRange("preloadBlocks", 512, 0, 1_000_000));
        TRAJECTORY_LOADING = placed(builder.comment("Which flying craft AxionEngine is asked to load the path of. Such a",
                "craft waits for chunks that are not ready without losing its speed, and stays simulated far from",
                "any player, at the cost of the chunks on its way. UNDRIVEN: those no player drives (AxionEngine",
                "already does it for a driven vehicle). ALL: driven ones too. OFF: none. A craft held by",
                "holdUnmanned is never asked for. Needs world.trajectory.allow_api in the settings of AxionEngine.")
                .defineEnum("trajectoryLoading", TrajectoryLoading.UNDRIVEN));
        TRAJECTORY_TICKS = global(builder.comment("Ticks each of these requests lasts; it is renewed at half of it. It is",
                "how long a craft stays loaded at most if the engine stops asking without a word.")
                .defineInRange("trajectoryTicks", 100, 2, 1200));
        ENTRY_FACTOR = global(builder.comment("A flying craft closer to the centre of a body with a surface than this many",
                "times its radius enters its atmosphere.").defineInRange("entryFactor", 1.2d, 1, 100));
        ENTRY_SPEED = global(builder.comment("Fastest downward speed, in metres per second, a craft keeps on arriving on a",
                "surface from space.").defineInRange("entrySpeed", 20d, 0, 10_000));
        LEVEL_ON_ENTRY = global(builder.comment("Put a craft level, keeping its heading, as it arrives on a surface.")
                .define("levelOnEntry", true));
        TAKEOFF_TICKS = global(builder.comment("Ticks without ground contact before a craft can be said to take off.")
                .defineInRange("takeoffTicks", 10, 1, 12_000));
        TAKEOFF_HEIGHT = global(builder.comment("Blocks a craft must gain over its last place on the ground to take off.")
                .defineInRange("takeoffHeight", 2d, 0, 10_000));
        LANDING_TICKS = global(builder.comment("Ticks of ground contact after a flight before a craft has landed.")
                .defineInRange("landingTicks", 10, 1, 12_000));
        RECALL_SECONDS = global(builder.comment("Seconds a player may stay in a flight zone without being seated or carried",
                "by a craft before being put back aboard, or sent to their respawn point. 0 never does it.")
                .defineInRange("recallSeconds", 2, 0, 3600));
        builder.pop();

        builder.push("clock");
        MAX_CLOCK_RATE = global(builder.comment("Highest number of universe seconds per real second.")
                .defineInRange("maxRate", 100_000d, 0d, 1e9));
        CLOCK_POLICY = global(builder.comment("Universe time while the server is stopped: eriniumspace:elapsed, "
                + "eriniumspace:paused, or a policy a mod registers.").define("policy", "eriniumspace:elapsed"));
        builder.pop();

        builder.push("protection");
        PROTECTION = global(builder.comment("Keep closed parcel spaces (dimensions of eriniumspace/spaces/*.json) to "
                + "operators outside regions.")
                .define("enabled", true));
        PROTECTION_PRIORITY = global(builder.comment("Priority of the engine's listeners on Forge's events (breaking, placing, using,",
                "pistons, explosions, ...): HIGHEST, HIGH, NORMAL, LOW or LOWEST. Read when the server starts.",
                "A listener that runs earlier decides first; one that cancels an event stops the listeners after it",
                "(the engine ignores an event another mod has cancelled), and the last one to set an allow or deny",
                "result has the last word. NORMAL: the engine runs after the mods that registered before it.",
                "LOWEST: after everyone, so a region's refusal cannot be lifted by another mod's allow.")
                .defineEnum("priority", EventPriority.NORMAL));
        GUARD_DIRECT_CHANGES = global(builder.comment("In region types that ask for it (guardsModChanges), also judge the blocks a mod changes",
                "directly, without a Forge event. No region type asks: nothing is watched.")
                .define("guardDirectChanges", true));
        builder.pop();

        builder.push("dimensions");
        CLOCK_TICKS = global(builder.comment("Server ticks between two readings of the clock of each world that has one.",
                "Time that runs at another pace than Minecraft's reaches clients every 20 ticks, whatever this is.")
                .defineInRange("clockTicks", 1, 1, 1200));
        WEATHER_TICKS = global(builder.comment("Server ticks between two readings of the weather law of each world that has one.")
                .defineInRange("weatherTicks", 100, 1, 12_000));
        SLEEP_SKIPS_CLOCKED_NIGHTS = global(builder.comment("Let sleeping skip the night in a world whose time follows a clock.",
                "False: the engine keeps setting the time, so the night would come back at once.")
                .define("sleepSkipsClockedNights", false));
        MAX_CREATED = global(builder.comment("Most worlds the engine may have created during play, counting the unloaded ones and",
                "not the removed ones. Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxCreated", 64, 0, 100_000));
        MAX_LOADED = global(builder.comment("Most created worlds loaded at once (datapack worlds are not counted: Minecraft",
                "loads them). Refused beyond: limit_reached. Each loaded world costs memory, and its chunks cost ticks.",
                "Not measured on a real server: a starting value.")
                .defineInRange("maxLoaded", 16, 0, 1000));
        UNLOAD_IDLE_SECONDS = global(builder.comment("Seconds a surface world the engine created may stay loaded with nothing holding it",
                "(no player, chunk hold, AxionEngine craft, construction job, passage, or vehicle landed on it or travelling to",
                "it) before the engine unloads it: saved and closed, its files kept, opened again on demand.",
                "0: never unloaded by the engine (an operator or a mod still can). Worlds of keep_loaded surfaces and",
                "datapack worlds are never unloaded. Not measured on a real server: a starting value.")
                .defineInRange("unloadIdleSeconds", 600, 0, 1_000_000));
        builder.pop();

        builder.push("surfaces");
        SURFACE_PREPARE_FACTOR = global(builder.comment("A flying vehicle closer to the centre of a body than this many times its radius",
                "makes the engine prepare the world of the body's surface if it is not loaded yet (a template or provider",
                "surface; created on demand). It must be at least entryFactor to be ready before the descent starts.",
                "The world then takes a few ticks to appear: raise it for a fast vehicle. Not measured: a starting value.")
                .defineInRange("prepareFactor", 3d, 1, 1000));
        SURFACE_WATCH_TICKS = global(builder.comment("Server ticks between two looks of the engine at the worlds of surfaces: which vehicle",
                "approaches a body, which world is idle, which declared law is still to be laid. 20 is one second.")
                .defineInRange("watchTicks", 20, 1, 12_000));
        SURFACE_RETRY_SECONDS = global(builder.comment("Seconds before the engine asks again for a surface world whose creation failed",
                "(the limit was reached, the template or the provider mod is missing...). Not measured: a starting value.")
                .defineInRange("retrySeconds", 30, 1, 86_400));
        SURFACE_EVICT_WHEN_FULL = global(builder.comment("When a surface world must be created or opened and dimensions.maxLoaded is",
                "reached, unload the surface world the engine made that nothing holds and that has been idle the longest",
                "(never one held by a player, chunk hold, craft, construction job, passage or vehicle, nor a keep_loaded or",
                "datapack world), instead of refusing with limit_reached. False: refuse, as before.")
                .define("evictWhenFull", true));
        SURFACE_EVICT_GRACE_SECONDS = global(builder.comment("Seconds a surface world must have been idle before eviction or reclaim may",
                "take it: a world just prepared for an approaching vehicle is not taken back at once. 0: no grace.")
                .defineInRange("evictGraceSeconds", 30, 0, 1_000_000));
        SURFACE_RECLAIM_UNVISITED = global(builder.comment("When a surface world must be created and dimensions.maxCreated is reached,",
                "REMOVE the world of a surface that nothing ever held (no player, vehicle, chunk hold or construction job,",
                "since its creation was recorded), where nobody placed or broke a block, instead of refusing with",
                "limit_reached. Such a world is made again identically from its template and seed. Its folder is set aside",
                "under eriniumspace/removed/, never deleted. Never a MODIFIED or visited world, nor one a region, vehicle",
                "or chunk hold refers to. DESTRUCTIVE: false by default.")
                .define("reclaimUnvisited", false));
        builder.pop();

        builder.push("chunks");
        HOLD_MAX_PER_OWNER = global(builder.comment("Most chunks one owner may hold loaded without a player (ChunkHoldService), counted",
                "in chunks and not in holds, 0 for no limit. Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxPerOwner", 256, 0, 10_000_000));
        HOLD_MAX_TOTAL = global(builder.comment("Most chunks held loaded without a player, all owners together, 0 for no limit.",
                "Refused beyond: limit_reached. A held chunk that ticks costs its tick. Not measured: a starting value.")
                .defineInRange("maxTotal", 1024, 0, 100_000_000));
        HOLD_ALLOW_TICKING = global(builder.comment("false: a hold that gives its chunks their full chunk ticks (random ticks, spawning) with no player near",
                "is refused (not_allowed); holds that only keep chunks loaded stay possible.").define("allowTicking", true));
        HOLD_LAID_PER_TICK = global(builder.comment("Chunk tickets laid per server tick for the holds asked for. Forge loads a chunk",
                "completely the moment its ticket is laid, so a big hold laid at once would freeze the tick.",
                "Not measured on a real server: a starting value.")
                .defineInRange("laidPerTick", 4, 1, 10_000));
        builder.pop();

        builder.push("structures");
        STRUCTURES_MAX_VOLUME = global(builder.comment("Most places (blocks of the box, air and empty ones included) a capture or an import",
                "may cover. Refused beyond: too_large. The format itself holds 2 147 483 639 (one Java array, two bytes",
                "a place). Not measured: a starting value.")
                .defineInRange("maxVolume", 1_000_000, 1, Integer.MAX_VALUE - 8));
        STRUCTURES_MAX_ENTITIES = global(builder.comment("Most entities a plan may hold, captured or imported. Refused beyond:",
                "too_large. Not measured: a starting value.").defineInRange("maxEntities", 1000, 0, Integer.MAX_VALUE));
        STRUCTURES_MAX_FILE_BYTES = global(builder.comment("Biggest plan file, or structure file to import, in bytes (a structure",
                "file is also read no further than this many bytes once unpacked). Refused beyond: too_large.",
                "Not measured: a starting value (64 MiB).").defineInRange("maxFileBytes", 64 << 20, 1024, Integer.MAX_VALUE));
        STRUCTURES_MAX_DATA_BYTES = global(builder.comment("Most bytes of data one block (a chest, a drive) or one entity may carry into a plan.",
                "Over it, a capture keeps the block without its data and a move refuses. Not measured: a starting value (16 MiB).")
                .defineInRange("maxDataBytes", 16 << 20, 1, Integer.MAX_VALUE));
        STRUCTURES_NANOS_PER_TICK = global(builder.comment("Nanoseconds of each server tick that captures, placements and moves may spend together (shared between the jobs",
                "running), so that a big zone is handled over many ticks. Not measured: a starting value (2 ms).")
                .defineInRange("nanosPerTick", 2_000_000, 100_000, 50_000_000));
        STRUCTURES_BLOCKS_PER_TICK = global(builder.comment("Most places a placement or a move writes in one server tick (each job, whatever",
                "structures.nanosPerTick leaves it). Not measured: a starting value.")
                .defineInRange("blocksPerTick", 4096, 1, 1_000_000));
        STRUCTURES_JOBS_PER_OWNER = global(builder.comment("Most placements and moves one player may have going at once, 0 for no limit.",
                "Refused beyond: limit_reached. Code that asks without a player is not counted. Not measured: a starting value.")
                .defineInRange("jobsPerOwner", 4, 0, 10_000));
        STRUCTURES_MAX_QUEUED = global(builder.comment("Most placements and moves going at once, all owners together, 0 for no limit.",
                "Refused beyond: limit_reached. Not measured: a starting value.")
                .defineInRange("maxQueued", 16, 0, 100_000));
        STRUCTURES_CHUNK_WAIT_TICKS = global(builder.comment("Server ticks a construction job waits for chunks that are not loaded before it fails.")
                .defineInRange("chunkWaitTicks", 1200, 1, 1_000_000));
        builder.pop();

        builder.push("universe");
        UNIVERSE_SEED = global(builder.comment("Seed of the universe, written when the world is created: an integer, or any text (reduced",
                "to a seed). Empty: drawn at random. It is only read for a world that has none yet; a world keeps the seed",
                "it was born with, because the bodies a generator makes depend on it.").define("seed", ""));
        builder.pop();

        builder.push("procedural");
        PROCEDURAL_GENERATOR = global(builder.comment("Identifiers of the system generators that make new cells of the galaxy (declared by",
                "mods), separated by commas: each adds its systems to the cell. A mod's generator may also serve by itself.",
                "Empty: only those; with none, nothing is generated. Naming a generator no mod declares keeps the cells already",
                "made; it generates nothing until the mod is back.").define("generator", ""));
        PROCEDURAL_EXCLUDED_GENERATORS = global(builder.comment("Generators that must not make new cells, separated by commas: the way",
                "to switch off a generator that serves by itself.").define("excludedGenerators", ""));
        PROCEDURAL_CELL_LIGHT_YEARS = global(builder.comment("Side of a cell of the galaxy grid, in light years. The value of the first day is",
                "kept for a world that has cells: changing it later would move every cell.")
                .defineInRange("cellLightYears", 20.0, 0.001, 1e9));
        PROCEDURAL_AUTO_RADIUS = global(builder.comment("Cells around the system of each player and of each destination of a vehicle that the",
                "engine makes by itself, one second after they are seen. 0: only when a mod asks. Not measured: a starting value.")
                .defineInRange("autoRadius", 1, 0, 10));
        PROCEDURAL_MAX_CELLS = global(builder.comment("Most cells the universe may keep, 0 for no limit. Cells beyond are not generated.",
                "Not measured: a starting value.").defineInRange("maxCells", 4096, 0, 1_000_000));
        PROCEDURAL_CELLS_PER_TICK = global(builder.comment("Cells generated per server tick. The universe is rebuilt once per tick that",
                "generated any, whatever this is. Not measured: a starting value.").defineInRange("cellsPerTick", 1, 1, 1000));
        builder.pop();

        builder.push("environment");
        ENVIRONMENT_SAMPLE_TICKS = global(builder.comment("Ticks for which the environment of a block is remembered. Changes of regions,",
                "bodies and these settings are seen at once.").defineInRange("sampleTicks", 10, 1, 1200));
        ENVIRONMENT_DISABLED = global(builder.comment("Layers that are skipped: identifiers of environment providers, and",
                "eriniumspace:body, eriniumspace:solar, eriniumspace:region or eriniumspace:zone for those of the engine.")
                .defineListAllowEmpty(java.util.List.of("disabledProviders"), java.util.List::of,
                        value -> value instanceof String));
        builder.comment("Which effects of the environment are applied to living things and objects. OFF: never. AUTO: only",
                "what someone declared (a zone, a region or a mod's provider says it, or a body carries",
                "eriniumspace:environment). ON: everything the engine knows, the gravity of bodies included.")
                .push("apply");
        APPLY_GRAVITY = placed(builder.defineEnum("gravity", ApplyMode.AUTO));
        APPLY_BREATHING = placed(builder.defineEnum("breathing", ApplyMode.AUTO));
        APPLY_TEMPERATURE = placed(builder.defineEnum("temperature", ApplyMode.AUTO));
        APPLY_RADIATION = placed(builder.defineEnum("radiation", ApplyMode.AUTO));
        builder.pop();
        builder.comment("What AxionEngine is told about the environment, for its craft.").push("axion");
        AXION_PUSH = placed(builder.comment("Gravity and air of the worlds and the environment zones are given to AxionEngine.",
                "false: flight worlds keep no gravity and no air, every other world keeps AxionEngine's settings.")
                .define("push", true));
        AXION_MAX_ZONES = global(builder.comment("Most environment zones given to AxionEngine in one world, the closest to a craft",
                "first. AxionEngine takes 64 per world, the zones of other mods included.")
                .defineInRange("maxZones", 48, 0, 4096));
        AXION_MOVE_THRESHOLD = global(builder.comment("A zone that moved less than this many blocks is not sent again.")
                .defineInRange("moveThreshold", 1.0, 0.0, 1000.0));
        AXION_ZONE_CHANGES = global(builder.comment("Most zones sent in one refresh of a world (every environment.sampleTicks).",
                "The rest waits for the next one. Not measured: a starting value.")
                .defineInRange("maxChangesPerRefresh", 16, 1, 4096));
        AXION_HIDDEN_ZONES = global(builder.comment("Also give AxionEngine the zones hidden from players (data 'visible' not true).",
                "AxionEngine sends the zones it has to clients: their place and gravity can then be read by a modified",
                "client.").define("hiddenZones", false));
        AXION_DENSITY_PER_KPA = placed(builder.comment("Air density (kg/m3) of one kilopascal. Default: 1.225 kg/m3 at 101.325 kPa.")
                .defineInRange("densityPerKpa", 1.225 / 101.325, 0.0, 100.0));
        AXION_ATMOSPHERE_DRAG = placed(builder.comment("A craft in a flight world is braked by the air of the body that dominates it, as",
                "the same air brakes it on a surface. Above the atmosphere nothing changes. Needs push.")
                .define("atmosphereDrag", true));
        AXION_RADIAL_GRAVITY = placed(builder.comment("A craft in a flight world is pulled toward the body that dominates it, as",
                "gravity says (apply.gravity). AxionEngine has no radial gravity: a force is pushed every tick.")
                .define("radialGravity", true));
        AXION_RADIAL_SAMPLE_TICKS = global(builder.comment("Ticks between two readings of the gravity that pulls a craft (which body, how",
                "strong, the rules of mods). Its direction and its falloff with distance are computed every tick.")
                .defineInRange("radialSampleTicks", 5, 1, 200));
        AXION_RADIAL_LEAD_TICKS = global(builder.comment("The pull is aimed from where the craft will be this many ticks later. AxionEngine",
                "moves a craft in small steps while the force of a tick stays as it was given: aimed from where the craft is,",
                "it lags and an orbit slowly climbs. The default, 11/24, cancels the lag with its default steps (3 steps of",
                "4 solver iterations a tick). 0: aimed from where the craft is.")
                .defineInRange("radialLeadTicks", 11d / 24, 0d, 20d));
        AXION_LOCAL_GRAVITY = placed(builder.comment("Every craft gets the gravity the engine says where it is: regions, zones AxionEngine",
                "does not take (attached to a craft or a point of space, hidden, of cells, over its limit), altitude laws.",
                "The engine pushes the difference with what AxionEngine applies there, so it also wins over the zones of",
                "other mods at that place. Computed every radialSampleTicks.")
                .define("localGravity", false));
        builder.pop();
        MAX_SUBJECTS_PER_TICK = global(builder.comment("Most players, vessels and creatures the engine looks at in one tick. More than this many",
                "are looked at less often than every sampleTicks.").defineInRange("maxSubjectsPerTick", 256, 1, 100_000));
        builder.push("gravity");
        GRAVITY_FALLOFF = placed(builder.comment("Gravity falls with the square of the distance to the centre of the body.")
                .define("altitudeFalloff", true));
        MAX_ENTITIES_PER_TICK = global(builder.comment("Most falling items, arrows and blocks whose weight is corrected in one tick, 0 for none.")
                .defineInRange("maxEntitiesPerTick", 512, 0, 100_000));
        GRAVITY_FALL_DAMAGE = placed(builder.comment("Fall damage follows the local gravity: a fall on a light world hurts less.")
                .define("fallDamage", true));
        GRAVITY_MAX_SPEED = placed(builder.comment("Blocks per tick beyond which the correction of weight never pushes the vertical speed",
                "of a falling item, arrow or block. A speed already faster is kept.")
                .defineInRange("maxSpeed", 10.0, 0.0, 1000.0));
        builder.pop();
        builder.push("altitude");
        ALTITUDE_STRETCH = global(builder.comment("Where a body declares an altitude law, a craft on its surface travels the metres of one",
                "block of its height: it is told its own distance scale (AxionEngine), on every axis. Its speed does not",
                "change.").define("stretch", true));
        ALTITUDE_CLEARANCE_NEAR = global(builder.comment("Within this many blocks of the ground or of another craft, a stretched craft moves at",
                "one metre per block.").defineInRange("clearanceNear", 16.0, 0.0, 1e6));
        ALTITUDE_CLEARANCE_FAR = global(builder.comment("From this many blocks away from everything, the full stretch of its height applies;",
                "between the two it fades. At least one block more than clearanceNear.")
                .defineInRange("clearanceFar", 64.0, 1.0, 1e6));
        ALTITUDE_TOLERANCE = global(builder.comment("A craft is told its new scale when it changed by more than this share, 0 for every",
                "change.").defineInRange("tolerance", 0.01, 0.0, 0.5));
        builder.pop();
        builder.push("breath");
        MIN_OXYGEN_KPA = placed(builder.comment("Below this pressure of breathable gas, in kilopascals, creatures do not breathe.")
                .defineInRange("minOxygenKpa", 10.0, 0.0, 1e12));
        BREATH_GASES = placed(builder.comment("Gases creatures breathe, besides those mods declare. With none at all, only the total",
                "pressure counts.").defineListAllowEmpty(java.util.List.of("gases"), java.util.List::of,
                value -> value instanceof String));
        builder.pop();
        builder.push("vacuum");
        VACUUM_BELOW_KPA = placed(builder.comment("Below this pressure, in kilopascals, a player or a vessel is exposed to vacuum.")
                .defineInRange("belowKpa", 6.3, 0.0, 1e12));
        builder.pop();
        DEEP_SPACE_KELVIN = placed(builder.comment("Temperature of a place in space that is in no atmosphere, in kelvins.")
                .defineInRange("deepSpaceKelvin", 2.7, 0, 1e9));
        builder.push("laws");
        TEMPERATURE_LAW = law(builder, "temperature", "eriniumspace:diurnal",
                "The law of day and night: eriniumspace:diurnal or one a mod registers.");
        SUNLIGHT_LAW = law(builder, "sunlight", "eriniumspace:day",
                "The sun a place of a surface gets: eriniumspace:day (the hour of the world) or one a mod registers.");
        STARLIGHT_LAW = law(builder, "starlight", "eriniumspace:nearest",
                "Which stars light a place: eriniumspace:nearest (the closest one) or one a mod registers.");
        LEAK_LAW = law(builder, "leak", "eriniumspace:linear",
                "How a pierced volume loses its air: eriniumspace:linear or one a mod registers.");
        REFILL_RULE = law(builder, "refill", "eriniumspace:instant",
                "How a sealed again volume gets its air back: eriniumspace:instant (at once, free) or one a mod",
                "registers, called once a second (rate, cost, refusal).");
        builder.pop();
        builder.push("thermal");
        LUMINOSITY_SCALE = placed(builder.comment("Power of a body of luminosity 1, as a share of that of the Sun (3.828e26 W). It drives the",
                "temperature of the bodies that declare none. A universe with compressed distances lowers it.")
                .defineInRange("luminosityScale", 1.0, 0, 1e12));
        COLD_BELOW_KELVIN = placed(builder.comment("Below this temperature, in kelvins, a player or a vessel is exposed to cold.")
                .defineInRange("coldBelowKelvin", 273.15, 0, 1e9));
        HEAT_ABOVE_KELVIN = placed(builder.comment("Above this temperature, in kelvins, a player or a vessel is exposed to heat.")
                .defineInRange("heatAboveKelvin", 323.15, 0, 1e9));
        builder.pop();
        builder.push("radiation");
        STAR_DOSE = placed(builder.comment("Dose rate that a star of luminosity 1 gives at one metre, in sieverts per hour; it falls with",
                "the square of the distance. 0: stars send nothing, only the declared background counts.")
                .defineInRange("starDoseAtOneMetre", 0.0, 0, 1e30));
        DOSE_DECAY_PER_HOUR = global(builder.comment("Sieverts every accumulated dose loses per hour the server runs.")
                .defineInRange("decayPerHour", 0.0, 0.0, 1e12));
        MAX_DOSE = placed(builder.comment("A dose grows no further than this many sieverts.").defineInRange("maxDose", 1000.0, 0.0, 1e12));
        RADIATION_RESET_ON_RESPAWN = placed(builder.comment("true: the dose of a player goes back to zero when they come back from death.")
                .define("resetOnRespawn", false));
        builder.pop();
        builder.push("zones");
        ZONES_PER_OWNER = global(builder.comment("Most zones one owner may have among those made in the game, 0 for no limit.")
                .defineInRange("maxPerOwner", 256, 0, 1_000_000));
        ZONES_TOTAL = global(builder.comment("Most zones made in the game, all owners together, 0 for no limit. Zones of data packs are",
                "not counted.").defineInRange("maxTotal", 4096, 0, 1_000_000));
        builder.pop();
        builder.push("volume");
        VOLUME_MAX_BLOCKS = global(builder.comment("Most blocks of air a sealed volume may have: beyond, it is not sealed. Also the most",
                "cells of a zone of shape eriniumspace:cells. A large volume costs memory and time.")
                .defineInRange("maxBlocks", 20_000, 1, Integer.MAX_VALUE));
        VOLUME_RECHECK_SECONDS = global(builder.comment("A pressurized volume is checked again after this many seconds.")
                .defineInRange("recheckSeconds", 5, 1, 86_400));
        VOLUME_MIN_RECHECK_TICKS = global(builder.comment("A volume where a block was broken or placed is checked again, but no sooner",
                "than this many ticks after its last check.").defineInRange("minRecheckTicks", 10, 1, 72_000));
        VOLUME_BLOCKS_PER_TICK = global(builder.comment("Blocks of volumes checked in one tick. A volume started is finished; the",
                "others wait for the next ticks.").defineInRange("blocksPerTick", 20_000, 1, 10_000_000));
        VOLUME_WATCH_MOVES = global(builder.comment("Also check a volume again when a piston moves or an explosion destroys blocks in or",
                "next to it. false: only broken or placed blocks, the periodic check and a mod's recheck.")
                .define("watchPistonsAndExplosions", true));
        VOLUME_LEAK_PER_SECOND = placed(builder.comment("Kilopascals a leaking volume moves towards the pressure around it, every",
                "second. 0 keeps its pressure.").defineInRange("leakPerSecond", 10.0, 0.0, 1e12));
        builder.pop();
        builder.pop();
        builder.push("weather");
        WEATHER_AXION = placed(builder.comment("The wind, rain and wet ground that mods declare (free values eriniumspace:wind_x/y/z,",
                "eriniumspace:rain, eriniumspace:wet) are given to AxionEngine, for its craft. Needs",
                "environment.axion.push.").define("axionEngine", true));
        builder.comment("The activity of stars: 0 is quiet, 1 the strongest storm. It raises the radiation of the star at",
                "the places it lights.").push("solar");
        SOLAR_LAW = placed(builder.comment("The law that gives the activity of a star: eriniumspace:fixed, eriniumspace:seeded_cycle,",
                "or one a mod registers. A law that does not exist: eriniumspace:fixed, the setting is kept.")
                .define("law", "eriniumspace:fixed", value -> value instanceof String));
        SOLAR_ACTIVITY = placed(builder.comment("Activity given by eriniumspace:fixed.").defineInRange("activity", 0.0, 0.0, 1.0));
        SOLAR_PERIOD = placed(builder.comment("Seconds of universe time between two draws of eriniumspace:seeded_cycle.")
                .defineInRange("period", 7200.0, 1.0, 1e12));
        SOLAR_STARS = global(builder.comment("Stars with their own law or numbers, one line each:",
                "\"namespace:star law=namespace:law period=3600 activity=0.5\"; what a line leaves out is taken above.")
                .defineListAllowEmpty(java.util.List.of("stars"), java.util.List::of, value -> value instanceof String));
        SOLAR_RADIATION_GAIN = placed(builder.comment("At full activity, the radiation a star sends is multiplied by 1 plus this.")
                .defineInRange("radiationGain", 1.0, 0.0, 1000.0));
        SOLAR_TEMPERATURE = placed(builder.comment("Kelvins added at full activity to the temperature of the places the star lights.")
                .defineInRange("temperatureKelvins", 0.0, -1000.0, 1000.0));
        builder.pop();
        builder.pop();

        builder.push("meteors");
        METEOR_MAX_ACTIVE = global(builder.comment("Meteors in flight at once, the whole server. 0: none can be spawned.")
                .defineInRange("maxActive", 8, 0, 100_000));
        METEOR_MAX_PER_AREA = placed(builder.comment("Meteors in flight at once around one place (see areaChunks).")
                .defineInRange("maxPerChunkRadius", 3, 1, 100_000));
        METEOR_AREA_CHUNKS = placed(builder.comment("The radius, in chunks, of \"one place\" for maxPerChunkRadius.")
                .defineInRange("areaChunks", 8, 1, 4096));
        METEOR_CRAFT_HIT_RADIUS = placed(builder.comment("A meteor passing this close to the place of a vessel hits it, in blocks.",
                "A vessel whose mod gives it a shape (PhysicalProfile) is hit by that shape instead. 0: no vessel is ever hit.")
                .defineInRange("craftHitRadius", 4.0, 0.0, 256.0));
        METEOR_CRAFT_DAMAGE = placed(builder.comment("Whether a meteor hurts the vessel it hits, and the region whose blocks it "
                + "hits, by its energy: damage.pointsPerMegajoule points for each megajoule. false: a push and an event, as the "
                + "listeners of MeteorVehicleHitEvent want.").define("craftDamage", true));
        METEOR_IMPULSE_EFFICIENCY = placed(builder.comment("The share of the momentum (mass x speed, seen from the craft) a hit",
                "vessel receives as a push. What the hit costs it in points is craftDamage.")
                .defineInRange("impulseEfficiency", 1.0, 0.0, 1000.0));
        METEOR_FLIGHT_SECONDS = placed(builder.comment("A meteor still flying after this is given up.")
                .defineInRange("maxFlightSeconds", 120, 1, 86_400));
        METEOR_MAX_SPEED = placed(builder.comment("The fastest a meteor may be asked or become, in metres per second.")
                .defineInRange("maxSpeed", 2000.0, 1.0, 1.0E9));
        METEOR_DENSITY_PER_KPA = placed(builder.comment("Air density, in kg/m3, for each kilopascal of pressure.")
                .defineInRange("densityPerKpa", 1.225 / 101.325, 0.0, 100.0));
        METEOR_UNSAID_GRAVITY = placed(builder.comment("Gravity, in m/s2, where nothing says one (a world the engine knows nothing of).")
                .defineInRange("unsaidGravity", 9.80665, 0.0, 1000.0));
        METEOR_UNSAID_PRESSURE = placed(builder.comment("Air pressure, in kPa, where nothing says one. 0: no air there.")
                .defineInRange("unsaidPressureKpa", 101.325, 0.0, 100_000.0));
        METEOR_DRAG = placed(builder.comment("Drag coefficient of a meteor.").defineInRange("dragCoefficient", 1.0, 0.0, 100.0));
        METEOR_ABLATION = placed(builder.comment("Kilograms burnt off per joule of drag work. 0: no ablation.")
                .defineInRange("ablationKgPerJoule", 2.0e-5, 0.0, 1.0));
        METEOR_BURNED_BELOW = placed(builder.comment("A meteor lighter than this, in kg, is burnt up.")
                .defineInRange("burnedBelowKg", 1.0, 0.0, 1.0e12));
        METEOR_CRATER_SCALE = placed(builder.comment("Blocks of crater radius per cube root of joule, divided by the cube root",
                "of the hardness of the ground hit.").defineInRange("craterScale", 0.04, 0.0, 100.0));
        METEOR_CRATER_MAX_RADIUS = placed(builder.comment("The widest crater, in blocks of radius. 0: no crater is dug.",
                "Past 700 a crater no longer fits in a construction plan (one Java array). A wide one costs memory and",
                "time, and must also fit structures.maxVolume.")
                .defineInRange("maxCraterRadius", 16, 0, 700));
        METEOR_CRATER_BLOCKS_PER_TICK = placed(builder.comment("Blocks of a crater written per tick at most.",
                "0: only the budget of constructions (structures.blocksPerTick).")
                .defineInRange("craterBlocksPerTick", 0, 0, 1_000_000));
        METEOR_CRATER_RETRY_SECONDS = placed(builder.comment("A crater that cannot be placed yet (chunk not loaded, a vessel",
                "or another construction there) is retried this long, then given up.")
                .defineInRange("craterRetrySeconds", 30, 0, 3600));
        METEOR_DESTROY_BLOCK_ENTITIES = placed(builder.comment("Whether a crater may remove blocks that hold data (chests,",
                "machines). Their content is lost. false: they are left in the crater.")
                .define("destroyBlockEntities", false));
        METEOR_ANNOUNCE = placed(builder.comment("Tell the players of a world where each meteor is, so a mod can draw its",
                "trail from far.").define("announce", true));
        METEOR_ANNOUNCE_TICKS = placed(builder.comment("Ticks between two positions sent for an announced meteor.")
                .defineInRange("announceTicks", 20, 1, 1200));
        METEOR_STOP_AT_ENTITIES = placed(builder.comment("Whether a meteor stops on the first entity it meets (no damage is ",
                "done either way). A listener of MeteorEntityHitEvent may decide otherwise for each.")
                .define("stopAtEntities", false));
        METEOR_UNLOADED_CHUNKS = placed(builder.comment("What a meteor does when its path reaches a chunk that is not loaded:",
                "ABANDON (it is lost), WAIT (it stops there until the chunk is loaded) or LOAD (it loads the chunk while it",
                "needs it). A mod may choose for each meteor (MeteorSpec).")
                .defineEnum("unloadedChunks", fr.eriniumgroup.space.api.meteors.MeteorSpec.UnloadedChunks.ABANDON));
        builder.pop();

        SPEC = builder.build();
    }

    private SpaceConfig() {
    }

    /** {@return toutes les clés, dans l'ordre du fichier} */
    public static List<String> paths() {
        return List.copyOf(SETTINGS.keySet());
    }

    /**
     * {@return le réglage de cette clé}
     *
     * @param path la clé, comme dans le fichier
     * @throws IllegalArgumentException si elle n'existe pas
     */
    public static Setting<?> setting(String path) {
        Setting<?> setting = SETTINGS.get(path);
        if (setting == null) {
            throw new IllegalArgumentException("no setting " + path);
        }
        return setting;
    }

    /** Un réglage qui vaut pour tout le serveur. */
    /** Le choix d'une loi par son identifiant, par monde ou par astre. */
    private static Setting<String> law(ForgeConfigSpec.Builder builder, String key, String fallback, String... comment) {
        return placed(builder.comment(comment).define(key, fallback,
                value -> value instanceof String text && ResourceLocation.tryParse(text) != null));
    }

    private static <T> Setting<T> global(ForgeConfigSpec.ConfigValue<T> value) {
        return register(new Setting<>(value, false));
    }

    /** Un réglage qu'un monde ou un astre peut avoir à lui. */
    private static <T> Setting<T> placed(ForgeConfigSpec.ConfigValue<T> value) {
        return register(new Setting<>(value, true));
    }

    private static <T> Setting<T> register(Setting<T> setting) {
        SETTINGS.put(setting.path(), setting);
        return setting;
    }
}
