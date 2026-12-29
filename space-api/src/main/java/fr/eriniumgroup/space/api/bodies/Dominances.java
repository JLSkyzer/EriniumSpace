package fr.eriniumgroup.space.api.bodies;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.core.bodies.Dominance;

/** La clé du composant {@code eriniumspace:dominance} : le rang d'un astre ({@link Dominance}). */
public final class Dominances {
    /** Lit et écrit un {@link Dominance} ; un champ inconnu ou un rang qui n'est pas un entier est une erreur. */
    public static final Codec<Dominance> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            JsonElement json = dynamic.convert(JsonOps.INSTANCE).getValue();
            return DataResult.success(Dominance.parse(json.toString()));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, JsonParser.parseString(value.toJson())));

    /** La clé. */
    public static final ComponentKey<Dominance> KEY = new ComponentKey<>(Dominance.COMPONENT, CODEC);

    private Dominances() {
    }
}
