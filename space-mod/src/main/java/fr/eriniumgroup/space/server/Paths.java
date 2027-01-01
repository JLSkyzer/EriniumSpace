package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.collisions.Course;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Où chaque chose a été depuis que le dernier qui guette l'a regardée. Les registres ne disent que ce qui vient de
 * changer, et l'index ne connaît que maintenant : pour juger un tick passé, il faut la route de chacun. Vide tant que
 * personne ne guette. Fil du serveur seulement.
 *
 * <p>Une chose suit la loi écrite pour elle, et sa route est alors exacte à tout instant ; écrite ailleurs, elle a sauté
 * et n'a fait aucun chemin. Seuls un engin en vol, et ce qu'un mod place lui-même en disant que c'est un trajet, ou en
 * disant une vitesse qui l'explique, font un chemin d'une place à la suivante.
 */
final class Paths {
    /** En mètres : de combien ce qui ne bouge presque pas peut s'écarter d'où sa vitesse le menait, sans avoir sauté. */
    private static final double CREEP = 1e-3;
    /** Ce que valent, par mètre depuis l'origine du système, les arrondis d'une place que plusieurs lois ont calculée. */
    private static final double BLUR = 1e-13;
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
    /** Celles qu'un mod a placées depuis le dernier relevé : au suivant, on saura en combien de temps. */
    private final Map<Ref, Placed> driven = new LinkedHashMap<>();
    /** Où étaient, avant de sauter, celles que l'index ne sait plus trouver là ; et l'heure de ce saut. */
    private final SpatialIndex ghosts = FrameIndex.FACTORY.create();
    private final Map<Ref, Double> ghostly = new HashMap<>();
    private final Map<Moment, SpaceContext> contexts = new HashMap<>();
    private final SpaceContext.Places before = new Then(true);
    private final SpaceContext.Places after = new Then(false);
    private boolean awake;
    private boolean gliding;
    /** La chose qu'un mod est en train de placer lui-même, et ce qu'il dit de son chemin. */
    private Ref placing;
    private Displacement said;
    /** Les univers que les choses ont traversés, du plus ancien à celui de maintenant ; vide tant que personne ne guette. */
    private final List<Sky> skies = new ArrayList<>(1);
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

    /** L'univers depuis cette heure. */
    private record Sky(double since, Universe universe) {
    }

    /**
     * Une place qu'un mod a donnée lui-même.
     *
     * @param how ce qu'il dit du chemin, {@code null} s'il n'en dit rien
     */
    private record Placed(@Nullable Displacement how, Stand at) {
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
        /** Le numéro de la dernière écriture de sa place, et l'heure où elle a été donnée, même inchangée. */
        long written;
        double placed;
        /** Combien de réponses de suite l'ont fait repartir du passé, et l'heure où la dernière a été donnée. */
        int answers;
        double answered = Double.NEGATIVE_INFINITY;
        /** L'heure passée d'où la dernière l'a fait repartir, et les paires pour lesquelles c'était de cette heure-là. */
        private double departed = Double.NaN;
        private Set<Pair<Ref>> departures = Set.of();
        /** L'heure où l'on a donné une vitesse à son corps, en vol : sa route n'en dit rien. Indéfinie : jamais. */
        double pushed = Double.NaN;
        boolean gone;

        private Track(Ref ref, double birth, Stand stand, double now) {
            this.ref = ref;
            this.course = new Course<>(birth, stand);
            this.placed = now;
        }

        /** Une réponse au choc de cette paire la fait repartir de cette heure passée. */
        void leave(Pair<Ref> pair, double time) {
            if (time != departed) {
                departures = new HashSet<>();
                departed = time;
            }
            departures.add(pair);
        }

        /**
         * Vrai si elle est déjà repartie de cette heure exacte pour cette même paire : elles se sont quittées puis
         * retrouvées en moins de temps que l'heure ne sait en compter.
         */
        boolean left(Pair<Ref> pair, double time) {
            return time == departed && departures.contains(pair);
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
        /** Si elle vient là par un chemin : en combien de secondes un mod l'y a amenée ; zéro s'il ne le dit pas. */
        private double took;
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

        /** Vrai si quelqu'un la mène de place en place : chacune n'est qu'un point de sa route. */
        private boolean steered() {
            return what instanceof VesselState.Flying || what instanceof Pose;
        }

        boolean landed() {
            return what instanceof VesselState.Landed;
        }

        /** Vrai si elle suit une loi du moteur : sa vitesse à tout instant est exacte. */
        boolean lawful() {
            return what instanceof Anchor anchor && types.motions().neverTurns(anchor.motion().type());
        }

        /** Vrai si l'on sait à quelle vitesse elle vient là, quand un mod l'y amène. */
        private boolean paced() {
            return took > 0 && (what instanceof Pose || lawful());
        }

        /**
         * La vitesse de qui vient là : celle que dit le mod, à défaut celle qu'il lui faut ; à une loi s'ajoute ce dont il
         * déplace la chose en plus.
         *
         * @param there sa pose ici
         * @param way   d'où elle vient, jusqu'ici
         */
        private Vec3d pace(Pose there, Vec3d way) {
            if (!paced()) {
                return there.velocity();
            }
            Vec3d needed = way.scale(1 / took);
            return !(what instanceof Pose) ? there.velocity().plus(needed)
                    : there.velocity().length() > 0 ? there.velocity() : needed;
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

    /**
     * Quelqu'un guette : à partir de maintenant, on retient où va chaque chose.
     *
     * @param outdated reçoit celles qui ont changé depuis qu'on les a mesurées, quand personne ne le notait
     */
    void wake(Consumer<Ref> outdated) {
        if (!awake) {
            awake = true;
            last = now();
            skies.add(new Sky(Double.NEGATIVE_INFINITY, space.universe().universe()));
            Profiles profiles = space.feeder().profiles();
            space.feeder().all().forEach(ref -> {
                follow(ref, Double.NEGATIVE_INFINITY, true);
                if (profiles.outdated(ref)) {
                    outdated.accept(ref);
                } else {
                    // Ce dont elle est faite jusqu'ici, si on l'a demandé : elle peut changer avant qu'on la regarde.
                    tracks.get(ref).known = profiles.last(ref);
                }
            });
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
        skies.clear();
    }

    /** @param sample vrai si l'on peut demander maintenant à un mod où est ce qu'il place */
    private void follow(Ref ref, double birth, boolean sample) {
        Stand stand = space.feeder().asking(() -> stand(ref, sample));
        tracks.put(ref, new Track(ref, birth, stand, now()));
        hang(ref, null, stand);
    }

    /** Pendant cette écriture, un mod place lui-même cette chose ; {@code how} : ce qu'il dit de son chemin, s'il le dit. */
    <T> T placing(Ref ref, @Nullable Displacement how, Supplier<T> write) {
        placing = ref;
        said = how;
        try {
            return write.get();
        } finally {
            placing = null;
            said = null;
        }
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
        FleetVessel vessel = !ref.kind().equals(Ref.VESSEL) ? null
                : Places.uuid(ref).flatMap(id -> space.vessels().record(id)).orElse(null);
        boolean polled = vessel != null && placedByMod(ref, vessel);
        boolean given = ref.equals(placing);
        Displacement how = given ? said : null;
        Stand next = stand(ref, false);
        Placed waiting = driven.get(ref);
        if (polled && how == null || waiting != null && how == null && next.equals(waiting.at)) {
            // Autre chose d'elle a changé, pas sa place : celle que donne un mod se relève au prochain tick.
            return;
        }
        if (!gliding) {
            undoable(track, waiting);
        }
        boolean driving = vessel != null && vessel.state() instanceof VesselState.Driven;
        if (polled || how == Displacement.WAY || driving && how == null) {
            boolean elsewhere = !next.equals(track.course.last());
            if (elsewhere) {
                track.written = ++sequence;
            }
            if (given || elsewhere) {
                driven.put(ref, new Placed(how, next));
            }
            return;
        }
        driven.remove(ref);
        write(track, next, how);
        if (given) {
            track.placed = now();
        }
    }

    /**
     * Un lot abandonné lui rend aussi ce que le registre ne sait pas : sa route, l'heure où on l'a placée, et ce que le
     * prochain relevé devait en lire.
     */
    private void undoable(Track track, @Nullable Placed waiting) {
        Stand stood = track.course.last();
        double placed = track.placed;
        long written = track.written;
        space.simulation().store().onRollback(() -> {
            if (tracks.get(track.ref) != track) {
                return;
            }
            // Écrite puis rendue à la même heure, elle n'a pas bougé.
            write(track, stood, Displacement.JUMP);
            track.placed = placed;
            track.written = written;
            if (waiting == null) {
                driven.remove(track.ref);
            } else {
                driven.put(track.ref, waiting);
            }
        });
    }

    /** @param how ce qu'un mod dit du chemin qui mène là, {@code null} s'il n'en dit rien */
    private void write(Track track, Stand next, @Nullable Displacement how) {
        double now = now();
        Stand previous = track.course.last();
        if (next.equals(previous)) {
            return;
        }
        writes++;
        track.written = ++sequence;
        double took = Math.max(now - track.placed, now - last);
        if (gliding || how == Displacement.WAY && now > last && together(previous, next)
                || how == null && onItsWay(previous, next, track.placed, took)) {
            next.took = gliding ? 0 : took;
            track.course.glide(last, now, next);
        } else if (track.course.write(now, next)) {
            jumped.add(track.ref);
        }
        track.placed = now;
        contexts.clear();
        if (track.course.size() > 1) {
            restless.add(track.ref);
            turns.add(now);
        }
        hang(track.ref, previous, next);
    }

    /** Vrai si ces deux places sont maintenant dans le même système : sinon, aucun chemin ne mène de l'une à l'autre. */
    private boolean together(Stand from, Stand to) {
        MotionContext context = context(now(), false);
        Pose a = space.feeder().asking(() -> from.pose(context));
        Pose b = space.feeder().asking(() -> to.pose(context));
        return a != null && b != null && a.position().system().equals(b.position().system());
    }

    /**
     * Un mod qui place lui-même une chose l'a-t-il fait avancer, ou l'a-t-il mise ailleurs ? Les vitesses qu'il a dites
     * mènent quelque part, et c'est de ce chemin-là vu de l'astre qui domine, donc sans le mouvement de celui-ci, qu'on
     * accepte qu'elle s'écarte.
     *
     * @param placed l'heure où on l'avait placée avant
     * @param took   les secondes qu'elle a eues pour venir
     */
    private boolean onItsWay(Stand from, Stand to, double placed, double took) {
        double tolerance = SpaceConfig.COLLISIONS_PATH_TOLERANCE.get();
        if (!(tolerance > 0) || !(took > 0) || !(from.what instanceof Pose a) || !(to.what instanceof Pose b)
                || !a.position().system().equals(b.position().system())) {
            return false;
        }
        double now = now();
        Universe before = universe(placed, false);
        Ref frame = before.dominantBodyAt(a.position(), placed).map(body -> Ref.body(body.id()))
                .orElseGet(() -> Ref.system(a.position().system()));
        Pose start = before.poseOf(frame, placed).orElse(null);
        Pose end = universe(now, false).poseOf(frame, now).orElse(null);
        boolean carried = start != null && end != null
                && start.position().system().equals(end.position().system());
        Vec3d moved = carried ? Sweep.between(start.position(), end.position()) : Vec3d.ZERO;
        Vec3d leaving = carried ? a.velocity().minus(start.velocity()) : a.velocity();
        Vec3d coming = carried ? b.velocity().minus(end.velocity()) : b.velocity();
        Vec3d expected = moved.plus(leaving.plus(coming).scale(took / 2));
        double speed = Math.min(Math.max(a.velocity().length(), b.velocity().length()),
                Math.max(leaving.length(), coming.length()));
        return Sweep.between(a.position(), b.position()).minus(expected).length()
                <= tolerance * speed * took + CREEP + blur(b.position());
    }

    /** {@return ce que valent en mètres les arrondis d'une place, à cette distance de l'origine de son système} */
    static double blur(SpacePos at) {
        return BLUR * Sweep.between(SpacePos.origin(at.system()), at).length();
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

    /** Une réponse, ou un mod, vient de donner une vitesse au corps de cet engin en vol : il a volé jusqu'à maintenant. */
    void pushed(Ref ref) {
        Track track = tracks.get(ref);
        if (track != null) {
            track.pushed = now();
        }
    }

    /** Un tick commence : ce que les mods placent eux-mêmes est relevé. */
    void sample() {
        contexts.clear();
        Map<Ref, Displacement> placed = new LinkedHashMap<>();
        driven.forEach((ref, place) -> placed.put(ref, place.how));
        driven.clear();
        space.vessels().selfPlaced(ref -> placed.putIfAbsent(ref, null));
        placed.forEach((ref, how) -> {
            Track track = tracks.get(ref);
            if (track != null) {
                space.feeder().moved(ref);
                write(track, space.feeder().asking(() -> stand(ref, true)), how);
                track.placed = now();
            }
        });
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
            track.placed = now();
            track.fresh = Double.NEGATIVE_INFINITY;
            track.answered = Double.NEGATIVE_INFINITY;
            track.departed = Double.NaN;
            track.pushed = Double.NaN;
            track.revisedFrom = Double.POSITIVE_INFINITY;
            track.revised = 0;
        }
        // Si personne ne guette, rien n'est retenu : personne ne dirait ensuite que l'univers a changé, et ce qui part
        // tournerait autour d'astres disparus.
        skies.clear();
        if (awake) {
            skies.add(new Sky(Double.NEGATIVE_INFINITY, space.universe().universe()));
        }
    }

    /** Tout a pu changer sans être dit : chaque chose est relue. {@return celles qui n'existent plus} */
    List<Ref> reread() {
        universeChanged(space.universe().universe());
        Set<Ref> there = new HashSet<>(space.feeder().all());
        // Une loi a pu changer sous le même nom.
        tracks.values().forEach(track -> track.course.last().law = null);
        there.forEach(ref -> changed(ref, false));
        tracks.values().forEach(track -> track.gone = !there.contains(track.ref));
        return tracks.keySet().stream().filter(ref -> !there.contains(ref)).toList();
    }

    /** L'univers a changé : à partir de maintenant, les astres sont ailleurs. */
    void universeChanged(Universe snapshot) {
        double now = now();
        skies.removeIf(sky -> sky.since == now);
        skies.add(new Sky(now, snapshot));
        writes++;
        contexts.clear();
    }

    /**
     * {@return les astres tels qu'ils étaient à cette heure}
     *
     * @param before vrai pour ceux d'avant un changement de cette même heure
     */
    Universe universe(double time, boolean before) {
        if (skies.isEmpty()) {
            return space.universe().universe();
        }
        int i = skies.size() - 1;
        while (i > 0 && (before ? skies.get(i).since >= time : skies.get(i).since > time)) {
            i--;
        }
        return skies.get(i).universe;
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
        while (skies.size() > 1 && skies.get(1).since <= oldest) {
            skies.remove(0);
        }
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
        // Ce que porte un astre déplacé reste rangé autour de lui : seule sa propre place d'avant est à retenir.
        boolean body = ref.kind().equals(Ref.BODY);
        double until = track == null ? oldest : body ? track.course.jumped() : jumped(ref);
        Pose at = until > oldest ? pose(ref, oldest, false) : null;
        if (at == null) {
            return;
        }
        Ref frame = body ? Ref.system(at.position().system()) : root(ref, oldest);
        TreeSet<Double> times = new TreeSet<>(List.of(oldest, (oldest + until) / 2, until));
        turns(ref, oldest, until, times::add);
        List<Vec3d> way = way(frame, ref, times, oldest);
        if (!way.isEmpty()) {
            Profiles.Known known = known(track);
            ghosts.put(new SpatialIndex.Entry(ref, frame, way.get(0), grown(farthest(way.get(0), way) + longest(way)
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
            Vec3d way = Sweep.between(from.position(), to.position());
            return Optional.of(new Pose(from.position().plus(way.scale(spot.part())), to.orientation(),
                    spot.to().pace(to, way), to.angularVelocity()));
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
                universe(time, early), time, early ? before : after).remembering());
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

    /**
     * Du repère à la chose, à chacune de ces heures où tous deux ont une place dans le même système ; deux fois à celle où
     * les astres ont changé, avant et après, sauf si c'est la dernière.
     *
     * @param after jusqu'à cette heure, on se tient après un saut ; ensuite, avant lui
     */
    List<Vec3d> way(Ref frame, Ref ref, SortedSet<Double> times, double after) {
        List<Vec3d> way = new ArrayList<>();
        for (double time : times) {
            boolean early = time > after;
            boolean twice = early && time < times.last() && skies.stream().anyMatch(sky -> sky.since == time);
            for (int side = 0; side < (twice ? 2 : 1); side++) {
                Vec3d local = between(frame, ref, time, early && side == 0);
                if (local != null) {
                    way.add(local);
                }
            }
        }
        return way;
    }

    /** {@return de combien ce chemin s'écarte au plus de cette place} */
    static double farthest(Vec3d from, List<Vec3d> way) {
        return way.stream().mapToDouble(at -> at.minus(from).length()).max().orElse(0);
    }

    /** {@return le plus long de ses pas : entre deux heures regardées, un chemin n'est pas droit} */
    static double longest(List<Vec3d> way) {
        double longest = 0;
        for (int i = 1; i < way.size(); i++) {
            longest = Math.max(longest, way.get(i).minus(way.get(i - 1)).length());
        }
        return longest;
    }

    /** Une chose, puis ce qui la porte à cette heure, jusqu'à l'astre ou au système autour duquel tout cela tourne. */
    private void chain(Ref ref, double time, boolean early, Consumer<Track> each) {
        chain(ref, time, early, false, each);
    }

    /** @param bodies vrai pour continuer par cet astre et ceux qui le portent */
    private void chain(Ref ref, double time, boolean early, boolean bodies, Consumer<Track> each) {
        Set<Ref> seen = new HashSet<>();
        Ref next = ref;
        while (next != null && seen.add(next)) {
            Track track = tracks.get(next);
            if (track == null || !bodies && next.kind().equals(Ref.BODY)) {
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

    /** Les heures, strictement entre ces deux-là, où sa route ou celle de ce qui la porte a changé, ou les astres. */
    void turns(Ref ref, double from, double to, DoubleConsumer each) {
        skiesBetween(from, to, each);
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

    private void skiesBetween(double from, double to, DoubleConsumer each) {
        for (Sky sky : skies) {
            if (sky.since > from && sky.since < to) {
                each.accept(sky.since);
            }
        }
    }

    /**
     * {@return la première heure après celle-ci où elle a sauté, ou ce qui la porte, astres compris ; l'infini si elle ne
     * l'a pas fait}
     */
    double jump(Ref ref, double after) {
        double[] first = {Double.POSITIVE_INFINITY};
        if (!restless.isEmpty()) {
            chain(ref, after, false, true, track -> first[0] = Math.min(first[0], track.course.jump(after)));
        }
        return first[0];
    }

    /**
     * Vrai si cette chose, ou ce qui la porte, n'est plus sur la route qu'elle suivait à cette heure : on l'a écrite ailleurs,
     * ou une réponse l'a fait repartir. Un engin qui vole, ou qu'un mod conduit, y est encore tant qu'il n'a pas sauté, et
     * qu'on n'a pas donné de vitesse à son corps à cette heure ou depuis.
     *
     * @param before vrai pour ce qui précède une écriture de cette même heure
     */
    boolean strayed(Ref ref, double time, boolean before) {
        boolean[] strayed = {false};
        chain(ref, time, before, true, track -> strayed[0] |= time <= track.pushed || waits(track)
                || strayed(track.course, time, before));
        return strayed[0];
    }

    /** Vrai si un mod vient de la placer ailleurs, et que le prochain relevé ne l'a pas encore vu. */
    private boolean waits(Track track) {
        Placed placed = driven.get(track.ref);
        return placed != null && !placed.at.equals(track.course.last());
    }

    private static boolean strayed(Course<Stand> course, double time, boolean before) {
        Course.Spot<Stand> spot = course.at(time, before);
        Stand then = spot.to() == null ? spot.from() : spot.to();
        Stand now = course.last();
        return then.steered() && now.steered() ? course.jump(time) < Double.POSITIVE_INFINITY : !then.equals(now);
    }

    /** Vrai si l'on se souvient que cette chose a fait un chemin d'une place à une autre. */
    boolean glided(Ref ref) {
        Track track = tracks.get(ref);
        return track != null && track.course.glided();
    }

    /** {@return la dernière heure où elle a sauté, ou ce qui la porte jusqu'à un astre ; moins l'infini sinon} */
    double jumped(Ref ref) {
        double[] latest = {Double.NEGATIVE_INFINITY};
        if (!restless.isEmpty()) {
            chain(ref, Double.POSITIVE_INFINITY, false,
                    track -> latest[0] = Math.max(latest[0], track.course.jumped()));
        }
        return latest[0];
    }

    /**
     * {@return la vitesse de cette chose à cette heure, dans les axes du système ; {@code null} si ni sa loi ni le mod qui
     * l'amène ne la disent}
     *
     * @param point d'où on la regarde : un point qui tourne avec elle
     */
    @Nullable
    Vec3d velocity(Ref ref, double time, boolean early, SpacePos point) {
        boolean[] told = {true};
        if (!ref.kind().equals(Ref.BODY)) {
            chain(ref, time, early, track -> {
                Course.Spot<Stand> spot = track.course.at(time, early);
                told[0] &= spot.to() == null ? spot.from().lawful() : spot.to().paced();
            });
        }
        Pose at = told[0] ? pose(ref, time, early) : null;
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
        TreeSet<Double> times = new TreeSet<>(List.of(from, (from + now) / 2));
        tracks.get(ref).course.turns(from, now, times::add);
        skiesBetween(from, now, times::add);
        List<Vec3d> way = way(frame, ref, times, from);
        way.add(local);
        return farthest(local, way) + longest(way);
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
