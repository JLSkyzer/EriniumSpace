package fr.eriniumgroup.space.gametest;

import com.electronwill.nightconfig.core.io.WritingException;
import fr.eriniumgroup.space.config.Setting;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.config.SpaceConfig;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.LockSupport;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/**
 * Les réglages que les essais changent. Forge enregistre chaque changement dans le fichier de réglages, puis relit ce
 * fichier quand il change : une relecture qui tombe entre deux changements d'un même tick redonne l'ancienne valeur
 * (observé : joinDistance restée à sa valeur d'essai après la remise en place). Chaque valeur voulue est donc reposée à
 * chaque tick tant qu'elle n'est pas rendue.
 *
 * <p>La relecture a son propre fil, et Forge réécrit le fichier qu'il lit à moitié écrit : une écriture des essais peut
 * tomber pendant la sienne et lever {@link WritingException}. Elle est alors refaite.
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
            SpaceConfig.DOCK_REACH, SpaceConfig.CLOCK_TICKS, SpaceConfig.WEATHER_TICKS,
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
            SpaceConfig.SOLAR_RADIATION_GAIN, SpaceConfig.SOLAR_TEMPERATURE, SpaceConfig.WEATHER_AXION);
    private static final Map<Setting<?>, Object> WANTED = new LinkedHashMap<>();
    private static boolean listening;

    private Settings() {
    }

    /** Tous les réglages d'essai à leur valeur d'origine : un essai tombé ne laisse rien au suivant. */
    public static void reset() {
        WANTED.clear();
        SettingOverrides.forgetChanges();
        TOUCHED.forEach(value -> WANTED.put(value, value.getDefault()));
        enforce();
        listen();
    }

    public static void hold(Setting<Double> value, double wanted) {
        WANTED.put(value, wanted);
        enforce();
        listen();
    }

    /** Un réglage entier ou booléen. */
    public static <T> void hold(Setting<T> value, T wanted) {
        WANTED.put(value, wanted);
        enforce();
        listen();
    }

    public static <T> void release(Setting<T> value) {
        hold(value, value.getDefault());
    }

    /**
     * Tous les réglages voulus sont en place. Un essai qui change un réglage attend ce point (et un tick de plus) avant d'agir :
     * agir dans le tick même du changement, c'est risquer la relecture qui redonne l'ancienne valeur.
     */
    public static boolean settled() {
        return WANTED.entrySet().stream().allMatch(entry -> entry.getValue().equals(entry.getKey().stored()));
    }

    @SuppressWarnings("unchecked")
    private static void enforce() {
        WANTED.forEach((value, wanted) -> {
            if (!wanted.equals(value.stored())) {
                write((Setting<Object>) value, wanted);
            }
        });
    }

    /** Écrit un réglage, en recommençant tant que le fil de relecture tient le fichier (une seconde au plus). */
    private static void write(Setting<Object> value, Object wanted) {
        for (int attempt = 1; ; attempt++) {
            try {
                value.set(wanted);
                return;
            } catch (WritingException e) {
                if (attempt >= 200) {
                    throw e;
                }
                LockSupport.parkNanos(5_000_000);
            }
        }
    }

    private static void listen() {
        if (!listening) {
            listening = true;
            MinecraftForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, TickEvent.ServerTickEvent.class,
                    event -> {
                        if (event.phase == TickEvent.Phase.START) {
                            enforce();
                        }
                    });
        }
    }
}
