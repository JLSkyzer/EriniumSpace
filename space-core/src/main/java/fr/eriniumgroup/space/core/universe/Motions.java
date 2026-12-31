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
import fr.eriniumgroup.space.core.motion.MotionType.DistanceRange;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.orbits.Orbits;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Les lois de mouvement connues : les quatre du moteur et celles que les mods déclarent. Utilisable de plusieurs fils ;
 * les déclarations se font au chargement.
 */
public final class Motions {
    private final Map<Id, MotionType> types = new ConcurrentHashMap<>();
    private volatile BiConsumer<Id, Throwable> onFailure = (type, error) -> {
    };
    /** Les bornes de lois de mods déjà signalées comme inutilisables. */
    private final Set<String> doubted = ConcurrentHashMap.newKeySet();

    public Motions() {
        register(new Fixed());
        register(new Kepler());
        register(new Hyperbolic());
        register(new Linear());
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

    /**
     * Où va ce qu'un code de mod a levé ; le moteur le journalise. Une loi en panne lève à chaque question : c'est à lui de
     * ne pas le redire sans fin. Appelé de n'importe quel fil.
     */
    public void onFailure(BiConsumer<Id, Throwable> listener) {
        onFailure = Objects.requireNonNull(listener, "listener");
    }

    void report(Id type, Throwable error) {
        onFailure.accept(type, error);
    }

    /** Entre quelles distances de son repère ce mouvement reste ; {@code ANY} si la loi ne le dit pas, ou le dit mal. */
    DistanceRange range(Motion motion) {
        return bound("distance", motion, DistanceRange.ANY,
                (type, current) -> Objects.requireNonNull(type.distance(current), "distance"));
    }

    /** La plus grande vitesse de ce mouvement par rapport à son repère ; l'infini si la loi ne le dit pas, ou le dit mal. */
    double speed(Motion motion) {
        return bound("maxSpeed", motion, Double.POSITIVE_INFINITY, (type, current) -> {
            double speed = type.maxSpeed(current);
            if (!(speed >= 0)) {
                throw new IllegalArgumentException("invalid greatest speed: " + speed);
            }
            return speed;
        });
    }

    /** Une borne fausse serait redite à chaque recherche : elle ne l'est qu'une fois par loi. */
    private <T> T bound(String what, Motion motion, T unknown, BiFunction<MotionType, Motion, T> question) {
        MotionType type = types.get(motion.type());
        if (type == null) {
            return unknown;
        }
        try {
            Motion current = current(motion);
            return current.version() == Motion.CURRENT ? question.apply(type, current) : unknown;
        } catch (RuntimeException e) {
            if (doubted.add(what + ' ' + motion.type())) {
                report(motion.type(), e);
            }
            return unknown;
        }
    }

    /** Vrai pour une loi du moteur : ce qui la suit ne tourne pas, tant que son repère ne tourne pas. */
    public boolean neverTurns(Id type) {
        return types.get(type) instanceof BuiltIn;
    }

    /** Vrai pour une loi du moteur qui ajoute sa place à celle du repère, sans le regarder ni jamais tourner. */
    boolean upright(Id type) {
        return types.get(type) instanceof BuiltIn law && !(law instanceof Fixed);
    }

    /** Vrai pour la loi du moteur dont la chose tourne avec son repère. */
    boolean carried(Id type) {
        return types.get(type) instanceof Fixed;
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
        /**
         * Ce que l'arrondi peut ajouter à une place ou à une vitesse calculée par une loi, relativement aux nombres qui
         * y entrent : une trentaine d'unités du dernier rang, pour une dizaine d'opérations.
         */
        double ROUNDING = 0x1p-48;

        Motion canonical(String params);

        /**
         * Des distances, élargies de ce que l'arrondi peut leur ajouter.
         *
         * @param scale la plus grande longueur qui entre dans le calcul de la place, d'où vient l'arrondi
         */
        static DistanceRange range(double min, double max, double scale) {
            // Un mètre de plus : la fraction de mètre d'une position a son propre arrondi.
            double doubt = (scale + 1) * ROUNDING;
            double least = min - doubt;
            return new DistanceRange(least > 0 && least < Double.POSITIVE_INFINITY ? least : 0, max + doubt);
        }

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

        private static Vec3d offset(String params) {
            JsonObject object = BuiltIn.fields(params, FIELDS);
            return new Vec3d(BuiltIn.number(object, "x", 0.0), BuiltIn.number(object, "y", 0.0),
                    BuiltIn.number(object, "z", 0.0));
        }

        @Override
        public double maxSpeed(Motion motion) {
            offset(motion.params());
            return 0;
        }

        @Override
        public DistanceRange distance(Motion motion) {
            double length = offset(motion.params()).length();
            // Une orientation n'est unitaire qu'à 1e-12 près, et tourner étire d'autant.
            return BuiltIn.range(length * (1 - 4e-12), length * (1 + 4e-12), length);
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            Vec3d offset = offset(anchor.motion().params());
            return context -> context.poseOf(anchor.around()).map(around -> {
                Vec3d turned = around.orientation().rotate(offset);
                Vec3d spin = around.angularVelocity();
                return new Pose(around.position().plus(turned), around.orientation(),
                        around.velocity().plus(spin.cross(turned)), spin);
            }).orElse(null);
        }
    }

    /** Position et vitesse dans les axes du système, ajoutées à celles de ce autour de quoi l'on est. */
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

        /** La vitesse au périastre ; l'arrondi y est grossi par la division par ce qui reste de {@code 1 - e}. */
        @Override
        public double maxSpeed(Motion motion) {
            OrbitElements orbit = orbit(motion.params());
            double e = orbit.eccentricity();
            return 2 * Math.PI / orbit.period() * orbit.semiMajorAxis() * Math.sqrt((1 + e) / (1 - e))
                    * (1 + ROUNDING * (1 + 1 / (1 - e)));
        }

        @Override
        public DistanceRange distance(Motion motion) {
            OrbitElements orbit = orbit(motion.params());
            double axis = orbit.semiMajorAxis();
            double e = orbit.eccentricity();
            return BuiltIn.range(axis * (1 - e), axis * (1 + e), axis * (1 + e));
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
            if (!(e.axis > 0)) {
                throw new IllegalArgumentException("semi_major_axis must be positive");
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
            return Motion.hyperbolic(e.axis, e.eccentricity, e.inclination, e.node, e.periapsis, e.anomaly, e.motion);
        }

        /** La vitesse au périastre, comme sur une orbite fermée. */
        @Override
        public double maxSpeed(Motion motion) {
            Elements e = elements(motion.params());
            double beyond = e.eccentricity - 1;
            return e.motion * e.axis * Math.sqrt((e.eccentricity + 1) / beyond) * (1 + ROUNDING * (1 + 1 / beyond));
        }

        @Override
        public DistanceRange distance(Motion motion) {
            Elements e = elements(motion.params());
            return BuiltIn.range(e.axis * (e.eccentricity - 1), Double.POSITIVE_INFINITY,
                    e.axis * (e.eccentricity + 1));
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            Elements e = elements(anchor.motion().params());
            double flattening = Math.sqrt(e.eccentricity * e.eccentricity - 1);
            return context -> context.poseOf(anchor.around()).map(around -> {
                double h = eccentricAnomaly(e, context.time());
                double sinh = Math.sinh(h);
                double cosh = Math.cosh(h);
                double rate = e.motion / (e.eccentricity * cosh - 1);
                Vec3d offset = Orbits.fromPlane(e.axis * (e.eccentricity - cosh), e.axis * flattening * sinh,
                        e.inclination, e.node, e.periapsis);
                Vec3d velocity = Orbits.fromPlane(-e.axis * sinh * rate, e.axis * flattening * cosh * rate,
                        e.inclination, e.node, e.periapsis);
                return orbiting(around, offset, velocity);
            }).orElse(null);
        }

        /**
         * Résout M = e sinh H - H : Newton dans un encadrement connu. Comme sinh H dépasse H + H³/6, la racine est sous
         * la racine cubique de 6 M / e ; parti d'aussi près, il finit en moins de huit tours.
         */
        private static double eccentricAnomaly(Elements e, double time) {
            double mean = e.anomaly + e.motion * time;
            double size = Math.abs(mean);
            double low = asinh(size / e.eccentricity);
            double high = Math.min(asinh(size / (e.eccentricity - 1)), Math.cbrt(6 * (size / e.eccentricity)));
            double h = Math.min(high, asinh((size + low) / e.eccentricity));
            for (int i = 0; i < 200; i++) {
                double grown = e.eccentricity * Math.sinh(h);
                double error = grown - h - size;
                if (error > 0) {
                    high = Math.min(high, h);
                } else {
                    low = Math.max(low, h);
                }
                double next = h - error / (e.eccentricity * Math.cosh(h) - 1);
                // Un nombre qui a débordé ne dit plus où aller : le milieu.
                next = Double.isNaN(next) ? (low + high) / 2 : Math.max(low, Math.min(high, next));
                // Jusqu'à l'arrondi, pas moins : près d'une parabole, une erreur infime de l'équation déplace beaucoup.
                boolean done = Math.abs(next - h) <= 2 * Math.ulp(h) || Math.abs(error) <= 4 * Math.ulp(grown);
                h = next;
                if (done) {
                    break;
                }
            }
            return Math.copySign(h, mean);
        }

        /** D'un nombre positif ; écrit pour garder aussi les plus petits, qu'un logarithme direct arrondit à zéro. */
        private static double asinh(double value) {
            return Math.log1p(value + value * (value / (1 + Math.hypot(1, value))));
        }
    }

    private static final class Linear implements BuiltIn {
        private static final Set<String> FIELDS = Set.of("x", "y", "z", "vx", "vy", "vz", "since");

        private record Line(Vec3d offset, Vec3d velocity, double since) {
        }

        @Override
        public Id id() {
            return Motion.LINEAR;
        }

        private static Line line(String params) {
            JsonObject object = BuiltIn.fields(params, FIELDS);
            return new Line(
                    new Vec3d(BuiltIn.number(object, "x", 0.0), BuiltIn.number(object, "y", 0.0),
                            BuiltIn.number(object, "z", 0.0)),
                    new Vec3d(BuiltIn.number(object, "vx", 0.0), BuiltIn.number(object, "vy", 0.0),
                            BuiltIn.number(object, "vz", 0.0)),
                    BuiltIn.number(object, "since", 0.0));
        }

        @Override
        public Motion canonical(String params) {
            Line line = line(params);
            return Motion.linear(line.offset, line.velocity, line.since);
        }

        @Override
        public double maxSpeed(Motion motion) {
            return line(motion.params()).velocity.length() * (1 + ROUNDING);
        }

        /** La ligne n'a pas de début : sa distance la plus courte est celle de la droite entière. */
        @Override
        public DistanceRange distance(Motion motion) {
            Line line = line(motion.params());
            Vec3d offset = line.offset;
            Vec3d v = line.velocity;
            double least = offset.length();
            double scale = least;
            double largest = Math.max(Math.abs(v.x()), Math.max(Math.abs(v.y()), Math.abs(v.z())));
            if (largest > 0) {
                // Ramenée près de un : le carré d'une vitesse infime se perdrait.
                Vec3d way = new Vec3d(v.x() / largest, v.y() / largest, v.z() / largest);
                least = offset.cross(way).length() / way.length();
            }
            return BuiltIn.range(least, Double.POSITIVE_INFINITY, scale);
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            Line line = line(anchor.motion().params());
            return context -> context.poseOf(anchor.around())
                    .map(around -> orbiting(around,
                            line.offset.plus(line.velocity.scale(context.time() - line.since)), line.velocity))
                    .orElse(null);
        }
    }
}
