package fr.eriniumgroup.space.core.bodies;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import java.util.Set;

/**
 * L'axe d'un astre, penché sur le plan de référence de son système. Un astre écrit le sien dans le composant
 * {@code eriniumspace:axial_tilt}, champs facultatifs, angles en radians :
 *
 * <pre>{@code
 * "components": {"eriniumspace:axial_tilt": {"tilt": 0.41, "azimuth": 0}}
 * }</pre>
 *
 * <p>Sans composant l'axe est droit : l'axe {@code y} du système. {@link BodySpin} en tire l'orientation de l'astre à
 * tout instant ; le moteur ne s'en sert pas pour placer les astres ni leurs satellites.
 *
 * @param tilt    l'angle entre l'axe de l'astre et l'axe {@code y}
 * @param azimuth la direction horizontale autour de laquelle l'axe bascule, depuis l'axe {@code x} vers {@code z}
 */
public record AxialTilt(double tilt, double azimuth) {

    /** Le composant d'un astre qui le porte. */
    public static final Id COMPONENT = new Id("eriniumspace", "axial_tilt");

    /** Un axe droit. */
    public static final AxialTilt NONE = new AxialTilt(0, 0);

    private static final Set<String> FIELDS = Set.of("tilt", "azimuth");

    /**
     * Refuse un angle qui n'est pas fini.
     *
     * @param tilt    l'inclinaison de l'axe
     * @param azimuth sa direction
     * @throws IllegalArgumentException si un angle est infini ou indéfini
     */
    public AxialTilt {
        if (!Double.isFinite(tilt) || !Double.isFinite(azimuth)) {
            throw new IllegalArgumentException("axial_tilt angles must be finite");
        }
    }

    /**
     * {@return l'axe de cet astre} Un composant qui ne se lit pas laisse l'axe droit : le chargement des data packs le
     * refuse et le dit.
     *
     * @param body l'astre
     */
    public static AxialTilt of(Body body) {
        String written = body.component(COMPONENT).orElse(null);
        if (written == null) {
            return NONE;
        }
        try {
            return parse(written);
        } catch (IllegalArgumentException e) {
            return NONE;
        }
    }

    /**
     * {@return l'axe écrit dans ce JSON}
     *
     * @param json le composant
     * @throws IllegalArgumentException s'il ne se lit pas, si un champ est inconnu ou n'est pas un nombre fini
     */
    public static AxialTilt parse(String json) {
        JsonObject object;
        try {
            object = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("axial_tilt must be a JSON object: " + json, e);
        }
        for (String name : object.keySet()) {
            if (!FIELDS.contains(name)) {
                throw new IllegalArgumentException("unknown field '" + name + "' in axial_tilt");
            }
        }
        return new AxialTilt(number(object, "tilt"), number(object, "azimuth"));
    }

    /** {@return la forme JSON du composant} */
    public String toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("tilt", tilt);
        object.addProperty("azimuth", azimuth);
        return object.toString();
    }

    private static double number(JsonObject object, String name) {
        if (!object.has(name)) {
            return 0;
        }
        if (!object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isNumber()) {
            throw new IllegalArgumentException("field '" + name + "' of axial_tilt must be a number");
        }
        return object.get(name).getAsDouble();
    }
}
