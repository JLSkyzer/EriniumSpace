package fr.eriniumgroup.space.api.bodies;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.core.bodies.LowOrbit;

/** La clé du composant {@code eriniumspace:low_orbit} : l'orbite basse qu'un astre écrit ({@link LowOrbit}). */
public final class LowOrbits {
    /** Lit et écrit un {@link LowOrbit} ; un champ inconnu ou une valeur impossible est une erreur. */
    public static final Codec<LowOrbit> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            JsonElement json = dynamic.convert(JsonOps.INSTANCE).getValue();
            return DataResult.success(LowOrbit.parse(json.toString()));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, JsonParser.parseString(value.toJson())));

    /** La clé. */
    public static final ComponentKey<LowOrbit> KEY = new ComponentKey<>(LowOrbit.COMPONENT, CODEC);

    private LowOrbits() {
    }
}
