package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
import fr.eriniumgroup.space.core.collisions.PairWatch;
import fr.eriniumgroup.space.core.collisions.Rebound;
import fr.eriniumgroup.space.core.collisions.StepPlan;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.CollisionAnswers.Side;
import fr.eriniumgroup.space.server.Collisions.Look;
import fr.eriniumgroup.space.server.Collisions.Mode;
import fr.eriniumgroup.space.server.Paths.Track;
import fr.eriniumgroup.space.server.Seekers.Near;
import fr.eriniumgroup.space.server.Seekers.Seeker;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * Ce que deux choses se sont fait : se sont-elles touchées, approchées, quittées, où, quand et à quelle vitesse. Une paire
 * est jugée par morceaux de temps qui se suivent, d'après les routes que garde {@link Paths} ; ce qui est trouvé est donné
 * à {@link CollisionAnswers}. Qui regarder, et depuis quand, se décide ailleurs : {@link #along} suffit à qui le sait déjà.
 * Fil du serveur seulement.
 */
final class PairJudge {
    /** En mètres : deux surfaces aussi proches se touchent. */
    static final double SKIN = 1e-3;
    /** Et celles-ci se sont séparées : un autre contact est un autre choc. S'y ajoutent les arrondis, loin de l'origine. */
    static final double APART = 1e-2;
    private static final Comparator<Ref> ORDER = Comparator.comparing(Ref::kind).thenComparing(Ref::key);

    private final SpaceServer space;
    private final Collisions collisions;
    private final Paths paths;
    private final Seekers seekers;
    private final CollisionAnswers answers;
    private final PairWatch<Ref> pairs = new PairWatch<>();
    /** Les paires qui ne se touchent plus : oubliées au tick suivant, si plus rien n'y revient. */
    private final Set<Pair<Ref>> loose = new LinkedHashSet<>();
    private long tick;
    /** Combien de paires ont été jugées, dans ce tick et depuis le démarrage. */
    private int judged;
    private long examined;

    PairJudge(SpaceServer space, Collisions collisions, Paths paths, Seekers seekers, CollisionAnswers answers) {
        this.space = space;
        this.collisions = collisions;
        this.paths = paths;
        this.seekers = seekers;
        this.answers = answers;
    }

    private double now() {
        return space.simulation().clock().time();
    }

    /** Au début d'un tick. */
    void tick(long tick) {
        this.tick = tick;
        judged = 0;
    }

    /** {@return combien de paires sont gardées} */
    int size() {
        return pairs.size();
    }

    long examined() {
        return examined;
    }

    /** Vrai si ce tick a jugé tout ce qu'il pouvait. */
    boolean full() {
        int most = SpaceConfig.COLLISIONS_MAX_PAIRS.get();
        return most > 0 && judged >= most;
    }

    // Les paires gardées

    /** {@return celles qui font déjà une paire avec cette chose} */
    List<Ref> partners(Ref ref) {
        return pairs.of(ref).stream().map(pair -> pair.first().equals(ref) ? pair.second() : pair.first()).toList();
    }

    /** L'heure a sauté : chaque paire reprend d'ici. */
    void restart(double time) {
        pairs.restart(time);
    }

    /** La route de cette chose a changé depuis cette heure passée : ce qu'on avait vu ensuite n'a pas eu lieu. */
    void rewind(Ref ref, double time) {
        pairs.rewind(ref, time);
    }

    void clear() {
        loose.clear();
        pairs.clear();
    }

    /** Oublie les paires qui ne se touchent plus, et que rien n'a rapprochées depuis. */
    void loosen() {
        int rearm = SpaceConfig.COLLISIONS_AXION_REARM_TICKS.get();
        loose.removeIf(pair -> {
            PairWatch.State state = pairs.get(pair);
            if (state == null || state.in()) {
                return true;
            }
            if (!state.silent(tick, rearm)) {
                return false;
            }
            pairs.close(pair);
            return true;
        });
    }

    /** Les paires de cette chose que plus personne ne cherche. */
    void unmatched(Ref ref) {
        for (Pair<Ref> pair : pairs.of(ref)) {
            if (!wanted(pair)) {
                leave(pair, now());
            }
        }
    }

    private boolean wanted(Pair<Ref> pair) {
        Track first = paths.track(pair.first());
        Track second = paths.track(pair.second());
        Profiles.Known one = first == null || first.gone ? null : paths.known(first);
        Profiles.Known two = second == null || second.gone ? null : paths.known(second);
        if (one == null || two == null) {
            return false;
        }
        Seeker seeker = seekers.get(pair.first());
        if (pair.by() == null) {
            Seeker other = seekers.get(pair.second());
            return seeker != null && seeker.hits(pair.second(), two) || other != null && other.hits(pair.first(), one);
        }
        return seeker != null && seeker.nears.stream()
                .anyMatch(near -> near.by() == pair.by() && near.wants(pair.second(), two));
    }

    /** Cette chose n'existe plus : ce qui était proche d'elle, ou elle de lui, est parti. */
    void leave(Ref ref) {
        for (Pair<Ref> pair : pairs.of(ref)) {
            leave(pair, now());
        }
    }

    /** Une paire qu'on ne regarde plus : ce qui était proche est parti, si quelqu'un le demande encore. */
    private void leave(Pair<Ref> pair, double time) {
        PairWatch.State state = pairs.get(pair);
        Near near = state != null && state.in() ? near(pair) : null;
        if (near != null) {
            answers.approach(time, collisions.era(), pair, near.radius(), false, Double.POSITIVE_INFINITY);
        }
        forget(pair);
    }

    /** Oublie une paire sans rien en dire. */
    void forget(Pair<Ref> pair) {
        pairs.close(pair);
        loose.remove(pair);
    }

    @Nullable
    private Near near(Pair<Ref> pair) {
        Seeker seeker = pair.by() == null ? null : seekers.get(pair.first());
        return seeker == null ? null : seeker.nears.stream().filter(near -> near.by() == pair.by()).findFirst().orElse(null);
    }

    // Juger

    /** Juge ces deux choses pendant ce regard, pour tout ce que l'une cherche de l'autre. */
    void judge(Look at, Ref other) {
        Track a = at.track;
        Track b = paths.track(other);
        if (b == null || a.gone || b.gone) {
            return;
        }
        Profiles.Known mine = paths.known(a);
        Profiles.Known its = paths.known(b);
        // Ce qui répond ici est le code d'un mod : l'heure a pu changer, une chose disparaître.
        if (mine == null || its == null || a.gone || b.gone || at.era != collisions.era()) {
            return;
        }
        Seeker seeker = seekers.get(a.ref);
        Seeker looked = seekers.get(other);
        boolean routine = at.mode == Mode.ROUTINE;
        boolean hits = seeker != null && seeker.hits(other, its);
        boolean hit = looked != null && looked.hits(a.ref, mine);
        if (hits || hit && !routine) {
            boolean ordered = ORDER.compare(a.ref, other) <= 0;
            pass(at, ordered ? a : b, ordered ? b : a, null, SKIN, APART, hits ? seeker : null, hit ? looked : null);
        }
        if (seeker != null) {
            for (Near near : seeker.nears) {
                if (near.wants(other, its)) {
                    pass(at, a, b, near, near.radius(), near.leave(), seeker, null);
                }
            }
        }
        if (looked != null && !routine) {
            for (Near near : looked.nears) {
                if (near.wants(a.ref, mine)) {
                    pass(at, b, a, near, near.radius(), near.leave(), null, looked);
                }
            }
        }
    }

    /**
     * Jusqu'à quand un guetteur a déjà jugé cette chose : là où il en est de tous, ou là où elle a depuis changé de route.
     */
    private static double seen(Seeker seeker, Track thing) {
        return thing.revised > seeker.stamp ? Math.min(seeker.until, thing.revisedFrom) : seeker.until;
    }

    /**
     * Juge une paire depuis la dernière fois.
     *
     * @param near   l'approche guettée, {@code null} pour un choc
     * @param mine   celui dont c'est le regard, s'il cherche cette paire
     * @param theirs l'autre, s'il la cherche
     */
    private void pass(Look at, Track first, Track second, @Nullable Near near, double enter, double leave,
            @Nullable Seeker mine, @Nullable Seeker theirs) {
        Pair<Ref> pair = new Pair<>(first.ref, second.ref, near == null ? null : near.by());
        Track self = at.track;
        Track other = first == self ? second : first;
        PairWatch.State state = pairs.get(pair);
        double start = Math.max(first.since(), second.since());
        if (state != null) {
            start = state.until();
        } else {
            start = mine == null ? start : Math.max(start, seen(mine, other));
            start = theirs == null ? start : Math.max(start, seen(theirs, self));
        }
        double end = at.end;
        if (at.mode == Mode.REVISED && mine == null) {
            // L'autre n'est pas encore passé plus loin : il verra la suite lui-même.
            end = Math.min(end, theirs.until);
        }
        if (start > end || start == end && at.from < at.end) {
            return;
        }
        along(pair, first, second, near, enter, leave, start, end);
    }

    /**
     * Juge une paire pendant cette durée, par morceaux. Il suffit de savoir qui, et depuis quand : rien ici ne dépend d'un
     * regard.
     *
     * @param near  l'approche guettée, {@code null} pour un choc
     * @param enter à cette distance, elles se touchent ou s'approchent
     * @param leave au-delà de celle-ci, elles se sont quittées
     */
    void along(Pair<Ref> pair, Track first, Track second, @Nullable Near near, double enter, double leave, double start,
            double end) {
        judged++;
        examined++;
        StepPlan plan = plan(end - start);
        TreeSet<Double> times = times(start, end, plan, first.ref, second.ref);
        double from = start;
        for (double to : times) {
            if (to == from && start < end) {
                continue;
            }
            piece(pair, first, second, near, enter, leave, from, to, plan.coarse());
            from = to;
        }
        PairWatch.State state = pairs.get(pair);
        if (state != null && !state.in()) {
            loose.add(pair);
        }
    }

    static StepPlan plan(double seconds) {
        return StepPlan.of(seconds, SpaceConfig.COLLISIONS_MAX_STEP_SECONDS.get(), SpaceConfig.COLLISIONS_MAX_PIECES.get());
    }

    /** Les bouts des morceaux d'un pas : ceux du plan, et chaque heure où l'une des deux a changé de route. */
    TreeSet<Double> times(double from, double to, StepPlan plan, Ref one, Ref other) {
        TreeSet<Double> times = new TreeSet<>();
        times.add(from);
        for (int piece = 0; piece < plan.pieces(); piece++) {
            times.add(plan.end(from, to, piece));
        }
        paths.turns(one, from, to, times::add);
        if (!one.equals(other)) {
            paths.turns(other, from, to, times::add);
        }
        return times;
    }

    private void piece(Pair<Ref> pair, Track first, Track second, @Nullable Near near, double enter, double leave,
            double from, double to, boolean coarse) {
        boolean early = to > from;
        Pose a0 = paths.pose(first.ref, from, false);
        Pose a1 = paths.pose(first.ref, to, early);
        Pose b0 = paths.pose(second.ref, from, false);
        Pose b1 = paths.pose(second.ref, to, early);
        Profiles.Known one = paths.known(first);
        Profiles.Known two = paths.known(second);
        if (one == null || two == null || !together(a0, a1, b0, b1)) {
            leave(pair, from);
            return;
        }
        Way way = new Way(one, a0, a1, two, b0, b1);
        double out = leave + Math.max(Paths.blur(a0.position()), Paths.blur(b0.position()));
        PairWatch.State state = pairs.get(pair);
        if (state == null && way.apart(enter)) {
            return;
        }
        if (near == null) {
            if (paths.attached(first.ref, second.ref, from, false)) {
                forget(pair);
                return;
            }
            if (physical(first.ref, second.ref, to, early)) {
                if (state != null) {
                    state.skip(tick, to, out, way);
                }
                return;
            }
        }
        PairWatch.State known = state == null ? pairs.open(pair, from) : state;
        for (int attempt = 0;; attempt++) {
            try {
                known.pass(tick, from, to, enter, out, way, change -> {
                    if (near != null) {
                        answers.approach(change.time(), collisions.era(), pair, near.radius(), change.entering(),
                                change.gap());
                    } else if (change.entering() && change.contact() != null) {
                        met(pair, known, way, from, to, change, coarse || change.coarse());
                    }
                });
                return;
            } catch (RuntimeException e) {
                if (attempt > 0) {
                    throw e;
                }
                distrust(first, one, e);
                distrust(second, two, e);
            }
        }
    }

    /** On ne sait pas laquelle des deux formes a levé : les deux redeviennent des boules. */
    private void distrust(Track track, Profiles.Known known, RuntimeException cause) {
        if (Double.isNaN(known.ball)) {
            space.feeder().profiles().distrust(track.ref, known, cause);
        }
    }

    private static boolean together(@Nullable Pose a0, @Nullable Pose a1, @Nullable Pose b0, @Nullable Pose b1) {
        if (a0 == null || a1 == null || b0 == null || b1 == null) {
            return false;
        }
        Id system = a0.position().system();
        return system.equals(a1.position().system()) && system.equals(b0.position().system())
                && system.equals(b1.position().system());
    }

    /** Les deux choses pendant un morceau. */
    private record Way(Profiles.Known one, Pose a0, Pose a1, Profiles.Known two, Pose b0, Pose b1)
            implements PairWatch.Way {

        @Override
        public boolean apart(double reach) {
            Vec3d start = Sweep.between(b0.position(), a0.position());
            Vec3d way = Sweep.between(b1.position(), a1.position()).minus(start);
            double square = way.dot(way);
            double part = square > 0 && square < Double.POSITIVE_INFINITY ? -start.dot(way) / square : 0;
            double nearest = start.plus(way.scale(Math.max(0, Math.min(1, part)))).length();
            double doubt = (start.length() + way.length()) * 1e-12 + 1e-6;
            return square < Double.POSITIVE_INFINITY && nearest - one.radius - two.radius > reach + doubt;
        }

        @Override
        public double length() {
            return Sweep.between(b1.position(), a1.position()).minus(Sweep.between(b0.position(), a0.position())).length();
        }

        @Override
        public boolean convex() {
            return one.shape.parts().size() == 1 && two.shape.parts().size() == 1;
        }

        @Override
        public double gap(double part) {
            return Sweep.distance(one.shape, at(true, part), two.shape, at(false, part));
        }

        @Override
        public Optional<Sweep.Contact> first(double after, double reach) {
            Optional<Sweep.Contact> met = Sweep.first(one.shape, at(true, after), a1, two.shape, at(false, after), b1, reach);
            return after == 0 ? met : met.map(contact -> new Sweep.Contact(
                    Math.min(1, after + (1 - after) * contact.fraction()), contact.point(), contact.normal(),
                    contact.converged()));
        }

        private Pose at(boolean first, double part) {
            Pose from = first ? a0 : b0;
            Pose to = first ? a1 : b1;
            return part == 0 ? from : part == 1 ? to : new Pose(place(first, part), to.orientation(), to.velocity(),
                    to.angularVelocity());
        }

        SpacePos place(boolean first, double fraction) {
            Pose from = first ? a0 : b0;
            Pose to = first ? a1 : b1;
            return from.position().plus(Sweep.between(from.position(), to.position()).scale(fraction));
        }
    }

    /** Un choc trouvé : tout ce qu'il faut pour le dire est relevé maintenant, tant qu'on sait où elles étaient. */
    private void met(Pair<Ref> pair, PairWatch.State state, Way way, double from, double to, PairWatch.Change change,
            boolean coarse) {
        boolean heard = !state.silent(tick, SpaceConfig.COLLISIONS_AXION_REARM_TICKS.get());
        state.tell();
        if (heard || docked(pair.first(), pair.second())) {
            return;
        }
        Sweep.Contact contact = change.contact();
        double time = change.time();
        double fraction = contact.fraction();
        Side first = side(pair.first(), way.a0, way.a1, from, to, time, way.place(true, fraction), contact.point());
        Side second = side(pair.second(), way.b0, way.b1, from, to, time, way.place(false, fraction), contact.point());
        Vec3d velocity = first.surface().minus(second.surface());
        answers.meet(time, collisions.era(), pair, new CollisionAnswers.Contact(contact.point(), contact.normal(), velocity,
                velocity.length(), energy(pair, velocity.length()), CollisionEvent.Source.ENGINE,
                coarse || !contact.converged(), first, second, time > from));
    }

    /** Une chose à l'instant d'un choc : sa vitesse est celle de sa loi, à défaut celle du chemin qu'on lui a vu faire. */
    private Side side(Ref ref, Pose start, Pose end, double from, double to, double time, SpacePos place, SpacePos point) {
        Vec3d moving = paths.velocity(ref, time, time > from, place);
        Vec3d surface = moving == null ? null : paths.velocity(ref, time, time > from, point);
        if (surface != null) {
            return new Side(place, moving, surface);
        }
        Vec3d seen = to > from ? Sweep.between(start.position(), end.position()).scale(1 / (to - from)) : Vec3d.ZERO;
        return new Side(place, seen, seen);
    }

    /**
     * {@return la masse de cette chose pour un choc : infinie pour ce que rien ne fait bouger, vide si personne ne l'a
     * dite}
     */
    OptionalDouble mass(Ref ref) {
        if (!ref.kind().equals(Ref.VESSEL) && !ref.kind().equals(Ref.OBJECT)) {
            return OptionalDouble.of(Double.POSITIVE_INFINITY);
        }
        Profiles.Known known = space.feeder().known(ref);
        if (known != null && known.profile.mass() > 0) {
            return OptionalDouble.of(known.profile.mass());
        }
        PilotableBody body = body(ref);
        OptionalDouble mass = body == null ? OptionalDouble.empty()
                : ModCalls.askOften("mass of a vessel body", OptionalDouble.empty(), body::mass);
        return mass.isPresent() && mass.getAsDouble() > 0 && mass.getAsDouble() < Double.POSITIVE_INFINITY ? mass
                : OptionalDouble.empty();
    }

    private OptionalDouble energy(Pair<Ref> pair, double speed) {
        OptionalDouble one = mass(pair.first());
        OptionalDouble two = mass(pair.second());
        if (one.isEmpty() || two.isEmpty()
                || one.getAsDouble() == Double.POSITIVE_INFINITY && two.getAsDouble() == Double.POSITIVE_INFINITY) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(Rebound.energy(one.getAsDouble(), two.getAsDouble(), speed));
    }

    /** Vrai si ces deux véhicules sont amarrés, directement ou par d'autres ; il suffit qu'un des deux corps le dise. */
    private boolean docked(Ref one, Ref other) {
        return body(one) != null && body(other) != null && !Collections.disjoint(company(one), company(other));
    }

    /** Ce véhicule et tous ceux qu'on atteint d'amarre en amarre. */
    private Set<UUID> company(Ref vessel) {
        UUID from = Places.uuid(vessel).orElseThrow();
        Set<UUID> company = new HashSet<>(Set.of(from));
        List<UUID> next = new ArrayList<>(company);
        for (int i = 0; i < next.size(); i++) {
            for (var link : space.vessels().linksOf(next.get(i))) {
                link.otherVessel().filter(company::add).ifPresent(next::add);
            }
        }
        return company;
    }

    @Nullable
    PilotableBody body(Ref ref) {
        return ref.kind().equals(Ref.VESSEL) ? Places.uuid(ref).flatMap(space.vessels()::pilotable).orElse(null) : null;
    }

    // AxionEngine

    /**
     * Vrai si ces deux choses sont maintenant deux engins qu'AxionEngine tient au même endroit : leurs chocs sont les
     * siens.
     */
    boolean physical(Ref one, Ref other) {
        return physical(one, other, now(), false);
    }

    private boolean physical(Ref one, Ref other, double time, boolean early) {
        VesselState.Flying a = flying(one, time, early);
        VesselState.Flying b = a == null ? null : flying(other, time, early);
        if (b == null || !a.at().dimension().equals(b.at().dimension())) {
            return false;
        }
        FlightZone zone = space.flights().zone(a.at().dimension());
        if (zone != null && !FlightGrid.at(zone, a.at().position()).equals(FlightGrid.at(zone, b.at().position()))) {
            return false;
        }
        PilotableBody mine = body(one);
        PilotableBody its = body(other);
        return mine != null && its != null && AxionBridge.touching(mine) && AxionBridge.touching(its);
    }

    @Nullable
    private VesselState.Flying flying(Ref ref, double time, boolean early) {
        if (paths.awake()) {
            return paths.flying(ref, time, early);
        }
        return ref.kind().equals(Ref.VESSEL) && Places.uuid(ref).flatMap(id -> space.vessels().record(id))
                .map(vessel -> vessel.state()).orElse(null) instanceof VesselState.Flying flying ? flying : null;
    }

    /** Un contact qu'AxionEngine a vu au tick d'avant, le plus fort de cette paire. */
    void hear(AxionBridge.Touch touch) {
        Ref reporter = Ref.vessel(touch.vessel());
        Ref met = Ref.vessel(touch.other());
        boolean ordered = ORDER.compare(reporter, met) <= 0;
        Pair<Ref> pair = new Pair<>(ordered ? reporter : met, ordered ? met : reporter, null);
        // L'un des deux a pu disparaître depuis, ou un mod dire qu'ils ne se heurtent plus.
        if (!wanted(pair) || docked(pair.first(), pair.second())) {
            return;
        }
        int rearm = SpaceConfig.COLLISIONS_AXION_REARM_TICKS.get();
        PairWatch.State state = pairs.get(pair);
        if (touch.speed() < SpaceConfig.COLLISIONS_AXION_MIN_SPEED.get()) {
            if (state != null) {
                state.brush(tick, rearm);
            }
            return;
        }
        state = pairs.open(pair, touch.time());
        loose.add(pair);
        if (!state.hear(tick, rearm)) {
            return;
        }
        Pose at = paths.pose(reporter, touch.time(), true);
        Pose one = at == null ? null : paths.pose(pair.first(), touch.time(), true);
        Pose two = at == null ? null : paths.pose(pair.second(), touch.time(), true);
        if (one == null || two == null) {
            return;
        }
        Vec3d normal = ordered ? touch.normal().scale(-1) : touch.normal();
        answers.meet(touch.time(), collisions.era(), pair, new CollisionAnswers.Contact(
                at.position().plus(touch.arm()), normal, normal.scale(-touch.speed()), touch.speed(),
                energy(pair, touch.speed()), CollisionEvent.Source.AXION, false,
                new Side(one.position(), one.velocity(), one.velocity()),
                new Side(two.position(), two.velocity(), two.velocity()), true));
    }
}
