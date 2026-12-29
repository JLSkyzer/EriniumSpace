package fr.eriniumgroup.space.api.bodies;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.Dynamic;
import com.mojang.serialization.JsonOps;
import fr.eriniumgroup.space.core.bodies.AxialTilt;

/** La clé du composant {@code eriniumspace:axial_tilt} : l'axe d'un astre ({@link AxialTilt}). */
public final class AxialTilts {
    /** Lit et écrit un {@link AxialTilt} ; un champ inconnu ou un angle qui n'est pas un nombre fini est une erreur. */
    public static final Codec<AxialTilt> CODEC = Codec.PASSTHROUGH.comapFlatMap(dynamic -> {
        try {
            JsonElement json = dynamic.convert(JsonOps.INSTANCE).getValue();
            return DataResult.success(AxialTilt.parse(json.toString()));
        } catch (IllegalArgumentException e) {
            return DataResult.error(e::getMessage);
        }
    }, value -> new Dynamic<>(JsonOps.INSTANCE, JsonParser.parseString(value.toJson())));

    /** La clé. */
    public static final ComponentKey<AxialTilt> KEY = new ComponentKey<>(AxialTilt.COMPONENT, CODEC);

    private AxialTilts() {
    }
}
