package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.objects.SpaceObject;
import fr.eriniumgroup.space.api.sectors.SectorContext;
import fr.eriniumgroup.space.api.sectors.SectorFiller;
import fr.eriniumgroup.space.api.sectors.SectorHold;
import fr.eriniumgroup.space.api.sectors.SectorPriority;
import fr.eriniumgroup.space.api.sectors.SectorService;
import fr.eriniumgroup.space.api.sectors.SectorState;
import fr.eriniumgroup.space.api.sectors.SectorStateEvent;
import fr.eriniumgroup.space.api.sectors.SectorView;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.objects.FreeObject;
import fr.eriniumgroup.space.core.sectors.SectorRecord;
import fr.eriniumgroup.space.core.sectors.SectorRegistry;
import fr.eriniumgroup.space.core.sectors.SectorWalk;
import fr.eriniumgroup.space.core.sectors.WorkBudget.Step;
import fr.eriniumgroup.space.core.spatial.SectorKey;
import fr.eriniumgroup.space.core.spatial.Sweep;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.Records;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les secteurs de l'espace : qui les éveille, ce que les mods y mettent, et ce qu'on en dit. Reprendre un secteur est
 * l'affaire de {@link SectorReclaim}. Fil du serveur seulement.
 *
 * <p>Un guetteur est un joueur, un engin où quelqu'un est monté ou une prise. Il se tient dans un secteur, et sa veille est
 * la boule de secteurs autour de celui-là, commune à tous ceux qui s'y tiennent : elle n'est refaite que si l'un d'eux
 * change de secteur. Sans remplisseur, secteur rempli ni prise, personne n'est guetté tant qu'aucun mod ne pose de
 * question.
 */
final class SectorServiceImpl implements SectorService {
    /**
     * Ce que les secteurs font au plus en un tick, même sans limite de temps : autant de secteurs demandés aux mods, et de
     * choses regardées pour en reprendre. Une prise sans fin ne doit pas arrêter le serveur ; la suite passe au tick suivant.
     */
    private static final int PER_TICK = 65_536;
    /** Les places regardées au plus pour trouver un secteur de plus. */
    private static final int EFFORT = 64;
    /** Tous les combien de ticks un guetteur cherche les secteurs des astres qui passent. */
    private static final int PASSING_TICKS = 10;
    /** Combien de ticks les secteurs sont encore guettés après la question d'un mod, si rien d'autre ne le demande. */
    private static final int ASKED_FOR_TICKS = 1200;

    /** @param fills faux pour les secteurs d'un astre qui passe : on éveille ceux qui sont remplis, sans en remplir */
    private record Spot(SectorKey centre, double radius, SectorPriority rank, boolean fills) {
    }

    /** Les secteurs autour d'un endroit, tant qu'un guetteur s'y tient. */
    private final class Watch {
        final Spot spot;
        final SectorWalk walk;
        /** Ceux qu'elle tient éveillés : les secteurs remplis à sa portée. */
        final Set<SectorKey> awake = new HashSet<>();
        /** Ceux où un remplisseur a levé, dont elle garde le souvenir tant qu'elle est là. */
        final Set<SectorKey> failed = new HashSet<>();
        int watchers;
        boolean closed;

        Watch(Spot spot) {
            this.spot = spot;
            this.walk = new SectorWalk(spot.centre(), spot.radius(), size);
        }

        boolean covers(SectorKey sector) {
            return SectorWalk.covers(spot.centre(), sector, spot.radius(), size);
        }
    }

    private static final class Watcher {
        /** Autour de lui, dans le repère où il se tient. */
        @Nullable
        Watch main;
        /** Dans les autres repères de son système où des secteurs sont remplis à sa portée. */
        List<Watch> passing = List.of();
        /** Son tour de chercher les astres qui passent : ils ne le font pas tous au même tick. */
        final int turn;

        Watcher(int turn) {
            this.turn = turn;
        }
    }

    private record Stand(SpacePos at, SectorKey sector) {
    }

    private record Change(SectorKey sector, SectorState from, SectorState to) {
    }

    private final SpaceServer space;
    private final CachedStore store;
    private final SectorRegistry registry;
    private final List<SectorFiller> fillers;
    private final SectorReclaim reclaim;
    private final int perTick;
    private int size;
    private int ticks;
    private int turns;
    private int wantedUntil;
    private int askedNow;
    private int filledNow;
    private boolean stopped;

    /** Par joueur (UUID) ou par engin ({@link Ref}). */
    private final Map<Object, Watcher> watchers = new HashMap<>();
    private final Set<Hold> holds = new LinkedHashSet<>();
    private final Map<Spot, Watch> watches = new LinkedHashMap<>();
    /** Par secteur rempli, combien de veilles le tiennent éveillé. */
    private final Map<SectorKey, Integer> awake = new HashMap<>();
    /** Ceux que plus personne ne guette et qui ne dorment pas encore, avec le tick où on les a quittés. */
    private final Map<SectorKey, Integer> leaving = new LinkedHashMap<>();
    /** Où en sont les secteurs remplis qui ont changé d'état depuis le démarrage : actif, au repos ou à reprendre. */
    private final Map<SectorKey, SectorState> said = new HashMap<>();
    /** Les remplisseurs qui ont levé dans un secteur, tant qu'une veille le couvre : ils y sont rappelés à la prochaine. */
    private final Map<SectorKey, Set<Id>> failed = new HashMap<>();
    /** Les secteurs repris que le disque tient encore, avec l'écriture qui les efface. */
    private final Map<SectorKey, Long> compacting = new LinkedHashMap<>();
    private final List<Change> changes = new ArrayList<>();
    /** Les repères où un secteur est rempli, par système, et le tick où on les a relevés. */
    private Map<Id, List<Ref>> frames = Map.of();
    private int framesUntil;
    /** Ce qu'un remplisseur est en train de remplir : ses propres changements ne comptent pas. */
    @Nullable
    private FreeObject.Origin filling;
    /** Un remplisseur dit s'il veut d'un secteur : qu'il demande lui-même où en est ce secteur ne le redemande pas. */
    private boolean asking;

    SectorServiceImpl(SpaceServer space) {
        this(space, PER_TICK);
    }

    /** @param perTick ce que les secteurs font au plus en un tick ({@link #PER_TICK}) */
    SectorServiceImpl(SpaceServer space, int perTick) {
        this(space, space.simulation().store(), EriniumSpace.registrations().sectorFillers.all(), perTick);
        adoptLost();
    }

    SectorServiceImpl(SpaceServer space, Records records, Collection<SectorFiller> fillers) {
        this(space, records, fillers, PER_TICK);
    }

    private SectorServiceImpl(SpaceServer space, Records records, Collection<SectorFiller> fillers, int perTick) {
        this.space = space;
        this.store = space.simulation().store();
        this.registry = new SectorRegistry(records, now());
        this.fillers = List.copyOf(fillers);
        this.perTick = perTick;
        this.reclaim = new SectorReclaim(space, this, perTick);
        this.size = wantedSize();
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        if (size != SpaceConfig.OBJECT_SECTOR_SIZE.get()) {
            EriniumSpace.LOGGER.warn("Space: objects.sectorSize is ignored, this world already has sectors of {} m", size);
        }
    }

    /**
     * L'enregistrement d'un secteur peut se perdre avec un fichier abîmé, et ses objets rester. Il reste alors rempli par ceux
     * qui les y ont mis, qui les referaient par-dessus ; et il n'est plus à reprendre, on ne sait plus si on y a touché.
     */
    private void adoptLost() {
        Map<SectorKey, Set<Id>> lost = new LinkedHashMap<>();
        for (FreeObject object : space.objects().records()) {
            FreeObject.Origin origin = object.origin();
            if (origin != null && registry.get(origin.sector()).isEmpty() && !registry.unreadable(origin.sector())) {
                lost.computeIfAbsent(origin.sector(), same -> new HashSet<>()).add(origin.filler());
            }
        }
        if (lost.isEmpty()) {
            return;
        }
        store.batch(false, () -> lost.forEach((sector, left) -> registry.adopt(sector, left, size, now())));
        EriniumSpace.LOGGER.warn("Space: the records of {} sectors are lost, not what is in them: they stay filled, are taken "
                + "as {} m wide and as changed by someone, and will not be taken back", lost.size(), size);
    }

    /**
     * L'arête de ce monde, sinon celle du réglage. Tant qu'un secteur ne se lit pas, celle qu'on avait ne change plus : le
     * sien est peut-être de celle-là.
     */
    private int wantedSize() {
        return registry.size().orElseGet(() -> size > 0 && registry.unreadable() > 0 ? size
                : SpaceConfig.OBJECT_SECTOR_SIZE.get());
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    private MotionContext context() {
        return space.places().context(now()).remembering();
    }

    List<Notice> problems() {
        return registry.problems();
    }

    /** Combien d'endroits sont guettés. */
    int watched() {
        return watches.size();
    }

    // Le tick

    void tick() {
        ticks++;
        askedNow = 0;
        filledNow = 0;
        if (size != wantedSize()) {
            dropWatches();
            failed.clear();
            size = wantedSize();
        }
        for (Hold hold : List.copyOf(holds)) {
            if (!exists(hold.around)) {
                hold.close();
            }
        }
        if (used()) {
            settle();
        } else if (!watchers.isEmpty()) {
            dropWatches();
        }
        rest();
        compacted();
        reclaim.tick(ticks);
    }

    /** Vrai si quelqu'un se sert des secteurs : sinon, aucun joueur n'est même regardé. */
    private boolean used() {
        return !fillers.isEmpty() || !registry.isEmpty() || !holds.isEmpty() || ticks < wantedUntil;
    }

    /** Un mod demande qui est actif : il aura une réponse juste, même si rien d'autre ne faisait guetter les secteurs. */
    private void wanted() {
        boolean before = used();
        wantedUntil = ticks + ASKED_FOR_TICKS;
        if (!before) {
            settle();
        }
    }

    private void dropWatches() {
        watchers.values().forEach(this::leave);
        watchers.clear();
        holds.forEach(hold -> leave(hold.watcher));
    }

    /** Oublie tout ce qui est en mémoire, comme un arrêt : ce que quelqu'un tient encore d'ici ne fait plus rien. */
    void stop() {
        stopped = true;
        holds.forEach(hold -> hold.open = false);
        watches.values().forEach(watch -> watch.closed = true);
        holds.clear();
        watches.clear();
        watchers.clear();
    }

    boolean stopped() {
        return stopped;
    }

    void reclaimNow() {
        reclaim.start(ticks);
    }

    long reclaimLooked() {
        return reclaim.looked();
    }

    /** Ce qui ne se lit pas et empêche toute reprise, par table ; vide si le réglage ne reprend rien. */
    Map<String, Integer> unreadableRecords() {
        return SpaceConfig.SECTOR_RECLAIM_HOURS.get() > 0 ? reclaim.unreadable() : Map.of();
    }

    /** Combien de secteurs ne se lisent pas. */
    int unreadable() {
        return registry.unreadable();
    }

    // Qui se tient où

    private void settle() {
        MotionContext context = context();
        double radius = SpaceConfig.SECTOR_ACTIVE_RADIUS.get();
        Set<Object> present = new HashSet<>();
        if (radius > 0) {
            for (ServerPlayer player : List.copyOf(space.server().getPlayerList().getPlayers())) {
                UUID id = player.getUUID();
                present.add(id);
                look(id, () -> space.viewpoints().now(player).map(pose -> stand(pose.position(), context)), radius, context);
                Ref craft = space.vessels().vesselOf(id).map(vessel -> Ref.vessel(vessel.id())).orElse(null);
                if (craft != null && present.add(craft)) {
                    look(craft, () -> stand(craft, context), radius, context);
                }
            }
        }
        for (Hold hold : List.copyOf(holds)) {
            hold.settle(context);
        }
        watchers.entrySet().removeIf(entry -> {
            boolean gone = !present.contains(entry.getKey());
            if (gone) {
                leave(entry.getValue());
            }
            return gone;
        });
    }

    /** Un joueur ou un engin : il guette tant qu'il est parmi les guetteurs. */
    private void look(Object who, Supplier<Optional<Stand>> where, double radius, MotionContext context) {
        Watcher watcher = watchers.computeIfAbsent(who, same -> new Watcher(turns++ % PASSING_TICKS));
        look(watcher, () -> watchers.get(who) == watcher, where, radius, SectorPriority.PLAYERS, context);
    }

    private Stand stand(SpacePos at, MotionContext context) {
        return new Stand(at, sector(at, context));
    }

    /** Autour d'un astre ou d'un système, dans sa propre grille ; autour du reste, dans celle de qui domine là. */
    private Optional<Stand> stand(Ref around, MotionContext context) {
        return context.poseOf(around).map(Pose::position)
                .map(at -> around.kind().equals(Ref.BODY) || around.kind().equals(Ref.SYSTEM)
                        ? new Stand(at, new SectorKey(around, 0, 0, 0)) : stand(at, context));
    }

    /**
     * Ce guetteur est maintenant là, ou nulle part. Une place peut dépendre de la loi d'un mod, qui peut lever, ou renvoyer
     * ce guetteur : tout est demandé d'abord, puis tout est changé d'un trait.
     *
     * @param watching s'il guette encore
     */
    private void look(Watcher watcher, BooleanSupplier watching, Supplier<Optional<Stand>> where, double radius,
            SectorPriority rank, MotionContext context) {
        ModCalls.askOften("sectors around someone", false, () -> {
            Stand stand = where.get().orElse(null);
            if (!watching.getAsBoolean()) {
                return false;
            }
            if (stand == null) {
                leave(watcher);
                return false;
            }
            Spot here = watcher.main == null ? null : watcher.main.spot;
            boolean search = here == null || here.radius() != radius || ticks % PASSING_TICKS == watcher.turn
                    || !here.centre().frame().equals(stand.sector().frame());
            List<Spot> passing = search ? passing(stand, radius, context) : List.of();
            if (!watching.getAsBoolean()) {
                return false;
            }
            // Le nouveau d'abord : un secteur encore à portée ne s'endort pas entre les deux.
            Watch before = watcher.main;
            watcher.main = open(new Spot(stand.sector(), radius, rank, true));
            if (search) {
                List<Watch> passed = watcher.passing;
                watcher.passing = passing.stream().map(this::open).toList();
                passed.forEach(this::close);
            }
            if (before != null) {
                close(before);
            }
            return true;
        });
    }

    /** Les autres repères où des secteurs sont remplis à portée : une lune qui passe apporte les siens. */
    private List<Spot> passing(Stand stand, double radius, MotionContext context) {
        List<Spot> passing = new ArrayList<>();
        for (Ref frame : framesIn(stand.at().system())) {
            SectorKey centre = frame.equals(stand.sector().frame()) ? null : grid(frame, stand.at(), context);
            if (centre != null && !registry.near(centre, radius).isEmpty()) {
                passing.add(new Spot(centre, radius, SectorPriority.BACKGROUND, false));
            }
        }
        return passing;
    }

    /** Les repères de ce système où un secteur est rempli. */
    List<Ref> framesIn(Id system) {
        if (ticks >= framesUntil) {
            Map<Id, List<Ref>> found = new HashMap<>();
            for (Ref frame : registry.frames()) {
                Optional<Id> id = Places.id(frame);
                (frame.kind().equals(Ref.SYSTEM) ? id : id.flatMap(space.universe().universe()::body).map(Body::system))
                        .ifPresent(at -> found.computeIfAbsent(at, same -> new ArrayList<>()).add(frame));
            }
            frames = found;
            framesUntil = ticks + PASSING_TICKS;
        }
        return frames.getOrDefault(system, List.of());
    }

    private void leave(Watcher watcher) {
        Watch main = watcher.main;
        List<Watch> passing = watcher.passing;
        watcher.main = null;
        watcher.passing = List.of();
        if (main != null) {
            close(main);
        }
        passing.forEach(this::close);
    }

    private Watch open(Spot spot) {
        Watch watch = watches.get(spot);
        if (watch == null) {
            Watch opened = new Watch(spot);
            watch = opened;
            watches.put(spot, opened);
            registry.near(spot.centre(), spot.radius()).forEach(sector -> wake(opened, sector));
            if (spot.fills() && !fillers.isEmpty()) {
                space.work().submitSteps(spot.rank(), () -> advance(opened));
            }
        }
        watch.watchers++;
        return watch;
    }

    private void close(Watch watch) {
        if (--watch.watchers > 0) {
            return;
        }
        watch.closed = true;
        watches.remove(watch.spot);
        for (SectorKey sector : watch.awake) {
            if (awake.merge(sector, -1, Integer::sum) == 0) {
                awake.remove(sector);
                leaving.put(sector, ticks);
            }
        }
        // Ceux où un remplisseur a levé restent connus tant qu'une autre veille les couvre.
        for (SectorKey sector : watch.failed) {
            Watch other = watching(sector);
            if (other != null) {
                other.failed.add(sector);
            } else {
                failed.remove(sector);
            }
        }
    }

    private void wake(Watch watch, SectorKey sector) {
        if (watch.awake.add(sector) && awake.merge(sector, 1, Integer::sum) == 1 && leaving.remove(sector) == null) {
            registry.wake(sector);
            say(sector, SectorState.ACTIVE);
        }
    }

    /** Endort ceux qu'on a quittés depuis assez longtemps ; le plus anciennement quitté est le premier. */
    private void rest() {
        long idle = 20L * SpaceConfig.SECTOR_IDLE_SECONDS.get();
        Iterator<Map.Entry<SectorKey, Integer>> left = leaving.entrySet().iterator();
        while (left.hasNext()) {
            Map.Entry<SectorKey, Integer> next = left.next();
            if (ticks - next.getValue() < idle) {
                return;
            }
            left.remove();
            registry.rest(next.getKey(), now());
            say(next.getKey(), SectorState.IDLE);
        }
    }

    /** La veille d'un guetteur qui a ce secteur autour de lui, dans le repère où il se tient ; {@code null} sans personne. */
    @Nullable
    private Watch watching(SectorKey sector) {
        for (Watch watch : watches.values()) {
            if (watch.spot.fills() && watch.covers(sector)) {
                return watch;
            }
        }
        return null;
    }

    /** Vrai si cette place est à portée d'un guetteur, dans quelque repère que ce soit. */
    boolean inSight(SpacePos at, MotionContext context) {
        // Une copie : la loi d'un astre est le code d'un mod, qui peut prendre ou fermer une prise.
        for (Watch watch : List.copyOf(watches.values())) {
            SectorKey sector = grid(watch.spot.centre().frame(), at, context);
            if (sector != null && watch.covers(sector)) {
                return true;
            }
        }
        return false;
    }

    // Le remplissage

    /** Une étape de la veille d'un endroit, un secteur au plus demandé aux mods : l'heure est regardée entre deux. */
    private Step advance(Watch watch) {
        if (watch.closed) {
            return Step.DONE;
        }
        int most = SpaceConfig.SECTOR_FILL_PER_TICK.get();
        if (askedNow >= perTick || most > 0 && filledNow >= most) {
            return Step.LATER;
        }
        askedNow++;
        SectorWalk.Move move = watch.walk.next(EFFORT);
        if (move == SectorWalk.Move.DONE) {
            return Step.DONE;
        }
        if (move == SectorWalk.Move.FOUND && fill(watch, watch.walk.sector())) {
            filledNow++;
        }
        return Step.MORE;
    }

    /** {@return si un remplisseur au moins voulait de ce secteur, qu'il ait réussi ou non} */
    private boolean fill(Watch watch, SectorKey sector) {
        boolean tried = false;
        for (SectorFiller filler : fillers) {
            // Le code du précédent a pu renvoyer tout le monde ailleurs.
            if (!watch.closed && wants(filler, sector)) {
                tried = true;
                fill(filler, sector);
            }
        }
        return tried;
    }

    private boolean wants(SectorFiller filler, SectorKey sector) {
        if (registry.unreadable(sector) || failed.getOrDefault(sector, Set.of()).contains(filler.id())
                || registry.get(sector).filter(known -> known.filledBy().contains(filler.id())).isPresent()) {
            return false;
        }
        boolean before = asking;
        asking = true;
        try {
            return filler.fills(sector, space.server());
        } catch (RuntimeException e) {
            failure(filler, sector, e);
            return false;
        } finally {
            asking = before;
        }
    }

    private void failure(SectorFiller filler, SectorKey sector, RuntimeException e) {
        // Celui qui a levé a pu renvoyer tout le monde : la prochaine approche le rappellera de toute façon.
        Watch watch = watching(sector);
        if (watch != null) {
            watch.failed.add(sector);
            failed.computeIfAbsent(sector, same -> new HashSet<>()).add(filler.id());
        }
        String what = "sector filler " + filler.id();
        if (EriniumSpace.registrations().failures.toSay(what)) {
            EriniumSpace.LOGGER.error("{} failed in {}, which stays as it was until someone comes back (said once a minute)",
                    what, sector, e);
        }
    }

    /** Tout ou rien : les objets et la marque du passage de ce remplisseur sont du même lot. */
    private void fill(SectorFiller filler, SectorKey sector) {
        boolean known = registry.get(sector).isPresent();
        Filling context = new Filling(new FreeObject.Origin(sector, filler.id()));
        filling = context.origin;
        try {
            store.batch(false, () -> {
                filler.fill(context);
                registry.fill(sector, filler.id(), size);
                // Fini ici : ceux à qui l'on dit ensuite ce qui a changé ne remplissent plus rien.
                context.open = false;
                filling = null;
            });
        } catch (RuntimeException e) {
            failure(filler, sector, e);
            return;
        } finally {
            context.open = false;
            filling = null;
        }
        compacting.remove(sector);
        if (!known) {
            // Peut-être le premier de son repère.
            framesUntil = ticks;
            said.put(sector, SectorState.ACTIVE);
            changes.add(new Change(sector, SectorState.KNOWN, SectorState.ACTIVE));
        }
        for (Watch watch : watches.values()) {
            if (watch.covers(sector)) {
                wake(watch, sector);
            }
        }
        if (!awake.containsKey(sector)) {
            leaving.putIfAbsent(sector, ticks);
        }
    }

    private final class Filling implements SectorContext {
        final FreeObject.Origin origin;
        final int edge = size;
        boolean open = true;

        Filling(FreeObject.Origin origin) {
            this.origin = origin;
        }

        @Override
        public SectorKey sector() {
            return origin.sector();
        }

        @Override
        public int size() {
            return edge;
        }

        @Override
        public MinecraftServer server() {
            return space.server();
        }

        @Override
        public long seed() {
            return Seeds.derive(space.universeSeed(), origin.sector(), origin.filler());
        }

        @Override
        public SpaceObject spawn(Id type, Anchor at, CompoundTag data, double lifetime) {
            if (!open) {
                throw new IllegalStateException("sector " + origin.sector() + " is no longer being filled");
            }
            return space.objects().spawn(type, at, data, lifetime, origin);
        }
    }

    /** Vrai si le changement de cet objet est à noter : un remplisseur l'avait mis là, et personne n'y avait touché. */
    boolean touches(FreeObject object) {
        FreeObject.Origin origin = object.origin();
        return origin != null && !origin.equals(filling) && registry.untouched(origin.sector());
    }

    /** Quelqu'un a changé ce que contient ce secteur, dans le lot en cours. */
    void touched(SectorKey sector) {
        if (registry.touch(sector)) {
            store.afterCommit(() -> {
                if (said.get(sector) == SectorState.REMOVABLE) {
                    say(sector, SectorState.IDLE);
                }
            });
        }
    }

    // Reprendre un secteur

    /** Ceux où personne n'a rien touché et qui dorment depuis cette heure. */
    List<SectorKey> untouchedSince(double time) {
        return registry.untouchedSince(time);
    }

    Optional<SectorRecord> record(SectorKey sector) {
        return registry.get(sector);
    }

    /** Vrai si personne n'y a touché et si on l'a quitté depuis cette heure au moins. */
    boolean quietSince(SectorKey sector, double time) {
        return !awake.containsKey(sector) && !leaving.containsKey(sector) && registry.get(sector)
                .filter(known -> !known.touched() && known.lastActivity() <= time).isPresent();
    }

    /** Les choses qu'une prise suit. */
    void holding(Consumer<Ref> sink) {
        holds.forEach(hold -> sink.accept(hold.around));
    }

    void removable(SectorKey sector) {
        say(sector, SectorState.REMOVABLE);
    }

    /** Ceux qu'on disait à reprendre et qui ne le sont plus : le réglage a changé. */
    void keep(double limit) {
        List<SectorKey> kept = said.entrySet().stream().filter(entry -> entry.getValue() == SectorState.REMOVABLE
                && !quietSince(entry.getKey(), limit)).map(Map.Entry::getKey).toList();
        kept.forEach(sector -> say(sector, SectorState.IDLE));
    }

    /** Reprend ce secteur et tout ce qu'il contient, d'un seul coup. */
    void take(SectorKey sector, List<FreeObject> made) {
        store.batch(false, () -> {
            // Avant les retraits : ceux à qui l'on dit ensuite chaque objet parti voient un secteur déjà repris.
            store.afterCommit(() -> {
                said.remove(sector);
                compacting.put(sector, store.written());
                changes.add(new Change(sector, SectorState.REMOVABLE, SectorState.TO_COMPACT));
            });
            made.forEach(object -> space.objects().takeBack(object.id()));
            registry.remove(sector);
        });
    }

    private void compacted() {
        compacting.entrySet().removeIf(entry -> {
            boolean saved = store.saved(entry.getValue());
            if (saved) {
                changes.add(new Change(entry.getKey(), SectorState.TO_COMPACT, SectorState.ABSENT));
            }
            return saved;
        });
    }

    // Ce qu'on en dit

    private void say(SectorKey sector, SectorState to) {
        if (registry.get(sector).isEmpty()) {
            return;
        }
        SectorState from = shown(sector);
        if (from != to) {
            said.put(sector, to);
            changes.add(new Change(sector, from, to));
        }
    }

    /** L'état d'un secteur rempli. */
    private SectorState shown(SectorKey sector) {
        SectorState now = said.get(sector);
        return now != null ? now : space.objects().madeIn(sector).isEmpty() ? SectorState.GENERATED : SectorState.LOADED;
    }

    /** Annonce les changements du tick. Ce qu'un auditeur fait changer est pour le suivant. */
    void tell() {
        List<Change> now = List.copyOf(changes);
        changes.clear();
        for (Change change : now) {
            ModCalls.askOften("a listener of SectorStateEvent", false, () -> MinecraftForge.EVENT_BUS
                    .post(new SectorStateEvent(seen(change.sector()), change.from(), change.to())));
        }
    }

    /** Combien de secteurs remplis sont dans chaque état, et combien sont repris sans que le disque le sache encore. */
    Map<SectorState, Integer> states() {
        Map<SectorState, Integer> states = new EnumMap<>(SectorState.class);
        registry.all().forEach(sector -> states.merge(shown(sector.key()), 1, Integer::sum));
        if (!compacting.isEmpty()) {
            states.put(SectorState.TO_COMPACT, compacting.size());
        }
        return states;
    }

    private record Seen(SectorKey key, int size, SectorState state, Set<Id> filledBy, List<UUID> objects, boolean touched,
            OptionalDouble lastActivity) implements SectorView {
    }

    private SectorView seen(SectorKey sector) {
        SectorRecord known = registry.get(sector).orElse(null);
        List<UUID> objects = space.objects().madeIn(sector).stream().map(FreeObject::id).toList();
        return new Seen(sector, size, state(sector, known), known == null ? Set.of() : known.filledBy(), objects,
                known == null ? registry.unreadable(sector) : known.touched(),
                known == null ? OptionalDouble.empty() : OptionalDouble.of(known.awake() ? now() : known.lastActivity()));
    }

    private SectorState state(SectorKey sector, @Nullable SectorRecord known) {
        if (known != null) {
            return shown(sector);
        }
        if (watching(sector) != null) {
            return failed.containsKey(sector) || asking || fillers.stream().anyMatch(filler -> wants(filler, sector))
                    ? SectorState.KNOWN : SectorState.ACTIVE;
        }
        if (compacting.containsKey(sector)) {
            return SectorState.TO_COMPACT;
        }
        return registry.unreadable(sector) ? shown(sector) : SectorState.ABSENT;
    }

    // Le service

    @Override
    public int size() {
        onServerThread();
        return size;
    }

    @Override
    public SectorKey at(SpacePos at) {
        onServerThread();
        return sector(Objects.requireNonNull(at, "at"), context());
    }

    @Override
    public boolean dominates(SectorKey sector) {
        onServerThread();
        MotionContext context = context();
        return exists(Objects.requireNonNull(sector, "sector").frame()) && context.poseOf(sector.frame())
                .map(frame -> frame.position().plus(frame.orientation().rotate(sector.centre(size))))
                .filter(middle -> sector(middle, context).frame().equals(sector.frame())).isPresent();
    }

    private SectorKey sector(SpacePos at, MotionContext context) {
        Ref system = Ref.system(at.system());
        Ref frame = space.universe().universe().dominantBodyAt(at, context.time()).map(body -> Ref.body(body.id()))
                .orElse(system);
        SectorKey found = grid(frame, at, context);
        return found != null ? found : Objects.requireNonNull(grid(system, at, context));
    }

    /** Le secteur de cette place dans la grille de ce repère ; {@code null} s'il est ailleurs, ou nulle part. */
    @Nullable
    SectorKey grid(Ref frame, SpacePos at, MotionContext context) {
        if (frame.kind().equals(Ref.SYSTEM)) {
            return frame.key().equals(at.system().toString())
                    ? SectorKey.of(frame, Sweep.between(SpacePos.origin(at.system()), at), size) : null;
        }
        Pose pose = context.poseOf(frame).orElse(null);
        return pose == null || !pose.position().system().equals(at.system()) ? null
                : SectorKey.of(frame, pose.orientation().conjugate().rotate(Sweep.between(pose.position(), at)), size);
    }

    @Override
    public SectorView view(SectorKey sector) {
        onServerThread();
        Objects.requireNonNull(sector, "sector");
        wanted();
        return seen(sector);
    }

    @Override
    public Collection<SectorView> active() {
        onServerThread();
        wanted();
        Set<SectorKey> active = new LinkedHashSet<>();
        watches.values().stream().filter(watch -> watch.spot.fills()).forEach(watch -> active.add(watch.spot.centre()));
        active.addAll(awake.keySet());
        active.addAll(leaving.keySet());
        return active.stream().map(this::seen).toList();
    }

    @Override
    public SectorHold hold(Ref around, double radius, SectorPriority priority) {
        onServerThread();
        Objects.requireNonNull(around, "around");
        Objects.requireNonNull(priority, "priority");
        if (!(radius >= 0) || radius == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("a hold needs a finite radius of zero or more, not " + radius);
        }
        if (!exists(around)) {
            throw new IllegalArgumentException("nothing in space to hold sectors around: " + around);
        }
        Hold hold = new Hold(around, radius, priority);
        holds.add(hold);
        store.onRollback(hold::close);
        hold.settle(context());
        return hold;
    }

    private boolean exists(Ref around) {
        if (around.kind().equals(Ref.SYSTEM)) {
            return Places.id(around).flatMap(space.universe().universe()::system).isPresent();
        }
        if (around.kind().equals(Ref.ZONE)) {
            // Celle d'un monde n'a pas de place dans l'espace.
            return Places.uuid(around).flatMap(space.zones()::anchor).isPresent();
        }
        return space.feeder().exists(around);
    }

    private final class Hold implements SectorHold {
        final Ref around;
        final double radius;
        final SectorPriority priority;
        final Watcher watcher = new Watcher(turns++ % PASSING_TICKS);
        boolean open = true;

        Hold(Ref around, double radius, SectorPriority priority) {
            this.around = around;
            this.radius = radius;
            this.priority = priority;
        }

        void settle(MotionContext context) {
            // Le code d'un mod a pu la fermer pendant qu'on installait les autres.
            if (open) {
                look(watcher, () -> open, () -> stand(around, context), radius, priority, context);
            }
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
        public SectorPriority priority() {
            return priority;
        }

        @Override
        public boolean isOpen() {
            return open;
        }

        @Override
        public void close() {
            onServerThread();
            if (open) {
                open = false;
                holds.remove(this);
                leave(watcher);
            }
        }
    }
}
