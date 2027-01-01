package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.event.ProximityEvent;
import fr.eriniumgroup.space.api.spatial.CollisionResponse;
import fr.eriniumgroup.space.api.spatial.CollisionRule;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
import fr.eriniumgroup.space.core.collisions.Rebound;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.server.Paths.Track;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

/**
 * Dit aux mods ce que {@link Collisions} a trouvé, et fait ce qu'ils en décident. Rien n'est dit pendant un regard : un
 * mod peut alors tout changer, sans rien déranger de ce qu'on parcourt.
 *
 * <p>Un choc s'apprend à la fin d'un pas, mais a eu lieu au milieu : la réponse part de ce moment-là, et ce que la chose
 * aurait rencontré ensuite sur son ancienne route est oublié. Si on l'a déjà mise ailleurs depuis, la réponse n'y touche
 * plus : un choc appris tard ne défait pas ce qui l'a suivi. Fil du serveur seulement.
 */
final class CollisionAnswers {
    /** Une approche que demande le profil d'une chose, et non un mod qui la guette. */
    static final Object PROFILE = new Object();
    /** Une des deux choses à l'instant du choc : sa place, sa vitesse, et celle du point touché, qui tourne avec elle. */
    record Side(SpacePos place, Vec3d velocity, Vec3d surface) {
        Side at(Vec3d other) {
            return new Side(place, other, surface.plus(other.minus(velocity)));
        }
    }

    /**
     * Un choc.
     *
     * @param before vrai si les deux y venaient par la route d'avant cette heure, au cas où l'une y change de route
     */
    record Contact(SpacePos point, Vec3d normal, Vec3d relative, double speed, OptionalDouble energy,
            CollisionEvent.Source source, boolean coarse, Side first, Side second, boolean before) {
    }

    /** Ce qui est à dire ; {@code contact} nul pour une approche. */
    private static final class Found {
        final double time;
        final long era;
        final long order;
        final Pair<Ref> pair;
        @Nullable
        final Contact contact;
        final double radius;
        final boolean entering;
        final double gap;
        /** Celles qui avaient déjà changé de route quand l'heure a sauté : ensuite, on ne sait plus le demander. */
        final Set<Ref> strayed = new HashSet<>(0);

        private Found(double time, long era, long order, Pair<Ref> pair, @Nullable Contact contact, double radius,
                boolean entering, double gap) {
            this.time = time;
            this.era = era;
            this.order = order;
            this.pair = pair;
            this.contact = contact;
            this.radius = radius;
            this.entering = entering;
            this.gap = gap;
        }

        boolean has(Ref ref) {
            return pair.first().equals(ref) || pair.second().equals(ref);
        }

        boolean involves(Set<Ref> things) {
            return things.contains(pair.first()) || things.contains(pair.second());
        }
    }

    /** Une règle, avec la place et le nom qu'elle a donnés une fois pour toutes. */
    private record Rule(int priority, Id id, CollisionRule rule) {
    }

    /** Une vitesse prise à une heure. */
    private record Taken(double time, Vec3d velocity) {
    }

    private final SpaceServer space;
    private final Collisions collisions;
    private final Paths paths;
    private final Launches launches;
    private final Registrations types = EriniumSpace.registrations();
    private final List<Rule> rules;
    private List<Found> found = new ArrayList<>();
    /** Ce qu'on est en train de dire, et ce qui y attend un regard qui n'a pas fini. */
    private List<Found> telling = List.of();
    private long order;
    /**
     * Pendant qu'on dit : depuis quand chacune n'est plus sur la route où l'on a trouvé la suite, qui n'a pas eu lieu. Un
     * engin en vol n'y est jamais : il a volé jusqu'à maintenant, et la suite est seulement en retard.
     */
    private final Map<Ref, Double> left = new HashMap<>();
    /** Les mêmes, quand cette route est effacée depuis une heure passée : même les approches n'ont pas eu lieu. */
    private final Map<Ref, Double> undone = new HashMap<>();
    /** La vitesse que chacune vient de prendre : elle peut toucher deux choses au même instant. */
    private final Map<Ref, Taken> taken = new HashMap<>();
    /** L'heure du choc dont la réponse vient de la faire repartir : un autre au même instant n'est pas en retard. */
    private final Map<Ref, Double> answered = new HashMap<>();

    CollisionAnswers(SpaceServer space, Collisions collisions, Paths paths) {
        this.space = space;
        this.collisions = collisions;
        this.paths = paths;
        this.launches = new Launches(space, paths);
        this.rules = ordered(types.collisionRules.all());
    }

    /** Les règles dans leur ordre ; celle qui ne sait pas dire sa place ou son nom est laissée de côté. */
    private static List<Rule> ordered(Collection<CollisionRule> declared) {
        List<Rule> rules = new ArrayList<>();
        for (CollisionRule rule : declared) {
            try {
                rules.add(new Rule(rule.priority(), Objects.requireNonNull(rule.id(), "id"), rule));
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("The collision rule {} cannot say its place: it is left aside",
                        rule.getClass().getName(), e);
            }
        }
        rules.sort(Comparator.comparingInt(Rule::priority).reversed().thenComparing(Rule::id));
        return List.copyOf(rules);
    }

    Launches launches() {
        return launches;
    }

    private double now() {
        return space.simulation().clock().time();
    }

    // Ce qui est trouvé

    void meet(double time, long era, Pair<Ref> pair, Contact contact) {
        found.add(new Found(time, era, order++, pair, contact, 0, true, 0));
    }

    void approach(double time, long era, Pair<Ref> pair, double radius, boolean entering, double gap) {
        found.add(new Found(time, era, order++, pair, null, radius, entering, gap));
    }

    // Le dire

    /** {@return vrai s'il y a quelque chose à dire} */
    boolean pending() {
        return !found.isEmpty();
    }

    /** {@return l'heure de la plus ancienne chose à dire, l'infini s'il n'y en a pas} */
    double oldest() {
        // Ce qu'on est en train de dire compte aussi : ce code de mod peut faire sauter l'heure.
        return Stream.of(found, telling).flatMap(List::stream).filter(one -> one.era == collisions.era())
                .mapToDouble(one -> one.time).min()
                .orElse(Double.POSITIVE_INFINITY);
    }

    /**
     * Dit ce qui a été trouvé, dans l'ordre des heures. Une chose dont le regard n'est pas fini a pu rencontrer avant ce
     * qu'on lui a déjà trouvé : cela attend, et ce qui en découle.
     *
     * @param busy   la chose dont le regard n'est pas fini, {@code null} s'il n'y en a pas
     * @param since  l'heure depuis laquelle elle est regardée
     * @param urgent celles qui vont finir : rien d'elles ne peut attendre
     */
    void tell(@Nullable Ref busy, double since, Set<Ref> urgent) {
        if (found.isEmpty()) {
            return;
        }
        List<Found> all = found;
        found = new ArrayList<>();
        all.sort(Comparator.comparingDouble((Found one) -> one.time).thenComparingLong(one -> one.order));
        telling = all;
        left.clear();
        undone.clear();
        taken.clear();
        answered.clear();
        Set<Ref> unsure = new HashSet<>();
        if (busy != null) {
            unsure.add(busy);
        }
        List<Found> waiting = new ArrayList<>();
        try {
            for (Found one : all) {
                if (one.era == collisions.era() && one.time > since && one.involves(unsure) && !one.involves(urgent)) {
                    waiting.add(one);
                    if (one.contact != null) {
                        // Un astre ne change pas de route parce qu'on le touche.
                        Stream.of(one.pair.first(), one.pair.second()).filter(ref -> !ref.kind().equals(Ref.BODY))
                                .forEach(unsure::add);
                    }
                } else if (one.contact == null) {
                    near(one);
                } else {
                    met(one);
                }
            }
        } finally {
            telling = List.of();
            // Ce qui les a fait repartir entre-temps les fait regarder de nouveau.
            waiting.stream().filter(one -> onTheirWay(one, one.contact == null ? undone : left)).forEach(found::add);
        }
    }

    /** L'heure va sauter : après, on ne saura plus qui avait changé de route depuis son choc. */
    void remember() {
        for (List<Found> all : List.of(found, telling)) {
            for (Found one : all) {
                if (one.contact != null) {
                    one.strayed.addAll(latecomers(one));
                }
            }
        }
    }

    private Set<Ref> latecomers(Found one) {
        return Stream.of(one.pair.first(), one.pair.second()).filter(ref -> late(one, ref)).collect(Collectors.toSet());
    }

    /** Vrai si cette chose n'est plus sur la route où elle a eu ce choc : ce qui l'en a ôtée passe avant la réponse. */
    private boolean late(Found one, Ref ref) {
        if (one.strayed.contains(ref)) {
            return true;
        }
        Double mine = answered.get(ref);
        if (mine != null && mine == one.time) {
            return false;
        }
        boolean current = one.era == collisions.era();
        double time = current ? one.time : Double.NEGATIVE_INFINITY;
        return paths.strayed(ref, time, current && one.contact.before);
    }

    /** Vrai si les deux étaient encore sur leur route ; ce qui arrive à l'instant même où elles la quittent en est. */
    private static boolean onTheirWay(Found one, Map<Ref, Double> since) {
        return one.time <= since.getOrDefault(one.pair.first(), Double.POSITIVE_INFINITY)
                && one.time <= since.getOrDefault(one.pair.second(), Double.POSITIVE_INFINITY);
    }

    private boolean there(Ref ref) {
        return space.feeder().exists(ref);
    }

    /** Le numéro de la place d'une chose, qui change quand on l'écrit ailleurs ; moins un si elle n'est plus là. */
    private long place(Ref ref) {
        Track track = paths.track(ref);
        return track == null || track.gone ? -1 : track.written;
    }

    /**
     * {@return si quelqu'un a déplacé ou retiré l'une des deux depuis} Ce qu'elle avait trouvé ensuite s'oublie.
     *
     * @param first  le numéro de la place de la première, avant
     * @param second celui de la seconde
     */
    private boolean touched(Found one, long first, long second) {
        boolean changed = place(one.pair.first()) != first;
        if (changed) {
            leave(one.pair.first(), one.time);
        }
        if (place(one.pair.second()) != second) {
            leave(one.pair.second(), one.time);
            changed = true;
        }
        return changed;
    }

    private void leave(Ref ref, double time) {
        if (!launches.flying(ref)) {
            left.merge(ref, time, Math::min);
        }
    }

    /** {@return faux si un auditeur l'annule, ou lève} */
    private boolean post(Event event) {
        try {
            return !MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            String name = event.getClass().getSimpleName();
            if (types.failures.toSay("a listener of " + name)) {
                EriniumSpace.LOGGER.error("A listener of {} failed (said once a minute)", name, e);
            }
            return false;
        }
    }

    private void near(Found one) {
        Ref first = one.pair.first();
        Ref second = one.pair.second();
        ProximityWatch watch = one.pair.by() instanceof ProximityWatch by ? by : null;
        if (!there(first) || watch != null && !watch.isOpen() || !onTheirWay(one, undone)) {
            return;
        }
        if (one.entering && !there(second)) {
            // Retirée avant même qu'on ait dit qu'elle arrivait : il n'y a rien à dire, ni son arrivée ni son départ.
            collisions.forget(one.pair);
            return;
        }
        long mine = place(first);
        long its = place(second);
        post(new ProximityEvent(first, second, one.time, one.gap, one.radius, one.entering, watch));
        touched(one, mine, its);
    }

    private void met(Found one) {
        Ref first = one.pair.first();
        Ref second = one.pair.second();
        if (!there(first) || !there(second) || !onTheirWay(one, left)) {
            return;
        }
        long mine = place(first);
        long its = place(second);
        Contact contact = one.contact;
        CollisionEvent event = new CollisionEvent(first, second, one.time, contact.point, contact.normal,
                contact.relative, contact.speed, contact.energy, contact.source, contact.coarse,
                !latecomers(one).isEmpty());
        boolean accepted = post(event);
        if (touched(one, mine, its) || !accepted) {
            return;
        }
        for (Rule rule : rules) {
            CollisionResponse answer = ModCalls.askOften("the collision rule " + rule.id,
                    Optional.<CollisionResponse>empty(), () -> rule.rule.respond(event)).orElse(null);
            boolean changed = touched(one, mine, its);
            if (answer != null) {
                obey(one, rule, answer);
                return;
            }
            if (changed) {
                return;
            }
        }
    }

    // Répondre

    private void obey(Found one, Rule rule, CollisionResponse answer) {
        Answer doing = new Answer(one);
        Map<Ref, Taken> before = Map.copyOf(taken);
        try {
            space.simulation().store().batch(false, () -> doing.apply(answer));
        } catch (RuntimeException e) {
            taken.clear();
            taken.putAll(before);
            if (types.failures.toSay("the answer of the collision rule " + rule.id)) {
                EriniumSpace.LOGGER.error("The answer of the collision rule {} could not be done: nothing of it is "
                        + "(said once a minute)", rule.id, e);
            }
            return;
        }
        doing.removed.forEach(ref -> left.merge(ref, one.time, Math::min));
        doing.pushed.stream().filter(one::has).forEach(ref -> answered.put(ref, one.time));
        doing.moved.forEach((ref, since) -> {
            boolean met = one.has(ref);
            // Une chose tierce part de maintenant : ce qu'elle a touché avant est arrivé.
            left.merge(ref, met ? one.time : since, Math::min);
            if (met) {
                answered.put(ref, one.time);
            }
            // Écrite maintenant, sa route vaut depuis le choc : ce qu'elle y a déjà croisé est à regarder.
            if (since < now() && !doing.removed.contains(ref) && paths.redate(ref, since)) {
                undone.merge(ref, since, Math::min);
                Track track = paths.track(ref);
                track.answers = since >= track.answered ? 1 : track.answers + 1;
                track.answered = now();
                track.leave(one.pair, since);
                collisions.revise(ref, since);
            }
        });
        doing.after.forEach(Runnable::run);
    }

    /** Une réponse en train d'être faite, dans son lot. */
    private final class Answer {
        private final Found of;
        /** Les choses qui ont pris une autre route, et l'heure d'où elles l'ont prise. */
        private final Map<Ref, Double> moved = new LinkedHashMap<>();
        private final Set<Ref> removed = new LinkedHashSet<>();
        /** Les engins en vol qui ont reçu une vitesse dans leur monde : ils partent d'où ils sont maintenant. */
        private final Set<Ref> pushed = new LinkedHashSet<>();
        /** Ce qui touche à un monde, et ne se défait pas : une fois le reste acquis. */
        private final List<Runnable> after = new ArrayList<>();

        /** Celles qu'on a mises sur une autre route depuis le choc, la règle qui répond comprise. */
        private final Set<Ref> late;

        private Answer(Found of) {
            this.of = of;
            this.late = latecomers(of);
        }

        void apply(CollisionResponse answer) {
            answer.interrupted().forEach(ref -> route(ref, from -> launches.interrupt(ref, from)));
            answer.attached().forEach((ref, to) -> route(ref, from -> attach(ref, to, from)));
            answer.velocities().forEach((ref, velocity) -> take(ref, velocity, false));
            answer.restitution().ifPresent(this::bounce);
            for (Ref ref : answer.removed()) {
                if (attempt(() -> launches.remove(ref))) {
                    removed.add(ref);
                }
            }
        }

        /** Une des deux choses du choc, à cet instant ; {@code null} pour une autre. */
        @Nullable
        private Side side(Ref ref) {
            Side side = of.pair.first().equals(ref) ? of.contact.first
                    : of.pair.second().equals(ref) ? of.contact.second : null;
            Taken already = taken.get(ref);
            return side == null || already == null || already.time != of.time ? side : side.at(already.velocity);
        }

        /** D'où part la nouvelle route de cette chose : du choc, ou de maintenant ; {@code null} si elle n'a pas de place. */
        @Nullable
        private Launches.From from(Ref ref) {
            Side side = side(ref);
            if (side == null) {
                Pose at = launches.pose(ref);
                return at == null ? null : new Launches.From(at.position(), now(), now());
            }
            return new Launches.From(side.place, of.time, onward(paths.track(ref)) ? now() : of.time);
        }

        /**
         * Vrai si elle repart de maintenant, et non du choc : l'heure a sauté depuis, elle est déjà repartie du passé
         * autant de fois qu'elle le peut, ou l'heure n'avance plus d'un choc au suivant. La réponse n'y change rien tant
         * qu'elle n'est pas faite : toutes ses actions sur une même chose partent du même instant.
         */
        private boolean onward(@Nullable Track track) {
            int most = SpaceConfig.COLLISIONS_MAX_BOUNCES.get();
            return track == null || of.era != collisions.era()
                    || most > 0 && track.answers >= most && of.time < track.answered || track.left(of.pair, of.time);
        }

        /** Vrai si cette chose du choc a changé de route depuis : on la laisse là où on l'a mise. */
        private boolean leftAlone(Ref ref) {
            if (!late.contains(ref)) {
                return false;
            }
            EriniumSpace.LOGGER.debug("{} has changed its way since it met something at {}: the answer leaves it there", ref,
                    of.time);
            return true;
        }

        /** Fait une action dans son propre lot : refusée, elle est sautée et ne laisse rien d'à moitié fait. */
        private boolean attempt(BooleanSupplier action) {
            try {
                return space.simulation().store().batch(false, () -> action.getAsBoolean());
            } catch (SpaceRefusedException | Launches.Loop e) {
                EriniumSpace.LOGGER.debug("Part of the answer to a meeting was refused: {}", e.getMessage());
                return false;
            }
        }

        private boolean route(Ref ref, Predicate<Launches.From> action) {
            Launches.From from = leftAlone(ref) ? null : from(ref);
            if (from == null || !attempt(() -> action.test(from))) {
                return false;
            }
            if (launches.flying(ref)) {
                pushed.add(ref);
            } else {
                moved.put(ref, from.since());
            }
            return true;
        }

        private boolean attach(Ref ref, Ref to, Launches.From from) {
            // Ce qui porte a pu bouger depuis : c'est où étaient les deux à l'instant du choc qui compte.
            Pose holder = of.era == collisions.era() ? paths.pose(to, from.time(), true) : null;
            return holder == null || ref.equals(to) || !holder.position().system().equals(from.place().system())
                    ? launches.attach(ref, to, from) : launches.attach(ref, to, holder, from.place());
        }

        private void take(Ref ref, Vec3d velocity, boolean stopping) {
            if (route(ref, from -> launches.launch(ref, from, velocity, stopping, after::add))) {
                taken.put(ref, new Taken(of.time, velocity));
            }
        }

        private void bounce(double restitution) {
            if (of.contact.source == CollisionEvent.Source.AXION) {
                return;
            }
            Ref first = of.pair.first();
            Ref second = of.pair.second();
            if (leftAlone(first) || leftAlone(second)) {
                return;
            }
            // Ce que rien ne fera bouger, quelle que soit sa masse, renvoie tout.
            double one = launches.movable(first) ? collisions.mass(first).orElse(0) : Double.POSITIVE_INFINITY;
            double two = launches.movable(second) ? collisions.mass(second).orElse(0) : Double.POSITIVE_INFINITY;
            if (!(one > 0) || !(two > 0) || one == Double.POSITIVE_INFINITY && two == Double.POSITIVE_INFINITY) {
                EriniumSpace.LOGGER.debug("{} and {} do not bounce: a mass is not known, or neither can move", first,
                        second);
                return;
            }
            Vec3d mine = side(first).surface;
            Vec3d its = side(second).surface;
            Rebound rebound = Rebound.of(mine, one, its, two, of.contact.normal, restitution);
            if (rebound.impulse() > 0) {
                change(first, one, rebound.first().minus(mine));
                change(second, two, rebound.second().minus(its));
            }
        }

        private void change(Ref ref, double mass, Vec3d change) {
            if (mass == Double.POSITIVE_INFINITY) {
                return;
            }
            Side side = side(ref);
            if (launches.flying(ref)) {
                Vec3d arm = Sweep.between(side.place, of.contact.point);
                if (attempt(() -> launches.push(ref, change, mass, arm, after::add))) {
                    taken.put(ref, new Taken(of.time, side.velocity.plus(change)));
                    pushed.add(ref);
                }
            } else {
                take(ref, side.velocity.plus(change), true);
            }
        }
    }
}
