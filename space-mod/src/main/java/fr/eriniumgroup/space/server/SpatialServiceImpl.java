package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spatial.Hit;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.api.spatial.SpatialQuery;
import fr.eriniumgroup.space.api.spatial.SpatialService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.Occlusion;
import fr.eriniumgroup.space.core.spatial.SpaceShape;
import fr.eriniumgroup.space.core.spatial.SpaceShapes;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.server.Profiles.Known;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Les recherches dans l'espace. L'index rend trop de choses, jamais trop peu : chacune est jugée ici sur sa vraie forme,
 * à sa place de l'instant. Le code des mods ne voit passer que des listes déjà faites : il peut chercher de nouveau, ou
 * retirer ce qu'on lui montre.
 */
final class SpatialServiceImpl implements SpatialService {
    private static final SpaceShape POINT = SpaceShapes.sphere(0);
    /** Plus loin que les deux bouts d'un système, en mètres : un rayon sans fin s'arrête là. */
    private static final double ACROSS = 4e19;
    /** Une recherche des plus proches regarde d'abord à cette distance, puis de plus en plus loin. */
    private static final double FIRST_LOOK = 1000;
    private static final double FURTHER = 8;
    private static final Comparator<Found> NEAREST = Comparator.comparingDouble(Found::distance)
            .thenComparing(found -> found.ref().kind()).thenComparing(found -> found.ref().key());

    private final SpaceServer space;
    private final IndexFeeder feeder;

    SpatialServiceImpl(SpaceServer space, IndexFeeder feeder) {
        this.space = space;
        this.feeder = feeder;
    }

    private record Found(Ref ref, SpacePos position, double distance) implements Hit {
    }

    /** Comment une chose est touchée ; {@code null} si elle ne l'est pas. */
    @FunctionalInterface
    private interface Measure {
        Found of(Ref ref, Known thing, Pose at);
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    // Les questions

    @Override
    public Optional<Hit> raycast(SpacePos from, Vec3d direction, double maxDistance, Predicate<Ref> filter) {
        onServerThread();
        Objects.requireNonNull(from, "from");
        if (!direction.isFinite() || direction.equals(Vec3d.ZERO)) {
            throw new IllegalArgumentException("a direction must be finite and not zero: " + direction);
        }
        if (!(maxDistance >= 0)) {
            throw new IllegalArgumentException("a distance must be zero or more: " + maxDistance);
        }
        // La plus grande composante d'abord : le carré d'une direction immense ou minuscule ne se calcule pas.
        double largest = Math.max(Math.abs(direction.x()), Math.max(Math.abs(direction.y()), Math.abs(direction.z())));
        Vec3d scaled = new Vec3d(direction.x() / largest, direction.y() / largest, direction.z() / largest);
        Asked asked = new Asked(null, null, Objects.requireNonNull(filter, "filter"), Set.of(), 1);
        return line(from, scaled.scale(1 / scaled.length()), Math.min(maxDistance, ACROSS), 0, asked).stream()
                .findFirst();
    }

    @Override
    public Collection<Ref> within(SpacePos centre, double radius, Predicate<Ref> filter) {
        return find(SpatialQuery.sphere(centre, radius).filter(filter)).stream().map(Hit::ref).toList();
    }

    @Override
    public Optional<Hit> nearest(SpacePos centre, double max, Predicate<Ref> filter) {
        return find(SpatialQuery.sphere(centre, max).filter(filter).limit(1)).stream().findFirst();
    }

    @Override
    public List<Hit> find(SpatialQuery query) {
        onServerThread();
        Asked asked = new Asked(query.kinds().orElse(null), query.types().orElse(null), query.filter(),
                query.excluded(), query.limit());
        if (query.area() instanceof SpatialQuery.Ball ball) {
            return around(ball.centre(), ball.radius(), asked);
        }
        if (query.area() instanceof SpatialQuery.Box box) {
            return inside(box, asked);
        }
        SpatialQuery.Segment segment = (SpatialQuery.Segment) query.area();
        Vec3d way = Sweep.between(segment.from(), segment.to());
        double length = way.length();
        return line(segment.from(), length > 0 ? way.scale(1 / length) : Vec3d.ZERO, length, segment.radius(), asked);
    }

    @Override
    public OptionalDouble distance(Ref one, Ref other) {
        onServerThread();
        MotionContext context = context();
        Known first = feeder.known(Objects.requireNonNull(one, "one"));
        Known second = feeder.known(Objects.requireNonNull(other, "other"));
        if (first == null || second == null) {
            return OptionalDouble.empty();
        }
        Pose here = pose(context, one);
        Pose there = pose(context, other);
        if (here == null || there == null || !here.position().system().equals(there.position().system())) {
            return OptionalDouble.empty();
        }
        if (one.equals(other)) {
            return OptionalDouble.of(0);
        }
        return OptionalDouble.of(gap(one, first, here, other, second, there));
    }

    @Override
    public boolean blocked(SpacePos from, SpacePos to, Predicate<Ref> blockers) {
        onServerThread();
        Objects.requireNonNull(blockers, "blockers");
        if (!from.system().equals(Objects.requireNonNull(to, "to").system())) {
            return false;
        }
        Vec3d way = Sweep.between(from, to);
        Asked asked = new Asked(null, null, blockers, Set.of(), 1);
        return !answer(feeder.along(from, way, 0), asked, (ref, thing, at) ->
                hides(ref, thing, at, from, to, way) ? new Found(ref, at.position(), 0) : null).isEmpty();
    }

    private boolean hides(Ref ref, Known thing, Pose at, SpacePos from, SpacePos to, Vec3d way) {
        if (Double.isNaN(thing.ball)) {
            try {
                return Sweep.ray(from, way, 0, thing.shape, at).isPresent();
            } catch (RuntimeException e) {
                feeder.profiles().distrust(ref, thing, e);
            }
        }
        return Occlusion.blocked(from, to, at.position(), thing.ball);
    }

    @Override
    public PhysicalProfile profile(Ref ref) {
        onServerThread();
        Known thing = feeder.known(Objects.requireNonNull(ref, "ref"));
        return thing == null ? PhysicalProfile.NONE : thing.profile;
    }

    @Override
    public void refresh(Ref ref) {
        onServerThread();
        feeder.refresh(Objects.requireNonNull(ref, "ref"));
    }

    @Override
    public boolean setVelocity(Ref ref, Vec3d velocity) {
        onServerThread();
        Objects.requireNonNull(ref, "ref");
        if (!velocity.isFinite()) {
            throw new IllegalArgumentException("a velocity must be finite: " + velocity);
        }
        return space.collisions().setVelocity(ref, velocity);
    }

    @Override
    public ProximityWatch watch(Ref around, double radius, Set<Id> kinds) {
        onServerThread();
        return space.collisions().watch(around, radius, kinds);
    }

    // Les réponses

    /** Ce qu'on cherche, et ce que les mods ont déjà répondu pendant cette recherche. */
    private static final class Asked {
        private final Set<Id> kinds;
        private final Predicate<Id> types;
        private final Predicate<Ref> filter;
        private final Set<Ref> excluded;
        private final int limit;
        private final Map<Id, Boolean> known = new HashMap<>();
        private boolean reported;

        Asked(Set<Id> kinds, Predicate<Id> types, Predicate<Ref> filter, Set<Ref> excluded, int limit) {
            this.kinds = kinds;
            this.types = types;
            this.filter = filter;
            this.excluded = excluded;
            this.limit = limit;
        }

        boolean wants(Ref ref) {
            return (kinds == null || kinds.contains(ref.kind())) && !excluded.contains(ref);
        }

        boolean wantsType(Id type) {
            if (types == null) {
                return true;
            }
            if (type == null) {
                return false;
            }
            Boolean before = known.get(type);
            if (before == null) {
                before = allows(() -> types.test(type));
                known.put(type, before);
            }
            return before;
        }

        boolean accepts(Ref ref) {
            return allows(() -> filter.test(ref));
        }

        /** Un filtre qui lève refuse ; il le ferait pour chaque chose, ce n'est dit qu'une fois par recherche. */
        private boolean allows(java.util.function.BooleanSupplier question) {
            try {
                return question.getAsBoolean();
            } catch (RuntimeException e) {
                if (!reported) {
                    reported = true;
                    EriniumSpace.LOGGER.error("The filter of a search in space failed, refused", e);
                }
                return false;
            }
        }

        boolean full(List<Found> hits) {
            return limit > 0 && hits.size() >= limit;
        }
    }

    private MotionContext context() {
        return space.places().context(space.simulation().clock().time()).remembering();
    }

    /** Une loi ou un corps de mod répond ici : il n'est pas en train de filtrer, il ne peut pas chercher. */
    private Pose pose(MotionContext context, Ref ref) {
        return feeder.asking(() -> context.poseOf(ref).orElse(null));
    }

    /** Les choses voulues que cette mesure touche, de la plus proche à la plus lointaine ; le filtre vient après. */
    private List<Found> measured(List<Ref> candidates, Asked asked, Measure measure) {
        // D'abord tout ce qu'on demande au mod qui cherche : ce qu'il change en répondant compte dans les mesures.
        List<Ref> wanted = new ArrayList<>();
        for (Ref ref : candidates) {
            Known thing = asked.wants(ref) ? feeder.known(ref) : null;
            if (thing != null && asked.wantsType(thing.type)) {
                wanted.add(ref);
            }
        }
        feeder.measuring(wanted.size());
        MotionContext context = context();
        List<Found> found = new ArrayList<>();
        for (Ref ref : wanted) {
            Known thing = feeder.known(ref);
            Pose at = thing == null ? null : pose(context, ref);
            Found one = at == null ? null : feeder.asking(() -> measure.of(ref, thing, at));
            if (one != null) {
                found.add(one);
            }
        }
        found.sort(NEAREST);
        return found;
    }

    /** Ajoute ce que le filtre du mod accepte, jusqu'à la limite, puis ôte ce qu'il a retiré du jeu en chemin. */
    private void keep(List<Found> found, Asked asked, List<Found> hits) {
        for (Found one : found) {
            if (asked.full(hits)) {
                break;
            }
            if (feeder.exists(one.ref()) && asked.accepts(one.ref())) {
                hits.add(one);
            }
        }
        hits.removeIf(hit -> !feeder.exists(hit.ref()));
    }

    private List<Hit> answer(List<Ref> candidates, Asked asked, Measure measure) {
        List<Found> hits = new ArrayList<>();
        keep(measured(candidates, asked, measure), asked, hits);
        return List.copyOf(hits);
    }

    private List<Hit> around(SpacePos centre, double radius, Asked asked) {
        Pose from = Pose.at(centre);
        double[] reach = {radius};
        Measure measure = (ref, thing, at) -> {
            if (!at.position().system().equals(centre.system())) {
                return null;
            }
            double far = gap(null, null, from, ref, thing, at);
            return far <= reach[0] ? new Found(ref, at.position(), far) : null;
        };
        if (asked.limit == 0) {
            return answer(feeder.near(centre, radius), asked, measure);
        }
        // Des plus proches seulement : inutile de mesurer tout un système pour en rendre trois.
        List<Found> hits = new ArrayList<>();
        Set<Ref> shown = new HashSet<>();
        double look = FIRST_LOOK;
        while (true) {
            reach[0] = look >= Math.min(radius, ACROSS) ? radius : look;
            List<Ref> near = feeder.near(centre, reach[0]);
            // Déjà tout ce qu'il y a : regarder plus loin d'un coup.
            look = feeder.whole(near) ? ACROSS : look * FURTHER;
            // Ce qui a déjà été montré au filtre ne l'est pas deux fois.
            List<Found> found = measured(near.stream().filter(ref -> !shown.contains(ref)).toList(), asked, measure);
            found.forEach(one -> shown.add(one.ref()));
            keep(found, asked, hits);
            if (reach[0] == radius || asked.full(hits)) {
                // Le filtre a pu rapprocher, entre deux regards, ce que le premier n'avait pas atteint.
                hits.sort(NEAREST);
                return List.copyOf(hits);
            }
        }
    }

    private List<Hit> inside(SpatialQuery.Box box, Asked asked) {
        SpaceShape shape = SpaceShapes.box(box.half());
        Pose centre = Pose.at(box.pose().position());
        Measure measure = (ref, thing, at) -> {
            if (!at.position().system().equals(centre.position().system())) {
                return null;
            }
            double apart;
            try {
                apart = Sweep.distance(shape, box.pose(), thing.shape, at);
            } catch (RuntimeException e) {
                feeder.profiles().distrust(ref, thing, e);
                apart = Sweep.distance(shape, box.pose(), thing.shape, at);
            }
            return apart > 0 ? null : new Found(ref, at.position(), gap(null, null, centre, ref, thing, at));
        };
        return answer(feeder.near(box.pose().position(), box.half().length()), asked, measure);
    }

    /** @param way de longueur un, ou nulle quand la ligne n'est qu'un point */
    private List<Hit> line(SpacePos from, Vec3d way, double length, double radius, Asked asked) {
        Measure measure = (ref, thing, at) -> {
            if (!at.position().system().equals(from.system())) {
                return null;
            }
            OptionalDouble met;
            try {
                met = met(from, way, length, radius, thing, at);
            } catch (RuntimeException e) {
                feeder.profiles().distrust(ref, thing, e);
                met = met(from, way, length, radius, thing, at);
            }
            return met.isEmpty() ? null
                    : new Found(ref, from.plus(way.scale(met.getAsDouble())), met.getAsDouble());
        };
        return answer(feeder.along(from, way.scale(length), radius), asked, measure);
    }

    /**
     * À quelle distance la ligne touche cette chose. Le rayon est coupé juste derrière elle : sur un rayon qui traverse
     * tout un système, une fraction de sa longueur ne dit la place qu'à des kilomètres près.
     */
    private static OptionalDouble met(SpacePos from, Vec3d way, double length, double radius, Known thing, Pose at) {
        double behind = Sweep.between(from, at.position()).length() + thing.radius + radius + 1;
        double cut = Math.min(length, behind);
        OptionalDouble fraction = Sweep.ray(from, way.scale(cut), radius, thing.shape, at);
        return fraction.isEmpty() ? fraction : OptionalDouble.of(fraction.getAsDouble() * cut);
    }

    /** La distance entre deux surfaces ; {@code first} nul : un point, la place d'où l'on cherche. */
    private double gap(Ref one, Known first, Pose here, Ref other, Known second, Pose there) {
        double mine = first == null ? 0 : first.ball;
        if (Double.isNaN(mine) || Double.isNaN(second.ball)) {
            try {
                return Sweep.distance(first == null ? POINT : first.shape, here, second.shape, there);
            } catch (RuntimeException e) {
                // On ne sait pas laquelle des deux : les deux redeviennent des boules.
                if (first != null && Double.isNaN(first.ball)) {
                    feeder.profiles().distrust(one, first, e);
                }
                if (Double.isNaN(second.ball)) {
                    feeder.profiles().distrust(other, second, e);
                }
                mine = first == null ? 0 : first.ball;
            }
        }
        double centres = Sweep.between(here.position(), there.position()).length();
        double radii = mine + second.ball;
        return centres <= radii ? 0 : centres - radii;
    }
}
