package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.dimensions.DayLaws;
import fr.eriniumgroup.space.core.dimensions.WeatherLaws;
import fr.eriniumgroup.space.core.dimensions.WeatherState;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;

/**
 * Les lois du jour et de la météo que le moteur fournit : des mécanismes, aucun contenu. Un mod en déclare d'autres par
 * {@code RegisterSpaceEvent.levelClock} et {@code levelWeather}, et peut remplacer celles-ci en donnant à un monde la sienne.
 */
final class BuiltinLaws {
    static final Id BODY_ROTATION = new Id(EriniumSpace.ID, "body_rotation");
    static final Id FIXED = new Id(EriniumSpace.ID, "fixed");
    static final Id FIXED_WEATHER = new Id(EriniumSpace.ID, "fixed_weather");
    static final Id SEEDED_CYCLE = new Id(EriniumSpace.ID, "seeded_cycle");

    private BuiltinLaws() {
    }

    static List<LevelClock> clocks() {
        return List.of(new BodyRotation(), new Fixed());
    }

    static List<LevelWeather> weathers() {
        return List.of(new FixedWeather(), new SeededCycle());
    }

    private static double number(CompoundTag params, String name, double otherwise) {
        return params.contains(name, Tag.TAG_ANY_NUMERIC) ? params.getDouble(name) : otherwise;
    }

    /**
     * {@code {body: "ns:nom", ticksPerDay: 24000, phase: 0.0}} : le jour suit la rotation de l'astre
     * ({@code Body.rotationPeriod}, en secondes d'univers). {@code body} manquant : l'astre dont ce monde est la
     * surface. {@code phase} : la part du tour à l'heure zéro de l'univers.
     */
    private static final class BodyRotation implements LevelClock {
        @Override
        public Id id() {
            return BODY_ROTATION;
        }

        @Override
        public long dayTime(ServerLevel level, double universeTime, CompoundTag params) {
            SpaceServer space = SpaceServer.get();
            if (space == null) {
                throw new IllegalStateException("the space is not running");
            }
            Id world = Convert.dimension(level);
            Body body = (params.contains("body", Tag.TAG_STRING)
                    ? space.universe().universe().body(Id.parse(params.getString("body")))
                    : space.universe().universe().bodyByDimension(world))
                    .orElseThrow(() -> new IllegalStateException(params.contains("body", Tag.TAG_STRING)
                            ? "no body " + params.getString("body") : "no body has " + world + " for surface"));
            return DayLaws.rotation(universeTime, body.rotationPeriod(), number(params, "phase", 0),
                    (long) number(params, "ticksPerDay", 24_000));
        }
    }

    /** {@code {time: 6000}} : un jour figé à cette heure. */
    private static final class Fixed implements LevelClock {
        @Override
        public Id id() {
            return FIXED;
        }

        @Override
        public long dayTime(ServerLevel level, double universeTime, CompoundTag params) {
            return (long) number(params, "time", 0);
        }
    }

    /** {@code {rain: 0.0, thunder: 0.0}} : un temps qui ne change pas. */
    private static final class FixedWeather implements LevelWeather {
        @Override
        public Id id() {
            return FIXED_WEATHER;
        }

        @Override
        public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
            return new Conditions((float) number(params, "rain", 0), (float) number(params, "thunder", 0));
        }
    }

    /**
     * {@code {period: 1200.0, rain: 0.3, thunder: 0.2}} : un temps qui ne change qu'à chaque période (en secondes
     * d'univers), tiré de la graine du monde ; {@code rain} est la chance d'une période de pluie, {@code thunder} celle
     * d'un orage quand il pleut. Rien n'est sauvegardé : mêmes graine et heure, même temps.
     */
    private static final class SeededCycle implements LevelWeather {
        @Override
        public Id id() {
            return SEEDED_CYCLE;
        }

        @Override
        public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
            WeatherState state = WeatherLaws.seededCycle(level.getSeed(), universeTime, number(params, "period", 1200),
                    number(params, "rain", 0.3), number(params, "thunder", 0.2));
            return new Conditions(state.rain(), state.thunder());
        }
    }
}
