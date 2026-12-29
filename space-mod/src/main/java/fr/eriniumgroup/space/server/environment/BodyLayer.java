package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.config.SettingPlace;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.api.environment.StarlightLaw;
import fr.eriniumgroup.space.api.environment.TemperatureLaw;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import fr.eriniumgroup.space.core.environment.GravityLaw;
import fr.eriniumgroup.space.core.environment.RadiationModel;
import fr.eriniumgroup.space.core.environment.ThermalModel;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.DoubleSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;

/**
 * Ce que disent les astres. Sur la surface de l'un d'eux : sa gravité, et, s'il déclare un {@link BodyEnvironment}, le
 * reste. Dans l'espace : la gravité de l'astre qui domine, son air s'il en déclare, et le vide sinon.
 */
public final class BodyLayer implements EnvironmentLayer {
    /** L'identifiant de cette couche. */
    public static final Id ID = new Id(EriniumSpace.ID, "body");
    /** Avant les régions et les fournisseurs des mods. */
    private static final int PRIORITY = -1000;
    private static final double SOLAR_WATTS = 3.828e26;

    private final Supplier<Universe> universe;
    private final DoubleSupplier time;
    private final Function<Id, ServerLevel> levels;
    private final Altitudes altitudes;
    private final Laws laws;
    /** Les astres qui brillent, et l'univers pour lequel ils valent : chercher l'étoile d'un lieu ne relit pas tout. */
    private Universe shiningIn;
    private List<Body> shining = List.of();

    /**
     * Une étoile qui éclaire un lieu, son monde, le rayonnement qu'elle y envoie quand elle est calme, en Sv/h, et la
     * part d'elle qui compte.
     */
    record Light(Body star, Id dimension, double quiet, double share) {
    }

    /**
     * @param universe  l'univers tel qu'il est
     * @param time      son heure, en secondes
     * @param levels    le monde d'un identifiant, ou {@code null}
     * @param altitudes ce que les astres disent de leur altitude
     * @param laws      les lois du jour, du soleil et des étoiles
     */
    public BodyLayer(Supplier<Universe> universe, DoubleSupplier time, Function<Id, ServerLevel> levels,
            Altitudes altitudes, Laws laws) {
        this.universe = universe;
        this.time = time;
        this.levels = levels;
        this.altitudes = altitudes;
        this.laws = laws;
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
        Universe now = universe.get();
        if (query.pose().isPresent()) {
            space(now, query, query.pose().get().position(), time.getAsDouble(), out);
        } else if (query.dimension().isPresent()) {
            surface(now, query, out);
        }
    }

    private void surface(Universe now, EnvironmentQuery query, EnvironmentField out) {
        Id dimension = query.dimension().get();
        Body body = now.bodyAt(dimension, (int) query.x(), (int) query.y(), (int) query.z()).orElse(null);
        ServerLevel level = body == null ? null : levels.apply(dimension);
        if (level == null) {
            return;
        }
        BodyEnvironment environment = altitudes.read(body).orElse(null);
        double zero = environment == null || environment.zeroY().isEmpty() ? level.getSeaLevel()
                : environment.zeroY().getAsDouble();
        double height = query.y() - zero;
        double altitude = environment == null ? height : altitudes.altitude(environment.altitude(), height);
        SettingPlace here = new SettingPlace(dimension, body);
        out.gravity(gravity(here, body, altitude));
        if (environment == null) {
            return;
        }
        double seconds = time.getAsDouble();
        SpacePos position = position(now, body, seconds).orElse(null);
        List<StarlightLaw.StarLight> lights = position == null ? List.of()
                : lights(now, here, query, position, body.id(), seconds);
        AtmosphereProfile air = environment.atmosphere();
        double pressure = air.pressureAt(altitude);
        out.pressure(pressure).composition(pressure > 0 ? air.composition() : Map.of());
        double sun = laws.sunlight(here, level, query, body);
        out.temperature(laws.temperature(here, new TemperatureLaw.Point(query, Optional.of(body),
                mean(here, environment, lights), sun, pressure)));
        out.radiation(environment.backgroundRadiation() + flux(here, lights, environment.magneticShield()));
    }

    private void space(Universe now, EnvironmentQuery query, SpacePos at, double seconds, EnvironmentField out) {
        Body around = now.dominantBodyAt(at, seconds).orElse(null);
        SettingPlace here = new SettingPlace(query.dimension().orElse(null), around);
        Body star = star(now, at, null, seconds).orElse(null);
        double gravity = 0;
        double pressure = 0;
        Map<Id, Double> composition = Map.of();
        double temperature = SpaceConfig.DEEP_SPACE_KELVIN.at(here);
        double background;
        double shield = 0;
        if (around == null) {
            background = star == null ? 0 : altitudes.read(star).map(BodyEnvironment::backgroundRadiation).orElse(0.0);
        } else {
            SpacePos centre = position(now, around, seconds).orElseThrow();
            double altitude = centre.distanceTo(at) - around.radius();
            gravity = gravity(here, around, altitude);
            BodyEnvironment environment = altitudes.read(around).orElse(null);
            background = environment == null ? 0 : environment.backgroundRadiation();
            if (environment != null) {
                shield = environment.magneticShield();
                pressure = environment.atmosphere().pressureAt(altitude);
                if (pressure > 0) {
                    composition = environment.atmosphere().composition();
                    double mean = mean(here, environment,
                            lights(now, here, query, centre, around.id(), seconds));
                    double local = laws.temperature(here, new TemperatureLaw.Point(query, Optional.of(around), mean,
                            Double.NaN, pressure));
                    temperature = Double.isNaN(local) ? temperature : local;
                }
            }
        }
        out.gravity(gravity).pressure(pressure).composition(composition).temperature(temperature)
                .radiation(background + flux(here, lights(now, here, query, at, null, seconds), shield));
    }

    /**
     * {@return les étoiles qui éclairent ce lieu, là où cette couche a dit son rayonnement : un point de l'espace, ou la
     * surface d'un astre qui déclare un {@link BodyEnvironment}}
     */
    List<Light> light(EnvironmentQuery query) {
        Universe now = universe.get();
        double seconds = time.getAsDouble();
        SpacePos at;
        Id except = null;
        double shield = 0;
        SettingPlace here;
        if (query.pose().isPresent()) {
            at = query.pose().get().position();
            Body around = now.dominantBodyAt(at, seconds).orElse(null);
            here = new SettingPlace(query.dimension().orElse(null), around);
            shield = around == null ? 0 : altitudes.read(around).map(BodyEnvironment::magneticShield).orElse(0.0);
        } else {
            Id dimension = query.dimension().orElse(null);
            Body body = dimension == null || levels.apply(dimension) == null ? null
                    : now.bodyAt(dimension, (int) query.x(), (int) query.y(), (int) query.z()).orElse(null);
            BodyEnvironment environment = body == null ? null : altitudes.read(body).orElse(null);
            at = environment == null ? null : position(now, body, seconds).orElse(null);
            if (at == null) {
                return List.of();
            }
            except = body.id();
            here = new SettingPlace(dimension, body);
            shield = environment.magneticShield();
        }
        double behind = shield;
        SettingPlace place = here;
        return lights(now, place, query, at, except, seconds).stream()
                .map(light -> new Light(light.star(), place.dimension(), flux(place, light, behind), light.share()))
                .toList();
    }

    /** Les étoiles qui éclairent ce point, chacune à sa distance et pour sa part. */
    private List<StarlightLaw.StarLight> lights(Universe now, SettingPlace here, EnvironmentQuery query, SpacePos at,
            Id except, double seconds) {
        if (laws.nearestOnly(here)) {
            return star(now, at, except, seconds)
                    .map(star -> List.of(new StarlightLaw.StarLight(star, distance(now, star, at, seconds), 1)))
                    .orElse(List.of());
        }
        List<StarlightLaw.StarLight> seen = shining(now).stream()
                .filter(body -> body.system().equals(at.system()) && !body.id().equals(except))
                .map(body -> new StarlightLaw.StarLight(body, distance(now, body, at, seconds), 1))
                .sorted(Comparator.comparingDouble(StarlightLaw.StarLight::distance))
                .toList();
        return seen.isEmpty() ? List.of() : laws.starlight(here, query, seen);
    }

    private static double gravity(SettingPlace here, Body body, double altitude) {
        return GravityLaw.at(body.gravity(), body.radius(), altitude, SpaceConfig.GRAVITY_FALLOFF.at(here));
    }

    /** La température moyenne : celle que l'astre déclare, sinon celle de la lumière qu'il reçoit. */
    private static double mean(SettingPlace here, BodyEnvironment environment, List<StarlightLaw.StarLight> lights) {
        double declared = environment.atmosphere().surfaceTemperatureK();
        if (!Double.isNaN(declared) || lights.isEmpty()) {
            return declared;
        }
        double watt = SpaceConfig.LUMINOSITY_SCALE.at(here) * SOLAR_WATTS;
        StarlightLaw.StarLight first = lights.get(0);
        if (lights.size() == 1 && first.share() == 1) {
            return ThermalModel.equilibrium(first.star().luminosity() * watt, first.distance(), environment.albedo(),
                    environment.greenhouse());
        }
        // Plusieurs : la puissance qui, à un mètre, donne la même lumière qu'elles toutes.
        double together = 0;
        for (StarlightLaw.StarLight light : lights) {
            together += light.share() * light.star().luminosity() * watt / (light.distance() * light.distance());
        }
        return ThermalModel.equilibrium(together, 1, environment.albedo(), environment.greenhouse());
    }

    private static double flux(SettingPlace here, List<StarlightLaw.StarLight> lights, double shield) {
        double total = 0;
        for (StarlightLaw.StarLight light : lights) {
            total += flux(here, light, shield);
        }
        return total;
    }

    private static double flux(SettingPlace here, StarlightLaw.StarLight light, double shield) {
        double flux = RadiationModel.flux(SpaceConfig.STAR_DOSE.at(here) * light.star().luminosity(),
                light.distance(), 0, shield);
        return Double.isNaN(flux) ? 0 : light.share() * flux;
    }

    private static Optional<SpacePos> position(Universe now, Body body, double seconds) {
        return now.poseOf(Ref.body(body.id()), seconds).map(Pose::position);
    }

    private static double distance(Universe now, Body star, SpacePos from, double seconds) {
        return position(now, star, seconds).map(from::distanceTo).orElse(Double.NaN);
    }

    /** L'astre qui éclaire, le plus proche de ce point dans son système. */
    private Optional<Body> star(Universe now, SpacePos at, Id except, double seconds) {
        Body nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Body body : shining(now)) {
            if (body.system().equals(at.system()) && !body.id().equals(except)) {
                double distance = distance(now, body, at, seconds);
                if (distance < best) {
                    nearest = body;
                    best = distance;
                }
            }
        }
        return Optional.ofNullable(nearest);
    }

    private List<Body> shining(Universe now) {
        if (now != shiningIn) {
            shiningIn = now;
            shining = now.bodies().stream().filter(body -> body.luminosity() > 0).<Body>map(body -> body).toList();
        }
        return shining;
    }
}
