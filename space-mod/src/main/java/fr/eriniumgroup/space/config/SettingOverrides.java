package fr.eriniumgroup.space.config;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.settings.BodySettings;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ce que les mods posent par-dessus le fichier : déclaré au démarrage, ou posé en cours de partie (oublié à l'arrêt du
 * serveur), pour tout le serveur ou pour un monde ; et ce que les astres portent ({@link BodySettings}). Les valeurs
 * gardées sont déjà au type de leur réglage.
 */
public final class SettingOverrides {

    /** Les valeurs d'une origine : celles du serveur, puis celles de chaque monde. */
    private static final class Layer {
        private final Map<String, Object> server = new ConcurrentHashMap<>();
        private final Map<Id, Map<String, Object>> worlds = new ConcurrentHashMap<>();

        private Map<String, Object> of(Id dimension) {
            return dimension == null ? server : worlds.computeIfAbsent(dimension, id -> new ConcurrentHashMap<>());
        }
    }

    private static final Layer DECLARED = new Layer();
    private static final Layer RUNTIME = new Layer();
    /** Les réglages d'un astre, lus une fois par texte. */
    private static final Map<String, Map<String, Object>> BODIES = new ConcurrentHashMap<>();
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();
    private static volatile Universe scanned;
    private static final Map<String, List<Object>> SCANNED = new ConcurrentHashMap<>();
    private static volatile long revision;

    private SettingOverrides() {
    }

    /** {@return ce qui change à chaque valeur posée ou retirée} */
    public static long revision() {
        return revision;
    }

    /**
     * Pose une valeur.
     *
     * @param declared  vrai pour une déclaration de démarrage
     * @param path      la clé
     * @param dimension le monde, ou {@code null} pour tout le serveur
     * @param value     la valeur
     * @throws IllegalArgumentException si la clé n'existe pas, ne vaut pas par lieu, ou si la valeur ne convient pas
     */
    public static void set(boolean declared, String path, Id dimension, Object value) {
        Setting<?> setting = SpaceConfig.setting(path);
        if (dimension != null && !setting.byPlace()) {
            throw new IllegalArgumentException("the setting " + path + " cannot differ from one world to another");
        }
        Object converted = setting.convert(value);
        Object before = (declared ? DECLARED : RUNTIME).of(dimension).put(setting.path(), converted);
        if (declared && before != null && !before.equals(converted)) {
            EriniumSpace.LOGGER.warn("Setting {} declared twice: {} replaces {}", path, converted, before);
        }
        revision++;
    }

    /**
     * Retire une valeur posée en cours de partie.
     *
     * @param path      la clé
     * @param dimension le monde, ou {@code null} pour tout le serveur
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    public static void reset(String path, Id dimension) {
        if (RUNTIME.of(dimension).remove(SpaceConfig.setting(path).path()) != null) {
            revision++;
        }
    }

    /** Oublie tout ce qui a été posé en cours de partie. */
    public static void forgetChanges() {
        RUNTIME.server.clear();
        RUNTIME.worlds.clear();
        BODIES.clear();
        SCANNED.clear();
        scanned = null;
        REPORTED.clear();
        revision++;
    }

    static Object server(String path) {
        Object said = RUNTIME.server.get(path);
        return said != null ? said : DECLARED.server.get(path);
    }

    /** La valeur propre à ce lieu, ou {@code null} : son monde d'abord, puis son astre. */
    static Object at(String path, SettingPlace place) {
        if (place.dimension() != null) {
            Object said = world(RUNTIME, place.dimension(), path);
            if (said == null) {
                said = world(DECLARED, place.dimension(), path);
            }
            if (said != null) {
                return said;
            }
        }
        return place.body() == null ? null : of(place.body()).get(path);
    }

    /** Toutes les valeurs propres à un monde ou à un astre. */
    static List<Object> everywhere(String path, Universe universe) {
        List<Object> values = new ArrayList<>();
        for (Layer layer : List.of(RUNTIME, DECLARED)) {
            layer.worlds.values().forEach(world -> {
                Object said = world.get(path);
                if (said != null) {
                    values.add(said);
                }
            });
        }
        values.addAll(bodies(path, universe));
        return values;
    }

    /** Les valeurs que les astres portent, relues quand l'univers change : il peut en avoir des milliers. */
    private static List<Object> bodies(String path, Universe universe) {
        if (universe != scanned) {
            SCANNED.clear();
            scanned = universe;
        }
        return SCANNED.computeIfAbsent(path, key -> {
            List<Object> values = new ArrayList<>();
            for (Body body : universe.bodies()) {
                Object said = of(body).get(key);
                if (said != null) {
                    values.add(said);
                }
            }
            return values;
        });
    }

    private static Object world(Layer layer, Id dimension, String path) {
        Map<String, Object> values = layer.worlds.get(Objects.requireNonNull(dimension));
        return values == null ? null : values.get(path);
    }

    /** Les réglages que porte un astre ; ce qui ne convient pas est ignoré et dit une fois. */
    private static Map<String, Object> of(Body body) {
        String json = body.component(BodySettings.COMPONENT).orElse(null);
        if (json == null) {
            return Map.of();
        }
        return BODIES.computeIfAbsent(json, text -> {
            Map<String, Object> values = new ConcurrentHashMap<>();
            BodySettings written;
            try {
                written = BodySettings.parse(text);
            } catch (RuntimeException e) {
                report(body, e.getMessage());
                return values;
            }
            written.values().forEach((path, value) -> {
                try {
                    Setting<?> setting = SpaceConfig.setting(path);
                    if (!setting.byPlace()) {
                        throw new IllegalArgumentException("the setting " + path + " cannot differ from one body to "
                                + "another");
                    }
                    values.put(setting.path(), setting.convert(value));
                } catch (IllegalArgumentException e) {
                    report(body, e.getMessage());
                }
            });
            return values;
        });
    }

    private static void report(Body body, String problem) {
        if (REPORTED.add(body.id() + " " + problem)) {
            EriniumSpace.LOGGER.warn("Settings of {}: {}", body.id(), problem);
        }
    }
}
