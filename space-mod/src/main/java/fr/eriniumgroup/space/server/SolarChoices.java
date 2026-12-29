package fr.eriniumgroup.space.server;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Arrays;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.weather.BuiltinSolarLaws;
import fr.eriniumgroup.space.core.weather.SolarSettings;
import java.util.List;
import java.util.Map;

/**
 * Les réglages {@code weather.solar} de chaque étoile, relus quand ils changent : ceux du serveur, ceux que porte
 * l'astre, puis sa ligne de {@code weather.solar.stars}, qui a le dernier mot.
 */
final class SolarChoices {

    /** Ce qui a été lu, et de quoi. */
    private record Read(List<Object> from, Map<Id, SolarSettings.Choice> stars) {
    }

    private static volatile Read read = new Read(List.of(), new ConcurrentHashMap<>());

    private SolarChoices() {
    }

    /** {@return la loi et les nombres de cette étoile} */
    static SolarSettings.Choice of(Id star) {
        List<Object> from = stamp();
        Read now = read;
        if (!now.from().equals(from)) {
            now = new Read(from, new ConcurrentHashMap<>());
            // Ce que les lignes ont de faux est dit une fois, pas à chaque étoile.
            SolarSettings.overrides(SpaceConfig.SOLAR_STARS.get(), new SolarSettings.Choice(BuiltinSolarLaws.FIXED,
                    SpaceConfig.SOLAR_PERIOD.get(), SpaceConfig.SOLAR_ACTIVITY.get()),
                    problem -> EriniumSpace.LOGGER.warn("weather.solar.stars: {}", problem));
            read = now;
        }
        return now.stars().computeIfAbsent(star, SolarChoices::choice);
    }

    /** {@return tout ce qui, dans les réglages, change ce que les étoiles font} */
    static List<Object> stamp() {
        SpaceServer space = SpaceServer.get();
        return Arrays.asList(SpaceConfig.SOLAR_LAW.get(), SpaceConfig.SOLAR_ACTIVITY.get(),
                SpaceConfig.SOLAR_PERIOD.get(), List.copyOf(SpaceConfig.SOLAR_STARS.get()),
                SpaceConfig.SOLAR_RADIATION_GAIN.get(), SpaceConfig.SOLAR_TEMPERATURE.get(),
                SettingOverrides.revision(), space == null ? null : space.universe().universe());
    }

    private static SolarSettings.Choice choice(Id star) {
        SettingPlace place = place(star);
        String named = SpaceConfig.SOLAR_LAW.at(place);
        Id law;
        try {
            law = Id.parse(named.trim());
        } catch (IllegalArgumentException bad) {
            EriniumSpace.LOGGER.warn("weather.solar.law {} is not an identifier, eriniumspace:fixed is used", named);
            law = BuiltinSolarLaws.FIXED;
        }
        SolarSettings.Choice usual = new SolarSettings.Choice(law, SpaceConfig.SOLAR_PERIOD.at(place),
                SpaceConfig.SOLAR_ACTIVITY.at(place));
        return SolarSettings.overrides(SpaceConfig.SOLAR_STARS.get(), usual, problem -> { }).getOrDefault(star, usual);
    }

    /** {@return le lieu d'une étoile : ce que son astre porte} */
    static SettingPlace place(Id star) {
        SpaceServer space = SpaceServer.get();
        return space == null ? SettingPlace.NOWHERE
                : new SettingPlace(null, space.universe().universe().body(star).orElse(null));
    }
}
