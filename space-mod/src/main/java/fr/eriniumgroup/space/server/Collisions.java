package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.spatial.Displacement;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.collisions.PairWatch.Pair;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.server.Paths.Track;
import fr.eriniumgroup.space.server.Seekers.Seeker;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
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
 * <p>Ici, seulement quand regarder chacun, et qui il a pu approcher. Qui guette est dans {@link Seekers}, et ce que deux
 * choses se sont fait dans {@link PairJudge}.
 *
 * <p>Le travail est fait par étapes, au rang {@link SectorPriority#PHYSICS} de celui de l'espace. Ce qui a été trouvé est
 * dit ensuite, une fois tout jugé : voir {@link CollisionAnswers}. Ce qu'une réponse a fait repartir est alors regardé de
 * nouveau, dans le même tick s'il reste du temps.
 */
final class Collisions {
    private static final double TICK = 0.05;
    /** Des paires jugées par étape : le temps du tick n'est regardé qu'entre deux. */
    private static final int JUDGED_PER_STEP = 16;
    /** Un index dont chaque repère en demande un autre ne fait pas chercher sans fin. */
    private static final int ROUNDS = 8;
    /** Les ticks après lesquels la fenêtre demandée à l'index peut rétrécir : il range alors tout de nouveau. */
    private static final int WINDOW_TICKS = 1200;
    /** Le service des secteurs oublie qu'on a besoin de lui au bout de 1 200 ticks. */
    private static final int SECTOR_TICKS = 600;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final Paths paths;
    private final CollisionAnswers answers;
    private final Seekers seekers;
    private final PairJudge judge;
    private final PriorityQueue<Seeker> due = new PriorityQueue<>(
            Comparator.comparingLong((Seeker seeker) -> seeker.due).thenComparingLong(seeker -> seeker.order));
    /** Celles qu'une réponse a fait repartir d'une heure passée. */
    private final Set<Ref> revised = new LinkedHashSet<>();
    private Look look;
    private boolean judging;
    private boolean queued;
    private boolean readTurn;
    private long tick;
    /** Une autre heure depuis un saut du temps. */
    private long era;
    /** L'heure avant laquelle plus personne ne regardera. */
    private double oldest;
    private double window;
    private double needed;
    private long windowTick;
    private long sectorTick;
    private long looks;
    private long candidates;

    Collisions(SpaceServer space) {
        this.space = space;
        this.paths = new Paths(space);
        this.oldest = now();
        this.answers = new CollisionAnswers(space, this, paths);
        this.seekers = new Seekers(space, this, paths);
        this.judge = new PairJudge(space, this, paths, seekers, answers);
    }

    ProximityWatch watch(Ref around, double radius, Set<Id> kinds) {
        return seekers.watch(around, radius, kinds);
    }

    /** Les choses qu'un mod surveille lui-même ; ce que le profil d'un type guette n'en est pas. */
    Set<Ref> watched() {
        return seekers.watched();
    }

    private double now() {
        return space.simulation().clock().time();
    }

    // Ce qui change

    /** Cette chose a été créée, écrite ou retirée ; un lot abandonné la redit telle qu'elle était. */
    void changed(Ref ref, boolean gone) {
        if (!seekers.possible()) {
            return;
        }
        seekers.changed(ref);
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
            AxionBridge.touches().forEach(judge::hear);
            settle();
        });
        while (look != null || !revised.isEmpty()) {
            attempt(() -> {
                look = look == null ? nextRevised() : look;
                run();
            });
        }
        // Celui qui lève n'empêche pas les autres.
        for (Seeker seeker : List.copyOf(seekers.all())) {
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
     * réponse a pu faire repartir l'une d'elles, ou ce qu'elle a touché et qui y reviendra peut-être : on le suit comme
     * elles, tant que {@code collisions.maxBounces} le laisse repartir du passé.
     */
    void ending(Collection<Ref> refs) {
        if (seekers.isEmpty() || asking()) {
            return;
        }
        Set<Ref> followed = new LinkedHashSet<>(refs);
        followed.forEach(this::last);
        List<Ref> again;
        do {
            tell(followed);
            again = Stream.concat(followed.stream(), refs.stream().flatMap(ref -> judge.partners(ref).stream()))
                    .filter(revised::contains).distinct().toList();
            // Une chose suivie seulement maintenant n'a peut-être pas encore regardé ce qui précède.
            again.forEach(ref -> lookAgain(ref, followed.add(ref)));
        } while (!again.isEmpty());
        for (Ref ref : followed) {
            Track track = paths.track(ref);
            if (track != null) {
                // Tout en est jugé : celle qui reste, ou que quelqu'un prolonge, ne l'est pas deux fois.
                track.fresh = now();
            }
        }
    }

    /** @param whole vrai pour regarder toute sa route qui reste à juger, et pas seulement ce qui en a été récrit */
    private void lookAgain(Ref ref, boolean whole) {
        Track track = paths.track(ref);
        if (revised.remove(ref) && track != null) {
            look(ref, whole ? oldest : track.revisedFrom);
            track.revised = 0;
            track.revisedFrom = Double.POSITIVE_INFINITY;
        }
    }

    private void run() {
        while (look != null) {
            advance();
        }
    }

    /** Juge la route de cette chose jusqu'à maintenant, telle qu'elle est encore. */
    void last(Ref ref) {
        if (oldest < now()) {
            look(ref, oldest);
        }
    }

    /** Un guetteur de plus : son premier regard est pour le prochain tick. */
    void begin(Seeker seeker) {
        paths.wake(seekers::changed);
        await(seeker, tick + 1);
    }

    /** Ce que cherche cette chose a changé, ou ce dont elle est faite. */
    void unmatched(Ref ref) {
        judge.unmatched(ref);
    }

    /** Cette chose n'existe plus. */
    void drop(Ref ref) {
        seekers.close(ref);
        judge.leave(ref);
        revised.remove(ref);
        Seeker seeker = seekers.get(ref);
        paths.drop(ref);
        if (seeker != null) {
            seekers.retire(seeker);
        }
    }

    /** Plus personne ne guette : tout s'oublie. */
    void stop() {
        answers.remember();
        look = null;
        due.clear();
        revised.clear();
        judge.clear();
        paths.sleep();
        window = 0;
        needed = 0;
        sectorTick = 0;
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
        judge.restart(now());
        // Chacun reprend sa place, celui dont le regard vient d'être coupé compris.
        due.clear();
        for (Seeker seeker : seekers.all()) {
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
        if (!seekers.possible()) {
            return;
        }
        List<Ref> known = List.of();
        if (paths.awake()) {
            known = paths.reread();
            restart();
        }
        seekers.reread(known);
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

    Launches launches() {
        return answers.launches();
    }

    /** Donne une vitesse à une chose, d'où elle est : vrai si elle l'a prise. */
    boolean setVelocity(Ref ref, Vec3d velocity) {
        return answers.launches().setVelocity(ref, velocity);
    }

    /**
     * {@return la masse de cette chose pour un choc : infinie pour ce que rien ne fait bouger, vide si personne ne l'a
     * dite}
     */
    OptionalDouble mass(Ref ref) {
        return judge.mass(ref);
    }

    /** Oublie une paire sans rien en dire. */
    void forget(Pair<Ref> pair) {
        judge.forget(pair);
    }

    /**
     * Vrai si ces deux choses sont maintenant deux engins qu'AxionEngine tient au même endroit : leurs chocs sont les
     * siens.
     */
    boolean physical(Ref one, Ref other) {
        return judge.physical(one, other);
    }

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
        judge.rewind(ref, time);
        revised.add(ref);
    }

    // Pour les mesures et les essais

    /**
     * {@return combien guettent, combien de choses sont suivies, de paires gardées ; depuis le démarrage, combien de
     * recherches et de paires jugées ; combien de profils sont à lire ; et combien de choses ces recherches ont trouvées}
     */
    long[] counts() {
        return new long[] {seekers.size(), paths.size(), judge.size(), looks, judge.examined(), seekers.unread(),
                candidates};
    }

    // Le tick

    /** Avant le travail du tick : ce que les mods placent est relevé, ce qu'AxionEngine a dit est jugé. */
    void tick() {
        if (!seekers.possible() && seekers.unread() == 0) {
            return;
        }
        tick = space.server().getTickCount();
        judge.tick(tick);
        seekers.tick();
        if (paths.awake()) {
            paths.sample();
            paths.finish();
            List<AxionBridge.Touch> touches = AxionBridge.touches();
            touches.forEach(judge::hear);
            judge.loosen();
            settle();
            fitWindow();
            keepSectorsAwake();
        }
        if (!queued && (seekers.unread() > 0 || !seekers.isEmpty())) {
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

    private void settle() {
        double least = Math.min(answers.oldest(), look == null ? now() : Math.min(now(), look.from));
        for (Seeker seeker : seekers.all()) {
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
        for (Seeker seeker : seekers.all()) {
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
            if (judge.full()) {
                return Step.NEXT;
            }
            if (look == null) {
                readTurn = !readTurn;
                if (readTurn && seekers.read()) {
                    return Step.MORE;
                }
                look = nextLook();
            }
            if (look != null) {
                advance();
                return Step.MORE;
            }
            if (seekers.read()) {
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
        return seekers.isEmpty() && seekers.unread() == 0 ? Step.DONE : Step.NEXT;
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

    // Regarder

    enum Mode {
        /** Le pas d'un guetteur, pour ce qu'il cherche. */
        ROUTINE,
        /** La route d'une chose a été récrite : elle se regarde de nouveau, pour elle et pour ceux qui l'avaient déjà vue. */
        REVISED,
        /** Une chose va changer de forme : tout ce qui la cherche la juge jusqu'à maintenant. */
        LAST
    }

    /** Une chose, une durée pendant laquelle elle n'a pas sauté, et ce qu'elle a pu y rencontrer. */
    static final class Look {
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
                if (current != look || i > 0 && judge.full() && current.mode != Mode.LAST) {
                    return;
                }
                judge.judge(current, current.others.get(current.next++));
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
        if (judge.body(ref) != null) {
            return true;
        }
        Pose at = paths.pose(ref, now(), false);
        return at != null && space.sectors().inSight(at.position(), paths.context(now(), false));
    }

    // Chercher

    /** Tout ce que cette chose a pu approcher : ce que l'index trouve, et ce qui était déjà avec elle. */
    private List<Ref> others(Look at) {
        Ref ref = at.track.ref;
        Set<Ref> found = new LinkedHashSet<>(judge.partners(ref));
        Profiles.Known known = paths.known(at.track);
        double reach = at.seeker == null ? 0 : at.seeker.reach();
        if (at.mode != Mode.ROUTINE) {
            // Tous ceux qui la cherchent : un guetteur qui voit loin ne fait pas chercher si loin pour les autres.
            Seekers.Wide far = seekers.wide();
            found.addAll(far.seekers());
            reach = Math.max(reach, far.others());
        }
        if (known != null) {
            search(at, reach + known.radius, found);
        }
        found.remove(ref);
        return List.copyOf(found);
    }

    private void search(Look at, double reach, Set<Ref> found) {
        Ref ref = at.track.ref;
        double now = now();
        widen(now - at.from);
        TreeSet<Double> times = judge.times(at.from, at.end, PairJudge.plan(at.end - at.from), ref, ref);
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
}
