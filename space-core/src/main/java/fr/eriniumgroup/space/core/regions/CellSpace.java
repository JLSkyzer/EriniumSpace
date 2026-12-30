package fr.eriniumgroup.space.core.regions;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;

/**
 * Un espace de parcelles : une grille de carrés d'une dimension, centrés tous les {@code spacing} blocs, de
 * {@code size} blocs de côté. Une dimension fermée est fermée hors de toute région : seuls les opérateurs y bâtissent et
 * s'y servent des blocs.
 *
 * @param dimension la dimension, faite pour cela : une parcelle rendue y est vidée
 * @param spacing   l'écart entre les centres de deux parcelles, en blocs
 * @param size      le côté d'une parcelle, en blocs
 * @param floorY    la hauteur à laquelle on y pose les pieds
 * @param closed    si la dimension est fermée hors de toute région
 */
public record CellSpace(Id dimension, int spacing, int size, int floorY, boolean closed) {
    /** La largeur d'un monde de Minecraft, en blocs : ni une parcelle ni un pas ne vont au-delà. */
    private static final int WORLD = 60_000_000;

    /**
     * Un espace fermé hors de ses régions.
     *
     * @param dimension la dimension
     * @param spacing   l'écart entre les centres
     * @param size      le côté d'une parcelle
     * @param floorY    la hauteur des pieds
     */
    public CellSpace(Id dimension, int spacing, int size, int floorY) {
        this(dimension, spacing, size, floorY, true);
    }

    /**
     * Refuse un espace qui ne peut pas servir, qu'il vienne d'un fichier ou du code.
     *
     * @param dimension la dimension
     * @param spacing   l'écart entre les centres
     * @param size      le côté d'une parcelle
     * @param floorY    la hauteur des pieds
     * @param closed    si la dimension est fermée
     * @throws IllegalArgumentException si le côté ou l'écart en sort, ou si la dimension est de Minecraft
     */
    public CellSpace {
        Objects.requireNonNull(dimension, "dimension");
        // Une parcelle rendue est vidée avant de resservir : jamais dans un monde de Minecraft.
        if (dimension.namespace().equals("minecraft")) {
            throw new IllegalArgumentException("a parcel space cannot be in " + dimension
                    + ": freed cells are emptied, use a dimension made for it");
        }
        if (size < 1 || size > WORLD) {
            throw new IllegalArgumentException("cell_size must be between 1 and " + WORLD + ", the width of a world: " + size);
        }
        if (spacing < size || spacing > WORLD) {
            throw new IllegalArgumentException("cell_spacing must be between cell_size and " + WORLD + ": " + spacing);
        }
    }

    /**
     * {@return l'espace d'un fichier {@code eriniumspace/spaces/<nom>.json}}
     *
     * @param json le contenu du fichier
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

    /**
     * {@return la boîte des parcelles prises, sur toute la hauteur donnée ; les intervalles entre elles en font partie}
     *
     * @param x     rang de la première parcelle vers l'est
     * @param z     rang de la première parcelle vers le sud
     * @param width parcelles vers l'est
     * @param depth parcelles vers le sud
     * @param minY  bas de la boîte
     * @param maxY  haut de la boîte
     */
    public Box box(int x, int z, int width, int depth, int minY, int maxY) {
        int minX = Math.toIntExact((long) x * spacing - size / 2);
        int minZ = Math.toIntExact((long) z * spacing - size / 2);
        return new Box(minX, minY, minZ, Math.toIntExact(minX + (long) (width - 1) * spacing + size - 1), maxY,
                Math.toIntExact(minZ + (long) (depth - 1) * spacing + size - 1));
    }
}
