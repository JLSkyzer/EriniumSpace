package fr.eriniumgroup.space.gametest;

import com.electronwill.nightconfig.core.CommentedConfig;
import fr.eriniumgroup.space.config.Setting;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.config.SpaceConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Les réglages que les essais changent, tenus en mémoire : le fichier de réglages n'est jamais écrit.
 *
 * <p>Écrit, il l'était à chaque changement, et Forge le relit alors sur un autre fil : une relecture en retard
 * redonnait l'ancienne valeur au milieu d'un tick, et sa correction d'un fichier lu à moitié écrit modifiait la table
 * que le serveur enregistrait ({@link java.util.ConcurrentModificationException}). Aucun mod n'écrit ce fichier en jeu.
 */
public final class Settings {
    private static final List<Setting<?>> TOUCHED = List.of(SpaceConfig.MAX_REQUEST_BYTES, SpaceConfig.METEOR_MAX_ACTIVE,
            SpaceConfig.METEOR_MAX_PER_AREA, SpaceConfig.METEOR_IMPULSE_EFFICIENCY, SpaceConfig.METEOR_ANNOUNCE,
            SpaceConfig.METEOR_CRATER_BLOCKS_PER_TICK,
            SpaceConfig.METEOR_STOP_AT_ENTITIES,
            SpaceConfig.EVENT_CHECK_TICKS, SpaceConfig.METEOR_UNLOADED_CHUNKS,SpaceConfig.JOIN_DISTANCE,
            SpaceConfig.SPLIT_DISTANCE, SpaceConfig.RECENTER_RADIUS, SpaceConfig.RECENTER_HEIGHT,
            SpaceConfig.HOLD_UNMANNED, SpaceConfig.PRELOAD_SECONDS, SpaceConfig.PRELOAD_BLOCKS,
            SpaceConfig.TRAJECTORY_LOADING, SpaceConfig.TRAJECTORY_TICKS,
            SpaceConfig.DOCK_REACH, SpaceConfig.BODY_SEARCH_TICKS, SpaceConfig.CLOCK_TICKS, SpaceConfig.WEATHER_TICKS,
            SpaceConfig.SLEEP_SKIPS_CLOCKED_NIGHTS, SpaceConfig.MAX_CREATED, SpaceConfig.MAX_LOADED,
            SpaceConfig.UNLOAD_IDLE_SECONDS, SpaceConfig.SURFACE_PREPARE_FACTOR, SpaceConfig.SURFACE_WATCH_TICKS,
            SpaceConfig.SURFACE_RETRY_SECONDS, SpaceConfig.SURFACE_EVICT_WHEN_FULL, SpaceConfig.SURFACE_EVICT_GRACE_SECONDS,
            SpaceConfig.SURFACE_RECLAIM_UNVISITED,
            SpaceConfig.REGIONS_PER_OWNER, SpaceConfig.HOLD_MAX_PER_OWNER, SpaceConfig.HOLD_MAX_TOTAL, SpaceConfig.HOLD_ALLOW_TICKING,
            SpaceConfig.HOLD_LAID_PER_TICK, SpaceConfig.PROTECTION_PRIORITY, SpaceConfig.GUARD_DIRECT_CHANGES, SpaceConfig.STRUCTURES_MAX_VOLUME,
            SpaceConfig.STRUCTURES_MAX_DATA_BYTES,
            SpaceConfig.STRUCTURES_MAX_ENTITIES, SpaceConfig.STRUCTURES_NANOS_PER_TICK,
            SpaceConfig.STRUCTURES_BLOCKS_PER_TICK, SpaceConfig.STRUCTURES_JOBS_PER_OWNER, SpaceConfig.STRUCTURES_MAX_QUEUED,
            SpaceConfig.PROCEDURAL_GENERATOR, SpaceConfig.PROCEDURAL_EXCLUDED_GENERATORS, SpaceConfig.PROCEDURAL_AUTO_RADIUS, SpaceConfig.PROCEDURAL_MAX_CELLS,
            SpaceConfig.PROCEDURAL_CELLS_PER_TICK, SpaceConfig.ENVIRONMENT_SAMPLE_TICKS, SpaceConfig.ENVIRONMENT_DISABLED,
            SpaceConfig.GRAVITY_FALLOFF, SpaceConfig.DEEP_SPACE_KELVIN, SpaceConfig.LUMINOSITY_SCALE,
            SpaceConfig.STAR_DOSE, SpaceConfig.OPERATOR_LEVEL, SpaceConfig.OPERATOR_BYPASS, SpaceConfig.ZONES_PER_OWNER, SpaceConfig.ZONES_TOTAL,
            SpaceConfig.VOLUME_MAX_BLOCKS, SpaceConfig.VOLUME_RECHECK_SECONDS, SpaceConfig.VOLUME_MIN_RECHECK_TICKS,
            SpaceConfig.VOLUME_BLOCKS_PER_TICK, SpaceConfig.VOLUME_LEAK_PER_SECOND, SpaceConfig.VOLUME_WATCH_MOVES, SpaceConfig.REFILL_RULE,
            SpaceConfig.APPLY_GRAVITY,
            SpaceConfig.APPLY_BREATHING, SpaceConfig.APPLY_TEMPERATURE, SpaceConfig.APPLY_RADIATION,
            SpaceConfig.MAX_SUBJECTS_PER_TICK, SpaceConfig.MAX_ENTITIES_PER_TICK, SpaceConfig.GRAVITY_FALL_DAMAGE,
            SpaceConfig.MIN_OXYGEN_KPA, SpaceConfig.BREATH_GASES, SpaceConfig.COLD_BELOW_KELVIN,
            SpaceConfig.HEAT_ABOVE_KELVIN, SpaceConfig.VACUUM_BELOW_KPA, SpaceConfig.DOSE_DECAY_PER_HOUR,
            SpaceConfig.MAX_DOSE, SpaceConfig.ALTITUDE_STRETCH, SpaceConfig.ALTITUDE_CLEARANCE_NEAR,
            SpaceConfig.ALTITUDE_CLEARANCE_FAR, SpaceConfig.ALTITUDE_TOLERANCE,
            SpaceConfig.GRAVITY_MAX_SPEED, SpaceConfig.RADIATION_RESET_ON_RESPAWN, SpaceConfig.AXION_PUSH,
            SpaceConfig.AXION_MAX_ZONES, SpaceConfig.AXION_MOVE_THRESHOLD, SpaceConfig.AXION_ZONE_CHANGES,
            SpaceConfig.AXION_HIDDEN_ZONES, SpaceConfig.AXION_DENSITY_PER_KPA, SpaceConfig.AXION_RADIAL_GRAVITY,
            SpaceConfig.AXION_ATMOSPHERE_DRAG, SpaceConfig.AXION_LOCAL_GRAVITY,
            SpaceConfig.EVENT_CATCH_UP, SpaceConfig.EVENT_MAX_ACTIVE, SpaceConfig.EVENT_MAX_CHAIN_DEPTH,
            SpaceConfig.EVENT_RESTART_GRACE, SpaceConfig.EVENT_SCENARIO_RETRY, SpaceConfig.AXION_RADIAL_SAMPLE_TICKS,
            SpaceConfig.AXION_RADIAL_LEAD_TICKS,
            SpaceConfig.SOLAR_LAW, SpaceConfig.SOLAR_ACTIVITY, SpaceConfig.SOLAR_PERIOD, SpaceConfig.SOLAR_STARS,
            SpaceConfig.SOLAR_RADIATION_GAIN, SpaceConfig.SOLAR_TEMPERATURE, SpaceConfig.WEATHER_AXION,
            SpaceConfig.SPATIAL_INDEX, SpaceConfig.SPATIAL_REFRESH_TICKS,
            SpaceConfig.OBJECT_SECTOR_SIZE, SpaceConfig.SECTOR_ACTIVE_RADIUS, SpaceConfig.SECTOR_IDLE_SECONDS,
            SpaceConfig.SECTOR_NANOS_PER_TICK, SpaceConfig.SECTOR_CLIMB_AFTER_TICKS, SpaceConfig.SECTOR_FILL_PER_TICK,
            SpaceConfig.SECTOR_RECLAIM_HOURS, SpaceConfig.SECTOR_RECLAIM_CHECK_SECONDS, SpaceConfig.ERASE_NANOS_PER_TICK,
            SpaceConfig.ERASE_CHUNKS_PER_TICK, SpaceConfig.ERASE_CHUNKS_HELD, SpaceConfig.ERASE_WAIT_SECONDS,
            SpaceConfig.ERASE_RETRY_SECONDS, SpaceConfig.COLLISIONS_ENABLED,
            SpaceConfig.COLLISIONS_IDLE_TICKS,
            SpaceConfig.COLLISIONS_MAX_STEP_SECONDS, SpaceConfig.COLLISIONS_MAX_PIECES, SpaceConfig.COLLISIONS_MAX_PAIRS,
            SpaceConfig.COLLISIONS_MAX_BOUNCES, SpaceConfig.COLLISIONS_PATH_TOLERANCE, SpaceConfig.COLLISIONS_AXION_MIN_SPEED, SpaceConfig.COLLISIONS_AXION_MIN_IMPULSE,
            SpaceConfig.COLLISIONS_AXION_REARM_TICKS, SpaceConfig.PROXIMITY_EXIT_MARGIN, SpaceConfig.DAMAGE_ENABLED,
            SpaceConfig.DAMAGE_POINTS_PER_MEGAJOULE, SpaceConfig.DAMAGE_MULTIPLIER, SpaceConfig.DAMAGE_MAX_DEBRIS,
            SpaceConfig.DAMAGE_MAX_CHAIN, SpaceConfig.DAMAGE_MAX_DEPTH, SpaceConfig.DAMAGE_AXION_LINK,
            SpaceConfig.DAMAGE_AXION_SAMPLE_TICKS, SpaceConfig.METEOR_CRAFT_DAMAGE, SpaceConfig.METEOR_CRAFT_HIT_RADIUS,
            SpaceConfig.MAX_STEP);
    private static final Map<Setting<?>, Object> WANTED = new LinkedHashMap<>();
    private static boolean detached;

    private Settings() {
    }

    /** Tous les réglages d'essai à leur valeur d'origine : un essai tombé ne laisse rien au suivant. */
    public static void reset() {
        WANTED.clear();
        SettingOverrides.forgetChanges();
        TOUCHED.forEach(Settings::release);
    }

    public static void hold(Setting<Double> value, double wanted) {
        hold(value, Double.valueOf(wanted));
    }

    /** Un réglage entier ou booléen. */
    public static <T> void hold(Setting<T> value, T wanted) {
        detach();
        WANTED.put(value, wanted);
        value.set(wanted);
    }

    public static <T> void release(Setting<T> value) {
        hold(value, value.getDefault());
    }

    /** Tous les réglages voulus sont en place : rien d'autre que les essais ne les a changés. */
    public static boolean settled() {
        return WANTED.entrySet().stream().allMatch(entry -> entry.getValue().equals(entry.getKey().stored()));
    }

    /** Remplace le fichier du serveur, sous les réglages, par une table en mémoire aux valeurs d'origine. */
    private static void detach() {
        if (!detached) {
            detached = true;
            CommentedConfig memory = CommentedConfig.inMemory();
            SpaceConfig.SPEC.correct(memory);
            SpaceConfig.SPEC.setConfig(memory);
        }
    }
}
