package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.spatial.PhysicalProfile;
import fr.eriniumgroup.space.api.spatial.ProximityWatch;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.server.Paths.Track;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import javax.annotation.Nullable;

/**
 * Qui heurte quoi, et qui guette quoi : ce que dit le profil de chaque chose, et ce que les mods surveillent. Un profil
 * n'est relu que s'il a pu changer. Fil du serveur seulement.
 */
final class Seekers {
    /** Des profils lus par étape : le temps du tick n'est regardé qu'entre deux. */
    private static final int READ_PER_STEP = 16;
    /** Tant de guetteurs, ceux qui voient le plus loin, sont testés un par un au lieu d'élargir la recherche de tous. */
    private static final int WIDEST = 64;

    /** Une approche à guetter autour d'une chose. */
    record Near(double radius, Set<Id> kinds, Object by) {
        /** {@return à quelle distance on n'en est plus proche} Au contact, un arrondi ne doit pas suffire. */
        double leave() {
            return Math.max(radius * (1 + SpaceConfig.PROXIMITY_EXIT_MARGIN.get()), radius + PairJudge.APART);
        }

        boolean wants(Ref ref, Profiles.Known known) {
            return ofLayer(kinds, ref, known);
        }
    }

    private static boolean ofLayer(Set<Id> wanted, Ref ref, Profiles.Known known) {
        return wanted.contains(ref.kind()) || known.profile.layers().stream().anyMatch(wanted::contains);
    }

    /** Une chose qui heurte ou qui guette. */
    static final class Seeker {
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
            double reach = hits.isEmpty() ? 0 : PairJudge.APART;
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
    record Wide(List<Ref> seekers, double others) {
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

    private final SpaceServer space;
    private final Collisions collisions;
    private final Paths paths;
    /** Vrai si un mod peut donner un profil à quelque chose. */
    private final boolean declared;
    /** Ce dont il faut lire le profil : lui seul dit si une chose guette. */
    private final Set<Ref> unread = new LinkedHashSet<>();
    private final Map<Ref, Seeker> seekers = new HashMap<>();
    private final Map<Ref, List<Watch>> watches = new HashMap<>();
    /** Ceux qui voient le plus loin ; nul : à refaire. */
    private Wide wide;
    private boolean enabled;
    private int toRead;
    /** Combien de guetteurs heurtent quelque chose. */
    private int hitting;

    Seekers(SpaceServer space, Collisions collisions, Paths paths) {
        this.space = space;
        this.collisions = collisions;
        this.paths = paths;
        this.declared = declared(EriniumSpace.registrations());
        this.enabled = SpaceConfig.COLLISIONS_ENABLED.get();
        if (declared) {
            unread.addAll(space.feeder().all());
        }
    }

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

    /** Vrai si quelque chose peut un jour heurter ou guetter : sinon, il n'y a rien à suivre. */
    boolean possible() {
        return declared || !watches.isEmpty() || !seekers.isEmpty();
    }

    boolean isEmpty() {
        return seekers.isEmpty();
    }

    int size() {
        return seekers.size();
    }

    Collection<Seeker> all() {
        return seekers.values();
    }

    /** {@return ce que cherche cette chose, {@code null} si elle ne cherche rien} */
    @Nullable
    Seeker get(Ref ref) {
        return seekers.get(ref);
    }

    /** {@return combien de profils sont à lire} */
    int unread() {
        return unread.size();
    }

    private double now() {
        return space.simulation().clock().time();
    }

    // Les surveillances des mods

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

    /** Cette chose n'existe plus : personne ne guette plus autour d'elle. */
    void close(Ref ref) {
        for (Watch watch : List.copyOf(watches.getOrDefault(ref, List.of()))) {
            watch.close();
        }
        unread.remove(ref);
    }

    // Lire les profils

    /** Au début d'un tick : ce qui est à lire maintenant peut l'être dans ce tick, ce qui s'y ajoute attendra le suivant. */
    void tick() {
        wide = null;
        toRead = unread.size();
        if (enabled != SpaceConfig.COLLISIONS_ENABLED.get()) {
            enabled = !enabled;
            unread.addAll(space.feeder().all());
        }
    }

    /** Ce que dit cette chose a pu changer. */
    void changed(Ref ref) {
        if (declared || watches.containsKey(ref) || paths.track(ref) != null) {
            unread.add(ref);
        }
    }

    /** Tout a pu changer sans être dit, ces choses comprises. */
    void reread(Collection<Ref> refs) {
        unread.addAll(refs);
        if (declared) {
            unread.addAll(space.feeder().all());
        }
        unread.addAll(seekers.keySet());
    }

    /** {@return faux s'il n'y a plus rien à lire dans ce tick} */
    boolean read() {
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
            collisions.drop(ref);
            return;
        }
        boolean other = track != null && track.known != null && track.known != known && !same(track.known, known);
        if (other) {
            // Elle a changé de forme : sa route d'avant se juge avec l'ancienne.
            collisions.last(ref);
            track.fresh = now();
        }
        if (track != null) {
            track.known = known;
        }
        seek(ref, known);
        if (other) {
            collisions.unmatched(ref);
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
            collisions.begin(seeker);
        }
        if (!seeker.hits.equals(hits) || !seeker.nears.equals(nears)) {
            hitting += (hits.isEmpty() ? 0 : 1) - (seeker.hits.isEmpty() ? 0 : 1);
            seeker.hits = hits;
            seeker.nears = List.copyOf(nears);
            seeker.seen = -1;
            wide = null;
            listen();
            collisions.unmatched(ref);
        }
    }

    /** Demande à AxionEngine ses contacts, si quelqu'un heurte quelque chose. */
    private void listen() {
        AxionBridge.listenToTouches(hitting > 0, () -> SpaceConfig.COLLISIONS_AXION_MIN_IMPULSE.get(), this::now);
    }

    void retire(Seeker seeker) {
        // Son tour, s'il l'attend encore, sera passé.
        seeker.closed = true;
        seekers.remove(seeker.ref);
        wide = null;
        hitting -= seeker.hits.isEmpty() ? 0 : 1;
        collisions.unmatched(seeker.ref);
        listen();
        if (seekers.isEmpty()) {
            collisions.stop();
        }
    }

    /** {@return ceux qui voient le plus loin, et jusqu'où voient les autres} */
    Wide wide() {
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
}
