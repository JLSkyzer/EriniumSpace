package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.collisions.Course;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.fleet.Flight;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.spatial.SpatialIndex;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.spatialindex.FrameIndex;
import fr.eriniumgroup.space.core.universe.SpaceContext;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import javax.annotation.Nullable;

/**
 * Où chaque chose a été depuis que le dernier qui guette l'a regardée. Les registres ne disent que ce qui vient de
 * changer, et l'index ne connaît que maintenant : pour juger un tick passé, il faut la route de chacun. Vide tant que
 * personne ne guette. Fil du serveur seulement.
 *
 * <p>Une chose suit la loi écrite pour elle, et sa route est alors exacte à tout instant ; écrite ailleurs, elle a sauté
 * et n'a fait aucun chemin. Seuls un engin en vol, et ce qu'un mod place lui-même en disant sa vitesse, font un chemin
 * d'une place à la suivante.
 */
final class Paths {
    /** De combien un mod peut se tromper sur la vitesse de ce qu'il place, avant qu'un déplacement soit un saut. */
    private static final double TOLD = 2;
    /** Le même en mètres, pour ce qui ne bouge presque pas. */
    private static final double CREEP = 1e-3;
    /** Les contextes gardés au plus : ils ne servent que le temps d'un tick. */
    private static final int CONTEXTS = 256;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Map<Ref, Track> tracks = new HashMap<>();
    /** Ce qui est accroché à une chose, de près : si elle saute, tout saute avec elle. */
    private final Map<Ref, Set<Ref>> carried = new HashMap<>();
    /** Celles dont la route n'est pas d'une seule tenue. */
    private final Set<Ref> restless = new HashSet<>();
    /** Les heures où l'une d'elles a changé de route, pour ce qui dépend on ne sait de quoi. */
    private final TreeSet<Double> turns = new TreeSet<>();
    /** Celles qui ont sauté depuis la dernière fois qu'on a rangé leurs anciennes places. */
    private final Set<Ref> jumped = new LinkedHashSet<>();
    /** Celles qu'un mod a conduites ailleurs depuis le dernier relevé : au suivant, on saura en combien de temps. */
    private final Set<Ref> driven = new LinkedHashSet<>();
    /** Où étaient, avant de sauter, celles que l'index ne sait plus trouver là ; et l'heure de ce saut. */
    private final SpatialIndex ghosts = FrameIndex.FACTORY.create();
    private final Map<Ref, Double> ghostly = new HashMap<>();
    private final Map<Moment, SpaceContext> contexts = new HashMap<>();
    private final SpaceContext.Places before = new Then(true);
    private final SpaceContext.Places after = new Then(false);
    private boolean awake;
    private boolean gliding;
    /** L'univers tel que les choses l'ont traversé : le nouveau n'est pris qu'une fois l'ancien jugé. */
    private Universe sky;
    /** L'heure du tick d'avant : ce qui vole a fait son chemin depuis elle. */
    private double last;
    /** Compte ce qui a changé ; {@link #sequence} numérote en plus ce qui a été regardé. */
    private long writes;
    private long sequence;

    Paths(SpaceServer space) {
        this.space = space;
    }

    /** Une heure, et de quel côté d'un saut de cette heure on se tient. */
    private record Moment(double time, boolean before) {
    }

    /** Une chose suivie. */
    static final class Track {
        final Ref ref;
        Course<Stand> course;
        /** Ce dont elle est faite pour les chocs, relu seulement une fois sa route d'avant jugée ; nul : pas encore demandé. */
        @Nullable
        Profiles.Known known;
        /** L'heure depuis laquelle elle est ainsi faite. */
        double fresh = Double.NEGATIVE_INFINITY;
        /** Sa route a été récrite depuis cette heure passée, et le numéro de cette réécriture ; l'infini : non. */
        double revisedFrom = Double.POSITIVE_INFINITY;
        long revised;
        /** Le numéro de la dernière écriture de sa place. */
        long written;
        /** Combien de réponses de suite l'ont fait repartir du passé, et l'heure où la dernière a été donnée. */
        int answers;
        double answered = Double.NEGATIVE_INFINITY;
        boolean gone;

        private Track(Ref ref, double birth, Stand stand) {
            this.ref = ref;
            this.course = new Course<>(birth, stand);
        }

        /** {@return depuis quand on peut juger sa route telle qu'elle est} */
        double since() {
            return Math.max(fresh, course.birth());
        }
    }

    /** Ce qui place une chose : une loi, l'état d'un véhicule, ou la pose que dit un mod. Deux mêmes n'en font qu'un. */
    final class Stand {
        /** Un ancrage, un état, une pose ; {@code this} : nulle part. */
        private final Object what;
        private final Ref ref;
        @Nullable
        private final FleetVessel vessel;
        private Function<MotionContext, Pose> law;
        private boolean read;
        private Ref around;
        private Ref left;
        private Ref goal;

        private Stand(Ref ref, @Nullable Object what, @Nullable FleetVessel vessel) {
            this.ref = ref;
            this.what = what == null ? "nowhere" : what;
            this.vessel = vessel;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Stand stand && what.equals(stand.what);
        }

        @Override
        public int hashCode() {
            return what.hashCode();
        }

        @Nullable
        VesselState.Flying flying() {
            return what instanceof VesselState.Flying flying ? flying : null;
        }

        boolean landed() {
            return what instanceof VesselState.Landed;
        }

        /** Vrai si elle suit une loi du moteur : sa vitesse à tout instant est exacte. */
        boolean lawful() {
            return what instanceof Anchor anchor && types.motions().neverTurns(anchor.motion().type());
        }

        /** Vrai si sa route ne dépend que d'elle et de ce qui la porte. */
        private boolean plain() {
            return !(what instanceof VesselState.Travelling) && !(what instanceof VesselState.Parked && around() == null)
                    && (!(what instanceof Anchor) || lawful());
        }

        /** Vrai si elle est accrochée à ce qui la porte, sans jamais bouger par rapport à lui. */
        private boolean held() {
            return what instanceof VesselState.Parked
                    || what instanceof Anchor anchor && anchor.motion().type().equals(Motion.FIXED);
        }

        /** Ce qui la porte, {@code null} si on ne le sait pas. */
        @Nullable
        Ref around() {
            if (what instanceof Anchor anchor) {
                return anchor.around();
            }
            if (what instanceof VesselState.Flying flying) {
                return flying.around();
            }
            if (what instanceof VesselState.Landed landed) {
                return Ref.body(landed.body());
            }
            places();
            return around;
        }

        /** Pour un trajet : le lieu quitté et celui où l'on va, quand ce sont des choses. */
        private void places() {
            if (read) {
                return;
            }
            read = true;
            if (what instanceof VesselState.Parked parked) {
                around = thing(parked.at());
            } else if (what instanceof VesselState.Travelling leg) {
                left = leg.from().map(this::thing).orElse(null);
                goal = thing(leg.to());
            }
        }

        @Nullable
        private Ref thing(Destination place) {
            DestinationType type = types.destinationTypes.get(place.type()).orElse(null);
            return type == null ? null : ModCalls.askOften("destination " + place.type(), Optional.<Anchor>empty(),
                    () -> type.anchor(place.key(), space.places().context(now()))).map(Anchor::around).orElse(null);
        }

        boolean boundFor(Set<Ref> others) {
            places();
            return left != null && others.contains(left) || goal != null && others.contains(goal);
        }

        @Nullable
        private Pose pose(MotionContext context) {
            if (what instanceof Pose pose) {
                return pose;
            }
            if (what instanceof Anchor anchor) {
                if (law == null) {
                    law = space.laws().of(ref, anchor);
                }
                return ModCalls.askOften("motion " + anchor.motion().type(), null, () -> law.apply(context));
            }
            return vessel == null ? null
                    : Flight.pose(vessel, context, types.motions(), space.places()::leg).orElse(null);
        }
    }

    // Ce qui change

    /** {@return ce qui place cette chose maintenant} Demander sa pose à un mod attend le prochain relevé. */
    private Stand stand(Ref ref, boolean sample) {
        if (ref.kind().equals(Ref.VESSEL)) {
            FleetVessel vessel = Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
            if (vessel == null) {
                return new Stand(ref, null, null);
            }
            if (sample && placedByMod(ref, vessel)) {
                return new Stand(ref, space.places().context(now()).poseOf(ref).orElse(null), vessel);
            }
            VesselState state = vessel.state();
            return new Stand(ref, state instanceof VesselState.Free free ? free.anchor()
                    : state instanceof VesselState.Custom custom ? custom.anchor()
                    : state instanceof VesselState.Driven driven ? driven.pose() : state, vessel);
        }
        return new Stand(ref, space.feeder().anchorOf(ref), null);
    }

    private boolean placedByMod(Ref ref, FleetVessel vessel) {
        return space.vessels().selfPlaced(vessel.id()) && !(vessel.state() instanceof VesselState.Flying);
    }

    boolean awake() {
        return awake;
    }

    /** Quelqu'un guette : à partir de maintenant, on retient où va chaque chose. */
    void wake() {
        if (!awake) {
            awake = true;
            last = now();
            sky = space.universe().universe();
            space.feeder().all().forEach(ref -> follow(ref, Double.NEGATIVE_INFINITY, true));
        }
    }

    /** Plus personne ne guette. */
    void sleep() {
        awake = false;
        tracks.clear();
        carried.clear();
        restless.clear();
        turns.clear();
        jumped.clear();
        driven.clear();
        ghosts.clear();
        ghostly.clear();
        contexts.clear();
    }

    /** @param sample vrai si l'on peut demander maintenant à un mod où est ce qu'il place */
    private void follow(Ref ref, double birth, boolean sample) {
        if (ref.kind().equals(Ref.BODY)) {
            // L'univers sait où il a été : sa route n'est pas à retenir.
            tracks.put(ref, new Track(ref, birth, new Stand(ref, null, null)));
            return;
        }
        Stand stand = space.feeder().asking(() -> stand(ref, sample));
        tracks.put(ref, new Track(ref, birth, stand));
        hang(ref, null, stand);
    }

    /** Pendant cette durée, ce que le vol écrit est un chemin parcouru, et non un saut. */
    void gliding(Runnable flight) {
        gliding = true;
        try {
            flight.run();
        } finally {
            gliding = false;
        }
    }

    /** Cette chose a été créée, écrite ou retirée. */
    void changed(Ref ref, boolean gone) {
        writes++;
        contexts.clear();
        Track track = tracks.get(ref);
        if (track != null) {
            track.gone = gone;
        }
        if (gone) {
            return;
        }
        if (track == null) {
            follow(ref, now(), false);
            return;
        }
        if (ref.kind().equals(Ref.BODY)) {
            return;
        }
        if (ref.kind().equals(Ref.VESSEL)) {
            FleetVessel vessel = Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
            if (vessel != null && placedByMod(ref, vessel)) {
                return;
            }
            if (vessel != null && vessel.state() instanceof VesselState.Driven) {
                if (!stand(ref, false).equals(track.course.last())) {
                    track.written = ++sequence;
                }
                driven.add(ref);
                return;
            }
            driven.remove(ref);
        }
        write(track, stand(ref, false), gliding);
    }

    private void write(Track track, Stand next, boolean way) {
        double now = now();
        Stand previous = track.course.last();
        if (next.equals(previous)) {
            return;
        }
        writes++;
        track.written = ++sequence;
        if (way || onItsWay(previous, next, now)) {
            track.course.glide(last, now, next);
        } else if (track.course.write(now, next)) {
            jumped.add(track.ref);
        }
        if (track.course.size() > 1) {
            restless.add(track.ref);
            turns.add(now);
        }
        hang(track.ref, previous, next);
    }

    /** Un mod qui place lui-même une chose l'a-t-il fait avancer, ou l'a-t-il mise ailleurs ? Sa vitesse le dit. */
    private boolean onItsWay(Stand from, Stand to, double now) {
        if (!(from.what instanceof Pose a) || !(to.what instanceof Pose b)
                || !a.position().system().equals(b.position().system())) {
            return false;
        }
        double fastest = Math.max(a.velocity().length(), b.velocity().length());
        return Sweep.between(a.position(), b.position()).length() <= TOLD * fastest * (now - last) + CREEP;
    }

    private void hang(Ref ref, @Nullable Stand from, Stand to) {
        Ref old = from == null ? null : from.around();
        Ref now = to.around();
        if (old != null && !old.equals(now)) {
            carried.computeIfPresent(old, (same, things) -> {
                things.remove(ref);
                return things.isEmpty() ? null : things;
            });
        }
        if (now != null && !now.equals(old) && !now.kind().equals(Ref.BODY) && !now.kind().equals(Ref.SYSTEM)) {
            carried.computeIfAbsent(now, same -> new LinkedHashSet<>()).add(ref);
        }
    }

    /** La dernière place de cette chose vaut en fait depuis cette heure, au milieu du tick. */
    boolean redate(Ref ref, double time) {
        Track track = tracks.get(ref);
        if (track == null || !track.course.redate(now(), time)) {
            return false;
        }
        contexts.clear();
        turns.add(time);
        restless.add(ref);
        return true;
    }

    /** Un tick commence : ce que les mods placent eux-mêmes est relevé. */
    void sample() {
        contexts.clear();
        Set<Ref> placed = new LinkedHashSet<>(driven);
        driven.clear();
        space.vessels().selfPlaced(placed::add);
        for (Ref ref : placed) {
            Track track = tracks.get(ref);
            if (track != null) {
                space.feeder().moved(ref);
                write(track, space.feeder().asking(() -> stand(ref, true)), false);
            }
        }
    }

    /** Un tick finit : ce qui vole fera son chemin depuis maintenant. */
    void finish() {
        last = now();
    }

    /** L'heure a sauté : chacun est où il est, sans rien avoir parcouru. */
    void reset() {
        last = now();
        writes++;
        contexts.clear();
        restless.clear();
        turns.clear();
        jumped.clear();
        ghosts.clear();
        ghostly.clear();
        for (Track track : tracks.values()) {
            // Née, ou faite ainsi, à une heure qui est peut-être encore à venir.
            track.course = new Course<>(Double.NEGATIVE_INFINITY, track.course.last());
            track.fresh = Double.NEGATIVE_INFINITY;
            track.answered = Double.NEGATIVE_INFINITY;
            track.revisedFrom = Double.POSITIVE_INFINITY;
            track.revised = 0;
        }
    }

    /** Tout a pu changer sans être dit : chaque chose est relue. {@return celles qui n'existent plus} */
    List<Ref> reread() {
        sky = space.universe().universe();
        Set<Ref> there = new HashSet<>(space.feeder().all());
        // Une loi a pu changer sous le même nom.
        tracks.values().forEach(track -> track.course.last().law = null);
        there.forEach(ref -> changed(ref, false));
        tracks.values().forEach(track -> track.gone = !there.contains(track.ref));
        return tracks.keySet().stream().filter(ref -> !there.contains(ref)).toList();
    }

    /** L'univers a changé : les astres sont ailleurs. */
    void universeChanged(Universe snapshot) {
        sky = snapshot;
        writes++;
        contexts.clear();
    }

    void drop(Ref ref) {
        Track track = tracks.remove(ref);
        if (track != null) {
            hang(ref, track.course.last(), new Stand(ref, null, null));
        }
        restless.remove(ref);
        jumped.remove(ref);
        driven.remove(ref);
        if (ghostly.remove(ref) != null) {
            ghosts.remove(ref);
        }
    }

    /** Combien de fois quelque chose a changé. */
    long writes() {
        return writes;
    }

    /** Un numéro plus grand que celui de tout ce qui a été écrit ou numéroté jusqu'ici. */
    long stamp() {
        return ++sequence;
    }

    /** {@return combien de choses sont suivies} */
    int size() {
        return tracks.size();
    }

    @Nullable
    Track track(Ref ref) {
        return tracks.get(ref);
    }

    /**
     * Plus personne ne regardera avant cette heure : les places d'avant s'oublient, et celles dont on aura encore besoin
     * se rangent.
     */
    void settle(double oldest) {
        restless.removeIf(ref -> {
            Track track = tracks.get(ref);
            if (track == null) {
                return true;
            }
            track.course.forget(oldest);
            return track.course.size() == 1;
        });
        turns.headSet(oldest, true).clear();
        ghostly.entrySet().removeIf(ghost -> {
            if (ghost.getValue() > oldest) {
                return false;
            }
            ghosts.remove(ghost.getKey());
            return true;
        });
        Set<Ref> moved = new LinkedHashSet<>();
        jumped.forEach(ref -> withCarried(ref, moved));
        jumped.clear();
        for (Ref ref : moved) {
            haunt(ref, oldest);
        }
    }

    private void withCarried(Ref ref, Set<Ref> into) {
        List<Ref> next = new ArrayList<>(List.of(ref));
        for (int i = 0; i < next.size(); i++) {
            if (into.add(next.get(i))) {
                next.addAll(carried.getOrDefault(next.get(i), Set.of()));
            }
        }
    }

    /** Range l'ancienne place d'une chose, là où quelqu'un qui est en retard pourrait encore l'avoir rencontrée. */
    private void haunt(Ref ref, double oldest) {
        Track track = tracks.get(ref);
        double until = track == null ? oldest : jumped(ref);
        if (track == null || !(until > oldest)) {
            return;
        }
        Ref frame = root(ref, oldest);
        List<Double> times = new ArrayList<>(List.of(oldest));
        turns(ref, oldest, until, times::add);
        times.add((oldest + until) / 2);
        times.add(until);
        times.sort(null);
        Vec3d first = null;
        Vec3d previous = null;
        double reach = 0;
        double longest = 0;
        for (double time : times) {
            Vec3d local = between(frame, ref, time, time > oldest);
            if (local == null) {
                continue;
            }
            first = first == null ? local : first;
            reach = Math.max(reach, local.minus(first).length());
            longest = previous == null ? longest : Math.max(longest, local.minus(previous).length());
            previous = local;
        }
        if (first != null) {
            Profiles.Known known = known(track);
            ghosts.put(new SpatialIndex.Entry(ref, frame, first, grown(reach + longest
                    + (known == null ? 0 : known.reach()))));
            ghostly.put(ref, until);
        }
    }

    /** Un rayon, élargi de ce que l'arrondi peut lui prendre. */
    static double grown(double radius) {
        return radius * (1 + 1e-9) + 1;
    }

    /** Ce dont cette chose est faite, tel qu'on s'en sert pour les chocs ; {@code null} si elle n'existe plus. */
    @Nullable
    Profiles.Known known(Track track) {
        if (track.known == null) {
            track.known = space.feeder().known(track.ref);
        }
        return track.known;
    }

    /** Ce qui a pu toucher une boule avant de sauter ailleurs. */
    void ghosts(SpacePos centre, double radius, SpatialIndex.Frames frames, Consumer<Ref> found) {
        if (!ghostly.isEmpty()) {
            ghosts.near(centre, radius, frames, found);
        }
    }

    // Où elles étaient

    private double now() {
        return space.simulation().clock().time();
    }

    /** Où est chaque chose à une heure passée, d'un côté ou de l'autre d'un saut. */
    private final class Then implements SpaceContext.Places {
        private final boolean early;

        Then(boolean early) {
            this.early = early;
        }

        @Override
        public Optional<Pose> ref(Ref ref, MotionContext context) {
            Track track = tracks.get(ref);
            if (track == null) {
                return space.places().ref(ref, context);
            }
            Course.Spot<Stand> spot = track.course.at(context.time(), early);
            Pose from = spot.from().pose(context);
            if (from == null || spot.to() == null) {
                return Optional.ofNullable(from);
            }
            Pose to = spot.to().pose(context);
            if (to == null || !to.position().system().equals(from.position().system())) {
                return Optional.of(from);
            }
            return Optional.of(new Pose(from.position().plus(Sweep.between(from.position(), to.position())
                    .scale(spot.part())), to.orientation(), to.velocity(), to.angularVelocity()));
        }

        @Override
        public Optional<Pose> destination(Destination destination, MotionContext context) {
            return space.places().destination(destination, context);
        }
    }

    MotionContext context(double time, boolean early) {
        if (contexts.size() >= CONTEXTS) {
            contexts.clear();
        }
        return contexts.computeIfAbsent(new Moment(time, early), moment -> new SpaceContext(
                sky, time, early ? before : after).remembering());
    }

    /** {@return où était cette chose à cette heure, {@code null} si elle n'avait pas de place} */
    @Nullable
    Pose pose(Ref ref, double time, boolean early) {
        return space.feeder().asking(() -> context(time, early).poseOf(ref).orElse(null));
    }

    /** {@return du repère à la chose, {@code null} si l'un des deux n'avait pas de place, ou dans deux systèmes} */
    @Nullable
    Vec3d between(Ref frame, Ref ref, double time, boolean early) {
        Pose at = pose(ref, time, early);
        Pose from = at == null ? null : pose(frame, time, early);
        return from == null || !from.position().system().equals(at.position().system()) ? null
                : Sweep.between(from.position(), at.position());
    }

    /** Une chose, puis ce qui la porte à cette heure, jusqu'au bout. */
    private void chain(Ref ref, double time, boolean early, Consumer<Track> each) {
        Set<Ref> seen = new HashSet<>();
        Ref next = ref;
        while (next != null && seen.add(next)) {
            Track track = tracks.get(next);
            if (track == null || next.kind().equals(Ref.BODY)) {
                return;
            }
            each.accept(track);
            next = track.course.at(time, early).from().around();
        }
    }

    /** L'astre ou le système autour duquel tout cela tournait à cette heure. */
    Ref root(Ref ref, double time) {
        List<Track> chain = new ArrayList<>();
        chain(ref, time, false, chain::add);
        Ref frame = chain.isEmpty() ? ref : chain.get(chain.size() - 1).course.at(time, false).from().around();
        if (frame != null && (frame.kind().equals(Ref.BODY) || frame.kind().equals(Ref.SYSTEM))) {
            return frame;
        }
        Pose at = pose(ref, time, false);
        return at == null ? ref : Ref.system(at.position().system());
    }

    /** Les heures, strictement entre ces deux-là, où sa route ou celle de ce qui la porte a changé. */
    void turns(Ref ref, double from, double to, DoubleConsumer each) {
        if (restless.isEmpty()) {
            return;
        }
        boolean[] plain = {true};
        chain(ref, to, true, track -> {
            track.course.turns(from, to, each);
            plain[0] &= track.course.last().plain();
        });
        chain(ref, from, false, track -> {
            track.course.turns(from, to, each);
            plain[0] &= track.course.at(from, false).from().plain();
        });
        if (!plain[0]) {
            turns.subSet(from, false, to, false).forEach(each::accept);
        }
    }

    /** {@return la première heure après celle-ci où elle a sauté, ou ce qui la porte ; l'infini si elle ne l'a pas fait} */
    double jump(Ref ref, double after) {
        double[] first = {Double.POSITIVE_INFINITY};
        if (!restless.isEmpty()) {
            chain(ref, after, false, track -> first[0] = Math.min(first[0], track.course.jump(after)));
        }
        return first[0];
    }

    /** {@return la dernière heure où elle a sauté, ou ce qui la porte ; moins l'infini si elle ne l'a pas fait} */
    double jumped(Ref ref) {
        double[] latest = {Double.NEGATIVE_INFINITY};
        if (!restless.isEmpty()) {
            chain(ref, Double.POSITIVE_INFINITY, false,
                    track -> latest[0] = Math.max(latest[0], track.course.jumped()));
        }
        return latest[0];
    }

    /**
     * {@return la vitesse de cette chose à cette heure, dans les axes du système ; {@code null} si sa loi ne la dit pas}
     *
     * @param point d'où on la regarde : un point qui tourne avec elle
     */
    @Nullable
    Vec3d velocity(Ref ref, double time, boolean early, SpacePos point) {
        boolean[] lawful = {true};
        if (!ref.kind().equals(Ref.BODY)) {
            chain(ref, time, early, track -> lawful[0] &= track.course.at(time, early).from().lawful());
        }
        Pose at = lawful[0] ? pose(ref, time, early) : null;
        if (at == null || !at.position().system().equals(point.system())) {
            return null;
        }
        return at.velocity().plus(at.angularVelocity().cross(Sweep.between(at.position(), point)));
    }

    /**
     * De combien l'index doit élargir la place de maintenant pour tenir aussi celles qu'une chose a eues depuis cette
     * heure, quand rien ne dit sa vitesse.
     */
    double trail(Ref ref, Ref frame, Vec3d local, double oldest) {
        double now = now();
        double from = Math.max(oldest, Math.max(jumped(ref), jumped(frame)));
        if (!awake || !(from < now) || !tracks.containsKey(ref)) {
            return 0;
        }
        List<Double> times = new ArrayList<>(List.of(from, (from + now) / 2));
        tracks.get(ref).course.turns(from, now, times::add);
        times.sort(Double::compare);
        double reach = 0;
        double longest = 0;
        Vec3d next = local;
        for (int i = times.size() - 1; i >= 0; i--) {
            Vec3d then = between(frame, ref, times.get(i), false);
            if (then != null) {
                reach = Math.max(reach, then.minus(local).length());
                longest = Math.max(longest, then.minus(next).length());
                next = then;
            }
        }
        return reach + longest;
    }

    // Qui tient à qui

    /** Vrai si l'une est accrochée à l'autre, ou toutes deux à la même, ou si l'une va chez l'autre ou en vient. */
    boolean attached(Ref one, Ref other, double time, boolean early) {
        Set<Ref> mine = holders(one, time, early);
        Set<Ref> theirs = holders(other, time, early);
        if (mine == null || theirs == null || mine.stream().anyMatch(theirs::contains)) {
            return true;
        }
        return boundFor(one, time, early, theirs) || boundFor(other, time, early, mine);
    }

    private boolean boundFor(Ref ref, double time, boolean early, Set<Ref> others) {
        Track track = tracks.get(ref);
        return track != null && track.course.at(time, early).from().boundFor(others);
    }

    /** Cette chose et ce à quoi elle est accrochée, de proche en proche ; {@code null} : posée dans un monde. */
    @Nullable
    private Set<Ref> holders(Ref ref, double time, boolean early) {
        Set<Ref> holders = new LinkedHashSet<>();
        Ref next = ref;
        while (next != null && !next.kind().equals(Ref.SYSTEM) && (next.equals(ref) || !next.kind().equals(Ref.BODY))
                && holders.add(next)) {
            Track track = tracks.get(next);
            Stand stand = track == null || next.kind().equals(Ref.BODY) ? null : track.course.at(time, early).from();
            if (stand != null && stand.landed()) {
                return null;
            }
            next = stand != null && stand.held() ? stand.around() : null;
        }
        return holders;
    }

    /** {@return où ce véhicule volait à cette heure, {@code null} s'il ne volait pas} */
    @Nullable
    VesselState.Flying flying(Ref ref, double time, boolean early) {
        Track track = ref.kind().equals(Ref.VESSEL) ? tracks.get(ref) : null;
        if (track == null) {
            return null;
        }
        Course.Spot<Stand> spot = track.course.at(time, early);
        return (spot.to() == null ? spot.from() : spot.to()).flying();
    }
}
