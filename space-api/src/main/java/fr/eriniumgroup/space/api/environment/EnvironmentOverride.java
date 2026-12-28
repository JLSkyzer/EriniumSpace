package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.core.Id;
import net.minecraft.nbt.CompoundTag;

/**
 * La zone intégrée qui donne ses propres conditions : gravité artificielle, base pressurisée. Un mod ou un data pack la
 * crée comme toute zone (type {@link #TYPE}, n'importe quelle forme) ; les volumes de {@link VolumeService} en sont.
 *
 * <p>Ses données : {@code gravity} (m/s²), {@code pressure} (kPa), {@code temperature} (K), {@code radiation} (Sv/h),
 * des nombres ; {@code composition}, un objet gaz → part de 0 à 1 ; {@code values}, un objet grandeur de mod → nombre.
 * Une grandeur absente n'est pas dite : la zone laisse ce que disent les couches d'avant. Une valeur impossible est
 * ignorée. Quand plusieurs se recouvrent, la plus petite a le dernier mot.
 *
 * <p>Elles forment la couche {@code eriniumspace:zone} de {@link EnvironmentService}.
 */
public final class EnvironmentOverride {

    /** Le type de la zone. */
    public static final Id TYPE = new Id("eriniumspace", "environment_override");

    private EnvironmentOverride() {
    }

    /**
     * {@return les données disant toutes les grandeurs de ces conditions, gravité comprise} Pour ne changer que
     * certaines grandeurs, retirer les autres du résultat.
     *
     * @param environment les conditions
     */
    public static CompoundTag data(Environment environment) {
        CompoundTag data = new CompoundTag();
        data.putDouble("gravity", environment.gravity());
        data.putDouble("pressure", environment.pressure());
        data.putDouble("temperature", environment.temperature());
        data.putDouble("radiation", environment.radiation());
        CompoundTag composition = new CompoundTag();
        environment.composition().forEach((gas, share) -> composition.putDouble(gas.toString(), share));
        data.put("composition", composition);
        CompoundTag values = new CompoundTag();
        environment.valueKeys().forEach(key -> environment.value(key)
                .ifPresent(value -> values.putDouble(key.toString(), value)));
        data.put("values", values);
        return data;
    }
}
