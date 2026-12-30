package fr.eriniumgroup.space.core.universe;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.orbits.Orbits;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Les lois de mouvement connues : les trois du moteur et celles que les mods déclarent. Utilisable de plusieurs fils ;
 * les déclarations se font au chargement.
 */
public final class Motions {
    private final Map<Id, MotionType> types = new ConcurrentHashMap<>();
    private volatile BiConsumer<Id, Throwable> onFailure = (type, error) -> {
    };

    public Motions() {
        register(new Fixed());
        register(new Kepler());
        register(new Hyperbolic());
    }

    /**
     * @throws IllegalStateException si l'identifiant est déjà pris
     */
    public void register(MotionType type) {
        if (types.putIfAbsent(Objects.requireNonNull(type.id(), "id"), type) != null) {
            throw new IllegalStateException("motion type already registered: " + type.id());
        }
    }

    /** Met cette loi à la place de celle du même identifiant, qu'un mod remplace. */
    public void replace(MotionType type) {
        types.put(Objects.requireNonNull(type.id(), "id"), type);
    }

    public Optional<MotionType> type(Id id) {
        return Optional.ofNullable(types.get(id));
    }

    /** Où va ce qu'un code de mod a levé ; le moteur le journalise. */
    public void onFailure(BiConsumer<Id, Throwable> listener) {
        onFailure = Objects.requireNonNull(listener, "listener");
    }

    void report(Id type, Throwable error) {
        onFailure.accept(type, error);
    }

    /**
     * La forme courante d'un mouvement : paramètres anciens convertis, lois du moteur récrites comme leurs fabriques
     * ({@code Motion.kepler}…) les écrivent, ce qui rend égaux le même mouvement venu du code et d'un data pack. Un type
     * inconnu, une version plus récente ou une conversion qui lève : rendu tel quel.
     *
     * @throws IllegalArgumentException si les paramètres d'une loi connue ne se lisent pas
     */
    public Motion current(Motion motion) {
        MotionType type = types.get(motion.type());
        if (type == null) {
            return motion;
        }
        String params = motion.params();
        int version = motion.version();
        if (version != Motion.CURRENT) {
            if (version > type.version()) {
                return motion;
            }
            if (version < type.version()) {
                try {
                    params = Objects.requireNonNull(type.upgrade(params, version), "upgraded params");
                } catch (RuntimeException e) {
                    report(motion.type(), e);
                    return motion;
                }
            }
        }
        if (type instanceof BuiltIn builtIn) {
            return builtIn.canonical(params);
        }
        return new Motion(motion.type(), object(params).toString());
    }

    /**
     * La loi de cet ancrage, les paramètres lus une fois ; {@code null} si elle ne peut pas servir (type inconnu,
     * version plus récente, conversion ratée).
     *
     * @throws IllegalArgumentException si les paramètres sont invalides
     */
    public Function<MotionContext, Pose> compile(Anchor anchor) {
        Motion motion = current(anchor.motion());
        MotionType type = types.get(motion.type());
        if (type == null || motion.version() != Motion.CURRENT) {
            return null;
        }
        return Objects.requireNonNull(type.read(new Anchor(anchor.around(), motion)), "motion law");
    }

    /** La pose de cet ancrage, ou {@code null} s'il n'a pas de place ; ce qu'un mod lève est signalé, pas propagé. */
    public Pose at(Anchor anchor, MotionContext context) {
        try {
            Function<MotionContext, Pose> law = compile(anchor);
            return law == null ? null : law.apply(context);
        } catch (RuntimeException e) {
            report(anchor.motion().type(), e);
            return null;
        }
    }

    private static JsonObject object(String params) {
        JsonElement element;
        try {
            element = JsonParser.parseString(params);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("motion parameters are not JSON: " + params, e);
        }
        if (!element.isJsonObject()) {
            throw new IllegalArgumentException("motion parameters must be a JSON object: " + params);
        }
        return element.getAsJsonObject();
    }

    /** Une loi du moteur : ses champs sont connus, un champ de trop est une faute de frappe. */
    private interface BuiltIn extends MotionType {
        Motion canonical(String params);

        static JsonObject fields(String params, Set<String> known) {
            JsonObject object = object(params);
            for (String name : object.keySet()) {
                if (!known.contains(name)) {
                    throw new IllegalArgumentException("unknown motion field '" + name + "', expected " + known);
                }
            }
            return object;
        }

        static double number(JsonObject object, String name, Double whenAbsent) {
            JsonElement element = object.get(name);
            if (element == null) {
                if (whenAbsent == null) {
                    throw new IllegalArgumentException("motion field '" + name + "' is missing");
                }
                return whenAbsent;
            }
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()
                    || !Double.isFinite(element.getAsDouble())) {
                throw new IllegalArgumentException("motion field '" + name + "' must be a finite number");
            }
            return element.getAsDouble();
        }
    }

    private static final class Fixed implements BuiltIn {
        private static final Set<String> FIELDS = Set.of("x", "y", "z");

        @Override
        public Id id() {
            return Motion.FIXED;
        }

        @Override
        public Motion canonical(String params) {
            JsonObject object = BuiltIn.fields(params, FIELDS);
            return object.size() == 0 ? Motion.still() : Motion.fixed(BuiltIn.number(object, "x", 0.0),
                    BuiltIn.number(object, "y", 0.0), BuiltIn.number(object, "z", 0.0));
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            JsonObject object = BuiltIn.fields(anchor.motion().params(), FIELDS);
            Vec3d offset = new Vec3d(BuiltIn.number(object, "x", 0.0), BuiltIn.number(object, "y", 0.0),
                    BuiltIn.number(object, "z", 0.0));
            return context -> context.poseOf(anchor.around()).map(around -> {
                Vec3d turned = around.orientation().rotate(offset);
                Vec3d spin = around.angularVelocity();
                Vec3d swept = new Vec3d(spin.y() * turned.z() - spin.z() * turned.y(),
                        spin.z() * turned.x() - spin.x() * turned.z(), spin.x() * turned.y() - spin.y() * turned.x());
                return new Pose(around.position().plus(turned), around.orientation(), around.velocity().plus(swept),
                        spin);
            }).orElse(null);
        }
    }

    /** Une orbite : position et vitesse dans les axes du système, ajoutées à celles de ce qu'elle entoure. */
    private static Pose orbiting(Pose around, Vec3d offset, Vec3d velocity) {
        Pose unturned = Pose.at(around.position().plus(offset));
        return new Pose(unturned.position(), unturned.orientation(), around.velocity().plus(velocity),
                unturned.angularVelocity());
    }

    private static final class Kepler implements BuiltIn {
        private static final Set<String> FIELDS = Set.of("semi_major_axis", "eccentricity", "inclination",
                "ascending_node", "argument_of_periapsis", "mean_anomaly_at_epoch", "period");

        @Override
        public Id id() {
            return Motion.KEPLER;
        }

        private static OrbitElements orbit(String params) {
            JsonObject object = BuiltIn.fields(params, FIELDS);
            return new OrbitElements(BuiltIn.number(object, "semi_major_axis", null),
                    BuiltIn.number(object, "eccentricity", 0.0), BuiltIn.number(object, "inclination", 0.0),
                    BuiltIn.number(object, "ascending_node", 0.0),
                    BuiltIn.number(object, "argument_of_periapsis", 0.0),
                    BuiltIn.number(object, "mean_anomaly_at_epoch", 0.0), BuiltIn.number(object, "period", null));
        }

        @Override
        public Motion canonical(String params) {
            return Motion.kepler(orbit(params));
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            OrbitElements orbit = orbit(anchor.motion().params());
            return context -> context.poseOf(anchor.around())
                    .map(around -> orbiting(around, Orbits.positionAt(orbit, context.time()),
                            Orbits.velocityAt(orbit, context.time())))
                    .orElse(null);
        }
    }

    private static final class Hyperbolic implements BuiltIn {
        private static final Set<String> FIELDS = Set.of("semi_major_axis", "eccentricity", "inclination",
                "ascending_node", "argument_of_periapsis", "mean_anomaly_at_epoch", "mean_motion");

        private record Elements(double axis, double eccentricity, double inclination, double node, double periapsis,
                double anomaly, double motion) {
        }

        @Override
        public Id id() {
            return Motion.HYPERBOLIC;
        }

        private static Elements elements(String params) {
            JsonObject object = BuiltIn.fields(params, FIELDS);
            Elements e = new Elements(BuiltIn.number(object, "semi_major_axis", null),
                    BuiltIn.number(object, "eccentricity", null), BuiltIn.number(object, "inclination", 0.0),
                    BuiltIn.number(object, "ascending_node", 0.0),
                    BuiltIn.number(object, "argument_of_periapsis", 0.0),
                    BuiltIn.number(object, "mean_anomaly_at_epoch", 0.0),
                    BuiltIn.number(object, "mean_motion", null));
            if (!(e.axis > 0 && e.axis <= OrbitElements.MAX)) {
                throw new IllegalArgumentException("semi_major_axis must be between 0 and 1e15");
            }
            if (!(e.eccentricity > 1)) {
                throw new IllegalArgumentException("eccentricity of an open path must be above 1");
            }
            if (!(e.motion > 0)) {
                throw new IllegalArgumentException("mean_motion must be positive");
            }
            return e;
        }

        @Override
        public Motion canonical(String params) {
            Elements e = elements(params);
            return new Motion(Motion.HYPERBOLIC, "{\"semi_major_axis\":" + e.axis + ",\"eccentricity\":"
                    + e.eccentricity + ",\"inclination\":" + e.inclination + ",\"ascending_node\":" + e.node
                    + ",\"argument_of_periapsis\":" + e.periapsis + ",\"mean_anomaly_at_epoch\":" + e.anomaly
                    + ",\"mean_motion\":" + e.motion + "}");
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            Elements e = elements(anchor.motion().params());
            double flattening = Math.sqrt(e.eccentricity * e.eccentricity - 1);
            return context -> context.poseOf(anchor.around()).map(around -> {
                double h = eccentricAnomaly(e, context.time());
                double rate = e.motion / (e.eccentricity * Math.cosh(h) - 1);
                Vec3d offset = Orbits.fromPlane(e.axis * (e.eccentricity - Math.cosh(h)),
                        e.axis * flattening * Math.sinh(h), e.inclination, e.node, e.periapsis);
                Vec3d velocity = Orbits.fromPlane(-e.axis * Math.sinh(h) * rate,
                        e.axis * flattening * Math.cosh(h) * rate, e.inclination, e.node, e.periapsis);
                return orbiting(around, offset, velocity);
            }).orElse(null);
        }

        /** Résout M = e sinh H - H : Newton dans un encadrement connu, avec repli sur la bissection. */
        private static double eccentricAnomaly(Elements e, double time) {
            double mean = e.anomaly + e.motion * time;
            double size = Math.abs(mean);
            double low = asinh(size / e.eccentricity);
            double high = asinh(size / (e.eccentricity - 1));
            double h = low;
            for (int i = 0; i < 200; i++) {
                double error = e.eccentricity * Math.sinh(h) - h - size;
                if (Math.abs(error) <= 1e-12 * Math.max(1, size)) {
                    break;
                }
                if (error > 0) {
                    high = h;
                } else {
                    low = h;
                }
                double next = h - error / (e.eccentricity * Math.cosh(h) - 1);
                h = next > low && next < high ? next : (low + high) / 2;
            }
            return Math.copySign(h, mean);
        }

        private static double asinh(double value) {
            return Math.log(value + Math.sqrt(value * value + 1));
        }
    }
}
