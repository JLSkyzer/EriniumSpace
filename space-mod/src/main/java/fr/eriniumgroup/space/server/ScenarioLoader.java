package fr.eriniumgroup.space.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spaceevents.EventCondition;
import fr.eriniumgroup.space.api.spaceevents.EventConditions;
import fr.eriniumgroup.space.api.spaceevents.Scenario;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Les scénarios des data packs ({@code data/<pack>/eriniumspace/scenarios/<nom>.json}) ; leur identifiant vient du nom
 * du fichier. Un fichier invalide est signalé et écarté en entier.
 *
 * <pre>{@code
 * {"format": 1, "steps": [
 *   {"type": "mod:alert"},
 *   {"type": "mod:shower", "delay": 600, "condition": {"all_of": [
 *     {"players_online": 1}, {"not_while_active": "mod:storm"}]}}]}
 * }</pre>
 *
 * <p>Une étape peut aussi dire {@code "keep_place": true} et {@code "keep_data": true}
 * ({@link Scenario.Step}).
 *
 * <p>Une condition est un objet d'une seule clé : {@code solar_activity_at_least} ({@code {"star": ..., "activity": ...}}),
 * le nom d'une condition d'un mod ({@code RegisterSpaceEvent.eventCondition}), {@code players_online} (nombre),
 * {@code body_exists},
 * {@code in_dimension}, {@code not_while_active} (identifiants), {@code after_event}
 * ({@code {"type": ..., "seconds": ...}}), {@code all_of} et {@code any_of} (listes), {@code not} (condition).
 */
public final class ScenarioLoader {
    private ScenarioLoader() {
    }

    /** Ce qu'on a lu et pourquoi le reste a été écarté. */
    public record Read(Map<Id, Scenario> scenarios, List<Notice> problems) {
    }

    public static Read read(Map<Id, String> files) {
        Map<Id, Scenario> scenarios = new LinkedHashMap<>();
        List<Notice> problems = new ArrayList<>();
        files.forEach((file, json) -> {
            try {
                scenarios.put(file, scenario(file, json));
            } catch (RuntimeException e) {
                Notice problem = Notice.of("data.scenario_file", "scenario %1$s: %2$s", file, e.getMessage());
                EriniumSpace.LOGGER.error("Invalid space definition: {}", problem);
                problems.add(problem);
            }
        });
        return new Read(Map.copyOf(scenarios), List.copyOf(problems));
    }

    private static Scenario scenario(Id file, String json) {
        JsonObject root = object(JsonParser.parseString(json), "the file", Set.of("format", "steps"));
        if (whole(root.get("format"), "format") != 1) {
            throw new IllegalArgumentException("field 'format' must be 1");
        }
        if (!root.has("steps") || !root.get("steps").isJsonArray()) {
            throw new IllegalArgumentException("field 'steps' must be a list");
        }
        List<Scenario.Step> steps = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray("steps")) {
            JsonObject step = object(element, "a step",
                    Set.of("type", "delay", "condition", "keep_place", "keep_data"));
            steps.add(new Scenario.Step(id(step.get("type"), "type"),
                    step.has("delay") ? whole(step.get("delay"), "delay") : 0,
                    step.has("condition") ? condition(step.get("condition")) : context -> true,
                    step.has("keep_place") && flag(step.get("keep_place"), "keep_place"),
                    step.has("keep_data") && flag(step.get("keep_data"), "keep_data")));
        }
        return new Scenario(file, steps);
    }

    private static EventCondition condition(JsonElement element) {
        if (!element.isJsonObject() || element.getAsJsonObject().size() != 1) {
            throw new IllegalArgumentException("a condition must be an object with one key");
        }
        Map.Entry<String, JsonElement> entry = element.getAsJsonObject().entrySet().iterator().next();
        JsonElement value = entry.getValue();
        String key = entry.getKey();
        // Un nom avec un espace de noms : la condition d'un mod.
        if (key.indexOf(':') >= 0) {
            return EriniumSpace.registrations().eventConditions.get(Id.parse(key))
                    .orElseThrow(() -> new IllegalArgumentException("unknown condition '" + key + "' (a missing mod?)"))
                    .apply(value);
        }
        return switch (key) {
            case "solar_activity_at_least" -> {
                JsonObject solar = object(value, key, Set.of("star", "activity"));
                yield EventConditions.solarActivityAtLeast(id(solar.get("star"), "solar_activity_at_least.star"),
                        number(solar.get("activity"), "solar_activity_at_least.activity"));
            }
            case "players_online" -> EventConditions.playersOnline((int) whole(value, key));
            case "body_exists" -> EventConditions.bodyExists(id(value, key));
            case "in_dimension" -> EventConditions.inDimension(id(value, key));
            case "not_while_active" -> EventConditions.notWhileActive(id(value, key));
            case "after_event" -> {
                JsonObject after = object(value, key, Set.of("type", "seconds"));
                yield EventConditions.afterEvent(id(after.get("type"), "after_event.type"),
                        whole(after.get("seconds"), "after_event.seconds"));
            }
            case "all_of" -> EventConditions.allOf(conditions(value, key));
            case "any_of" -> EventConditions.anyOf(conditions(value, key));
            case "not" -> EventConditions.not(condition(value));
            default -> throw new IllegalArgumentException("unknown condition '" + key + "'");
        };
    }

    private static EventCondition[] conditions(JsonElement value, String name) {
        if (!value.isJsonArray()) {
            throw new IllegalArgumentException("field '" + name + "' must be a list");
        }
        return value.getAsJsonArray().asList().stream().map(ScenarioLoader::condition).toArray(EventCondition[]::new);
    }

    private static JsonObject object(JsonElement element, String name, Set<String> fields) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException(name + " must be an object");
        }
        JsonObject object = element.getAsJsonObject();
        object.keySet().stream().filter(key -> !fields.contains(key)).findFirst().ifPresent(key -> {
            throw new IllegalArgumentException("unknown field '" + key + "' in " + name);
        });
        return object;
    }

    private static Id id(JsonElement element, String name) {
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("field '" + name + "' must be an identifier");
        }
        return Id.parse(element.getAsString());
    }

    private static boolean flag(JsonElement element, String name) {
        if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isBoolean()) {
            return element.getAsBoolean();
        }
        throw new IllegalArgumentException("field '" + name + "' must be true or false");
    }

    private static double number(JsonElement element, String name) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                && Double.isFinite(element.getAsDouble())) {
            return element.getAsDouble();
        }
        throw new IllegalArgumentException("field '" + name + "' must be a number");
    }

    private static long whole(JsonElement element, String name) {
        if (element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
            double value = element.getAsDouble();
            if (value >= 0 && value == Math.rint(value) && value <= Integer.MAX_VALUE) {
                return (long) value;
            }
        }
        throw new IllegalArgumentException("field '" + name + "' must be a whole number, zero or more");
    }
}
