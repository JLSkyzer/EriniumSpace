package fr.eriniumgroup.space.core.universe;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Dominance;
import fr.eriniumgroup.space.core.bodies.DominanceRule;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType.DistanceRange;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Construit l'instantané d'univers à partir de systèmes, d'astres et des lois de mouvement connues. Ce qui est
 * incohérent est écarté et dit, jamais fatal.
 */
public final class Universes {
    private static final double METRES_PER_LIGHT_YEAR = 9.4607304725808e15;

    private Universes() {
    }

    /** Ce qui a été écarté, et pourquoi. */
    public record Problem(Id id, Notice message) {
        /** {@return ce qui se dit : l'astre et pourquoi il est écarté} */
        public Notice notice() {
            return Notice.of("universe.problem", "%1$s: %2$s", id, message);
        }

        @Override
        public String toString() {
            return notice().text();
        }
    }

    public record Built(Universe universe, List<Problem> problems) {
    }

    /**
     * Le système par défaut existe toujours. Un astre est écarté quand son système ou son parent manque, quand ses
     * parents ou ses mouvements bouclent, ou quand les paramètres d'une loi connue sont invalides ; la surface qui
     * recouvre celle d'un astre précédent (par identifiant) est retirée. Un mouvement de type inconnu est gardé, sans
     * position.
     */
    public static Built of(Collection<StarSystem> systems, Collection<Body> bodies, Motions motions) {
        return of(systems, bodies, motions, List.of());
    }

    /**
     * Le même, avec les règles de domination des mods, appliquées de la plus petite priorité à la plus grande.
     */
    public static Built of(Collection<StarSystem> systems, Collection<Body> bodies, Motions motions,
            Collection<DominanceRule> rules) {
        List<Problem> problems = new ArrayList<>();
        Map<Id, StarSystem> knownSystems = new TreeMap<>();
        knownSystems.put(StarSystem.DEFAULT, StarSystem.builder(StarSystem.DEFAULT).build());
        systems.forEach(system -> knownSystems.put(system.id(), system));
        TreeMap<Id, Body> known = new TreeMap<>();
        bodies.forEach(body -> known.put(body.id(), body));

        for (Body body : List.copyOf(known.values())) {
            if (!knownSystems.containsKey(body.system())) {
                problems.add(new Problem(body.id(), Notice.of("universe.unknown_system", "unknown system %1$s", body.system())));
                known.remove(body.id());
            }
        }
        refuseParentLoops(known, problems);
        dropOrphans(known, problems);

        Map<Id, Function<MotionContext, Pose>> laws = new HashMap<>();
        for (Body body : List.copyOf(known.values())) {
            Ref around = body.parent().map(Ref::body).orElseGet(() -> Ref.system(body.system()));
            try {
                Function<MotionContext, Pose> law = motions.compile(new Anchor(around, body.motion()));
                if (law != null) {
                    laws.put(body.id(), law);
                }
            } catch (IllegalArgumentException e) {
                problems.add(new Problem(body.id(),
                        Notice.of("universe.invalid_motion", "invalid motion: %1$s", e.getMessage())));
                known.remove(body.id());
            } catch (RuntimeException e) {
                motions.report(body.motion().type(), e);
            }
        }
        dropOrphans(known, problems);

        // Les boucles entre mouvements ne se voient qu'en calculant : on calcule chaque astre une fois.
        Snapshot draft = new Snapshot(knownSystems, known, laws, motions, List.of());
        Set<Id> looping = new LinkedHashSet<>();
        for (Id id : known.keySet()) {
            Context context = new Context(draft, 0, looping);
            context.poseOf(Ref.body(id));
        }
        for (Id id : looping) {
            problems.add(new Problem(id,
                    Notice.of("universe.motion_loop", "its motion is part of a loop of references")));
            known.remove(id);
        }
        dropOrphans(known, problems);

        dropOverlappingSurfaces(known, problems);
        return new Built(new Snapshot(knownSystems, known, laws, motions, ordered(rules, motions)),
                List.copyOf(problems));
    }

    /** Les règles par priorité puis identifiant ; celle qui lève en le disant est écartée. */
    private static List<DominanceRule> ordered(Collection<DominanceRule> rules, Motions motions) {
        record Placed(DominanceRule rule, int priority, Id id) {
        }
        List<Placed> placed = new ArrayList<>();
        for (DominanceRule rule : rules) {
            try {
                placed.add(new Placed(rule, rule.priority(), Objects.requireNonNull(rule.id(), "id")));
            } catch (RuntimeException e) {
                motions.report(new Id("eriniumspace", "dominance"), e);
            }
        }
        placed.sort(Comparator.comparingInt(Placed::priority).thenComparing(Placed::id));
        return placed.stream().map(Placed::rule).toList();
    }

    /** Ce qui diffère d'un instantané à l'autre, astres et systèmes désignés par leur référence. */
    public record Changes(Set<Ref> added, Set<Ref> removed, Set<Ref> changed) {
        public boolean isEmpty() {
            return added.isEmpty() && removed.isEmpty() && changed.isEmpty();
        }
    }

    public static Changes changes(Universe before, Universe after) {
        Map<Ref, Object> old = byRef(before);
        Map<Ref, Object> now = byRef(after);
        Set<Ref> added = new LinkedHashSet<>(now.keySet());
        added.removeAll(old.keySet());
        Set<Ref> removed = new LinkedHashSet<>(old.keySet());
        removed.removeAll(now.keySet());
        Set<Ref> changed = new LinkedHashSet<>();
        now.forEach((ref, value) -> {
            if (old.containsKey(ref) && !old.get(ref).equals(value)) {
                changed.add(ref);
            }
        });
        return new Changes(Collections.unmodifiableSet(added), Collections.unmodifiableSet(removed),
                Collections.unmodifiableSet(changed));
    }

    private static Map<Ref, Object> byRef(Universe universe) {
        Map<Ref, Object> all = new LinkedHashMap<>();
        universe.systems().forEach(system -> all.put(Ref.system(system.id()), system));
        universe.bodies().forEach(body -> all.put(Ref.body(body.id()), body));
        return all;
    }

    /**
     * Le contexte d'une loi de mouvement dans un instantané construit ici.
     *
     * @throws IllegalArgumentException si l'univers vient d'ailleurs
     */
    public static MotionContext context(Universe universe, double time) {
        if (!(universe instanceof Snapshot snapshot)) {
            throw new IllegalArgumentException("not a universe built by the engine");
        }
        return new Context(snapshot, time, null);
    }

    private static void refuseParentLoops(Map<Id, Body> bodies, List<Problem> problems) {
        Set<Id> looping = new LinkedHashSet<>();
        for (Body body : bodies.values()) {
            List<Id> chain = new ArrayList<>();
            Body current = body;
            while (current != null && !chain.contains(current.id())) {
                chain.add(current.id());
                current = current.parent().map(bodies::get).orElse(null);
            }
            if (current != null) {
                looping.addAll(chain.subList(chain.indexOf(current.id()), chain.size()));
            }
        }
        for (Id id : looping) {
            problems.add(new Problem(id, Notice.of("universe.parent_loop", "its parents form a loop")));
            bodies.remove(id);
        }
    }

    /** Retire ce dont le parent manque ou est d'un autre système, puis leurs enfants, jusqu'à stabilité. */
    private static void dropOrphans(Map<Id, Body> bodies, List<Problem> problems) {
        boolean removed = true;
        while (removed) {
            removed = false;
            for (Body body : List.copyOf(bodies.values())) {
                if (body.parent().isEmpty()) {
                    continue;
                }
                Body parent = bodies.get(body.parent().get());
                if (parent == null) {
                    problems.add(new Problem(body.id(), Notice.of("universe.unknown_parent",
                            "unknown or refused parent %1$s", body.parent().get())));
                } else if (!parent.system().equals(body.system())) {
                    problems.add(new Problem(body.id(), Notice.of("universe.parent_system", "parent %1$s is in system %2$s",
                            parent.id(), parent.system())));
                } else {
                    continue;
                }
                bodies.remove(body.id());
                removed = true;
            }
        }
    }

    private static void dropOverlappingSurfaces(Map<Id, Body> bodies, List<Problem> problems) {
        Map<Id, List<Map.Entry<Id, Surface>>> taken = new HashMap<>();
        for (Body body : List.copyOf(bodies.values())) {
            Body.Builder trimmed = null;
            for (Surface surface : body.surfaces()) {
                List<Map.Entry<Id, Surface>> there = taken.computeIfAbsent(surface.dimension(), d -> new ArrayList<>());
                Optional<Id> other = there.stream()
                        .filter(e -> !e.getKey().equals(body.id()) && e.getValue().box().intersects(surface.box()))
                        .map(Map.Entry::getKey).findFirst();
                if (other.isPresent()) {
                    problems.add(new Problem(body.id(), Notice.of("universe.overlap",
                            "surface %1$s overlaps a surface of %2$s in %3$s", surface.id(), other.get(),
                            surface.dimension())));
                    trimmed = (trimmed == null ? body.toBuilder() : trimmed).withoutSurface(surface.id());
                } else {
                    there.add(Map.entry(body.id(), surface));
                }
            }
            if (trimmed != null) {
                bodies.put(body.id(), trimmed.build());
            }
        }
    }

    private static final class Snapshot implements Universe {
        private final Map<Id, StarSystem> systems;
        private final Map<Id, Body> bodies;
        /** Les astres qui ont une surface dans chaque dimension, dans l'ordre des identifiants : une recherche de monde ne parcourt pas l'univers. */
        private final Map<Id, List<Body>> byDimension;
        private final Map<Id, Function<MotionContext, Pose>> laws;
        private final Motions motions;
        private final List<DominanceRule> rules;
        /** Le rang des astres qui en écrivent un ; les autres ont zéro. */
        private final Map<Id, Integer> ranks;
        /** Une règle en panne est appelée à chaque tick : elle ne remplit pas le journal. */
        private final Map<Id, Throttle> ruleFailures = new ConcurrentHashMap<>();
        private final Map<Id, List<Body>> bySystem;
        /** Par système, à sa première question : qui peut y dominer, dans l'ordre où on l'emporte. */
        private final Map<Id, Candidate[]> candidates = new ConcurrentHashMap<>();

        Snapshot(Map<Id, StarSystem> systems, Map<Id, Body> bodies, Map<Id, Function<MotionContext, Pose>> laws,
                Motions motions, List<DominanceRule> rules) {
            this.rules = rules;
            Map<Id, Integer> written = new HashMap<>();
            bodies.values().forEach(body -> {
                if (body.component(Dominance.COMPONENT).isPresent()) {
                    written.put(body.id(), Dominance.of(body).priority());
                }
            });
            this.ranks = Map.copyOf(written);
            this.systems = Collections.unmodifiableMap(new TreeMap<>(systems));
            this.bodies = Collections.unmodifiableMap(new TreeMap<>(bodies));
            Map<Id, List<Body>> index = new HashMap<>();
            for (Body body : this.bodies.values()) {
                Set<Id> seen = new HashSet<>();
                for (Surface surface : body.surfaces()) {
                    if (seen.add(surface.dimension())) {
                        index.computeIfAbsent(surface.dimension(), dimension -> new ArrayList<>()).add(body);
                    }
                }
            }
            index.replaceAll((dimension, list) -> List.copyOf(list));
            this.byDimension = Collections.unmodifiableMap(index);
            Map<Id, List<Body>> grouped = new HashMap<>();
            this.bodies.values().forEach(body -> grouped.computeIfAbsent(body.system(), id -> new ArrayList<>()).add(body));
            this.bySystem = grouped;
            this.laws = Map.copyOf(laws);
            this.motions = motions;
        }

        @Override
        public Collection<StarSystem> systems() {
            return systems.values();
        }

        @Override
        public Optional<StarSystem> system(Id id) {
            return Optional.ofNullable(systems.get(id));
        }

        @Override
        public Collection<Body> bodies() {
            return bodies.values();
        }

        @Override
        public Optional<Body> body(Id id) {
            return Optional.ofNullable(bodies.get(id));
        }

        @Override
        public Optional<Body> bodyByDimension(Id dimension) {
            return bodiesIn(dimension).stream().findFirst();
        }

        @Override
        public Optional<Body> bodyAt(Id dimension, int x, int y, int z) {
            return bodiesIn(dimension).stream()
                    .filter(body -> body.surfaces().stream()
                            .anyMatch(s -> s.dimension().equals(dimension) && s.box().contains(x, y, z)))
                    .findFirst();
        }

        @Override
        public List<Body> bodiesIn(Id dimension) {
            return byDimension.getOrDefault(dimension, List.of());
        }

        @Override
        public Optional<Pose> poseOf(Ref ref, double time) {
            return new Context(this, time, null).poseOf(ref);
        }

        @Override
        public Optional<Body> dominantBodyAt(SpacePos at, double time) {
            Optional<Body> answer = holding(at, time);
            for (DominanceRule rule : rules) {
                answer = asked(rule, at, time, answer);
            }
            return answer;
        }

        /** Le premier des candidats, rangés dans l'ordre où ils l'emportent, dont la sphère contient ce point. */
        private Optional<Body> holding(SpacePos at, double time) {
            Candidate[] all = candidates.get(at.system());
            if (all == null) {
                // Hors de tout verrou : les bornes d'une loi sont demandées à son mod. Deux fils font au pire le même tri.
                all = sorted(at.system());
                candidates.put(at.system(), all);
            }
            if (all.length == 0) {
                return Optional.empty();
            }
            Distances from = new Distances(at, new Context(this, time, null, new Memory()));
            for (Candidate candidate : all) {
                if (candidate.mayHold(from) && from.to(candidate.ref) <= candidate.reach) {
                    return Optional.of(candidate.body);
                }
            }
            return Optional.empty();
        }

        /** Ceux d'un système qui ont une sphère et une loi : le plus grand rang, la plus petite sphère, l'identifiant. */
        private Candidate[] sorted(Id system) {
            Map<Id, DistanceRange> ranges = new HashMap<>();
            List<Candidate> all = new ArrayList<>();
            for (Body body : bySystem.getOrDefault(system, List.of())) {
                if (body.sphereOfInfluence() > 0 && laws.containsKey(body.id())) {
                    all.add(candidate(body, ranges));
                }
            }
            all.sort(Comparator.<Candidate>comparingInt(candidate -> candidate.rank).reversed()
                    .thenComparingDouble(candidate -> candidate.reach).thenComparing(candidate -> candidate.body.id()));
            return all.toArray(Candidate[]::new);
        }

        private Candidate candidate(Body body, Map<Id, DistanceRange> ranges) {
            Deque<Ref> frames = new ArrayDeque<>();
            Deque<DistanceRange> within = new ArrayDeque<>();
            DistanceRange range = range(body, ranges);
            Body carrier = body.parent().map(bodies::get).orElse(null);
            while (carrier != null) {
                frames.addFirst(Ref.body(carrier.id()));
                within.addFirst(range);
                range = carried(range(carrier, ranges), range);
                carrier = carrier.parent().map(bodies::get).orElse(null);
            }
            within.addFirst(range);
            return new Candidate(body, ranks.getOrDefault(body.id(), 0), List.copyOf(frames), List.copyOf(within));
        }

        private DistanceRange range(Body body, Map<Id, DistanceRange> known) {
            return known.computeIfAbsent(body.id(), id -> motions.range(body.motion()));
        }

        /** Entre quelles distances d'un point reste ce qui tourne autour de ce qui tourne autour de lui. */
        private static DistanceRange carried(DistanceRange carrier, DistanceRange thing) {
            return new DistanceRange(Math.max(0, Math.max(carrier.min() - thing.max(), thing.min() - carrier.max())),
                    carrier.max() + thing.max());
        }

        /** La réponse d'une règle ; la précédente si elle lève ou désigne un astre qui n'est pas ici. */
        private Optional<Body> asked(DominanceRule rule, SpacePos at, double time, Optional<Body> current) {
            try {
                Optional<Body> said = Objects.requireNonNull(rule.apply(this, at, time, current), "answer");
                if (said.isEmpty()) {
                    return said;
                }
                Body known = bodies.get(said.get().id());
                if (known == null || !known.system().equals(at.system())) {
                    throw new IllegalStateException("the rule names " + said.get().id()
                            + ", which is not a body of system " + at.system());
                }
                return Optional.of(known);
            } catch (RuntimeException e) {
                Id id = rule.id();
                if (ruleFailures.computeIfAbsent(id, key -> new Throttle(60_000)).pass(System.currentTimeMillis())) {
                    motions.report(id, e);
                }
                return current;
            }
        }

        @Override
        public double lightYears(SpacePos a, SpacePos b) {
            StarSystem from = known(a.system());
            StarSystem to = known(b.system());
            if (a.system().equals(b.system())) {
                return a.relativeTo(b).length() / METRES_PER_LIGHT_YEAR;
            }
            GalacticPos p = from.position();
            GalacticPos q = to.position();
            Vec3d between = new Vec3d(p.x() - q.x(), p.y() - q.y(), p.z() - q.z());
            return between.plus(inside(a).minus(inside(b))).length();
        }

        private StarSystem known(Id id) {
            return system(id).orElseThrow(() -> new IllegalArgumentException("unknown system " + id));
        }

        private static Vec3d inside(SpacePos at) {
            return at.relativeTo(SpacePos.origin(at.system())).scale(1 / METRES_PER_LIGHT_YEAR);
        }
    }

    /** Ce qu'on sait d'un astre sans calculer où il est : de quoi l'écarter d'une recherche. */
    private static final class Candidate {
        /** Ce que l'arrondi peut faire perdre à une distance, relativement à elle, et en mètres. */
        private static final double ROUNDING = 0x1p-46;
        private static final double LEAST = 1e-9;

        final Body body;
        final Ref ref;
        final double reach;
        final int rank;
        /** Les astres qui le portent, du plus haut à son parent. */
        private final Ref[] carriers;
        /** Entre quelles distances il reste de l'origine du système, puis de chacun d'eux. */
        private final double[] least;
        private final double[] most;

        Candidate(Body body, int rank, List<Ref> carriers, List<DistanceRange> within) {
            this.body = body;
            this.ref = Ref.body(body.id());
            this.reach = body.sphereOfInfluence();
            this.rank = rank;
            this.carriers = carriers.toArray(Ref[]::new);
            this.least = within.stream().mapToDouble(range -> range.min() * (1 - ROUNDING) - LEAST).toArray();
            this.most = within.stream().mapToDouble(range -> range.max() * (1 + ROUNDING) + LEAST).toArray();
        }

        /** Faux quand sa sphère ne peut pas atteindre ce point, où qu'il soit dans sa course. */
        boolean mayHold(Distances from) {
            if (outside(from.origin, 0)) {
                return false;
            }
            for (int i = 0; i < carriers.length; i++) {
                if (outside(from.to(carriers[i]), i + 1)) {
                    return false;
                }
            }
            return true;
        }

        /** Une distance indéfinie, celle d'un astre sans place, n'écarte rien : la loi répondra. */
        private boolean outside(double far, int from) {
            return far * (1 - ROUNDING) > most[from] + reach || far * (1 + ROUNDING) < least[from] - reach;
        }
    }

    /** Les distances d'un point à l'origine et aux astres de son système, chacune calculée une fois. */
    private static final class Distances {
        final double origin;
        private final SpacePos at;
        private final Context context;
        private final Map<Ref, Double> known = new HashMap<>();

        Distances(SpacePos at, Context context) {
            this.at = at;
            this.context = context;
            this.origin = Sweep.between(SpacePos.origin(at.system()), at).length();
        }

        /** Indéfinie si cet astre n'a pas de place dans ce système. */
        double to(Ref body) {
            Double distance = known.get(body);
            if (distance == null) {
                SpacePos there = context.poseOf(body).map(Pose::position).orElse(null);
                distance = there == null || !there.system().equals(at.system()) ? Double.NaN
                        : Sweep.between(there, at).length();
                known.put(body, distance);
            }
            return distance;
        }
    }

    /** Les places déjà calculées pour une question, à un seul instant. */
    private static final class Memory {
        final Map<Id, Optional<Pose>> placed = new HashMap<>();
        /** Une boucle a été coupée : ce qui en dépend ne vaut que vu de là où l'on est entré. */
        boolean cut;
    }

    /** Un calcul en cours : il retient ce qu'il est en train de placer, pour arrêter une boucle. */
    private static final class Context implements MotionContext {
        private final Snapshot universe;
        private final double time;
        private final List<Id> resolving;
        private final Set<Id> loops;
        /** Nulle : rien n'est gardé d'un appel à l'autre. */
        private final Memory memory;

        /** @param loops reçoit les astres pris dans une boucle ; nul quand on ne les compte pas */
        Context(Snapshot universe, double time, Set<Id> loops) {
            this(universe, time, loops, null);
        }

        Context(Snapshot universe, double time, Set<Id> loops, Memory memory) {
            this(universe, time, loops, memory, new ArrayList<>());
        }

        private Context(Snapshot universe, double time, Set<Id> loops, Memory memory, List<Id> resolving) {
            this.universe = universe;
            this.time = time;
            this.loops = loops;
            this.memory = memory;
            this.resolving = resolving;
        }

        @Override
        public double time() {
            return time;
        }

        @Override
        public MotionContext at(double other) {
            return new Context(universe, other, loops, null, resolving);
        }

        @Override
        public Optional<Pose> poseOf(Ref ref) {
            Id id;
            try {
                id = Id.parse(ref.key());
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
            if (ref.kind().equals(Ref.SYSTEM)) {
                return universe.system(id).map(system -> Pose.at(SpacePos.origin(id)));
            }
            Function<MotionContext, Pose> law = ref.kind().equals(Ref.BODY) && universe.bodies.containsKey(id)
                    ? universe.laws.get(id) : null;
            if (law == null) {
                return Optional.empty();
            }
            if (memory == null) {
                return place(id, law);
            }
            Optional<Pose> known = memory.placed.get(id);
            if (known != null) {
                return known;
            }
            if (resolving.isEmpty()) {
                memory.cut = false;
            }
            Optional<Pose> pose = place(id, law);
            if (resolving.isEmpty() || !memory.cut) {
                memory.placed.put(id, pose);
            }
            return pose;
        }

        private Optional<Pose> place(Id id, Function<MotionContext, Pose> law) {
            int seen = resolving.indexOf(id);
            if (seen >= 0) {
                if (memory != null) {
                    memory.cut = true;
                }
                if (loops != null) {
                    loops.addAll(resolving.subList(seen, resolving.size()));
                }
                return Optional.empty();
            }
            resolving.add(id);
            try {
                return Optional.ofNullable(law.apply(this));
            } catch (RuntimeException e) {
                universe.motions.report(universe.bodies.get(id).motion().type(), e);
                return Optional.empty();
            } finally {
                resolving.remove(resolving.size() - 1);
            }
        }

        @Override
        public Optional<Pose> poseOf(Destination destination) {
            return Optional.empty();
        }
    }
}
