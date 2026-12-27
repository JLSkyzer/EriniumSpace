package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.event.ProceduralRealizeEvent;
import fr.eriniumgroup.space.api.generation.Generated;
import fr.eriniumgroup.space.api.generation.ProceduralService;
import fr.eriniumgroup.space.api.generation.SystemGenerator;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.dimensions.Seeds;
import fr.eriniumgroup.space.core.generation.GalaxyCell;
import fr.eriniumgroup.space.core.generation.GalaxyGrid;
import fr.eriniumgroup.space.core.generation.GenerationContext;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.internal.Throttle;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.Key;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.universe.RealizedCells;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;

/**
 * L'univers procédural (M21) : les cellules de la galaxie que le générateur choisi par {@code procedural.generator} a
 * engendrées, et leur place dans la couche la plus basse de l'univers.
 *
 * <p><b>Ce qui est sauvegardé</b> : la liste des cellules réalisées, avec le générateur et sa version
 * ({@link RealizedCells}), et le côté des cellules (changer {@code procedural.cellLightYears} après coup déplacerait
 * toutes les cellules : la valeur du premier jour reste). Les astres ne le sont pas : au démarrage chaque cellule est
 * refaite par son générateur, et ce que la graine donne est identique. Un astre dont quelqu'un se sert est
 * <b>matérialisé</b> (voir {@code LiveUniverse.materialize}) et n'est plus du ressort du générateur.
 *
 * <p><b>Une reconstruction par tick.</b> Les demandes se mettent en file ; chaque tick fait au plus
 * {@code procedural.cellsPerTick} cellules, puis un seul remplacement de la couche engendrée, donc une seule
 * reconstruction de l'univers et un seul {@code UniverseChangedEvent}. Les futurs s'achèvent ensuite.
 */
final class Procedural implements ProceduralService {
    private static final Key CELL_SIZE = new Key("meta", "procedural", "cell_light_years");
    /** Ticks entre deux regards sur ce qu'il faut réaliser autour des joueurs et sur ce dont on se sert. */
    private static final int WATCH_TICKS = 20;

    /** Une demande : ses cellules restantes, et combien elle en a réalisées. */
    private static final class Request {
        final Id generator;
        final ArrayDeque<GalaxyCell> pending;
        final CompletableFuture<Integer> future;
        int realized;

        Request(Id generator, List<GalaxyCell> cells, @Nullable CompletableFuture<Integer> future) {
            this.generator = generator;
            this.pending = new ArrayDeque<>(cells);
            this.future = future;
        }
    }

    private final SpaceServer space;
    private final long seed;
    private final GalaxyGrid grid;
    private final RealizedCells cells;
    /** Ce que chaque cellule réalisée donne en ce moment : vide pour une cellule dont le générateur est absent ou a levé. */
    private final Map<GalaxyCell, List<Generated>> made = new TreeMap<>();
    /** Les cellules dont le générateur a levé ce démarrage : pas redemandées avant le prochain. */
    private final Set<GalaxyCell> failed = new HashSet<>();
    /** Les cellules qu'un écouteur a refusées ce démarrage. */
    private final Set<GalaxyCell> declined = new HashSet<>();
    private final ArrayDeque<Request> queue = new ArrayDeque<>();
    /** Les cellules en attente dans la file, avec leur nombre de demandes : on n'en redemande pas. */
    private final Map<GalaxyCell, Integer> waiting = new HashMap<>();
    private final Throttle limitLog = new Throttle(60_000);
    private boolean dirty;
    private int skippedForLimit;

    Procedural(SpaceServer space, long seed) {
        this.space = space;
        this.seed = seed;
        this.cells = new RealizedCells(space.simulation().store());
        cells.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space procedural: {}", problem));
        this.grid = new GalaxyGrid(cellSize());
        rebuild();
    }

    /** Le côté des cellules : celui du premier jour s'il y en a eu un, sinon le réglage. */
    private double cellSize() {
        double wanted = SpaceConfig.PROCEDURAL_CELL_LIGHT_YEARS.get();
        Optional<byte[]> saved = space.simulation().store().get(CELL_SIZE);
        if (saved.isPresent() && saved.get().length == Double.BYTES) {
            double kept = ByteBuffer.wrap(saved.get()).getDouble();
            if (kept != wanted) {
                EriniumSpace.LOGGER.warn("Space procedural: procedural.cellLightYears is {} but this world's cells were made at {}; "
                        + "{} is kept, the setting is ignored", wanted, kept, kept);
            }
            return kept;
        }
        return wanted;
    }

    /** Écrit le côté des cellules avec la première cellule réalisée. */
    private void keepCellSize() {
        if (space.simulation().store().get(CELL_SIZE).isEmpty()) {
            space.simulation().store().commit(new Transaction().put(CELL_SIZE,
                    ByteBuffer.allocate(Double.BYTES).putDouble(grid.cellLightYears()).array()));
        }
    }

    /** Lit le réglage du texte de la graine : un entier, ou un texte réduit à une graine ; vide : au hasard. */
    static OptionalLong wantedSeed() {
        String text = SpaceConfig.UNIVERSE_SEED.get();
        return text.isEmpty() ? OptionalLong.empty() : OptionalLong.of(Seeds.parse(text));
    }

    // Service

    @Override
    public long seed() {
        return seed;
    }

    @Override
    public double cellLightYears() {
        return grid.cellLightYears();
    }

    @Override
    public CompletableFuture<Integer> realize(GalacticPos around, int radiusCells) {
        Objects.requireNonNull(around, "around");
        List<GalaxyCell> wanted = grid.around(around, radiusCells);
        Optional<Id> chosen = chosen();
        if (chosen.isEmpty()) {
            return CompletableFuture.completedFuture(0);
        }
        if (generator(chosen.get()).isEmpty()) {
            return CompletableFuture.failedFuture(new SpaceRefusedException(SpaceRefusedException.UNREACHABLE,
                    "procedural.generator names " + chosen.get() + ", which no mod declares; is its mod missing?"));
        }
        CompletableFuture<Integer> future = new CompletableFuture<>();
        enqueue(new Request(chosen.get(), wanted, future));
        return future;
    }

    @Override
    public Set<GalaxyCell> realized() {
        return cells.all().stream().map(RealizedCells.Entry::cell).collect(java.util.stream.Collectors.toCollection(TreeSet::new));
    }

    @Override
    public boolean generated(Id body) {
        return space.universe().generated(Objects.requireNonNull(body, "body"));
    }

    @Override
    public boolean materialize(Id body) {
        return space.universe().materialize(Objects.requireNonNull(body, "body"));
    }

    // Pour les essais et les commandes

    /** Le côté d'une cellule, son générateur et son état, pour {@code /space procedural}. */
    String describe() {
        return "seed " + seed + ", cells of " + grid.cellLightYears() + " ly, generator " + chosen().map(Id::toString).orElse("none")
                + ", " + cells.size() + " cell(s) realized (" + made.size() + " alive, " + failed.size() + " failed), "
                + queued() + " waiting";
    }

    /** Le nombre de cellules en attente d'être réalisées. */
    int queued() {
        return waiting.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Les cellules dont le générateur a levé depuis le démarrage. */
    Set<GalaxyCell> failedCells() {
        return Set.copyOf(failed);
    }

    // Réalisation

    private Optional<Id> chosen() {
        String name = SpaceConfig.PROCEDURAL_GENERATOR.get();
        if (name.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.of(Id.parse(name));
        } catch (IllegalArgumentException e) {
            if (limitLog.pass(System.currentTimeMillis())) {
                EriniumSpace.LOGGER.error("Space procedural: procedural.generator '{}' is not an identifier", name);
            }
            return Optional.empty();
        }
    }

    private static Optional<SystemGenerator> generator(Id id) {
        return EriniumSpace.registrations().systemGenerators.get(id);
    }

    private void enqueue(Request request) {
        queue.add(request);
        request.pending.forEach(cell -> waiting.merge(cell, 1, Integer::sum));
    }

    private void failQueue() {
        for (Request request : queue) {
            if (request.future != null) {
                request.future.cancel(false);
            }
        }
        queue.clear();
        waiting.clear();
    }

    /** Fin du serveur : ce qui attendait est annulé. */
    void close() {
        failQueue();
    }

    void tick(int ticks) {
        List<Request> done = new ArrayList<>();
        guardedProcess(done);
        if (ticks % WATCH_TICKS == 0) {
            SpaceServer.guard("procedural watch", this::watch);
        }
        if (dirty) {
            dirty = false;
            SpaceServer.guard("procedural universe", this::publish);
        }
        for (Request request : done) {
            if (request.future != null) {
                request.future.complete(request.realized);
            }
        }
    }

    private void guardedProcess(List<Request> done) {
        try {
            process(done);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space procedural: realizing cells failed", e);
        }
    }

    /** Fait au plus {@code cellsPerTick} cellules, dans l'ordre des demandes. */
    private void process(List<Request> done) {
        int budget = Math.max(1, SpaceConfig.PROCEDURAL_CELLS_PER_TICK.get());
        int max = SpaceConfig.PROCEDURAL_MAX_CELLS.get();
        while (!queue.isEmpty()) {
            Request request = queue.peekFirst();
            GalaxyCell cell = request.pending.pollFirst();
            if (cell == null) {
                done.add(queue.pollFirst());
                continue;
            }
            unwait(cell);
            if (cells.contains(cell) || failed.contains(cell) || declined.contains(cell)) {
                continue;
            }
            if (max > 0 && cells.size() >= max) {
                skippedForLimit++;
                if (limitLog.pass(System.currentTimeMillis())) {
                    EriniumSpace.LOGGER.warn("Space procedural: {} cell(s) not realized, the universe already has {} "
                            + "(procedural.maxCells)", skippedForLimit, cells.size());
                }
                continue;
            }
            if (budget <= 0) {
                // Pas de budget pour celle-ci : on la remet en tête, pour le tick suivant.
                request.pending.addFirst(cell);
                waiting.merge(cell, 1, Integer::sum);
                break;
            }
            budget--;
            if (realizeCell(cell, request.generator)) {
                request.realized++;
            }
        }
        while (!queue.isEmpty() && queue.peekFirst().pending.isEmpty()) {
            done.add(queue.pollFirst());
        }
    }

    private void unwait(GalaxyCell cell) {
        waiting.computeIfPresent(cell, (key, count) -> count <= 1 ? null : count - 1);
    }

    private boolean realizeCell(GalaxyCell cell, Id generatorId) {
        SystemGenerator generator = generator(generatorId).orElse(null);
        if (generator == null) {
            return false;
        }
        if (!ModCalls.accepted(new ProceduralRealizeEvent(cell, generatorId))) {
            declined.add(cell);
            return false;
        }
        List<Generated> out = generate(generator, cell);
        if (out == null) {
            failed.add(cell);
            return false;
        }
        try {
            keepCellSize();
            cells.add(new RealizedCells.Entry(cell, generatorId, generator.dataVersion()),
                    SpaceConfig.PROCEDURAL_MAX_CELLS.get());
        } catch (Refused limit) {
            EriniumSpace.LOGGER.warn("Space procedural: {}", limit.getMessage());
            return false;
        }
        made.put(cell, out);
        dirty = true;
        return true;
    }

    /** Ce que le générateur donne pour cette cellule ; {@code null} s'il a levé (journalisé). */
    @Nullable
    private List<Generated> generate(SystemGenerator generator, GalaxyCell cell) {
        try {
            List<Generated> out = generator.generate(GenerationContext.of(generator.id().namespace(), seed, grid, cell));
            return List.copyOf(Objects.requireNonNull(out, "the generator returned null"));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space procedural: the generator {} failed on cell {}, it is skipped",
                    generator.id(), cell.key(), e);
            return null;
        }
    }

    /** Au démarrage et après {@link #restart} : chaque cellule retenue est refaite par son générateur. */
    void rebuild() {
        int absent = 0;
        int changed = 0;
        for (RealizedCells.Entry entry : cells.all()) {
            SystemGenerator generator = generator(entry.generator()).orElse(null);
            if (generator == null) {
                absent++;
                continue;
            }
            if (generator.dataVersion() != entry.version()) {
                changed++;
            }
            List<Generated> out = generate(generator, entry.cell());
            if (out == null) {
                failed.add(entry.cell());
            } else {
                made.put(entry.cell(), out);
            }
        }
        if (absent > 0) {
            EriniumSpace.LOGGER.warn("Space procedural: {} realized cell(s) belong to a generator no mod declares now; "
                    + "they are kept and their bodies come back with the mod", absent);
        }
        if (changed > 0) {
            EriniumSpace.LOGGER.info("Space procedural: {} cell(s) were made by an older version of their generator; bodies "
                    + "nobody used follow the new version, the others were kept as they were", changed);
        }
        dirty = true;
        publish();
        dirty = false;
    }

    /** Remplace la couche engendrée de l'univers : une seule reconstruction pour tout ce qui vient de changer. */
    private void publish() {
        List<StarSystem> systems = new ArrayList<>();
        List<Body> bodies = new ArrayList<>();
        made.values().forEach(list -> list.forEach(generated -> {
            systems.add(generated.system());
            bodies.addAll(generated.bodies());
        }));
        space.universe().procedural(systems, bodies);
    }

    // Autour des joueurs, et ce dont on se sert

    private void watch() {
        keepWhatIsUsed();
        autoRealize();
    }

    /** Matérialise ce dont un véhicule, une région ou un objet dépend. */
    private void keepWhatIsUsed() {
        if (made.isEmpty()) {
            return;
        }
        Set<Id> used = new LinkedHashSet<>();
        space.vessels().referencedBodies(used::add);
        space.regions().referencedBodies(used::add);
        space.objects().referencedBodies(used::add);
        for (Id body : used) {
            if (space.universe().generated(body)) {
                SpaceServer.guard("materializing " + body, () -> space.universe().materialize(body));
            }
        }
    }

    /** {@code procedural.autoRadius} cellules autour du système de chaque joueur et de chaque destination d'un véhicule. */
    private void autoRealize() {
        int radius = SpaceConfig.PROCEDURAL_AUTO_RADIUS.get();
        Optional<Id> chosen = chosen();
        if (radius <= 0 || chosen.isEmpty() || generator(chosen.get()).isEmpty()) {
            return;
        }
        Universe universe = space.universe().universe();
        Set<Id> systems = new LinkedHashSet<>();
        for (ServerPlayer player : space.server().getPlayerList().getPlayers()) {
            systemOf(universe, Convert.dimension(player.level())).ifPresent(systems::add);
        }
        Set<Id> bodies = new LinkedHashSet<>();
        space.vessels().referencedBodies(bodies::add);
        bodies.forEach(body -> universe.body(body).ifPresent(found -> systems.add(found.system())));
        Set<GalaxyCell> wanted = new LinkedHashSet<>();
        for (Id system : systems) {
            universe.system(system).ifPresent(found -> wanted.addAll(grid.around(found.position(), radius)));
        }
        wanted.removeIf(cell -> cells.contains(cell) || failed.contains(cell) || declined.contains(cell)
                || waiting.containsKey(cell));
        if (!wanted.isEmpty()) {
            enqueue(new Request(chosen.get(), List.copyOf(wanted), null));
        }
    }

    /** Le système où est ce monde : celui d'un astre qui y a une surface, ou celui de la zone de vol qu'il porte. */
    private static Optional<Id> systemOf(Universe universe, Id dimension) {
        var zone = Definitions.flightZones().get(dimension);
        if (zone != null) {
            return Optional.of(zone.system());
        }
        return universe.bodiesIn(dimension).stream().map(Body::system).findFirst();
    }

    /** L'astre que cette référence désigne, s'il s'agit d'un astre. */
    static Optional<Id> bodyOf(Ref ref) {
        if (!ref.kind().equals(Ref.BODY)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Id.parse(ref.key()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
