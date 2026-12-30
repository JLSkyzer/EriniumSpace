package fr.eriniumgroup.space.server;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.zones.ZoneRecord;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;

/**
 * Les zones des data packs ({@code data/<pack>/eriniumspace/zones/<nom>.json}). Leur identifiant vient du nom du fichier :
 * il est le même à chaque rechargement. Rien d'elles n'est sauvegardé.
 *
 * <pre>{@code
 * {"format": 1, "type": "mod:belt",
 *  "anchor": {"around": {"kind": "eriniumspace:body", "key": "mod:planet"},
 *             "motion": {"type": "eriniumspace:fixed", "params": {"x": 0}}},
 *  "shape": {"type": "eriniumspace:sphere", "params": {"radius": 5000}},
 *  "data": {"Dose": 2.5}, "data_version": 0, "priority": 0}
 * }</pre>
 */
final class ZoneDataPacks {
    private ZoneDataPacks() {
    }

    record Read(Map<UUID, ZoneRecord> zones, List<Notice> problems) {
    }

    static Read read(Map<Id, String> files) {
        Map<UUID, ZoneRecord> zones = new LinkedHashMap<>();
        List<Notice> problems = new ArrayList<>();
        files.forEach((file, json) -> {
            try {
                ZoneRecord zone = zone(file, json);
                zones.put(zone.id(), zone);
            } catch (RuntimeException e) {
                Notice problem = Notice.of("data.zone_file", "zone %1$s: %2$s", file, e.getMessage());
                EriniumSpace.LOGGER.error("Invalid space definition: {}", problem);
                problems.add(problem);
            }
        });
        return new Read(zones, problems);
    }

    private static ZoneRecord zone(Id file, String json) {
        JsonObject root = object(JsonParser.parseString(json), "the file",
                Set.of("format", "type", "anchor", "shape", "data", "data_version", "priority"));
        if (number(root, "format", -1) != 1) {
            throw new IllegalArgumentException("field 'format' must be 1");
        }
        Id type = Id.parse(text(root, "type"));
        JsonObject anchor = object(root.get("anchor"), "anchor", Set.of("around", "motion"));
        JsonObject around = object(anchor.get("around"), "anchor.around", Set.of("kind", "key"));
        Motion motion = Motion.still();
        if (anchor.has("motion")) {
            JsonObject law = object(anchor.get("motion"), "anchor.motion", Set.of("type", "params", "version"));
            motion = EriniumSpace.registrations().motions().current(new Motion(Id.parse(text(law, "type")),
                    law.has("params") ? law.get("params").toString() : "{}", number(law, "version", 0)));
        }
        JsonObject shape = object(root.get("shape"), "shape", Set.of("type", "params", "version"));
        if (!shape.has("params")) {
            throw new IllegalArgumentException("field 'shape.params' is missing");
        }
        return new ZoneRecord(UUID.nameUUIDFromBytes(("eriniumspace:zone/" + file).getBytes(StandardCharsets.UTF_8)),
                type, new Anchor(new Ref(Id.parse(text(around, "kind")), text(around, "key")), motion),
                Id.parse(text(shape, "type")), shape.get("params").toString(), number(shape, "version", 0),
                data(type, root), null, signed(root, "priority"));
    }

    private static Blob data(Id type, JsonObject root) {
        ZoneType kind = EriniumSpace.registrations().zoneTypes.get(type).orElse(null);
        int current = kind == null ? 0 : kind.dataVersion();
        int version = number(root, "data_version", current);
        if (!root.has("data")) {
            return new Blob(version, Convert.bytes(new CompoundTag()));
        }
        Tag converted = JsonOps.INSTANCE.convertTo(NbtOps.INSTANCE, root.get("data"));
        if (!(converted instanceof CompoundTag tag)) {
            throw new IllegalArgumentException("field 'data' must be an object");
        }
        if (kind != null && version < current) {
            return new Blob(current, Convert.bytes(kind.upgrade(tag, version)));
        }
        return new Blob(version, Convert.bytes(tag));
    }

    private static JsonObject object(JsonElement element, String name, Set<String> known) {
        if (element == null || !element.isJsonObject()) {
            throw new IllegalArgumentException("field '" + name + "' must be an object");
        }
        for (String field : element.getAsJsonObject().keySet()) {
            if (!known.contains(field)) {
                throw new IllegalArgumentException("unknown field '" + field + "' in " + name + ", expected " + known);
            }
        }
        return element.getAsJsonObject();
    }

    private static String text(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("field '" + name + "' must be a text");
        }
        return element.getAsString();
    }

    /** Un entier, négatif compris ; 0 s'il manque. */
    private static int signed(JsonObject object, String name) {
        JsonElement element = object.get(name);
        if (element == null) {
            return 0;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                || element.getAsDouble() != element.getAsInt()) {
            throw new IllegalArgumentException("field '" + name + "' must be a whole number");
        }
        return element.getAsInt();
    }

    private static int number(JsonObject object, String name, int whenAbsent) {
        JsonElement element = object.get(name);
        if (element == null) {
            return whenAbsent;
        }
        if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber() || element.getAsInt() < 0) {
            throw new IllegalArgumentException("field '" + name + "' must be a positive whole number");
        }
        return element.getAsInt();
    }
}
