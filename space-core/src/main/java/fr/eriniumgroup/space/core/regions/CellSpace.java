package fr.eriniumgroup.space.core.regions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;

/**
 * Un espace de parcelles : une grille de carrés d'une dimension, centrés tous les {@code spacing} blocs, de
 * {@code size} blocs de côté. {@code floorY} est la hauteur à laquelle on y pose les pieds. Une dimension
 * {@code closed} est fermée hors de toute région : seuls les opérateurs y bâtissent et s'y servent des blocs.
 */
public record CellSpace(Id dimension, int spacing, int size, int floorY, boolean closed) {
    public CellSpace(Id dimension, int spacing, int size, int floorY) {
        this(dimension, spacing, size, floorY, true);
    }

    public CellSpace {
        Objects.requireNonNull(dimension, "dimension");
        if (size < 16 || size > 1 << 16) {
            throw new IllegalArgumentException("cell_size must be between 16 and 65536: " + size);
        }
        if (spacing < size || spacing > 1 << 20) {
            throw new IllegalArgumentException("cell_spacing must be between cell_size and 1048576: " + spacing);
        }
    }

    /**
     * Lit un fichier {@code eriniumspace/spaces/<nom>.json}.
     *
     * @throws IllegalArgumentException si le fichier ne se lit pas, avec la raison
     */
    public static CellSpace parse(String json) {
        JsonObject object;
        try {
            object = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("not a JSON object", e);
        }
        int format = number(object, "format");
        if (format != 1) {
            throw new IllegalArgumentException("unknown format " + format);
        }
        if (!object.has("dimension") || !object.get("dimension").isJsonPrimitive()) {
            throw new IllegalArgumentException("field 'dimension' is missing");
        }
        Id dimension = Id.parse(object.get("dimension").getAsString());
        // Une parcelle rendue est vidée avant de resservir : jamais dans un monde de Minecraft.
        if (dimension.namespace().equals("minecraft")) {
            throw new IllegalArgumentException("a parcel space cannot be in " + dimension
                    + ": freed cells are emptied, use a dimension made for it");
        }
        boolean closed = true;
        if (object.has("closed")) {
            if (!object.get("closed").isJsonPrimitive() || !object.getAsJsonPrimitive("closed").isBoolean()) {
                throw new IllegalArgumentException("field 'closed' must be true or false");
            }
            closed = object.get("closed").getAsBoolean();
        }
        return new CellSpace(dimension, number(object, "cell_spacing"), number(object, "cell_size"),
                number(object, "floor_y"), closed);
    }

    private static int number(JsonObject object, String name) {
        if (!object.has(name) || !object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isNumber()) {
            throw new IllegalArgumentException("field '" + name + "' must be a number");
        }
        return object.get(name).getAsInt();
    }

    /** La boîte des parcelles prises, sur toute la hauteur donnée ; les intervalles entre elles en font partie. */
    public Box box(int x, int z, int width, int depth, int minY, int maxY) {
        int minX = Math.toIntExact((long) x * spacing - size / 2);
        int minZ = Math.toIntExact((long) z * spacing - size / 2);
        return new Box(minX, minY, minZ, Math.toIntExact(minX + (long) (width - 1) * spacing + size - 1), maxY,
                Math.toIntExact(minZ + (long) (depth - 1) * spacing + size - 1));
    }
}
