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
 * ignorée. Quand plusieurs se recouvrent, la priorité la plus haute puis la plus petite a le
 * dernier mot (voir {@code Zone.priority}).
 *
 * <p>Elles forment la couche {@code eriniumspace:zone} de {@link EnvironmentService}.
 *
 * <p><b>Ce que les clients en savent</b> : rien, leur forme dirait où est une base. Une zone dont les données portent
 * {@code visible} à vrai leur est envoyée (pour la dessiner, par exemple) ; un volume ne l'est jamais.
 */
public final class EnvironmentOverride {

    /** Le type de la zone. */
    public static final Id TYPE = new Id("eriniumspace", "environment_override");

    private EnvironmentOverride() {
    }

    /**
     * {@return les données disant les grandeurs que ces conditions disent, et elles seules} Voir
     * {@link Environment#says} : ce qui n'est pas dit est laissé aux couches d'avant. Des conditions lues en un point
     * puis changées par {@link Environment#toBuilder} gardent ainsi ce qui n'était dit par personne ; pour l'imposer
     * quand même, le poser.
     *
     * @param environment les conditions
     */
    public static CompoundTag data(Environment environment) {
        CompoundTag data = new CompoundTag();
        if (environment.says(Contribution.GRAVITY)) {
            data.putDouble("gravity", environment.gravity());
        }
        if (environment.says(Contribution.PRESSURE)) {
            data.putDouble("pressure", environment.pressure());
        }
        if (environment.says(Contribution.TEMPERATURE)) {
            data.putDouble("temperature", environment.temperature());
        }
        if (environment.says(Contribution.RADIATION)) {
            data.putDouble("radiation", environment.radiation());
        }
        if (environment.says(Contribution.COMPOSITION)) {
            CompoundTag composition = new CompoundTag();
            environment.composition().forEach((gas, share) -> composition.putDouble(gas.toString(), share));
            data.put("composition", composition);
        }
        CompoundTag values = new CompoundTag();
        environment.valueKeys().forEach(key -> environment.value(key)
                .ifPresent(value -> values.putDouble(key.toString(), value)));
        if (!values.isEmpty()) {
            data.put("values", values);
        }
        return data;
    }
}
