package fr.eriniumgroup.space.core.bodies;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import java.util.Set;

/**
 * L'orbite basse d'un astre : celle des destinations « orbite » et de la sortie d'atmosphère. Un astre écrit la sienne
 * dans le composant {@code eriniumspace:low_orbit}, tous champs facultatifs :
 *
 * <pre>{@code
 * "components": {"eriniumspace:low_orbit": {"radii": 1.2, "period": 90, "inclination": 0.9, "phase": 0}}
 * }</pre>
 *
 * @param radii               le demi-grand axe, en rayons de l'astre
 * @param period              la durée d'un tour, en secondes d'univers
 * @param eccentricity        l'excentricité, de 0 (cercle) à moins de 1
 * @param inclination         l'inclinaison, en radians
 * @param ascendingNode       la longitude du nœud ascendant
 * @param argumentOfPeriapsis l'argument du périastre
 * @param phase               l'anomalie moyenne à l'heure zéro de l'univers
 */
public record LowOrbit(double radii, double period, double eccentricity, double inclination, double ascendingNode,
        double argumentOfPeriapsis, double phase) {

    /** Le composant d'un astre qui la porte. */
    public static final Id COMPONENT = new Id("eriniumspace", "low_orbit");

    /** Celle d'un astre qui n'écrit rien. */
    public static final LowOrbit DEFAULT = new LowOrbit(2.5, 600, 0, 0.35, 0, 0, 0.7);

    private static final Set<String> FIELDS = Set.of("radii", "period", "eccentricity", "inclination",
            "ascending_node", "argument_of_periapsis", "phase");

    /**
     * Vérifie les bornes, celles d'{@link OrbitElements}.
     *
     * @param radii               le demi-grand axe en rayons
     * @param period              la durée d'un tour
     * @param eccentricity        l'excentricité
     * @param inclination         l'inclinaison
     * @param ascendingNode       le nœud ascendant
     * @param argumentOfPeriapsis l'argument du périastre
     * @param phase               l'anomalie à l'heure zéro
     * @throws IllegalArgumentException si une valeur en sort
     */
    public LowOrbit {
        new OrbitElements(radii, eccentricity, inclination, ascendingNode, argumentOfPeriapsis, phase, period);
    }

    /**
     * {@return l'orbite autour d'un astre de ce rayon}
     *
     * @param radius le rayon de l'astre en mètres
     */
    public OrbitElements elements(double radius) {
        return new OrbitElements(radius * radii, eccentricity, inclination, ascendingNode, argumentOfPeriapsis, phase,
                period);
    }

    /**
     * {@return l'orbite basse de cet astre} Un composant qui ne se lit pas laisse celle du moteur : le chargement des
     * data packs le refuse et le dit.
     *
     * @param body l'astre
     */
    public static LowOrbit of(Body body) {
        String written = body.component(COMPONENT).orElse(null);
        if (written == null) {
            return DEFAULT;
        }
        try {
            LowOrbit orbit = parse(written);
            orbit.elements(body.radius());
            return orbit;
        } catch (IllegalArgumentException e) {
            return DEFAULT;
        }
    }

    /**
     * {@return l'orbite écrite dans ce JSON}
     *
     * @param json le composant
     * @throws IllegalArgumentException s'il ne se lit pas, si un champ est inconnu ou une valeur impossible
     */
    public static LowOrbit parse(String json) {
        JsonObject object;
        try {
            object = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("low_orbit must be a JSON object: " + json, e);
        }
        for (String name : object.keySet()) {
            if (!FIELDS.contains(name)) {
                throw new IllegalArgumentException("unknown field '" + name + "' in low_orbit");
            }
        }
        return new LowOrbit(number(object, "radii", DEFAULT.radii), number(object, "period", DEFAULT.period),
                number(object, "eccentricity", DEFAULT.eccentricity),
                number(object, "inclination", DEFAULT.inclination),
                number(object, "ascending_node", DEFAULT.ascendingNode),
                number(object, "argument_of_periapsis", DEFAULT.argumentOfPeriapsis),
                number(object, "phase", DEFAULT.phase));
    }

    /** {@return la forme JSON du composant} */
    public String toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("radii", radii);
        object.addProperty("period", period);
        object.addProperty("eccentricity", eccentricity);
        object.addProperty("inclination", inclination);
        object.addProperty("ascending_node", ascendingNode);
        object.addProperty("argument_of_periapsis", argumentOfPeriapsis);
        object.addProperty("phase", phase);
        return object.toString();
    }

    private static double number(JsonObject object, String name, double fallback) {
        if (!object.has(name)) {
            return fallback;
        }
        if (!object.get(name).isJsonPrimitive() || !object.getAsJsonPrimitive(name).isNumber()) {
            throw new IllegalArgumentException("field '" + name + "' of low_orbit must be a number");
        }
        return object.get(name).getAsDouble();
    }
}
