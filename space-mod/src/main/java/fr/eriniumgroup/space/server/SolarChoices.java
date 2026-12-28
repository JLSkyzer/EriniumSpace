package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.weather.BuiltinSolarLaws;
import fr.eriniumgroup.space.core.weather.SolarSettings;
import java.util.List;
import java.util.Map;

/** Les réglages {@code weather.solar} de chaque étoile, relus quand ils changent. */
final class SolarChoices {

    /** Ce qui a été lu, et de quoi. */
    private record Read(List<Object> from, SolarSettings.Choice usual, Map<Id, SolarSettings.Choice> stars) {
    }

    private static volatile Read read;

    private SolarChoices() {
    }

    /** {@return la loi et les nombres de cette étoile} */
    static SolarSettings.Choice of(Id star) {
        Read now = current();
        return now.stars().getOrDefault(star, now.usual());
    }

    /** {@return tout ce qui, dans les réglages, change ce que les étoiles font} */
    static List<Object> stamp() {
        return List.of(SpaceConfig.SOLAR_LAW.get(), SpaceConfig.SOLAR_ACTIVITY.get(), SpaceConfig.SOLAR_PERIOD.get(),
                List.copyOf(SpaceConfig.SOLAR_STARS.get()), SpaceConfig.SOLAR_RADIATION_GAIN.get(),
                SpaceConfig.SOLAR_TEMPERATURE.get());
    }

    private static Read current() {
        List<Object> from = stamp();
        Read now = read;
        if (now == null || !now.from().equals(from)) {
            Id law;
            try {
                law = Id.parse(SpaceConfig.SOLAR_LAW.get().trim());
            } catch (IllegalArgumentException bad) {
                EriniumSpace.LOGGER.warn("weather.solar.law {} is not an identifier, eriniumspace:fixed is used",
                        SpaceConfig.SOLAR_LAW.get());
                law = BuiltinSolarLaws.FIXED;
            }
            SolarSettings.Choice usual = new SolarSettings.Choice(law, SpaceConfig.SOLAR_PERIOD.get(),
                    SpaceConfig.SOLAR_ACTIVITY.get());
            now = new Read(from, usual, SolarSettings.overrides(SpaceConfig.SOLAR_STARS.get(), usual,
                    problem -> EriniumSpace.LOGGER.warn("weather.solar.stars: {}", problem)));
            read = now;
        }
        return now;
    }
}
