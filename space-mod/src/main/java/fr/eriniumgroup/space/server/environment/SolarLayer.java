package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import fr.eriniumgroup.space.core.environment.RadiationModel;
import java.util.function.ToDoubleFunction;

/**
 * Ce que l'activité de son étoile change à un lieu qu'elle éclaire : son rayonnement, sa température si le serveur le
 * règle, et la valeur libre {@code eriniumspace:solar_activity}. Une étoile calme ne change rien. Après les astres, avant
 * les régions, les zones et les fournisseurs, qui ont le dernier mot.
 */
public final class SolarLayer implements EnvironmentLayer {
    /** L'identifiant de cette couche. */
    public static final Id ID = new Id(EriniumSpace.ID, "solar");
    private static final int PRIORITY = -900;

    private final BodyLayer bodies;
    private final ToDoubleFunction<Id> activity;

    /**
     * @param bodies   la couche des astres, qui dit quelle étoile éclaire un lieu et de combien
     * @param activity l'activité d'une étoile, de 0 à 1
     */
    public SolarLayer(BodyLayer bodies, ToDoubleFunction<Id> activity) {
        this.bodies = bodies;
        this.activity = activity;
    }

    @Override
    public int priority() {
        return PRIORITY;
    }

    @Override
    public Id id() {
        return ID;
    }

    @Override
    public void apply(EnvironmentQuery query, EnvironmentField out) {
        double most = 0;
        double storm = 0;
        double kelvins = 0;
        for (BodyLayer.Light light : bodies.light(query)) {
            double active = activity.applyAsDouble(light.star().id());
            if (!(active > 0)) {
                continue;
            }
            // Ce que l'étoile envoie : ses réglages, sauf là où le monde a les siens.
            SettingPlace from = new SettingPlace(light.dimension(), light.star());
            most = Math.max(most, active);
            storm += light.quiet() * RadiationModel.STORM_GAIN * SpaceConfig.SOLAR_RADIATION_GAIN.at(from) * active;
            kelvins += light.share() * SpaceConfig.SOLAR_TEMPERATURE.at(from) * active;
        }
        if (!(most > 0)) {
            return;
        }
        out.value(SpaceWeatherService.SOLAR_ACTIVITY, most);
        if (!Double.isNaN(out.radiation()) && storm > 0) {
            out.radiation(out.radiation() + storm);
        }
        if (!Double.isNaN(out.temperature()) && kelvins != 0) {
            out.temperature(Math.max(0, out.temperature() + kelvins));
        }
    }
}
