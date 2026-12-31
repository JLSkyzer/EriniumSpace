package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.CollisionEvent;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.collisions.PairWatch;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
import fr.eriniumgroup.space.core.collisions.Rebound;
import fr.eriniumgroup.space.core.collisions.StepPlan;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.flight.FlightGrid;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.server.CollisionAnswers.Side;
import fr.eriniumgroup.space.server.Paths.Track;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Supplier;
import javax.annotation.Nullable;

/**
 * Qui rencontre qui dans l'espace, sans qu'aucun monde soit chargé. Fil du serveur seulement.
 *
 * <p><b>Rien pour personne.</b> Tant qu'aucun mod ne dit ce que ses choses heurtent ou guettent, rien n'est lu, rangé ni
 * écouté. Ensuite, seules les choses qui le disent (les <em>guetteurs</em>) cherchent, par l'index commun.
 *
 * <p><b>Rien n'est manqué.</b> Un guetteur sait jusqu'à quelle heure il a regardé, et son pas suivant repart de là, que
 * ce soit un tick ou une minute plus tard : {@link Paths} garde la route de chacun jusque-là. Ce qui ne tient pas dans un
 * tick n'est donc que remis.
 *
 * <p><b>Rien n'est compté deux fois.</b> Une paire est jugée par morceaux de temps qui se suivent, quel que soit celui des
 * deux qui la regarde ; et deux engins qu'AxionEngine tient au même endroit ne sont jugés que par lui.
 *
 * <p>Le travail est fait par étapes, au rang {@link SectorPriority#PHYSICS} de celui de l'espace. Ce qui a été trouvé est
 * dit ensuite, une fois tout jugé : voir {@link CollisionAnswers}. Ce qu'une réponse a fait repartir est alors regardé de
 * nouveau, dans le même tick s'il reste du temps.
 */
final class Collisions {
    /** En mètres : deux surfaces aussi proches se touchent. */
    static final double SKIN = 1e-3;
    /** Et celles-ci se sont séparées : un autre contact est un autre choc. S'y ajoutent les arrondis, loin de l'origine. */
    static final double APART = 1e-2;
    private static final double TICK = 0.05;
    /** Des profils lus, des paires jugées, par étape : le temps du tick n'est regardé qu'entre deux. */
    private static final int READ_PER_STEP = 16;
    private static final int JUDGED_PER_STEP = 16;
    /** Un index dont chaque repère en demande un autre ne fait pas chercher sans fin. */
    private static final int ROUNDS = 8;
    /** Tant de guetteurs, ceux qui voient le plus loin, sont testés un par un au lieu d'élargir la recherche de tous. */
    private static final int WIDEST = 64;
    /** Une chose qui finit, et que des réponses font repartir, est regardée de nouveau autant de fois au plus. */
    private static final int ENDINGS = 16;
    /** Les ticks après lesquels la fenêtre demandée à l'index peut rétrécir : il range alors tout de nouveau. */
    private static final int WINDOW_TICKS = 1200;
    /** Le service des secteurs oublie qu'on a besoin de lui au bout de 1 200 ticks. */
    private static final int SECTOR_TICKS = 600;
    private static final Comparator<Ref> ORDER = Comparator.comparing(Ref::kind).thenComparing(Ref::key);

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Paths paths;
    private final CollisionAnswers answers;
    /** Vrai si un mod peut donner un profil à quelque chose. */
    private final boolean declared;
    /** Ce dont il faut lire le profil : lui seul dit si une chose guette. */
    private final Set<Ref> unread = new LinkedHashSet<>();
    private final Map<Ref, Seeker> seekers = new HashMap<>();
    private final PriorityQueue<Seeker> due = new PriorityQueue<>(
            Comparator.comparingLong((Seeker seeker) -> seeker.due).thenComparingLong(seeker -> seeker.order));
    private final Map<Ref, List<Watch>> watches = new HashMap<>();
    private final PairWatch<Ref> pairs = new PairWatch<>();
    /** Les paires qui ne se touchent plus : oubliées au tick suivant, si plus rien n'y revient. */
    private final Set<Pair<Ref>> loose = new LinkedHashSet<>();
    /** Celles qu'une réponse a fait repartir d'une heure passée. */
    private final Set<Ref> revised = new LinkedHashSet<>();
    /** Ceux qui voient le plus loin ; nul : à refaire. */
    private Wide wide;
    private Look look;
    private boolean judging;
    private boolean queued;
    private boolean enabled;
    private boolean readTurn;
    private long tick;
    private int judged;
    private int toRead;
    /** Une autre heure depuis un saut du temps. */
    private long era;
    /** L'heure avant laquelle plus personne ne regardera. */
    private double oldest;
    private double window;
    private double needed;
    private long windowTick;
    private long sectorTick;
    /** Combien de guetteurs heurtent quelque chose. */
    private int hitting;
    private long looks;
    private long examined;
    private long candidates;

    Collisions(SpaceServer space) {
        this.space = space;
        this.paths = new Paths(space);
        this.declared = declared(types);
        this.enabled = SpaceConfig.COLLISIONS_ENABLED.get();
        this.oldest = now();
        this.answers = new CollisionAnswers(space, this, paths);
        if (declared) {
            unread.addAll(space.feeder().all());
        }
    }

    // Qui peut s'en servir

    /** Vrai si un type répond à {@code physics} ou si une règle de profil existe : sinon, il n'y a rien à lire. */
    private static boolean declared(Registrations types) {
        return !types.physicalProfiles.all().isEmpty()
                || answers(types.vesselTypes.all(), VesselType.class, Vessel.class)
                || answers(types.objectTypes.all(), SpaceObjectType.class, SpaceObject.class)
                || answers(types.regionTypes.all(), RegionType.class, Region.class)
                || answers(types.zoneTypes.all(), ZoneType.class, Zone.class);
    }

    private static boolean answers(Collection<?> declared, Class<?> type, Class<?> thing) {
        for (Object one : declared) {
            try {
                if (one.getClass().getMethod("physics", thing).getDeclaringClass() != type) {
                    return true;
                }
            } catch (NoSuchMethodException | LinkageError e) {
                return true;
            }
        }
        return false;
    }

    private boolean possible() {
        return declared || !watches.isEmpty() || !seekers.isEmpty();
    }

    /** Une approche à guetter autour d'une chose. */
    private record Near(double radius, Set<Id> kinds, Object by) {
        /** {@return à quelle distance on n'en est plus proche} Au contact, un arrondi ne doit pas suffire. */
        double leave() {
            return Math.max(radius * (1 + SpaceConfig.PROXIMITY_EXIT_MARGIN.get()), radius + APART);
        }

        boolean wants(Ref ref, Profiles.Known known) {
            return ofLayer(kinds, ref, known);
        }
    }

    private static boolean ofLayer(Set<Id> wanted, Ref ref, Profiles.Known known) {
        return wanted.contains(ref.kind()) || known.profile.layers().stream().anyMatch(wanted::contains);
    }

    /** Une chose qui heurte ou qui guette. */
    private static final class Seeker {
        final Ref ref;
        final long order;
        Set<Id> hits = Set.of();
        List<Near> nears = List.of();
        /** Tout ce qu'elle cherche a été jugé jusqu'à cette heure, avec les routes d'avant ce numéro. */
        double until;
        long stamp;
        /** Le tick de son prochain pas, et ce qui avait changé au dernier. */
        long due;
        long seen = -1;
        /** Vrai tant qu'elle attend son tour. */
        boolean waiting;
        boolean closed;

        Seeker(Ref ref, long order, double until) {
            this.ref = ref;
            this.order = order;
            this.until = until;
        }

        /** {@return jusqu'où elle voit, depuis sa surface} */
        double reach() {
            double reach = hits.isEmpty() ? 0 : APART;
            for (Near near : nears) {
                reach = Math.max(reach, near.leave());
            }
            return reach;
        }

        boolean hits(Ref other, Profiles.Known known) {
            return !hits.isEmpty() && ofLayer(hits, other, known);
        }
    }

    /**
     * Ceux qui voient le plus loin.
     *
     * @param others jusqu'où voit le premier des autres
     */
    private record Wide(List<Ref> seekers, double others) {
    }

    private final class Watch implements ProximityWatch {
        private final Ref around;
        private final double radius;
        private final Set<Id> kinds;
        private boolean open = true;

        private Watch(Ref around, double radius, Set<Id> kinds) {
            this.around = around;
            this.radius = radius;
            this.kinds = kinds;
        }

        @Override
        public Ref around() {
            return around;
        }

        @Override
        public double radius() {
            return radius;
        }

        @Override
        public Set<Id> kinds() {
            return kinds;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            onServerThread();
            if (open) {
                shut();
                space.simulation().store().onRollback(this::reopen);
            }
        }

        private void shut() {
            if (open) {
                open = false;
                watches.computeIfPresent(around, (same, all) -> {
                    all.remove(this);
                    return all.isEmpty() ? null : all;
                });
                unread.add(around);
            }
        }

        private void reopen() {
            if (!open && space.feeder().exists(around)) {
                open = true;
                watches.computeIfAbsent(around, same -> new ArrayList<>()).add(this);
                unread.add(around);
            }
        }
    }

    ProximityWatch watch(Ref around, double radius, Set<Id> kinds) {
        Objects.requireNonNull(around, "around");
        Set<Id> wanted = Set.copyOf(kinds);
        if (!(radius >= 0) || radius == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("a distance must be finite, zero or more: " + radius);
        }
        if (!space.feeder().exists(around)) {
            throw new IllegalArgumentException("nothing to watch around: " + around);
        }
        Watch watch = new Watch(around, radius, wanted);
        watches.computeIfAbsent(around, same -> new ArrayList<>()).add(watch);
        unread.add(around);
        space.simulation().store().onRollback(watch::shut);
        return watch;
    }

    /** Les choses qu'un mod surveille lui-même ; ce que le profil d'un type guette n'en est pas. */
    Set<Ref> watched() {
        return Set.copyOf(watches.keySet());
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    // Ce qui change

    /** Cette chose a été créée, écrite ou retirée ; un lot abandonné la redit telle qu'elle était. */
    void changed(Ref ref, boolean gone) {
        if (!possible()) {
            return;
        }
        if (declared || watches.containsKey(ref) || paths.track(ref) != null) {
            unread.add(ref);
        }
        if (paths.awake()) {
            paths.changed(ref, gone);
        }
    }

    /** Pendant cette durée, ce que le vol écrit est un chemin parcouru. */
    void gliding(Runnable flight) {
        paths.gliding(flight);
    }

    /** Pendant cette écriture, un mod place lui-même cette chose ; {@code how} : ce qu'il dit de son chemin, s'il le dit. */
    <T> T placing(Ref ref, @Nullable Displacement how, Supplier<T> write) {
        return paths.placing(ref, how, write);
    }

    /** Vrai pendant qu'on demande à un mod où sont les choses, de quoi elles sont faites ou à quelle distance l'une de l'autre. */
    boolean asking() {
        return judging || space.feeder().busy();
    }

    /** L'heure va changer : ce qui attendait d'être jugé l'est maintenant, quel qu'en soit le travail. */
    void catchUp() {
        if (seekers.isEmpty() || asking()) {
            return;
        }
        attempt(() -> {
            AxionBridge.touches().forEach(this::hear);
            settle();
        });
        while (look != null || !revised.isEmpty()) {
            attempt(() -> {
                look = look == null ? nextRevised() : look;
                run();
            });
        }
        // Celui qui lève n'empêche pas les autres.
        for (Seeker seeker : List.copyOf(seekers.values())) {
            attempt(() -> {
                while (!seeker.closed && seeker.until < now()) {
                    look = open(seeker.ref, seeker.until, Mode.ROUTINE, seeker);
                    if (look == null) {
                        return;
                    }
                    run();
                }
            });
        }
    }

    private void attempt(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException e) {
            failed(e);
        }
    }

    /**
     * Ces choses vont finir : ce qu'elles ont touché jusqu'à maintenant se juge et se dit tant qu'elles existent. Une
     * réponse a pu en faire repartir une : elle se regarde encore.
     */
    void ending(Collection<Ref> refs) {
        if (seekers.isEmpty() || asking()) {
            return;
        }
        Set<Ref> urgent = Set.copyOf(refs);
        if (oldest < now()) {
            urgent.forEach(ref -> look(ref, oldest));
        }
        for (int round = 0;; round++) {
            tell(urgent);
            List<Ref> again = urgent.stream().filter(revised::contains).toList();
            if (again.isEmpty() || round == ENDINGS) {
                break;
            }
            again.forEach(this::lookAgain);
        }
        for (Ref ref : urgent) {
            Track track = paths.track(ref);
            if (track != null) {
                // Celle que quelqu'un prolonge n'est pas à juger deux fois.
                track.fresh = now();
            }
        }
    }

    private void lookAgain(Ref ref) {
        Track track = paths.track(ref);
        if (revised.remove(ref) && track != null) {
            look(ref, track.revisedFrom);
            track.revised = 0;
            track.revisedFrom = Double.POSITIVE_INFINITY;
        }
    }

    private void run() {
        while (look != null) {
            advance();
        }
    }

    /** L'heure vient de sauter : chacun est où il est, et tout reprend d'ici. */
    void timeSet() {
        restart();
    }

    private void restart() {
        answers.remember();
        // Noté avec l'heure d'avant, et trop tard pour l'entendre.
        AxionBridge.touches();
        era++;
        look = null;
        revised.clear();
        paths.reset();
        pairs.restart(now());
        // Chacun reprend sa place, celui dont le regard vient d'être coupé compris.
        due.clear();
        for (Seeker seeker : seekers.values()) {
            seeker.until = now();
            seeker.stamp = paths.stamp();
            seeker.seen = -1;
            await(seeker, tick + 1);
        }
        oldest = now();
    }

    void universeChanged(Universe snapshot) {
        if (paths.awake()) {
            paths.universeChanged(snapshot);
        }
    }

    /** Tout a pu changer sans être dit : univers rétabli, data packs relus. */
    void forget() {
        if (!possible()) {
            return;
        }
        if (paths.awake()) {
            unread.addAll(paths.reread());
            restart();
        }
        if (declared) {
            unread.addAll(space.feeder().all());
        }
        unread.addAll(seekers.keySet());
    }

    long era() {
        return era;
    }

    /** Combien de secondes d'univers doit valoir une place rangée dans l'index : le plus long retard d'un guetteur. */
    double window() {
        return seekers.isEmpty() ? 0 : window;
    }

    /** Vrai si cette chose a fait un chemin que l'index ne sait pas : voir {@link #trail}. */
    boolean glided(Ref ref) {
        return !seekers.isEmpty() && paths.glided(ref);
    }

    /** De combien élargir la place d'une chose dont l'index ne sait pas la vitesse : voir {@link Paths#trail}. */
    double trail(Ref ref, Ref frame, Vec3d local) {
        return seekers.isEmpty() ? 0 : paths.trail(ref, frame, local, oldest);
    }

    /** Donne une vitesse à une chose, d'où elle est : vrai si elle l'a prise. */
    boolean setVelocity(Ref ref, Vec3d velocity) {
        return answers.launches().setVelocity(ref, velocity);
    }

    // Pour les mesures et les essais

    /**
     * {@return combien guettent, combien de choses sont suivies, de paires gardées ; depuis le démarrage, combien de
     * recherches et de paires jugées ; combien de profils sont à lire ; et combien de choses ces recherches ont trouvées}
     */
    long[] counts() {
        return new long[] {seekers.size(), paths.size(), pairs.size(), looks, examined, unread.size(), candidates};
    }

    // Le tick

    /** Avant le travail du tick : ce que les mods placent est relevé, ce qu'AxionEngine a dit est jugé. */
    void tick() {
        if (!possible() && unread.isEmpty()) {
            return;
        }
        tick = space.server().getTickCount();
        wide = null;
        judged = 0;
        toRead = unread.size();
        if (enabled != SpaceConfig.COLLISIONS_ENABLED.get()) {
            enabled = !enabled;
            unread.addAll(space.feeder().all());
        }
        if (paths.awake()) {
            paths.sample();
            paths.finish();
            List<AxionBridge.Touch> touches = AxionBridge.touches();
            touches.forEach(this::hear);
            loosen();
            settle();
            fitWindow();
            keepSectorsAwake();
        }
        if (!queued && (!unread.isEmpty() || !seekers.isEmpty())) {
            queued = true;
            space.work().submitSteps(SectorPriority.PHYSICS, this::step);
        }
    }

    /** Dit ce qui a été trouvé et ne l'a pas encore été, faute de temps, et fait ce que les mods en disent. */
    void tell() {
        tell(Set.of());
    }

    private void tell(Set<Ref> urgent) {
        answers.tell(look == null ? null : look.track.ref, look == null ? 0 : look.from, urgent);
    }

    private void loosen() {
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

    private void settle() {
        double least = Math.min(answers.oldest(), look == null ? now() : Math.min(now(), look.from));
        for (Seeker seeker : seekers.values()) {
            least = Math.min(least, seeker.until);
        }
        for (Ref ref : revised) {
            Track track = paths.track(ref);
            least = track == null ? least : Math.min(least, track.revisedFrom);
        }
        oldest = least;
        paths.settle(least);
    }

    /** La durée d'un pas ordinaire, au plus : celle d'un guetteur que personne ne regarde. */
    private double ordinary() {
        return (Math.max(1, SpaceConfig.COLLISIONS_IDLE_TICKS.get()) + 2.0) * TICK * space.simulation().clock().rate();
    }

    private void fitWindow() {
        if (window == 0) {
            window = ordinary();
            windowTick = tick;
        }
        if (tick - windowTick >= WINDOW_TICKS) {
            window = Math.max(ordinary(), needed * 2);
            needed = 0;
            windowTick = tick;
        }
    }

    private void widen(double lag) {
        needed = Math.max(needed, lag);
        if (lag > window) {
            window = Math.max(ordinary(), lag * 2);
        }
    }

    /** Les secteurs disent où quelqu'un regarde, si l'on s'en sert. */
    private void keepSectorsAwake() {
        if (seekers.isEmpty() || sectorTick != 0 && tick - sectorTick < SECTOR_TICKS) {
            return;
        }
        for (Seeker seeker : seekers.values()) {
            Pose at = paths.pose(seeker.ref, now(), false);
            if (at != null) {
                sectorTick = tick;
                space.sectors().view(space.sectors().at(at.position()));
                return;
            }
        }
    }

    private Step step() {
        boolean over = true;
        try {
            Step next = work();
            over = next == Step.DONE;
            return next;
        } finally {
            if (over) {
                // Fini, ou jeté parce qu'il lève : le prochain tick le redemande s'il le faut.
                queued = false;
            }
        }
    }

    private Step work() {
        try {
            if (full()) {
                return Step.NEXT;
            }
            if (look == null) {
                readTurn = !readTurn;
                if (readTurn && read()) {
                    return Step.MORE;
                }
                look = nextLook();
            }
            if (look != null) {
                advance();
                return Step.MORE;
            }
            if (read()) {
                return Step.MORE;
            }
            if (answers.pending()) {
                tell();
                return Step.MORE;
            }
        } catch (RuntimeException e) {
            failed(e);
            return Step.NEXT;
        }
        return seekers.isEmpty() && unread.isEmpty() ? Step.DONE : Step.NEXT;
    }

    /** Ce qui lève ici ne doit pas lever de nouveau à chaque étape : ce regard-là est abandonné. */
    private void failed(RuntimeException cause) {
        if (types.failures.toSay("collisions")) {
            EriniumSpace.LOGGER.error("Space: looking for collisions failed for {} (said once a minute)",
                    look == null ? "a profile" : look.track.ref, cause);
        }
        judging = false;
        if (look != null) {
            Look lost = look;
            look = null;
            lost.end = lost.to;
            finished(lost);
        }
    }

    private boolean full() {
        int most = SpaceConfig.COLLISIONS_MAX_PAIRS.get();
        return most > 0 && judged >= most;
    }

    // Lire les profils

    /** {@return faux s'il n'y a plus rien à lire dans ce tick} */
    private boolean read() {
        for (int i = 0; i < READ_PER_STEP; i++) {
            if (toRead <= 0 || unread.isEmpty()) {
                return i > 0;
            }
            toRead--;
            Ref ref = unread.iterator().next();
            unread.remove(ref);
            read(ref);
        }
        return true;
    }

    private void read(Ref ref) {
        Track track = paths.track(ref);
        Profiles.Known known = space.feeder().known(ref);
        if (known == null) {
            drop(ref);
            return;
        }
        boolean other = track != null && track.known != null && track.known != known && !same(track.known, known);
        if (other) {
            if (oldest < now()) {
                // Elle a changé de forme : sa route d'avant se juge avec l'ancienne.
                look(ref, oldest);
            }
            track.fresh = now();
        }
        if (track != null) {
            track.known = known;
        }
        seek(ref, known);
        if (other) {
            unmatched(ref);
        }
    }

    private static boolean same(Profiles.Known one, Profiles.Known other) {
        PhysicalProfile a = one.profile;
        PhysicalProfile b = other.profile;
        return one.radius == other.radius && one.shape.equals(other.shape) && a.mass() == b.mass()
                && a.layers().equals(b.layers()) && a.hits().equals(b.hits())
                && a.proximityRadius() == b.proximityRadius() && a.proximityKinds().equals(b.proximityKinds());
    }

    /** Ce que cette chose cherche, d'après son profil et ceux qui guettent autour d'elle. */
    private void seek(Ref ref, Profiles.Known known) {
        PhysicalProfile profile = known.profile;
        boolean shaped = ref.kind().equals(Ref.BODY) || profile.shape().isPresent();
        Set<Id> hits = enabled && shaped ? profile.hits() : Set.of();
        List<Near> nears = new ArrayList<>();
        if (profile.proximityRadius() > 0 && !profile.proximityKinds().isEmpty()) {
            nears.add(new Near(profile.proximityRadius(), profile.proximityKinds(), CollisionAnswers.PROFILE));
        }
        for (Watch watch : watches.getOrDefault(ref, List.of())) {
            nears.add(new Near(watch.radius, watch.kinds, watch));
        }
        Seeker seeker = seekers.get(ref);
        if (hits.isEmpty() && nears.isEmpty()) {
            if (seeker != null) {
                retire(seeker);
            }
            return;
        }
        if (seeker == null) {
            seeker = new Seeker(ref, paths.stamp(), now());
            seeker.stamp = seeker.order;
            seekers.put(ref, seeker);
            paths.wake();
            await(seeker, tick + 1);
        }
        if (!seeker.hits.equals(hits) || !seeker.nears.equals(nears)) {
            hitting += (hits.isEmpty() ? 0 : 1) - (seeker.hits.isEmpty() ? 0 : 1);
            seeker.hits = hits;
            seeker.nears = List.copyOf(nears);
            seeker.seen = -1;
            wide = null;
            listen();
            unmatched(ref);
        }
    }

    /** Demande à AxionEngine ses contacts, si quelqu'un heurte quelque chose. */
    private void listen() {
        AxionBridge.listenToTouches(hitting > 0, () -> SpaceConfig.COLLISIONS_AXION_MIN_IMPULSE.get(), this::now);
    }

    private void retire(Seeker seeker) {
        // Son tour, s'il l'attend encore, sera passé.
        seeker.closed = true;
        seekers.remove(seeker.ref);
        wide = null;
        hitting -= seeker.hits.isEmpty() ? 0 : 1;
        unmatched(seeker.ref);
        if (seekers.isEmpty()) {
            stop();
        } else {
            listen();
        }
    }

    /** Plus personne ne guette : tout s'oublie. */
    private void stop() {
        AxionBridge.listenToTouches(false, () -> 0, () -> 0);
        answers.remember();
        look = null;
        hitting = 0;
        due.clear();
        revised.clear();
        loose.clear();
        pairs.clear();
        paths.sleep();
        window = 0;
        needed = 0;
        sectorTick = 0;
    }

    /** Les paires de cette chose que plus personne ne cherche. */
    private void unmatched(Ref ref) {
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
                .anyMatch(near -> near.by == pair.by() && near.wants(pair.second(), two));
    }

    /** Une paire qu'on ne regarde plus : ce qui était proche est parti, si quelqu'un le demande encore. */
    private void leave(Pair<Ref> pair, double time) {
        PairWatch.State state = pairs.get(pair);
        Near near = state != null && state.in() ? near(pair) : null;
        if (near != null) {
            answers.approach(time, era, pair, near.radius, false, Double.POSITIVE_INFINITY);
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
        return seeker == null ? null : seeker.nears.stream().filter(near -> near.by == pair.by()).findFirst().orElse(null);
    }

    /** Cette chose n'existe plus. */
    private void drop(Ref ref) {
        for (Watch watch : List.copyOf(watches.getOrDefault(ref, List.of()))) {
            watch.close();
        }
        unread.remove(ref);
        for (Pair<Ref> pair : pairs.of(ref)) {
            leave(pair, now());
        }
        revised.remove(ref);
        Seeker seeker = seekers.get(ref);
        paths.drop(ref);
        if (seeker != null) {
            retire(seeker);
        }
    }

    // Regarder

    private enum Mode {
        /** Le pas d'un guetteur, pour ce qu'il cherche. */
        ROUTINE,
        /** La route d'une chose a été récrite : elle se regarde de nouveau, pour elle et pour ceux qui l'avaient déjà vue. */
        REVISED,
        /** Une chose va changer de forme : tout ce qui la cherche la juge jusqu'à maintenant. */
        LAST
    }

    /** Une chose, une durée pendant laquelle elle n'a pas sauté, et ce qu'elle a pu y rencontrer. */
    private static final class Look {
        final Track track;
        final Mode mode;
        @Nullable
        final Seeker seeker;
        final double from;
        double end;
        /** Où il faudra arriver, saut après saut. */
        final double to;
        final long era;
        final long stamp;
        final long writes;
        List<Ref> others = List.of();
        int next;

        Look(Track track, Mode mode, @Nullable Seeker seeker, double from, double end, double to, long era, long stamp,
                long writes) {
            this.track = track;
            this.mode = mode;
            this.seeker = seeker;
            this.from = from;
            this.end = end;
            this.to = to;
            this.era = era;
            this.stamp = stamp;
            this.writes = writes;
        }
    }

    @Nullable
    private Look nextLook() {
        Look next = nextRevised();
        while (next == null && !due.isEmpty() && due.peek().due <= tick) {
            Seeker seeker = due.poll();
            seeker.waiting = false;
            if (seeker.closed) {
                continue;
            }
            // Le temps est arrêté et rien n'a changé : il n'y a rien à voir de plus.
            if (seeker.until >= now() && seeker.seen == paths.writes()) {
                schedule(seeker);
                continue;
            }
            try {
                next = open(seeker.ref, seeker.until, Mode.ROUTINE, seeker);
            } finally {
                if (next == null) {
                    schedule(seeker);
                }
            }
        }
        return next;
    }

    @Nullable
    private Look nextRevised() {
        while (!revised.isEmpty()) {
            Ref ref = revised.iterator().next();
            revised.remove(ref);
            Track track = paths.track(ref);
            if (track == null || track.revisedFrom == Double.POSITIVE_INFINITY) {
                continue;
            }
            Seeker seeker = seekers.get(ref);
            double from = seeker == null ? track.revisedFrom : Math.min(track.revisedFrom, seeker.until);
            Look next = open(ref, from, Mode.REVISED, seeker);
            if (next != null) {
                return next;
            }
        }
        return null;
    }

    /** Juge maintenant la route de cette chose, depuis cette heure, pour tous ceux qui la cherchent. */
    private void look(Ref ref, double from) {
        Look interrupted = look;
        long before = era;
        try {
            look = open(ref, from, Mode.LAST, seekers.get(ref));
            run();
        } catch (RuntimeException e) {
            // Ce regard-ci est abandonné, pas celui qu'il interrompt.
            failed(e);
        } finally {
            look = era == before ? interrupted : null;
        }
    }

    @Nullable
    private Look open(Ref ref, double from, Mode mode, @Nullable Seeker seeker) {
        Track track = paths.track(ref);
        if (track == null || track.gone || seekers.isEmpty()) {
            return null;
        }
        double to = now();
        double end = Math.min(to, paths.jump(ref, from));
        Look next = new Look(track, mode, seeker, from, end, to, era, paths.stamp(), paths.writes());
        judging = true;
        try {
            next.others = others(next);
        } finally {
            judging = false;
        }
        looks++;
        candidates += next.others.size();
        return next;
    }

    /** Juge quelques paires, puis, quand il n'en reste plus, passe à la suite. */
    private void advance() {
        Look current = look;
        judging = true;
        try {
            for (int i = 0; i < JUDGED_PER_STEP && current.next < current.others.size(); i++) {
                if (current != look || i > 0 && full() && current.mode != Mode.LAST) {
                    return;
                }
                judge(current, current.others.get(current.next++));
            }
        } finally {
            judging = false;
        }
        if (look == current && current.next >= current.others.size()) {
            look = null;
            finished(current);
        }
    }

    private void finished(Look done) {
        if (done.era != era) {
            // L'heure a sauté pendant ce regard : tout reprend d'ici, voir restart.
            return;
        }
        Seeker seeker = done.seeker;
        if (seeker != null && !seeker.closed && done.mode != Mode.LAST) {
            seeker.until = Math.max(seeker.until, done.end);
            seeker.stamp = done.stamp;
            seeker.seen = done.writes;
        }
        if (done.end < done.to) {
            look = open(done.track.ref, done.end, done.mode, seeker);
            if (look != null) {
                return;
            }
        }
        if (done.mode == Mode.REVISED) {
            done.track.revised = 0;
            done.track.revisedFrom = Double.POSITIVE_INFINITY;
        } else if (done.mode == Mode.ROUTINE && !seeker.closed) {
            if (done.to < now()) {
                // Un regard commencé à un tick précédent : la suite est déjà due.
                await(seeker, tick);
            } else {
                schedule(seeker);
            }
        }
    }

    private void schedule(Seeker seeker) {
        if (!seeker.waiting && !seeker.closed) {
            int idle = SpaceConfig.COLLISIONS_IDLE_TICKS.get();
            await(seeker, tick + (idle <= 1 || active(seeker.ref) ? 1 : idle));
        }
    }

    private void await(Seeker seeker, long then) {
        seeker.due = then;
        seeker.waiting = true;
        due.add(seeker);
    }

    /** Vrai si quelqu'un peut voir cette chose, ou si c'est un véhicule qui a un corps. */
    private boolean active(Ref ref) {
        if (body(ref) != null) {
            return true;
        }
        Pose at = paths.pose(ref, now(), false);
        return at != null && space.sectors().inSight(at.position(), paths.context(now(), false));
    }

    @Nullable
    private PilotableBody body(Ref ref) {
        return ref.kind().equals(Ref.VESSEL) ? Places.uuid(ref).flatMap(space.vessels()::pilotable).orElse(null) : null;
    }

    // Chercher

    /** Tout ce que cette chose a pu approcher : ce que l'index trouve, et ce qui était déjà avec elle. */
    private List<Ref> others(Look at) {
        Ref ref = at.track.ref;
        Set<Ref> found = new LinkedHashSet<>();
        for (Pair<Ref> pair : pairs.of(ref)) {
            found.add(pair.first().equals(ref) ? pair.second() : pair.first());
        }
        Profiles.Known known = paths.known(at.track);
        double reach = at.seeker == null ? 0 : at.seeker.reach();
        if (at.mode != Mode.ROUTINE) {
            // Tous ceux qui la cherchent : un guetteur qui voit loin ne fait pas chercher si loin pour les autres.
            Wide far = wide();
            found.addAll(far.seekers);
            reach = Math.max(reach, far.others);
        }
        if (known != null) {
            search(at, reach + known.radius, found);
        }
        found.remove(ref);
        return List.copyOf(found);
    }

    private Wide wide() {
        if (wide == null) {
            PriorityQueue<Seeker> widest = new PriorityQueue<>(Comparator.comparingDouble(Seeker::reach));
            for (Seeker seeker : seekers.values()) {
                widest.add(seeker);
                if (widest.size() > WIDEST + 1) {
                    widest.poll();
                }
            }
            double others = widest.size() > WIDEST ? widest.poll().reach() : 0;
            wide = new Wide(widest.stream().map(seeker -> seeker.ref).toList(), others);
        }
        return wide;
    }

    private void search(Look at, double reach, Set<Ref> found) {
        Ref ref = at.track.ref;
        double now = now();
        widen(now - at.from);
        TreeSet<Double> times = times(at.from, at.end, plan(at.end - at.from), ref, ref);
        Ref root = paths.root(ref, at.from);
        MotionContext context = paths.context(now, false);
        Pose there = paths.pose(root, now, false);
        Vec3d last = paths.between(root, ref, at.end, at.end > at.from);
        if (there == null || last == null) {
            return;
        }
        SpacePos centre = there.position().plus(last);
        Map<Ref, Double> spreads = new HashMap<>();
        Set<Ref> frames = new HashSet<>();
        double radius = Paths.grown(reach + spread(root, ref, centre, at.from, times));
        for (int round = 1;; round++) {
            frames.clear();
            Set<Ref> near = new LinkedHashSet<>(space.feeder().near(centre, radius, context, frames::add));
            paths.ghosts(centre, radius, frame -> {
                frames.add(frame);
                return context.poseOf(frame);
            }, near::add);
            double wanted = radius;
            for (Ref frame : frames) {
                Double spread = spreads.get(frame);
                if (spread == null) {
                    spread = spread(frame, ref, centre, at.from, times);
                    spreads.put(frame, spread);
                }
                wanted = Math.max(wanted, Paths.grown(reach + spread));
            }
            if (wanted <= radius) {
                found.addAll(near);
                return;
            }
            radius = round < ROUNDS ? wanted : Double.POSITIVE_INFINITY;
        }
    }

    /**
     * De combien une chose s'est écartée, vue de ce repère, de la place d'où on cherche. L'index range par rapport à des
     * repères qui bougent, et cherche où ils sont maintenant : ce qu'on y a approché avant se trouve d'autant plus loin.
     */
    private double spread(Ref frame, Ref ref, SpacePos centre, double from, TreeSet<Double> times) {
        Pose here = paths.pose(frame, now(), false);
        if (here == null || !here.position().system().equals(centre.system())) {
            return 0;
        }
        Vec3d aim = Sweep.between(here.position(), centre);
        // Avant un saut du repère, ce qu'il portait est rangé à part.
        double since = paths.jumped(frame);
        TreeSet<Double> all = new TreeSet<>(times);
        paths.turns(frame, times.first(), times.last(), all::add);
        List<Vec3d> way = paths.way(frame, ref, all.tailSet(since, true), Math.max(from, since));
        // Entre deux heures regardées, la route n'est pas droite.
        return Paths.farthest(aim, way) + Paths.longest(way) / 2;
    }

    private static StepPlan plan(double seconds) {
        return StepPlan.of(seconds, SpaceConfig.COLLISIONS_MAX_STEP_SECONDS.get(), SpaceConfig.COLLISIONS_MAX_PIECES.get());
    }

    /** Les bouts des morceaux d'un pas : ceux du plan, et chaque heure où l'une des deux a changé de route. */
    private TreeSet<Double> times(double from, double to, StepPlan plan, Ref one, Ref other) {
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

    // Juger

    private void judge(Look at, Ref other) {
        Track a = at.track;
        Track b = paths.track(other);
        if (b == null || a.gone || b.gone) {
            return;
        }
        Profiles.Known mine = paths.known(a);
        Profiles.Known its = paths.known(b);
        // Ce qui répond ici est le code d'un mod : l'heure a pu changer, une chose disparaître.
        if (mine == null || its == null || a.gone || b.gone || at.era != era) {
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
                    pass(at, a, b, near, near.radius, near.leave(), seeker, null);
                }
            }
        }
        if (looked != null && !routine) {
            for (Near near : looked.nears) {
                if (near.wants(a.ref, mine)) {
                    pass(at, b, a, near, near.radius, near.leave(), null, looked);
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
     * Juge une paire depuis la dernière fois, par morceaux.
     *
     * @param near   l'approche guettée, {@code null} pour un choc
     * @param mine   celui dont c'est le regard, s'il cherche cette paire
     * @param theirs l'autre, s'il la cherche
     */
    private void pass(Look at, Track first, Track second, @Nullable Near near, double enter, double leave,
            @Nullable Seeker mine, @Nullable Seeker theirs) {
        Pair<Ref> pair = new Pair<>(first.ref, second.ref, near == null ? null : near.by);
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
        state = pairs.get(pair);
        if (state != null && !state.in()) {
            loose.add(pair);
        }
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
                        answers.approach(change.time(), era, pair, near.radius, change.entering(), change.gap());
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
        answers.meet(time, era, pair, new CollisionAnswers.Contact(contact.point(), contact.normal(), velocity,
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
    private void hear(AxionBridge.Touch touch) {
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
        answers.meet(touch.time(), era, pair, new CollisionAnswers.Contact(at.position().plus(touch.arm()), normal,
                normal.scale(-touch.speed()), touch.speed(), energy(pair, touch.speed()), CollisionEvent.Source.AXION,
                false, new Side(one.position(), one.velocity(), one.velocity()),
                new Side(two.position(), two.velocity(), two.velocity()), true));
    }

    // Ce que change une réponse

    /**
     * La route de cette chose a changé à cette heure passée : ce qu'on avait vu ensuite n'a pas eu lieu, et elle est
     * regardée de nouveau depuis là.
     */
    void revise(Ref ref, double time) {
        Track track = paths.track(ref);
        if (track == null) {
            return;
        }
        track.revisedFrom = Math.min(track.revisedFrom, time);
        track.revised = paths.stamp();
        Seeker seeker = seekers.get(ref);
        if (seeker != null) {
            seeker.until = Math.min(seeker.until, time);
        }
        pairs.rewind(ref, time);
        revised.add(ref);
    }
}
