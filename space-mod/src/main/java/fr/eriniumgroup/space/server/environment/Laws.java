package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.api.environment.LeakLaw;
import fr.eriniumgroup.space.api.environment.RefillRule;
import fr.eriniumgroup.space.api.environment.StarlightLaw;
import fr.eriniumgroup.space.api.environment.SunlightLaw;
import fr.eriniumgroup.space.api.environment.TemperatureLaw;
import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.config.Setting;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import fr.eriniumgroup.space.core.environment.ThermalModel;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.server.level.ServerLevel;

/**
 * Les lois de l'environnement choisies à un lieu par les réglages {@code environment.laws.*} : celle d'un mod, sinon
 * celle du moteur, qui prend aussi la place d'une loi absente ou qui échoue.
 */
public final class Laws {
    private static final double TICKS_PER_DAY = 24_000;

    private final Function<Id, TemperatureLaw> temperatures;
    private final Function<Id, SunlightLaw> sunlights;
    private final Function<Id, StarlightLaw> starlights;
    private final Function<Id, LeakLaw> leaks;
    private final Function<Id, RefillRule> refills;
    private final BiConsumer<Id, Throwable> onError;

    /**
     * @param temperatures la loi d'un identifiant, ou {@code null}
     * @param sunlights    de même
     * @param starlights   de même
     * @param leaks        de même
     * @param refills      de même
     * @param onError      reçoit ce qui manque ou échoue
     */
    public Laws(Function<Id, TemperatureLaw> temperatures, Function<Id, SunlightLaw> sunlights,
            Function<Id, StarlightLaw> starlights, Function<Id, LeakLaw> leaks, Function<Id, RefillRule> refills,
            BiConsumer<Id, Throwable> onError) {
        this.temperatures = temperatures;
        this.sunlights = sunlights;
        this.starlights = starlights;
        this.leaks = leaks;
        this.refills = refills;
        this.onError = onError;
    }

    /** {@return la température du point, en kelvins} */
    double temperature(SettingPlace here, TemperatureLaw.Point point) {
        TemperatureLaw law = chosen(SpaceConfig.TEMPERATURE_LAW, here, "eriniumspace:diurnal", temperatures);
        if (law != null) {
            try {
                return law.temperature(point);
            } catch (RuntimeException | LinkageError error) {
                onError.accept(id(SpaceConfig.TEMPERATURE_LAW, here), error);
            }
        }
        return ThermalModel.local(point.mean(), point.sunlight(), point.pressureKpa());
    }

    /** {@return le soleil que reçoit ce point de la surface, de 0 à 1} */
    double sunlight(SettingPlace here, ServerLevel level, EnvironmentQuery query, Body body) {
        SunlightLaw law = chosen(SpaceConfig.SUNLIGHT_LAW, here, "eriniumspace:day", sunlights);
        if (law != null) {
            try {
                double sun = law.sunlight(level, query, body);
                if (!Double.isNaN(sun)) {
                    return sun;
                }
            } catch (RuntimeException | LinkageError error) {
                onError.accept(id(SpaceConfig.SUNLIGHT_LAW, here), error);
            }
        }
        // Le soleil se lève à 0 et culmine à 6000.
        return Math.max(0, Math.sin(2 * Math.PI * Math.floorMod(level.getDayTime(), (long) TICKS_PER_DAY)
                / TICKS_PER_DAY));
    }

    /** {@return vrai si, à ce lieu, seule la plus proche des étoiles éclaire : inutile alors de les chercher toutes} */
    boolean nearestOnly(SettingPlace here) {
        return chosen(SpaceConfig.STARLIGHT_LAW, here, "eriniumspace:nearest", starlights) == null;
    }

    /**
     * {@return les étoiles qui éclairent ce lieu}
     *
     * @param stars toutes, la plus proche d'abord ; jamais vide
     */
    List<StarlightLaw.StarLight> starlight(SettingPlace here, EnvironmentQuery query,
            List<StarlightLaw.StarLight> stars) {
        StarlightLaw law = chosen(SpaceConfig.STARLIGHT_LAW, here, "eriniumspace:nearest", starlights);
        if (law != null) {
            try {
                return List.copyOf(law.light(query, stars));
            } catch (RuntimeException | LinkageError error) {
                onError.accept(id(SpaceConfig.STARLIGHT_LAW, here), error);
            }
        }
        return List.of(stars.get(0));
    }

    /** {@return la pression d'un volume percé, en kPa} */
    public double leak(SettingPlace here, LeakLaw.Leak leak) {
        LeakLaw law = chosen(SpaceConfig.LEAK_LAW, here, "eriniumspace:linear", leaks);
        if (law != null) {
            try {
                double pressure = law.pressure(leak);
                if (!Double.isNaN(pressure)) {
                    return pressure;
                }
            } catch (RuntimeException | LinkageError error) {
                onError.accept(id(SpaceConfig.LEAK_LAW, here), error);
            }
        }
        double moved = leak.perSecond() * leak.seconds();
        return leak.inside() > leak.outside() ? Math.max(leak.outside(), leak.inside() - moved)
                : Math.min(leak.outside(), leak.inside() + moved);
    }

    /** {@return la règle de remplissage d'un mod choisie ici, ou {@code null} : l'air revient aussitôt} */
    public RefillRule refill(SettingPlace here) {
        return chosen(SpaceConfig.REFILL_RULE, here, "eriniumspace:instant", refills);
    }

    private static Id id(Setting<String> setting, SettingPlace here) {
        return Id.parse(setting.at(here));
    }

    /** {@return la loi d'un mod choisie ici, ou {@code null} pour celle du moteur} */
    private <T> T chosen(Setting<String> setting, SettingPlace here, String builtin, Function<Id, T> laws) {
        String name = setting.at(here);
        if (name.equals(builtin)) {
            return null;
        }
        Id id = Id.parse(name);
        T law = laws.apply(id);
        if (law == null) {
            onError.accept(id, new IllegalStateException("there is no law " + name + " (a mod removed?), " + builtin
                    + " is used and the setting is kept"));
        }
        return law;
    }
}
