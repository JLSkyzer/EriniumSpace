package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.BodyEnvironment;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.environment.AltitudeLaw;
import fr.eriniumgroup.space.core.environment.AltitudeLawType;
import fr.eriniumgroup.space.core.environment.AtmosphereProfile;
import fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws;
import fr.eriniumgroup.space.core.environment.EnvironmentField;
import fr.eriniumgroup.space.core.environment.EnvironmentLayer;
import fr.eriniumgroup.space.core.environment.EnvironmentQuery;
import fr.eriniumgroup.space.core.environment.GravityLaw;
import fr.eriniumgroup.space.core.environment.RadiationModel;
import fr.eriniumgroup.space.core.environment.ThermalModel;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiConsumer;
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
    private static final double TICKS_PER_DAY = 24_000;
    /** Au-delà, les lectures gardées sont oubliées : un mod qui fait varier un astre sans fin ne les accumule pas. */
    private static final int REMEMBERED = 1024;

    private final Supplier<Universe> universe;
    private final DoubleSupplier time;
    private final Function<Id, ServerLevel> levels;
    private final Function<Id, Optional<AltitudeLawType>> laws;
    private final BiConsumer<Id, Throwable> onError;
    private final Map<String, Optional<BodyEnvironment>> declared = new HashMap<>();
    private final Map<LawRef, AltitudeLaw> built = new HashMap<>();

    /**
     * @param universe l'univers tel qu'il est
     * @param time     son heure, en secondes
     * @param levels   le monde d'un identifiant, ou {@code null}
     * @param laws     la loi d'altitude déclarée sous un identifiant
     * @param onError  où dire qu'une donnée ou une loi est fausse
     */
    public BodyLayer(Supplier<Universe> universe, DoubleSupplier time, Function<Id, ServerLevel> levels,
            Function<Id, Optional<AltitudeLawType>> laws, BiConsumer<Id, Throwable> onError) {
        this.universe = universe;
        this.time = time;
        this.levels = levels;
        this.laws = laws;
        this.onError = onError;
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
            space(now, query.pose().get().position(), time.getAsDouble(), out);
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
        BodyEnvironment environment = read(body).orElse(null);
        double zero = environment == null || environment.zeroY().isEmpty() ? level.getSeaLevel()
                : environment.zeroY().getAsDouble();
        double height = query.y() - zero;
        double altitude = environment == null ? height : altitude(environment.altitude(), height);
        out.gravity(gravity(body, altitude));
        if (environment == null) {
            return;
        }
        double seconds = time.getAsDouble();
        SpacePos position = position(now, body, seconds).orElse(null);
        Body star = position == null ? null : star(now, position, body.id(), seconds).orElse(null);
        double distance = star == null ? Double.NaN : distance(now, star, position, seconds);
        AtmosphereProfile air = environment.atmosphere();
        double pressure = air.pressureAt(altitude);
        out.pressure(pressure).composition(pressure > 0 ? air.composition() : Map.of());
        // Le soleil se lève à 0 et culmine à 6000.
        double sun = Math.max(0, Math.sin(2 * Math.PI * Math.floorMod(level.getDayTime(), (long) TICKS_PER_DAY)
                / TICKS_PER_DAY));
        out.temperature(ThermalModel.local(mean(environment, star, distance), sun, pressure));
        out.radiation(environment.backgroundRadiation() + flux(star, distance, environment.magneticShield()));
    }

    private void space(Universe now, SpacePos at, double seconds, EnvironmentField out) {
        Body around = now.dominantBodyAt(at, seconds).orElse(null);
        Body star = star(now, at, null, seconds).orElse(null);
        double gravity = 0;
        double pressure = 0;
        Map<Id, Double> composition = Map.of();
        double temperature = SpaceConfig.DEEP_SPACE_KELVIN.get();
        double background;
        double shield = 0;
        if (around == null) {
            background = star == null ? 0 : read(star).map(BodyEnvironment::backgroundRadiation).orElse(0.0);
        } else {
            SpacePos centre = position(now, around, seconds).orElseThrow();
            double altitude = centre.distanceTo(at) - around.radius();
            gravity = gravity(around, altitude);
            BodyEnvironment environment = read(around).orElse(null);
            background = environment == null ? 0 : environment.backgroundRadiation();
            if (environment != null) {
                shield = environment.magneticShield();
                pressure = environment.atmosphere().pressureAt(altitude);
                if (pressure > 0) {
                    composition = environment.atmosphere().composition();
                    Body light = star(now, centre, around.id(), seconds).orElse(null);
                    double mean = mean(environment, light,
                            light == null ? Double.NaN : distance(now, light, centre, seconds));
                    double local = ThermalModel.local(mean, Double.NaN, pressure);
                    temperature = Double.isNaN(local) ? temperature : local;
                }
            }
        }
        double distance = star == null ? Double.NaN : distance(now, star, at, seconds);
        out.gravity(gravity).pressure(pressure).composition(composition).temperature(temperature)
                .radiation(background + flux(star, distance, shield));
    }

    private static double gravity(Body body, double altitude) {
        return GravityLaw.at(body.gravity(), body.radius(), altitude, SpaceConfig.GRAVITY_FALLOFF.get());
    }

    /** La température moyenne : celle que l'astre déclare, sinon celle de la lumière qu'il reçoit. */
    private static double mean(BodyEnvironment environment, Body star, double distance) {
        double declared = environment.atmosphere().surfaceTemperatureK();
        if (!Double.isNaN(declared) || star == null) {
            return declared;
        }
        double watts = star.luminosity() * SpaceConfig.LUMINOSITY_SCALE.get() * SOLAR_WATTS;
        return ThermalModel.equilibrium(watts, distance, environment.albedo(), environment.greenhouse());
    }

    private static double flux(Body star, double distance, double shield) {
        if (star == null) {
            return 0;
        }
        double flux = RadiationModel.flux(SpaceConfig.STAR_DOSE.get() * star.luminosity(), distance, 0, shield);
        return Double.isNaN(flux) ? 0 : flux;
    }

    private static Optional<SpacePos> position(Universe now, Body body, double seconds) {
        return now.poseOf(Ref.body(body.id()), seconds).map(Pose::position);
    }

    private static double distance(Universe now, Body star, SpacePos from, double seconds) {
        return position(now, star, seconds).map(from::distanceTo).orElse(Double.NaN);
    }

    /** L'astre qui éclaire, le plus proche de ce point dans son système. */
    private static Optional<Body> star(Universe now, SpacePos at, Id except, double seconds) {
        Body nearest = null;
        double best = Double.POSITIVE_INFINITY;
        for (Body body : now.bodies()) {
            if (body.luminosity() > 0 && body.system().equals(at.system()) && !body.id().equals(except)) {
                double distance = distance(now, body, at, seconds);
                if (distance < best) {
                    nearest = body;
                    best = distance;
                }
            }
        }
        return Optional.ofNullable(nearest);
    }

    private Optional<BodyEnvironment> read(Body body) {
        String json = body.component(BodyEnvironment.KEY.id()).orElse(null);
        if (json == null) {
            return Optional.empty();
        }
        if (declared.size() >= REMEMBERED) {
            declared.clear();
        }
        return declared.computeIfAbsent(json, written -> {
            try {
                return Optional.of(BodyEnvironment.KEY.decode(written));
            } catch (IllegalArgumentException error) {
                onError.accept(body.id(), error);
                return Optional.empty();
            }
        });
    }

    /** {@return l'altitude de cette hauteur selon la loi de l'astre ; la hauteur si la loi manque ou se trompe} */
    private double altitude(Optional<LawRef> reference, double height) {
        if (reference.isEmpty()) {
            return height;
        }
        if (built.size() >= REMEMBERED) {
            built.clear();
        }
        AltitudeLaw law = built.computeIfAbsent(reference.get(), this::create);
        try {
            double altitude = law.altitude(height);
            return Double.isFinite(altitude) ? altitude : height;
        } catch (RuntimeException | LinkageError error) {
            onError.accept(reference.get().id(), error);
            return height;
        }
    }

    private AltitudeLaw create(LawRef reference) {
        try {
            AltitudeLawType type = laws.apply(reference.id()).orElseThrow(
                    () -> new IllegalStateException("no mod declares the altitude law " + reference.id()));
            return Objects.requireNonNull(type.create(reference.paramsJson()), "no law");
        } catch (RuntimeException | LinkageError error) {
            onError.accept(reference.id(), error);
            return BuiltinAltitudeLaws.identity();
        }
    }
}
