package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.weather.SolarBoost;
import fr.eriniumgroup.space.api.weather.SpaceWeatherService;
import fr.eriniumgroup.space.api.weather.WeatherState;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.environment.SolarLaw;
import fr.eriniumgroup.space.core.weather.BoostLedger;
import fr.eriniumgroup.space.core.weather.BuiltinSolarLaws;
import fr.eriniumgroup.space.core.weather.SolarSettings;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/**
 * L'activité des étoiles (leur loi, relevée par les orages ajoutés) et le temps des mondes. Une loi n'est demandée qu'une
 * fois par seconde d'univers et par étoile ; {@link #forget} fait redemander.
 */
final class SpaceWeatherServiceImpl implements SpaceWeatherService {
    /** Des identifiants demandés au hasard par un mod ne font pas grandir la mémoire sans fin. */
    private static final int REMEMBERED = 256;

    /** L'activité calculée, pour quelle seconde et avec quels réglages. */
    private record Known(long second, SolarSettings.Choice choice, double activity) {
    }

    private final SpaceServer space;
    private final BoostLedger boosts;
    private final Map<Id, Known> known = new HashMap<>();
    private final Set<String> reported = new HashSet<>();

    SpaceWeatherServiceImpl(SpaceServer space) {
        this.space = space;
        this.boosts = new BoostLedger(space.simulation().store());
        boosts.problems().forEach(problem -> EriniumSpace.LOGGER.warn("{}", problem));
    }

    @Override
    public double solarActivity(Id star) {
        Objects.requireNonNull(star, "star");
        onServerThread();
        long now = seconds();
        SolarSettings.Choice choice = SolarChoices.of(star);
        Known before = known.get(star);
        if (before != null && before.second() == now && before.choice().equals(choice)) {
            return before.activity();
        }
        double activity = Math.max(0, law(star, choice, now) + boosts.strongest(star, now));
        if (known.size() >= REMEMBERED) {
            known.clear();
        }
        known.put(star, new Known(now, choice, activity));
        return activity;
    }

    /** Ce que dit la loi réglée, et celle du moteur à sa place quand elle manque ou échoue. */
    private double law(Id star, SolarSettings.Choice choice, long now) {
        SolarLaw law = EriniumSpace.registrations().solarLaws.get(choice.law()).orElse(null);
        if (law == null) {
            report(choice.law(), "there is no solar law " + choice.law() + " (a mod removed?), "
                    + "eriniumspace:fixed is used and the setting is kept", null);
        } else {
            try {
                double activity = law.activity(star, now, space.universeSeed());
                // Une loi peut dépasser 1 : ce n'est que le plus fort orage des lois du moteur.
                if (Double.isFinite(activity)) {
                    return Math.max(0, activity);
                }
                report(choice.law(), "solar law " + choice.law() + " gave no number for " + star, null);
            } catch (RuntimeException e) {
                report(choice.law(), "solar law " + choice.law() + " failed for " + star, e);
            }
        }
        return BuiltinSolarLaws.unit(choice.activity());
    }

    private void report(Id law, String message, Throwable error) {
        if (reported.add(law.toString())) {
            EriniumSpace.LOGGER.error("Space weather: {}; said once", message, error);
        }
    }

    @Override
    public boolean boost(Id star, double amount, long seconds) {
        long now = stormable(star, seconds);
        return changed(boosts.add(star, amount, now, until(now, seconds)));
    }

    @Override
    public boolean boost(Id star, Id source, double amount, long seconds) {
        Objects.requireNonNull(source, "source");
        long now = stormable(star, seconds);
        return changed(boosts.put(star, source, amount, now, until(now, seconds)));
    }

    @Override
    public boolean cancelBoost(Id star, Id source) {
        Objects.requireNonNull(star, "star");
        onServerThread();
        return changed(boosts.cancel(star, source, seconds()));
    }

    @Override
    public boolean calm(Id star) {
        Objects.requireNonNull(star, "star");
        onServerThread();
        return changed(boosts.calm(star, seconds()));
    }

    @Override
    public List<SolarBoost> boosts(Id star) {
        Objects.requireNonNull(star, "star");
        onServerThread();
        return boosts.running(star, seconds()).stream()
                .map(boost -> new SolarBoost(Optional.ofNullable(boost.source()), boost.amount(), boost.until()))
                .toList();
    }

    /** {@return l'heure, après avoir vérifié qu'un orage de cette durée se peut sur cet astre} */
    private long stormable(Id star, long seconds) {
        Objects.requireNonNull(star, "star");
        onServerThread();
        if (space.universe().universe().body(star).isEmpty()) {
            throw new IllegalArgumentException("no body " + star);
        }
        if (seconds < 1) {
            throw new IllegalArgumentException("a storm lasts at least a second: " + seconds);
        }
        return seconds();
    }

    private static long until(long now, long seconds) {
        return now > Long.MAX_VALUE - seconds ? Long.MAX_VALUE : now + seconds;
    }

    private boolean changed(boolean changed) {
        if (changed) {
            // Les conditions gardées ne disent pas encore l'orage.
            if (space.environment() != null) {
                space.environment().invalidate();
            } else {
                forget();
            }
        }
        return changed;
    }

    @Override
    public WeatherState weatherAt(ServerLevel level) {
        Objects.requireNonNull(level, "level");
        onServerThread();
        BlockPos spawn = level.getSharedSpawnPos();
        Environment here = space.environment()
                .world(Convert.dimension(level), spawn.getX(), spawn.getY(), spawn.getZ()).environment();
        Map<Id, Double> custom = new LinkedHashMap<>();
        for (Id key : List.copyOf(here.valueKeys())) {
            here.value(key).ifPresent(value -> custom.put(key, value));
        }
        return new WeatherState(level.isRaining(), level.isThundering(), level.getRainLevel(1), custom);
    }

    /** Ce dont les lois dépendent a changé : elles sont redemandées. */
    void forget() {
        known.clear();
    }

    private long seconds() {
        return (long) Math.floor(space.simulation().clock().time());
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }
}
