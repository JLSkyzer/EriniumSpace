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
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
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
 * <p><b>Où le moteur le demande.</b> {@link #watch} (tous les {@code surfaces.watchTicks} ticks) prépare la surface d'un astre
 * dont un véhicule en vol s'approche à moins de {@code surfaces.prepareFactor} rayons, et tient ouvert le monde déjà là tant
 * que ce véhicule reste à cette distance ; le départ d'un trajet vers un point de surface le demande, et l'arrivée attend le
 * monde ({@link #awaiting}) au lieu de se poser à côté. Une demande qui échoue n'est pas répétée avant
 * {@code surfaces.retrySeconds} secondes.
 *
 * <p><b>Les plafonds.</b> Quand {@link DimensionServiceImpl} va refuser un monde de plus ({@code dimensions.maxLoaded} ou
 * {@code dimensions.maxCreated}), il demande de la place à {@link #makeRoom} (décharger le monde de surface oisif depuis le plus
 * longtemps) puis, si {@code surfaces.reclaimUnvisited}, à {@link #reclaimOne} (retirer le monde d'une surface que personne n'a
 * jamais visitée ni changée). Jamais un monde retenu, {@code keep_loaded}, modifié ou visité.
 *
 * <p><b>Ce qui est sauvegardé</b> : l'état de chaque surface, si quelqu'un l'a visitée et les lois posées
 * ({@link SurfaceStates}, table {@code surfaces}) ; le monde et ses lois sont ceux de {@link DimensionServiceImpl} et de
 * {@link Levels}.
 */
final class Surfaces implements SurfaceService {

    /** Une surface et son astre. */
    private record Found(Body body, Surface surface) {
        String key() {
            return body.id() + "#" + surface.id();
        }
    }

    /** Les astres qui ont une surface, par système : un véhicule ne se compare qu'à ceux de son système. Refait quand l'univers change. */
    private record Index(Universe universe, Map<Id, List<Body>> bySystem) {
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
    /** Ce que déclarait chaque surface la dernière fois qu'on l'a regardé, depuis le démarrage ou le dernier rechargement. */
    private final Map<String, String> lawsApplied = new HashMap<>();
    private final Throttle log = new Throttle(60_000);
    private Index index;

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

    private Index index() {
        Universe current = universe();
        if (index == null || index.universe() != current) {
            Map<Id, List<Body>> bySystem = new HashMap<>();
            for (Body body : current.bodies()) {
                if (!body.surfaces().isEmpty()) {
                    bySystem.computeIfAbsent(body.system(), system -> new ArrayList<>()).add(body);
                }
            }
            index = new Index(current, bySystem);
        }
        return index;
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

    /** Vrai si le monde de cette surface est de ceux que le moteur a créés, et qui existent encore. */
    private boolean createdByTheEngine(Surface surface) {
        return createdByTheEngine(surface.dimension());
    }

    private boolean createdByTheEngine(Id dimension) {
        DimensionRecord record = space.levels().registry().get(dimension).orElse(null);
        return record != null && record.origin() == Origin.CREATED && record.phase() != Phase.REMOVED
                && record.phase() != Phase.REMOVING;
    }

    /**
     * Vrai si le moteur fait lui-même naître le monde de cette surface (un modèle ou un fournisseur) : c'est de ces mondes-là
     * seulement qu'il décide tout seul (décharger au repos, évincer, retirer). Le monde qu'un mod a créé pour une surface sans
     * modèle ni fournisseur est celui de ce mod : le moteur ne le décharge que sur demande explicite.
     */
    private static boolean onDemand(Surface surface) {
        return surface.template().isPresent() || surface.provider().isPresent();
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
     * une surface qui demande de rester chargée (celle de ce monde ou une autre qui le partage), et ce que
     * {@link #retention} dit.
     */
    @Nullable
    String blocker(Surface surface, ServerLevel level) {
        return blocker(Convert.dimension(level), level);
    }

    @Nullable
    private String blocker(Id dimension, ServerLevel level) {
        if (!createdByTheEngine(dimension)) {
            return "its world is not one the engine created";
        }
        List<Found> sharing = surfacesIn(dimension);
        for (Found other : sharing) {
            if (other.surface().keepLoaded()) {
                return "surface " + other.surface().id() + " of " + other.body().id() + " is keep_loaded";
            }
        }
        return retention(dimension, level, sharing);
    }

    /**
     * Ce qui est dans ce monde ou vient vers lui, hors {@code keep_loaded} : {@link DimensionServiceImpl#busyReason} (joueur,
     * engin, passage, effacement, travail de pose, prise de chunks), un véhicule posé dessus, un véhicule en route vers l'une
     * de ses surfaces. {@code null} si rien. C'est aussi ce qui fait compter un monde pour « visité ».
     */
    @Nullable
    private String retention(Id dimension, ServerLevel level, List<Found> sharing) {
        String busy = space.dimensions().busyReason(level);
        if (busy != null) {
            return busy;
        }
        return outside(dimension, sharing);
    }

    /** Ce qui retient un monde même fermé : un véhicule posé dessus ou en route, une région, un travail ou une prise de chunks. */
    @Nullable
    private String outside(Id dimension, List<Found> sharing) {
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
     * {@code surfaces.retrySeconds} secondes.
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
        if (failed != null && server.getTickCount() - failed < SpaceConfig.SURFACE_RETRY_SECONDS.get() * 20L) {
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
        Surface main = Atmospheres.settings(body).surface().flatMap(body::surface)
                .or(() -> body.surface(Surface.MAIN)).orElse(null);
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
            // Un déchargement demandé dans ce tick (repos ou explicite) se défait : le monde rendu ne doit pas être fermé dessous.
            unloading.remove(surface.dimension());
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
                long seed = seedOf(found);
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

    private long seedOf(Found found) {
        return found.surface().seed().orElseGet(() -> Seeds.derive(space.universeSeed(), found.body().id(),
                found.surface().id()));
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
        if (plan != null) {
            setup(found, level, plan);
        }
    }

    /** Un monde neuf : le point où l'on arrive est son point d'apparition, comme celui de l'Overworld ; ses lois sont posées. */
    private void setup(Found found, ServerLevel level, @Nullable SurfacePlan plan) {
        Surface surface = found.surface();
        level.serverLevelData.setSpawn(new BlockPos(surface.arrivalX(), surface.entryY(), surface.arrivalZ()), 0f);
        LawRef clock = plan != null && plan.clock() != null ? plan.clock() : surface.clock().orElse(null);
        LawRef weather = plan != null && plan.weather() != null ? plan.weather() : surface.weather().orElse(null);
        // Un monde neuf n'a encore rien : les lois du plan, sinon les déclarées, sont posées.
        Optional<String> previous = states.lawsLaid(found.body().id(), surface.id());
        String clockPart = part(surface.clock());
        String weatherPart = part(surface.weather());
        lawsApplied.put(found.key(), signature(clockPart, weatherPart));
        if (clock != null && !lay(found, level, true, clock, null)) {
            clockPart = NO_LAW;
        }
        if (weather != null && !lay(found, level, false, weather, null)) {
            weatherPart = NO_LAW;
        }
        declaredLawsLaid(found, previous, clockPart, weatherPart);
    }

    /**
     * Un monde que le moteur a créé et que l'arrêt a surpris avant la fin de sa mise en place (l'enregistrement dit « ouvert »,
     * l'état de la surface manque) : son point d'apparition et ses lois sont posés maintenant. Le fournisseur est rappelé pour
     * le plan : il doit rendre le même pour le même astre, la même surface et la même graine.
     */
    private void recoverSetup(Found found, ServerLevel level) {
        SurfacePlan plan = null;
        try {
            plan = provider(found).plan(server, found.body(), found.surface(), seedOf(found));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.warn("Space surfaces: the plan of surface {} of {} cannot be asked again to finish its setup: {}",
                    found.surface().id(), found.body().id(), e.getMessage());
        }
        EriniumSpace.LOGGER.info("Space surfaces: the world {} was made but its setup was not finished (the server stopped?): "
                + "finishing it now", found.surface().dimension());
        setup(found, level, plan);
    }

    /** Pose les lois voulues si le monde n'en a pas : celles d'un autre mod ou d'un opérateur ne sont pas écrasées. */
    /** Pose (ou retire, {@code law} nul) une loi d'une surface ; faux si elle est refusée, et elle sera retentée. */
    private boolean lay(Found found, ServerLevel level, boolean day, @Nullable LawRef law, @Nullable LawRef before) {
        try {
            if (day) {
                space.levels().applyClock(level.dimension(), law, before);
            } else {
                space.levels().applyWeather(level.dimension(), law, before);
            }
            return true;
        } catch (IllegalArgumentException e) {
            EriniumSpace.LOGGER.warn("Space surfaces: the {} declared for surface {} of {} is not applied: {}",
                    day ? "day" : "weather", found.surface().id(), found.body().id(), e.getMessage());
            return false;
        }
    }

    private static final String NO_LAW = "-";

    /** Une loi déclarée sous une forme qu'on compare et qu'on relit. */
    private static String part(Optional<LawRef> law) {
        return law.map(declared -> declared.id() + declared.paramsJson()).orElse(NO_LAW);
    }

    private static String signature(String clock, String weather) {
        return "clock=" + clock + ";weather=" + weather;
    }

    /** La loi qu'une partie de signature désigne, ou {@code null}. */
    @Nullable
    private static LawRef declared(String part) {
        int params = part.indexOf('{');
        if (params <= 0) {
            return null;
        }
        try {
            return new LawRef(Id.parse(part.substring(0, params)), part.substring(params));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Note ce qui a été posé, pour ne plus y toucher tant que la déclaration est la même : elles ne sont pas reposées à
     * chaque démarrage (un opérateur peut les retirer). Une surface qui n'a jamais rien déclaré ne s'écrit pas.
     */
    private void declaredLawsLaid(Found found, Optional<String> previous, String clock, String weather) {
        if (previous.isPresent() || !clock.equals(NO_LAW) || !weather.equals(NO_LAW)) {
            states.markLawsLaid(found.body().id(), found.surface().id(), signature(clock, weather));
        }
    }

    /**
     * Pose les lois déclarées d'une surface dont le monde est chargé quand la déclaration change : ce qu'elle avait posé
     * est remplacé ou retiré, ce qu'une autre main a mis reste.
     */
    private void layDeclaredLaws(Found found, ServerLevel level) {
        String clock = part(found.surface().clock());
        String weather = part(found.surface().weather());
        String wanted = signature(clock, weather);
        if (wanted.equals(lawsApplied.get(found.key()))) {
            return;
        }
        lawsApplied.put(found.key(), wanted);
        Optional<String> previous = states.lawsLaid(found.body().id(), found.surface().id());
        String before = previous.orElse(signature(NO_LAW, NO_LAW));
        int cut = before.lastIndexOf(";weather=");
        String clockBefore = before.startsWith("clock=") && cut >= 0 ? before.substring(6, cut) : NO_LAW;
        String weatherBefore = cut >= 0 ? before.substring(cut + 9) : NO_LAW;
        if (wanted.equals(before) || previous.isEmpty() && wanted.equals(signature(NO_LAW, NO_LAW))) {
            return;
        }
        if (!clock.equals(clockBefore)
                && !lay(found, level, true, found.surface().clock().orElse(null), declared(clockBefore))) {
            clock = clockBefore;
        }
        if (!weather.equals(weatherBefore)
                && !lay(found, level, false, found.surface().weather().orElse(null), declared(weatherBefore))) {
            weather = weatherBefore;
        }
        declaredLawsLaid(found, previous, clock, weather);
    }

    // Décharger, modifier

    @Override
    public CompletableFuture<Boolean> unload(Id body, Id surface) {
        onServerThread();
        Found found = find(body, surface);
        ServerLevel level = world(found.surface());
        Id dimension = found.surface().dimension();
        if (level != null && blocker(dimension, level) != null) {
            return CompletableFuture.completedFuture(false);
        }
        if (level == null && !createdByTheEngine(found.surface())) {
            return CompletableFuture.completedFuture(false);
        }
        if (level == null) {
            return space.dimensions().unload(key(found.surface()));
        }
        return unloadLater(dimension, level);
    }

    /**
     * Demande le déchargement à la fin du tick, en rejugeant ce qui retient le monde à ce moment-là : un véhicule posé entre-temps
     * ({@code keep_loaded} et trajets compris, que le service des mondes ne connaît pas), ou un {@link #prepare} demandé dans le
     * même tick, qui défait la demande.
     */
    private CompletableFuture<Boolean> unloadLater(Id dimension, ServerLevel level) {
        unloading.add(dimension);
        return space.dimensions().unloadIf(level.dimension(), () -> unloading.contains(dimension)
                && blocker(dimension, level) == null).whenComplete((done, error) -> unloading.remove(dimension));
    }

    @Override
    public void markModified(Id body, Id surface) {
        onServerThread();
        Found found = find(body, surface);
        modified(found);
    }

    /**
     * Le premier changement d'une surface est écrit <b>sur le disque</b> avant le retour : une surface modifiée que le disque
     * croirait seulement générée pourrait être retirée par le moteur, et ses blocs avec elle.
     */
    private void modified(Found found) {
        SpaceServer.guard("materializing " + found.body().id(), () -> space.universe().materialize(found.body().id()));
        space.simulation().store().batch(true, () -> states.raise(found.body().id(), found.surface().id(), Stage.MODIFIED));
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
        if (ticks % SpaceConfig.SURFACE_WATCH_TICKS.get() == 0) {
            SpaceServer.guard("surface watch", this::watch);
        }
    }

    /** Les définitions ont été relues : les lois déclarées sont revues (une déclaration changée est posée, une déjà posée ne l'est plus). */
    void dataReloaded() {
        lawsApplied.clear();
        index = null;
    }

    void watch() {
        long now = server.getTickCount();
        Map<Id, ServerLevel> created = new LinkedHashMap<>();
        // Les mondes chargés d'abord, puis leurs surfaces : le coût suit le nombre de mondes, pas celui des astres.
        for (ServerLevel level : server.getAllLevels()) {
            Id dimension = Convert.dimension(level);
            for (Found found : surfacesIn(dimension)) {
                layDeclaredLaws(found, level);
                if (createdByTheEngine(dimension)) {
                    created.putIfAbsent(dimension, level);
                    // Un monde que le moteur a créé pour une surface a son état ; s'il manque, la création a été interrompue
                    // avant la fin de sa mise en place (l'arrêt a surpris le moteur entre l'ouverture et l'état).
                    if (states.get(found.body().id(), found.surface().id()).isEmpty()) {
                        if (onDemand(found.surface())) {
                            recoverSetup(found, level);
                        }
                        states.raise(found.body().id(), found.surface().id(), Stage.GENERATED);
                    }
                }
            }
        }
        markVisits(created);
        prepareNear(index());
        unloadAtRest(created, now);
    }

    /** Un monde que quelque chose retient (hors {@code keep_loaded}) n'est plus un monde que personne n'a vu. */
    private void markVisits(Map<Id, ServerLevel> created) {
        for (Map.Entry<Id, ServerLevel> entry : created.entrySet()) {
            List<Found> sharing = surfacesIn(entry.getKey());
            if (retention(entry.getKey(), entry.getValue(), sharing) != null) {
                for (Found found : sharing) {
                    states.markVisited(found.body().id(), found.surface().id());
                }
            }
        }
    }

    /**
     * Un engin en vol à moins de {@code surfaces.prepareFactor} rayons d'un astre dont la surface n'a pas son monde le fait venir,
     * et tient ouvert le monde de cet astre s'il l'a : sans cela le monde se déchargerait au repos sous un véhicule qui tourne
     * autour, et reviendrait une seconde plus tard. Seuls les astres du système du véhicule sont comparés.
     */
    private void prepareNear(Index known) {
        if (known.bySystem().isEmpty()) {
            return;
        }
        List<FleetVessel> flying = space.vessels().flying();
        if (flying.isEmpty()) {
            return;
        }
        double factor = SpaceConfig.SURFACE_PREPARE_FACTOR.get();
        MotionContext context = space.places().context(space.simulation().clock().time());
        for (FleetVessel vessel : flying) {
            Pose pose = context.poseOf(Ref.vessel(vessel.id())).orElse(null);
            if (pose == null) {
                continue;
            }
            for (Body body : known.bySystem().getOrDefault(pose.position().system(), List.of())) {
                Pose centre = context.poseOf(Ref.body(body.id())).orElse(null);
                if (centre == null || !centre.position().system().equals(pose.position().system())
                        || pose.position().relativeTo(centre.position()).length() >= body.radius() * factor) {
                    continue;
                }
                for (Surface surface : body.surfaces()) {
                    if (onDemand(surface) && world(surface) != null) {
                        touch(surface);
                    }
                }
                preferred(body).ifPresent(found -> awaiting(found.body().id(), found.surface().id()));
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
            List<Found> sharing = surfacesIn(dimension);
            // Seuls les mondes que le moteur fait naître de ses surfaces (modèle, fournisseur) se déchargent tout seuls : celui
            // qu'un mod a créé pour une surface sans l'un ni l'autre est à ce mod.
            if (sharing.isEmpty() || !sharing.stream().allMatch(found -> onDemand(found.surface()))) {
                continue;
            }
            if (blocker(dimension, level) != null) {
                lastBusy.put(dimension, now);
                continue;
            }
            long last = lastBusy.computeIfAbsent(dimension, unused -> now);
            if (idle > 0 && now - last >= idle * 20L && !unloading.contains(dimension)) {
                EriniumSpace.LOGGER.info("Space surfaces: world {} was not used for {} s, unloading it", dimension, idle);
                unloadLater(dimension, level).whenComplete((done, failure) -> {
                    Throwable cause = failure instanceof CompletionException ? failure.getCause() : failure;
                    // Annulé : le serveur s'arrête.
                    if (cause != null && !(cause instanceof CancellationException)) {
                        EriniumSpace.LOGGER.warn("Space surfaces: unloading idle world {} failed: {}", dimension,
                                cause.getMessage(), cause);
                    }
                    if (server.getLevel(level.dimension()) == null) {
                        lastBusy.remove(dimension);
                    } else {
                        // Quelque chose le retient, le journal dit quoi : on y revient après une autre période, pas à chaque regard.
                        lastBusy.put(dimension, (long) server.getTickCount());
                    }
                });
            }
        }
    }

    // Sous la pression des plafonds

    /**
     * Décharge, tout de suite, le monde de surface que le moteur a fait naître, que rien ne retient et qui est oisif depuis le plus
     * longtemps ; pour qu'un monde de plus tienne sous {@code dimensions.maxLoaded}. Faux s'il n'y en a pas, ou si
     * {@code surfaces.evictWhenFull} est faux. À appeler dans un travail de fin de tick ou à la connexion d'un joueur, jamais pendant
     * que Minecraft parcourt ses mondes.
     */
    boolean makeRoom() {
        if (!SpaceConfig.SURFACE_EVICT_WHEN_FULL.get()) {
            return false;
        }
        long now = server.getTickCount();
        // Un monde touché dans ce tick n'est jamais pris : celui qu'on vient de créer est rendu à celui qui l'a demandé.
        long grace = Math.max(1, SpaceConfig.SURFACE_EVICT_GRACE_SECONDS.get() * 20L);
        ServerLevel victim = null;
        long oldest = Long.MAX_VALUE;
        for (ServerLevel level : server.getAllLevels()) {
            Id dimension = Convert.dimension(level);
            List<Found> sharing = surfacesIn(dimension);
            if (sharing.isEmpty() || !sharing.stream().allMatch(found -> onDemand(found.surface()))
                    || blocker(dimension, level) != null) {
                continue;
            }
            long last = lastBusy.getOrDefault(dimension, now);
            if (now - last < grace) {
                continue;
            }
            if (victim == null || last < oldest || last == oldest
                    && dimension.toString().compareTo(Convert.dimension(victim).toString()) < 0) {
                victim = level;
                oldest = last;
            }
        }
        if (victim == null) {
            return false;
        }
        Id dimension = Convert.dimension(victim);
        ServerLevel chosen = victim;
        try {
            if (space.dimensions().unloadNow(chosen.dimension(), () -> blocker(dimension, chosen) == null)) {
                EriniumSpace.LOGGER.info("Space surfaces: world {} unloaded to make room (dimensions.maxLoaded {})", dimension,
                        SpaceConfig.MAX_LOADED.get());
                lastBusy.remove(dimension);
                return true;
            }
        } catch (RuntimeException e) {
            if (server.getLevel(chosen.dimension()) == null) {
                EriniumSpace.LOGGER.warn("Space surfaces: world {} was unloaded to make room, but not cleanly: {}", dimension,
                        e.getMessage(), e);
                lastBusy.remove(dimension);
                return true;
            }
            EriniumSpace.LOGGER.warn("Space surfaces: world {} could not be unloaded to make room: {}", dimension,
                    e.getMessage(), e);
        }
        // Celui-là ne part pas : compté comme occupé, il laisse la place au suivant.
        lastBusy.put(dimension, now);
        return makeRoom();
    }

    /**
     * Retire, tout de suite, le monde d'une surface que personne n'a jamais visitée ni changée (le plus oisif d'abord), pour qu'un
     * monde de plus tienne sous {@code dimensions.maxCreated} ; il se refait à l'identique d'après son modèle et sa graine, son
     * dossier est mis de côté. Faux s'il n'y en a pas, ou si {@code surfaces.reclaimUnvisited} est faux. Mêmes précautions de fil
     * que {@link #makeRoom}.
     */
    boolean reclaimOne() {
        if (!SpaceConfig.SURFACE_RECLAIM_UNVISITED.get()) {
            return false;
        }
        long now = server.getTickCount();
        List<Id> candidates = new ArrayList<>();
        for (DimensionRecord record : space.levels().registry().all()) {
            if (record.origin() == Origin.CREATED && record.phase() != Phase.REMOVED && record.phase() != Phase.REMOVING
                    && reclaimable(record.key())) {
                candidates.add(record.key());
            }
        }
        // Les mondes fermés d'abord (ils ne coûtent plus rien), puis les plus oisifs.
        candidates.sort(Comparator.comparingLong((Id dimension) -> server.getLevel(Convert.levelKey(dimension)) == null
                ? Long.MIN_VALUE : lastBusy.getOrDefault(dimension, now)).thenComparing(Id::toString));
        for (Id dimension : candidates) {
            List<Found> sharing = surfacesIn(dimension);
            try {
                if (space.dimensions().removeNow(Convert.levelKey(dimension), () -> reclaimable(dimension))) {
                    reclaimed(dimension, sharing);
                    EriniumSpace.LOGGER.info("Space surfaces: world {} was never visited nor changed: removed to make room "
                            + "(dimensions.maxCreated {}), its folder is set aside", dimension, SpaceConfig.MAX_CREATED.get());
                    return true;
                }
            } catch (RuntimeException e) {
                if (space.levels().registry().get(dimension).filter(record -> record.phase() == Phase.REMOVED).isPresent()) {
                    EriniumSpace.LOGGER.warn("Space surfaces: world {} was removed to make room, but not cleanly: {}", dimension,
                            e.getMessage(), e);
                    reclaimed(dimension, sharing);
                    return true;
                }
                // Refusé : une région, un véhicule. Ce monde-là n'est pas à reprendre, on essaie le suivant.
                if (!(e instanceof SpaceRefusedException)) {
                    EriniumSpace.LOGGER.warn("Space surfaces: world {} could not be reclaimed: {}", dimension, e.getMessage(), e);
                }
            }
        }
        return false;
    }

    /** Ce monde est retiré : ses surfaces redeviennent à générer. */
    private void reclaimed(Id dimension, List<Found> sharing) {
        sharing.forEach(found -> states.forget(found.body().id(), found.surface().id()));
        lastBusy.remove(dimension);
    }

    /**
     * Vrai si le moteur peut retirer le monde de cette dimension sans rien perdre qu'il ne sache refaire : il l'a fait naître d'un
     * modèle ou d'un fournisseur, toutes ses surfaces sont {@code GENERATED} et jamais visitées, rien ne le retient ni ne
     * s'y rapporte, il est oisif depuis le délai de grâce s'il est chargé.
     */
    private boolean reclaimable(Id dimension) {
        List<Found> sharing = surfacesIn(dimension);
        if (sharing.isEmpty() || !createdByTheEngine(dimension)) {
            return false;
        }
        for (Found found : sharing) {
            Id body = found.body().id();
            Id surface = found.surface().id();
            if (!onDemand(found.surface()) || found.surface().keepLoaded() || states.get(body, surface).orElse(null)
                    != Stage.GENERATED || !states.neverVisited(body, surface)) {
                return false;
            }
        }
        if (space.holds().heldIn(dimension) > 0 || space.structureLocks().anyIn(dimension)
                || space.regions().refersToDimension(dimension) || space.zones().refersToDimension(dimension)
                || outside(dimension, sharing) != null) {
            return false;
        }
        ServerLevel level = server.getLevel(Convert.levelKey(dimension));
        if (level == null) {
            return true;
        }
        long grace = Math.max(1, SpaceConfig.SURFACE_EVICT_GRACE_SECONDS.get() * 20L);
        return retention(dimension, level, sharing) == null
                && server.getTickCount() - lastBusy.getOrDefault(dimension, (long) server.getTickCount()) >= grace;
    }

    private void touch(Surface surface) {
        touch(surface.dimension());
    }

    /** Ce monde vient d'être demandé ou rouvert : le repos recommence. */
    void touch(Id dimension) {
        lastBusy.put(dimension, (long) server.getTickCount());
    }

    // Pour les commandes et les essais

    /** Les surfaces de l'univers, avec leur état, pour {@code /space surface}. */
    List<net.minecraft.network.chat.Component> describe() {
        List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
        for (Body body : universe().bodies()) {
            for (Surface surface : body.surfaces()) {
                Found found = new Found(body, surface);
                ServerLevel level = world(surface);
                lines.add(Say.of("surface.line", "%1$s %2$s: %3$s, %4$s", body.id(), surface.id(),
                        Say.word(lifecycle(found, level != null)),
                        level != null ? Say.of("surface.loaded", "loaded") : Say.of("surface.not_loaded", "not loaded"))
                        .append(surface.keepLoaded() ? net.minecraft.network.chat.Component.literal(", keep_loaded")
                                : net.minecraft.network.chat.Component.empty())
                        .append(preparing.containsKey(found.key()) ? Say.of("surface.preparing", ", preparing")
                                : net.minecraft.network.chat.Component.empty()));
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
