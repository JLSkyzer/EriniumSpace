package fr.eriniumgroup.space.core.bodies;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;

/**
 * Le rang d'un astre quand plusieurs sphères d'influence contiennent un point. Un astre écrit le sien dans le composant
 * {@code eriniumspace:dominance} :
 *
 * <pre>{@code
 * "components": {"eriniumspace:dominance": {"priority": 1}}
 * }</pre>
 *
 * <p>Domine l'astre de plus grand rang ; à égalité, celui de plus petite sphère. Un astre qui n'écrit rien a le rang
 * zéro : la règle reste « la plus petite sphère ». Un {@link DominanceRule} décide après, s'il y en a.
 *
 * @param priority le rang ; négatif pour un astre qui cède à tous les autres
 */
public record Dominance(int priority) {

    /** Le composant d'un astre qui le porte. */
    public static final Id COMPONENT = new Id("eriniumspace", "dominance");

    /** Celui d'un astre qui n'écrit rien. */
    public static final Dominance DEFAULT = new Dominance(0);

    /**
     * {@return le rang de cet astre} Un composant qui ne se lit pas laisse le rang zéro : le chargement des data packs le
     * refuse et le dit.
     *
     * @param body l'astre
     */
    public static Dominance of(Body body) {
        String written = body.component(COMPONENT).orElse(null);
        if (written == null) {
            return DEFAULT;
        }
        try {
            return parse(written);
        } catch (IllegalArgumentException e) {
            return DEFAULT;
        }
    }

    /**
     * {@return le rang écrit dans ce JSON}
     *
     * @param json le composant
     * @throws IllegalArgumentException s'il ne se lit pas, si un champ est inconnu ou si le rang n'est pas un entier
     */
    public static Dominance parse(String json) {
        JsonObject object;
        try {
            object = JsonParser.parseString(json).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("dominance must be a JSON object: " + json, e);
        }
        for (String name : object.keySet()) {
            if (!name.equals("priority")) {
                throw new IllegalArgumentException("unknown field '" + name + "' in dominance");
            }
        }
        if (!object.has("priority")) {
            return DEFAULT;
        }
        if (!object.get("priority").isJsonPrimitive() || !object.getAsJsonPrimitive("priority").isNumber()) {
            throw new IllegalArgumentException("field 'priority' of dominance must be a number");
        }
        double value = object.get("priority").getAsDouble();
        if (value != Math.rint(value) || value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("field 'priority' of dominance must be a whole number");
        }
        return new Dominance((int) value);
    }

    /** {@return la forme JSON du composant} */
    public String toJson() {
        JsonObject object = new JsonObject();
        object.addProperty("priority", priority);
        return object.toString();
    }
}
