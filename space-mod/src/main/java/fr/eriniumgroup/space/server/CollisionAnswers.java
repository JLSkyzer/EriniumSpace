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
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.server.Paths.Track;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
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
import javax.annotation.Nullable;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

/**
 * Dit aux mods ce que {@link Collisions} a trouvé, et fait ce qu'ils en décident. Rien n'est dit pendant un regard : un
 * mod peut alors tout changer, sans rien déranger de ce qu'on parcourt.
 *
 * <p>Un choc s'apprend à la fin d'un pas, mais a eu lieu au milieu : la réponse part de ce moment-là, et ce que la chose
 * aurait rencontré ensuite sur son ancienne route est oublié. Fil du serveur seulement.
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

    /** Un choc. */
    record Contact(SpacePos point, Vec3d normal, Vec3d relative, double speed, OptionalDouble energy,
            CollisionEvent.Source source, boolean coarse, Side first, Side second) {
    }

    /** Ce qui est à dire ; {@code contact} nul pour une approche. */
    private record Found(double time, long era, long order, Pair<Ref> pair, @Nullable Contact contact, double radius,
            boolean entering, double gap) {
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
    private long order;
    /** Pendant qu'on dit : depuis quand chacune n'est plus sur la route où l'on a trouvé la suite. */
    private final Map<Ref, Double> left = new HashMap<>();
    /** Les mêmes, quand cette route est effacée depuis une heure passée : même les approches n'ont pas eu lieu. */
    private final Map<Ref, Double> undone = new HashMap<>();
    /** La vitesse que chacune vient de prendre : elle peut toucher deux choses au même instant. */
    private final Map<Ref, Taken> taken = new HashMap<>();

    CollisionAnswers(SpaceServer space, Collisions collisions, Paths paths) {
        this.space = space;
        this.collisions = collisions;
        this.paths = paths;
        this.launches = new Launches(space);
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

    void tell() {
        if (found.isEmpty()) {
            return;
        }
        List<Found> now = found;
        found = new ArrayList<>();
        now.sort(Comparator.comparingDouble(Found::time).thenComparingLong(Found::order));
        left.clear();
        undone.clear();
        taken.clear();
        for (Found one : now) {
            if (one.contact == null) {
                near(one);
            } else {
                met(one);
            }
        }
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
            left.merge(one.pair.first(), one.time, Math::min);
        }
        if (place(one.pair.second()) != second) {
            left.merge(one.pair.second(), one.time, Math::min);
            changed = true;
        }
        return changed;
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
                contact.relative, contact.speed, contact.energy, contact.source, contact.coarse);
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
        doing.moved.forEach((ref, since) -> {
            left.merge(ref, one.time, Math::min);
            // Écrite maintenant, sa route vaut depuis le choc : ce qu'elle y a déjà croisé est à regarder.
            if (since < now() && !doing.removed.contains(ref) && paths.redate(ref, since)) {
                undone.merge(ref, since, Math::min);
                Track track = paths.track(ref);
                track.answers = since >= track.answered ? 1 : track.answers + 1;
                track.answered = now();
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
        /** Ce qui touche à un monde, et ne se défait pas : une fois le reste acquis. */
        private final List<Runnable> after = new ArrayList<>();

        private Answer(Found of) {
            this.of = of;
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
            Track track = paths.track(ref);
            int most = SpaceConfig.COLLISIONS_MAX_BOUNCES.get();
            boolean late = of.era != collisions.era() || track == null
                    || most > 0 && track.answers >= most && of.time < track.answered;
            if (late && track != null) {
                track.answers = 0;
            }
            return new Launches.From(side.place, of.time, late ? now() : of.time);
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
            Launches.From from = from(ref);
            if (from == null || !attempt(() -> action.test(from))) {
                return false;
            }
            moved.put(ref, from.since());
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
            double one = collisions.mass(first).orElse(0);
            double two = collisions.mass(second).orElse(0);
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
            boolean flying = Places.uuid(ref).flatMap(id -> space.vessels().record(id))
                    .filter(vessel -> vessel.state() instanceof VesselState.Flying).isPresent();
            if (flying) {
                Vec3d arm = Sweep.between(side.place, of.contact.point);
                attempt(() -> launches.push(ref, change, mass, arm, after::add));
            } else {
                take(ref, side.velocity.plus(change), true);
            }
        }
    }
}
