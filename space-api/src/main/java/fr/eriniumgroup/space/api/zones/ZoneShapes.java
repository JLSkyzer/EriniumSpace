package fr.eriniumgroup.space.api.zones;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.Set;

/**
 * Les deux formes fournies par le moteur ; un mod en ajoute d'autres en déclarant une {@link ZoneShape.Factory}. Bords
 * compris, en mètres depuis la place de la zone, dans son repère.
 *
 * <p>Paramètres JSON : boîte {@code {"min":[x,y,z],"max":[x,y,z]}}, sphère {@code {"radius":r}}.
 */
public final class ZoneShapes {
    /** La boîte alignée sur les axes du repère de la zone. */
    public static final Id BOX = new Id("eriniumspace", "box");
    /** La sphère centrée sur la place de la zone. */
    public static final Id SPHERE = new Id("eriniumspace", "sphere");

    private ZoneShapes() {
    }

    /**
     * {@return une boîte entre deux coins}
     *
     * @param min le coin des plus petites coordonnées, depuis la place de la zone
     * @param max le coin des plus grandes
     * @throws IllegalArgumentException si un coin n'est pas fini ou si {@code min} dépasse {@code max}
     */
    public static ZoneShape box(Vec3d min, Vec3d max) {
        return new BoxShape(min, max);
    }

    /**
     * {@return une boîte centrée sur la place de la zone}
     *
     * @param sizeX son côté sur l'axe x, en mètres
     * @param sizeY son côté sur l'axe y
     * @param sizeZ son côté sur l'axe z
     * @throws IllegalArgumentException si un côté est négatif ou n'est pas fini
     */
    public static ZoneShape box(double sizeX, double sizeY, double sizeZ) {
        return new BoxShape(new Vec3d(-sizeX / 2, -sizeY / 2, -sizeZ / 2), new Vec3d(sizeX / 2, sizeY / 2, sizeZ / 2));
    }

    /**
     * {@return une sphère}
     *
     * @param radius son rayon en mètres
     * @throws IllegalArgumentException s'il n'est pas strictement positif et fini
     */
    public static ZoneShape sphere(double radius) {
        return new SphereShape(radius);
    }

    /** {@return la fabrique des boîtes} */
    public static ZoneShape.Factory boxes() {
        return new Factory(BOX);
    }

    /** {@return la fabrique des sphères} */
    public static ZoneShape.Factory spheres() {
        return new Factory(SPHERE);
    }

    private record Factory(Id type) implements ZoneShape.Factory {
        @Override
        public ZoneShape read(String params) {
            if (type.equals(SPHERE)) {
                JsonObject object = object(params, Set.of("radius"));
                return new SphereShape(number(object.get("radius"), "radius"));
            }
            JsonObject object = object(params, Set.of("min", "max"));
            return new BoxShape(vector(object.get("min"), "min"), vector(object.get("max"), "max"));
        }

        private static JsonObject object(String params, Set<String> known) {
            JsonElement element;
            try {
                element = JsonParser.parseString(params);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("shape parameters are not JSON: " + params, e);
            }
            if (!element.isJsonObject() || !element.getAsJsonObject().keySet().equals(known)) {
                throw new IllegalArgumentException("shape parameters need exactly the fields " + known + ": " + params);
            }
            return element.getAsJsonObject();
        }

        private static double number(JsonElement element, String name) {
            if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("shape field '" + name + "' must be a number");
            }
            return element.getAsDouble();
        }

        private static Vec3d vector(JsonElement element, String name) {
            if (element == null || !element.isJsonArray() || element.getAsJsonArray().size() != 3) {
                throw new IllegalArgumentException("shape field '" + name + "' must be a list of three numbers");
            }
            JsonArray array = element.getAsJsonArray();
            return new Vec3d(number(array.get(0), name), number(array.get(1), name), number(array.get(2), name));
        }
    }

    private record BoxShape(Vec3d min, Vec3d max) implements ZoneShape {
        private BoxShape {
            Objects.requireNonNull(min, "min");
            Objects.requireNonNull(max, "max");
            if (!min.isFinite() || !max.isFinite() || min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
                throw new IllegalArgumentException("a box needs finite corners, min below max: " + min + " " + max);
            }
        }

        @Override
        public Id type() {
            return BOX;
        }

        @Override
        public String params() {
            JsonObject object = new JsonObject();
            object.add("min", array(min));
            object.add("max", array(max));
            return object.toString();
        }

        private static JsonArray array(Vec3d vector) {
            JsonArray array = new JsonArray();
            array.add(vector.x());
            array.add(vector.y());
            array.add(vector.z());
            return array;
        }

        @Override
        public boolean contains(Vec3d offset) {
            return offset.x() >= min.x() && offset.x() <= max.x() && offset.y() >= min.y() && offset.y() <= max.y()
                    && offset.z() >= min.z() && offset.z() <= max.z();
        }

        @Override
        public double boundingRadius() {
            // Le coin le plus loin de la place : sur chaque axe, le bord le plus éloigné.
            return new Vec3d(Math.max(Math.abs(min.x()), Math.abs(max.x())),
                    Math.max(Math.abs(min.y()), Math.abs(max.y())), Math.max(Math.abs(min.z()), Math.abs(max.z())))
                    .length();
        }
    }

    private record SphereShape(double radius) implements ZoneShape {
        private SphereShape {
            if (!Double.isFinite(radius) || radius <= 0) {
                throw new IllegalArgumentException("a sphere needs a positive radius: " + radius);
            }
        }

        @Override
        public Id type() {
            return SPHERE;
        }

        @Override
        public String params() {
            JsonObject object = new JsonObject();
            object.addProperty("radius", radius);
            return object.toString();
        }

        @Override
        public boolean contains(Vec3d offset) {
            return offset.length() <= radius;
        }

        @Override
        public double boundingRadius() {
            return radius;
        }
    }
}
