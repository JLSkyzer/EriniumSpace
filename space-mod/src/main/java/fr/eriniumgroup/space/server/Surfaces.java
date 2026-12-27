package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle;
import fr.eriniumgroup.space.api.surfaces.SurfacePlan;
import fr.eriniumgroup.space.api.surfaces.SurfaceProvider;
import fr.eriniumgroup.space.api.surfaces.SurfaceService;
import fr.eriniumgroup.space.api.surfaces.SurfaceState;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.LawRef;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.dimensions.DimensionRecord;
import fr.eriniumgroup.space.core.dimensions.Origin;
import fr.eriniumgroup.space.core.dimensions.Phase;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.fleet.FleetVessel;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.universe.SurfaceStates;
import fr.eriniumgroup.space.core.universe.SurfaceStates.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Les mondes des surfaces d'astres (M22, L63) : leur état ({@link SurfaceLifecycle}), leur création à la demande, leur
 * déchargement au repos et leur retour quand on y retourne. Fil du serveur seulement.
 *
 * <p><b>Ce que le moteur crée et ce qu'il ne touche pas.</b> Le monde d'une surface qui nomme un {@code template} (ou un
 * {@code provider}) est créé par {@link DimensionServiceImpl} la première fois qu'on en a besoin ; un monde de data pack n'est
 * jamais créé, déchargé ni retiré par ce service, il compte seulement ses changements. Le moteur ne retire ni ne régénère
 * jamais un monde dont l'état est {@code MODIFIED} ; il peut le décharger au repos, ses fichiers restent.
 *
 * <p><b>Où le moteur le demande.</b> {@link #watch} (toutes les secondes) prépare la surface d'un astre dont un véhicule en vol
 * s'approche à moins de {@code surfaces.prepareFactor} rayons ; le départ d'un trajet vers un point de surface le demande, et
 * l'arrivée attend le monde ({@link #awaiting}) au lieu de se poser à côté. Une demande qui échoue n'est pas répétée avant
 * {@value #RETRY_TICKS} ticks.
 *
 * <p><b>Ce qui est sauvegardé</b> : l'état de chaque surface ({@link SurfaceStates}, table {@code surfaces}) ; le monde et ses
 * lois sont ceux de {@link DimensionServiceImpl} et de {@link Levels}.
 */
final class Surfaces implements SurfaceService {
    /** Ticks avant de redemander une préparation qui a échoué. */
    static final long RETRY_TICKS = 600;
    private static final int WATCH_TICKS = 20;

    /** Une surface et son astre. */
    private record Found(Body body, Surface surface) {
        String key() {
            return body.id() + "#" + surface.id();
        }
    }

    private final SpaceServer space;
    private final MinecraftServer server;
    private final SurfaceStates states;
    /** Les préparations en cours, par astre et surface : deux demandes pour la même surface rendent le même futur. */
    private final Map<String, CompletableFuture<ServerLevel>> preparing = new HashMap<>();
    /** Le tick de la dernière préparation qui a échoué, par astre et surface. */
    private final Map<String, Long> failedAt = new HashMap<>();
    /** Le dernier tick où chaque monde de surface a été retenu (joueur, prise, engin, travail, véhicule). */
    private final Map<Id, Long> lastBusy = new HashMap<>();
    /** Les mondes que le moteur est en train de décharger au repos. */
    private final Set<Id> unloading = new HashSet<>();
    /** Les surfaces dont les lois déclarées ont été posées depuis le démarrage ou le dernier rechargement des définitions. */
    private final Set<String> lawsApplied = new HashSet<>();
    private final Throttle log = new Throttle(60_000);

    Surfaces(SpaceServer space) {
        this.space = space;
        this.server = space.server();
        this.states = new SurfaceStates(space.simulation().store());
        states.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space surfaces: {}", problem));
    }

    private void onServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private Universe universe() {
        return space.universe().universe();
    }

    private Found find(Id body, Id surface) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(surface, "surface");
        Body found = universe().body(body).orElseThrow(() -> new IllegalArgumentException("unknown body " + body));
        Surface s = found.surface(surface).orElseThrow(
                () -> new IllegalArgumentException("body " + body + " has no surface " + surface));
        return new Found(found, s);
    }

    private Optional<Found> lookup(Id body, Id surface) {
        return universe().body(body).flatMap(b -> b.surface(surface).map(s -> new Found(b, s)));
    }

    private static ResourceKey<Level> key(Surface surface) {
        return Convert.levelKey(surface.dimension());
    }

    @Nullable
    private ServerLevel world(Surface surface) {
        return Convert.level(server, surface.dimension());
    }

    private DimensionRecord record(Surface surface) {
        return space.levels().registry().get(surface.dimension()).orElse(null);
    }

    /** Vrai si le monde de cette surface est de ceux que le moteur a créés, et qui existent encore. */
    private boolean createdByTheEngine(Surface surface) {
        DimensionRecord record = record(surface);
        return record != null && record.origin() == Origin.CREATED && record.phase() != Phase.REMOVED
                && record.phase() != Phase.REMOVING;
    }

    // État

    @Override
    public SurfaceState state(Id body, Id surface) {
        onServerThread();
        Found found = find(body, surface);
        ServerLevel level = world(found.surface());
        return new SurfaceState(lifecycle(found, level != null), level != null,
                level != null && blocker(found.surface(), level) == null);
    }

    private SurfaceLifecycle lifecycle(Found found, boolean loaded) {
        Surface surface = found.surface();
        Optional<Stage> stage = states.get(found.body().id(), surface.id());
        boolean exists = loaded || createdByTheEngine(surface);
        // Ce qui est écrit vaut tant que le monde existe, ou que le moteur ne sait pas le refaire (le mod du fournisseur manque) ;
        // un monde que le moteur sait refaire et qui n'existe plus est à refaire, quoi qu'il ait été.
        if (stage.isPresent() && (exists || !preparable(surface))) {
            return SurfaceLifecycle.valueOf(stage.get().name());
        }
        // Un monde qui existe sans état écrit (data pack) : rien n'est à créer, personne n'y a rien changé.
        return exists ? SurfaceLifecycle.GENERATED : SurfaceLifecycle.GENERABLE;
    }

    /** Oublie l'état écrit d'une surface, pour les essais. */
    void forget(Id body, Id surface) {
        states.forget(body, surface);
    }

    /** L'état écrit, pour les essais ; vide si la surface n'en a pas. */
    Optional<Stage> stored(Id body, Id surface) {
        return states.get(body, surface);
    }

    /**
     * Ce qui retient le monde de cette surface, ou {@code null} s'il peut se décharger : un monde que le moteur n'a pas créé,
     * une surface qui demande de rester chargée (celle de ce monde ou une autre qui le partage), ce que
     * {@link DimensionServiceImpl#busyReason} dit (joueur, engin, passage, effacement, prise de chunks, travail de pose), un
     * véhicule posé dessus ou en route vers elle.
     */
    @Nullable
    String blocker(Surface surface, ServerLevel level) {
        Id dimension = Convert.dimension(level);
        if (!createdByTheEngine(surface)) {
            return "its world is not one the engine created";
        }
        List<Found> sharing = surfacesIn(dimension);
        for (Found other : sharing) {
            if (other.surface().keepLoaded()) {
                return "surface " + other.surface().id() + " of " + other.body().id() + " is keep_loaded";
            }
        }
        String busy = space.dimensions().busyReason(level);
        if (busy != null) {
            return busy;
        }
        if (space.vessels().refersToDimension(dimension)) {
            return "a vehicle is in it";
        }
        for (Found other : sharing) {
            if (space.vessels().travellingTo(other.body().id(), other.surface().id())) {
                return "a vehicle is on its way to it";
            }
        }
        return null;
    }

    /** Toutes les surfaces de l'univers qui sont dans ce monde. */
    private List<Found> surfacesIn(Id dimension) {
        List<Found> found = new ArrayList<>();
        for (Body body : universe().bodiesIn(dimension)) {
            for (Surface surface : body.surfaces()) {
                if (surface.dimension().equals(dimension)) {
                    found.add(new Found(body, surface));
                }
            }
        }
        return found;
    }

    // Préparer

    /** Vrai si le moteur sait faire le monde de cette surface : un modèle ou un fournisseur, ou un monde qu'il a déjà créé. */
    private boolean preparable(Surface surface) {
        return surface.template().isPresent() || surface.provider().isPresent() || createdByTheEngine(surface);
    }

    /** Vrai si le monde de cette surface existe, ou si le moteur sait le faire : un trajet vers elle a un sens. */
    boolean reachable(Id body, Id surface) {
        return lookup(body, surface).map(found -> world(found.surface()) != null || preparable(found.surface()))
                .orElse(false);
    }

    @Override
    public CompletableFuture<ServerLevel> prepare(Id body, Id surface) {
        onServerThread();
        return start(find(body, surface));
    }

    /**
     * Demande le monde de cette surface s'il n'est pas chargé, sans attendre : vrai si une préparation est en cours ou vient
     * d'être lancée, faux si le monde est là, si le moteur ne sait pas le faire, ou si une demande a échoué depuis moins de
     * {@value #RETRY_TICKS} ticks.
     */
    boolean awaiting(Id body, Id surface) {
        Found found = lookup(body, surface).orElse(null);
        if (found == null || world(found.surface()) != null || !preparable(found.surface())) {
            return false;
        }
        if (preparing.containsKey(found.key())) {
            return true;
        }
        Long failed = failedAt.get(found.key());
        if (failed != null && server.getTickCount() - failed < RETRY_TICKS) {
            return false;
        }
        CompletableFuture<ServerLevel> started = start(found);
        started.whenComplete((level, error) -> {
            if (error != null && log.pass(System.currentTimeMillis())) {
                EriniumSpace.LOGGER.warn("Space surfaces: the world of surface {} of {} could not be prepared: {}",
                        found.surface().id(), found.body().id(), error.getMessage());
            }
        });
        return !started.isCompletedExceptionally();
    }

    /** La première surface d'un astre que le moteur peut préparer, la principale d'abord ; vide si le monde est déjà là. */
    private Optional<Found> preferred(Body body) {
        Surface main = body.surface(Surface.MAIN).orElse(null);
        if (main != null) {
            return world(main) == null && preparable(main) ? Optional.of(new Found(body, main)) : Optional.empty();
        }
        return body.surfaces().stream().filter(surface -> world(surface) == null && preparable(surface))
                .findFirst().map(surface -> new Found(body, surface));
    }

    /** Le moteur demande la surface principale d'un astre dont un engin veut descendre : vrai tant que le monde se prépare. */
    boolean awaitingMain(Body body) {
        return preferred(body).map(found -> awaiting(body.id(), found.surface().id())).orElse(false);
    }

    private CompletableFuture<ServerLevel> start(Found found) {
        String key = found.key();
        CompletableFuture<ServerLevel> running = preparing.get(key);
        if (running != null) {
            return running;
        }
        Surface surface = found.surface();
        // Un corps engendré se matérialise avant qu'un monde en dépende : la graine du générateur ne le changera plus.
        SpaceServer.guard("materializing " + found.body().id(), () -> space.universe().materialize(found.body().id()));
        ServerLevel loaded = world(surface);
        if (loaded != null) {
            touch(surface);
            if (createdByTheEngine(surface)) {
                states.raise(found.body().id(), surface.id(), Stage.GENERATED);
            }
            return CompletableFuture.completedFuture(loaded);
        }
        CompletableFuture<ServerLevel> result = new CompletableFuture<>();
        CompletableFuture<ServerLevel> base;
        SurfacePlan plan = null;
        try {
            if (createdByTheEngine(surface)) {
                // Rouvert tel qu'il était : le moteur ne rappelle pas le fournisseur pour un monde qui existe.
                base = space.dimensions().load(key(surface)).thenApply(opened -> opened.orElseThrow(() -> refused(
                        SpaceRefusedException.UNREACHABLE, "the world of surface " + surface.id() + " of "
                                + found.body().id() + " cannot be opened again")));
            } else {
                SurfaceProvider provider = provider(found);
                long seed = surface.seed().orElseGet(() -> Seeds.derive(space.universeSeed(), found.body().id(),
                        surface.id()));
                plan = Objects.requireNonNull(provider.plan(server, found.body(), surface, seed), "the plan");
                base = space.dimensions().create(key(surface), plan.stem(), seed);
            }
        } catch (SpaceRefusedException e) {
            return failed(key, e);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space surfaces: the world of surface {} of {} cannot be planned", surface.id(),
                    found.body().id(), e);
            return failed(key, refused(SpaceRefusedException.UNREACHABLE, "the world of surface " + surface.id() + " of "
                    + found.body().id() + " cannot be made: " + e.getMessage()));
        }
        SurfacePlan decided = plan;
        preparing.put(key, result);
        base.whenComplete((level, error) -> {
            preparing.remove(key);
            if (error != null) {
                failedAt.put(key, (long) server.getTickCount());
                Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
                result.completeExceptionally(cause);
                return;
            }
            failedAt.remove(key);
            try {
                finish(found, level, decided);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Space surfaces: the world {} was made but its setup failed", surface.dimension(),
                        e);
            }
            result.complete(level);
        });
        return result;
    }

    private CompletableFuture<ServerLevel> failed(String key, SpaceRefusedException error) {
        failedAt.put(key, (long) server.getTickCount());
        return CompletableFuture.failedFuture(error);
    }

    private static SpaceRefusedException refused(Id reason, String message) {
        return new SpaceRefusedException(reason, message);
    }

    /** Le fournisseur de cette surface : celui qu'elle nomme, sinon le modèle ({@code eriniumspace:template}). */
    private SurfaceProvider provider(Found found) {
        Id wanted = found.surface().provider().orElse(TemplateProvider.ID);
        return EriniumSpace.registrations().surfaceProviders.get(wanted).orElseThrow(() -> refused(
                SpaceRefusedException.UNREACHABLE, "surface " + found.surface().id() + " of " + found.body().id()
                        + " names the surface provider " + wanted + ", which no mod declares; is its mod missing?"));
    }

    /** Le monde vient d'être créé ou rouvert : son état, son point d'apparition, ses lois. */
    private void finish(Found found, ServerLevel level, @Nullable SurfacePlan plan) {
        Surface surface = found.surface();
        touch(surface);
        if (plan != null) {
            // Un monde neuf : ce que l'état disait d'un monde d'avant, retiré depuis, ne vaut plus.
            states.forget(found.body().id(), surface.id());
        }
        states.raise(found.body().id(), surface.id(), Stage.GENERATED);
        if (plan == null) {
            return;
        }
        // Un monde neuf : le point où l'on arrive est son point d'apparition, comme celui de l'Overworld.
        level.serverLevelData.setSpawn(new BlockPos(surface.arrivalX(), surface.entryY(), surface.arrivalZ()), 0f);
        LawRef clock = plan.clock() != null ? plan.clock() : surface.clock().orElse(null);
        LawRef weather = plan.weather() != null ? plan.weather() : surface.weather().orElse(null);
        applyLaws(found, level, clock, weather);
    }

    /** Pose les lois voulues si le monde n'en a pas : celles d'un autre mod ou d'un opérateur ne sont pas écrasées. */
    private void applyLaws(Found found, ServerLevel level, @Nullable LawRef clock, @Nullable LawRef weather) {
        lawsApplied.add(found.key());
        if (clock == null && weather == null) {
            return;
        }
        if (clock != null) {
            try {
                space.levels().applyClock(level.dimension(), clock);
            } catch (IllegalArgumentException e) {
                EriniumSpace.LOGGER.warn("Space surfaces: the day declared for surface {} of {} is not applied: {}",
                        found.surface().id(), found.body().id(), e.getMessage());
            }
        }
        if (weather != null) {
            try {
                space.levels().applyWeather(level.dimension(), weather);
            } catch (IllegalArgumentException e) {
                EriniumSpace.LOGGER.warn("Space surfaces: the weather declared for surface {} of {} is not applied: {}",
                        found.surface().id(), found.body().id(), e.getMessage());
            }
        }
    }

    // Décharger, modifier

    @Override
    public CompletableFuture<Boolean> unload(Id body, Id surface) {
        onServerThread();
        Found found = find(body, surface);
        ServerLevel level = world(found.surface());
        if (level != null && blocker(found.surface(), level) != null) {
            return CompletableFuture.completedFuture(false);
        }
        if (level == null && !createdByTheEngine(found.surface())) {
            return CompletableFuture.completedFuture(false);
        }
        return space.dimensions().unload(key(found.surface()));
    }

    @Override
    public void markModified(Id body, Id surface) {
        onServerThread();
        Found found = find(body, surface);
        modified(found);
    }

    private void modified(Found found) {
        SpaceServer.guard("materializing " + found.body().id(), () -> space.universe().materialize(found.body().id()));
        states.raise(found.body().id(), found.surface().id(), Stage.MODIFIED);
    }

    /** Un joueur a posé ou cassé un bloc : les surfaces dont le pavé le contient sont modifiées. */
    void blockChanged(ServerLevel level, BlockPos pos) {
        Id dimension = Convert.dimension(level);
        for (Body body : universe().bodiesIn(dimension)) {
            for (Surface surface : body.surfaces()) {
                if (surface.dimension().equals(dimension) && surface.box().containsColumn(pos.getX(), pos.getZ())
                        && states.get(body.id(), surface.id()).orElse(Stage.GENERATED) != Stage.MODIFIED) {
                    modified(new Found(body, surface));
                }
            }
        }
    }

    // Surveillance

    void tick(int ticks) {
        if (ticks % WATCH_TICKS == 0) {
            SpaceServer.guard("surface watch", this::watch);
        }
    }

    /** Les définitions ont été relues : les lois déclarées se reposent si besoin. */
    void dataReloaded() {
        lawsApplied.clear();
    }

    void watch() {
        long now = server.getTickCount();
        Map<Id, ServerLevel> created = new LinkedHashMap<>();
        for (Body body : universe().bodies()) {
            for (Surface surface : body.surfaces()) {
                ServerLevel level = world(surface);
                if (level == null) {
                    continue;
                }
                Found found = new Found(body, surface);
                if ((surface.clock().isPresent() || surface.weather().isPresent()) && !lawsApplied.contains(found.key())) {
                    applyLaws(found, level, surface.clock().orElse(null), surface.weather().orElse(null));
                }
                if (createdByTheEngine(surface)) {
                    created.putIfAbsent(surface.dimension(), level);
                    // Un monde que le moteur a créé pour une surface a son état, même si le sien s'est perdu.
                    if (states.get(body.id(), surface.id()).isEmpty()) {
                        states.raise(body.id(), surface.id(), Stage.GENERATED);
                    }
                }
            }
        }
        prepareNear();
        unloadAtRest(created, now);
    }

    /** Un engin en vol à moins de {@code surfaces.prepareFactor} rayons d'un astre dont la surface n'a pas son monde le fait venir. */
    private void prepareNear() {
        List<Found> wanted = new ArrayList<>();
        for (Body body : universe().bodies()) {
            if (!body.surfaces().isEmpty()) {
                preferred(body).ifPresent(wanted::add);
            }
        }
        if (wanted.isEmpty()) {
            return;
        }
        double factor = SpaceConfig.SURFACE_PREPARE_FACTOR.get();
        MotionContext context = space.places().context(space.simulation().clock().time());
        for (FleetVessel vessel : space.vessels().flying()) {
            Pose pose = context.poseOf(Ref.vessel(vessel.id())).orElse(null);
            if (pose == null) {
                continue;
            }
            for (Found found : wanted) {
                Pose centre = context.poseOf(Ref.body(found.body().id())).orElse(null);
                if (centre != null && centre.position().system().equals(pose.position().system())
                        && pose.position().relativeTo(centre.position()).length() < found.body().radius() * factor) {
                    awaiting(found.body().id(), found.surface().id());
                }
            }
        }
    }

    /** Décharge les mondes que rien ne retient depuis {@code dimensions.unloadIdleSeconds} secondes. */
    private void unloadAtRest(Map<Id, ServerLevel> created, long now) {
        Set<Id> alive = new HashSet<>(created.keySet());
        lastBusy.keySet().retainAll(alive);
        unloading.retainAll(alive);
        int idle = SpaceConfig.UNLOAD_IDLE_SECONDS.get();
        for (Map.Entry<Id, ServerLevel> entry : created.entrySet()) {
            Id dimension = entry.getKey();
            ServerLevel level = entry.getValue();
            Surface surface = surfacesIn(dimension).stream().map(Found::surface).findFirst().orElse(null);
            if (surface == null) {
                continue;
            }
            if (blocker(surface, level) != null) {
                lastBusy.put(dimension, now);
                continue;
            }
            long last = lastBusy.computeIfAbsent(dimension, unused -> now);
            if (idle > 0 && now - last >= idle * 20L && unloading.add(dimension)) {
                EriniumSpace.LOGGER.info("Space surfaces: world {} was not used for {} s, unloading it", dimension, idle);
                space.dimensions().unload(entry.getValue().dimension()).whenComplete((done, error) -> {
                    unloading.remove(dimension);
                    if (Boolean.TRUE.equals(done)) {
                        lastBusy.remove(dimension);
                    }
                });
            }
        }
    }

    private void touch(Surface surface) {
        lastBusy.put(surface.dimension(), (long) server.getTickCount());
    }

    // Pour les commandes et les essais

    /** Les surfaces de l'univers, avec leur état, pour {@code /space surface}. */
    List<String> describe() {
        List<String> lines = new ArrayList<>();
        for (Body body : universe().bodies()) {
            for (Surface surface : body.surfaces()) {
                Found found = new Found(body, surface);
                ServerLevel level = world(surface);
                lines.add(body.id() + " " + surface.id() + ": " + lifecycle(found, level != null).name().toLowerCase()
                        + (level != null ? ", loaded" : ", not loaded") + (surface.keepLoaded() ? ", keep_loaded" : "")
                        + (preparing.containsKey(found.key()) ? ", preparing" : ""));
            }
        }
        return lines;
    }

    /** Ce qui se prépare en ce moment. */
    int preparingCount() {
        return preparing.size();
    }

    /** Le dernier tick où ce monde a été retenu, pour les essais ; vide s'il n'est pas suivi. */
    Optional<Long> lastBusy(Id dimension) {
        return Optional.ofNullable(lastBusy.get(dimension));
    }

    /**
     * Les graines que les définitions donnent aux surfaces dont le monde est de data pack (un monde créé par le moteur reçoit
     * la sienne à sa création). À poser avant la construction des mondes : un monde dont l'enregistrement a déjà une graine
     * garde celle-ci.
     */
    static void installSeeds(Iterable<Body> bodies) {
        for (Body body : bodies) {
            for (Surface surface : body.surfaces()) {
                if (surface.seed().isPresent() && surface.template().isEmpty() && surface.provider().isEmpty()
                        && LevelSeeds.of(Convert.levelKey(surface.dimension())).isEmpty()) {
                    LevelSeeds.put(Convert.levelKey(surface.dimension()), surface.seed().getAsLong());
                }
            }
        }
    }
}
