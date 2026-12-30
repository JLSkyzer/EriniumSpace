package fr.eriniumgroup.space.server.structures;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.event.RegionProtectionEvent;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.structures.BlueprintInfo;
import fr.eriniumgroup.space.api.structures.CaptureRequest;
import fr.eriniumgroup.space.api.structures.MoveRequest;
import fr.eriniumgroup.space.api.structures.PlacementRequest;
import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureProcessor;
import fr.eriniumgroup.space.api.structures.StructureService;
import fr.eriniumgroup.space.bridge.axion.AxionBridge;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.blueprint.Blueprint;
import fr.eriniumgroup.space.core.blueprint.BlueprintCodec;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.DurableFiles;
import fr.eriniumgroup.space.core.structures.BlueprintEntry;
import fr.eriniumgroup.space.core.structures.BlueprintIndex;
import fr.eriniumgroup.space.core.structures.Coverage;
import fr.eriniumgroup.space.core.structures.UndoJournal;
import fr.eriniumgroup.space.server.RegionProtection;
import fr.eriniumgroup.space.server.StructureLocks;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.stream.Stream;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;

/**
 * Les constructions d'un serveur : le registre des plans, leurs fichiers, et les captures en cours. Voir
 * {@link StructureService} pour ce que cela promet. Fil du serveur.
 */
public final class StructureServiceImpl implements StructureService {
    /** Le droit demandé aux régions que touche une capture. */
    public static final Id CAPTURE = new Id("eriniumspace", "capture");

    private static final int FINISHED_KEPT = 256;
    /** Début de la raison des prises de chunks d'une capture : un redémarrage retrouve ainsi celles qu'il a laissées. */
    private static final String HOLD_REASON = "eriniumspace:structure capture ";
    /** Début de la raison de toutes les prises de chunks des constructions : un redémarrage relâche celles qu'il trouve. */
    public static final String HOLD_PREFIX = "eriniumspace:structure ";
    /** Secondes d'univers : un filet, la prise est relâchée à la fin du travail. */
    private static final double HOLD_SECONDS = 3600;

    private final MinecraftServer server;
    private final SpaceService api;
    private final CachedStore store;
    private final ExecutorService background;
    private final BlueprintIndex index;
    private final BlueprintStore files;
    private final StructureLocks locks;
    private final Function<Id, RegionType> regionTypes;
    private final Path exports;
    private final Path directory;
    private final Placements placements = new Placements(this);
    private final List<Work> active = new ArrayList<>();
    private final Deque<Work> finished = new ArrayDeque<>();
    private final List<String> problems = new ArrayList<>();
    private final List<Awaiting> awaiting = new ArrayList<>();

    /** Ce que devient le journal d'un travail fini quand tous ses mondes sont sauvegardés. */
    enum Settle {
        /** Le travail est fini : la marque « fini » est écrite, puis le fichier supprimé. */
        COMMIT,
        /** Le travail est défait : le fichier est supprimé. */
        DELETE,
        /** Le travail est défait avec des restes : le fichier est gardé sous le nom {@code .incomplete}. */
        KEEP_INCOMPLETE
    }

    private record Awaiting(UUID job, Path file, List<Id> dimensions, Set<Id> unsaved, Settle how) {
    }

    /** Le serveur, pour les autres classes du paquet. */
    MinecraftServer minecraft() {
        return server;
    }

    /**
     * @param server      le serveur
     * @param api         les services du moteur (régions, chunks, propriétés)
     * @param store       le stockage du moteur
     * @param background  le fil des écritures
     * @param directory   le dossier du moteur dans le monde
     * @param locks       les zones verrouillées, que consulte la protection des régions
     * @param regionTypes le type de région de cet identifiant, ou {@code null}
     */
    public StructureServiceImpl(MinecraftServer server, SpaceService api, CachedStore store, ExecutorService background,
            Path directory, StructureLocks locks, Function<Id, RegionType> regionTypes) {
        this.server = server;
        this.api = api;
        this.store = store;
        this.background = background;
        this.locks = locks;
        this.regionTypes = regionTypes;
        this.directory = directory;
        this.index = new BlueprintIndex(store);
        this.files = new BlueprintStore(directory.resolve("blueprints"), index, store);
        this.exports = directory.resolve("exports").toAbsolutePath().normalize();
        problems.addAll(index.problems());
        problems.addAll(files.reconcile());
        problems.forEach(problem -> EriniumSpace.LOGGER.error("Space plans: {}", problem));
        releaseLeftovers();
        recover();
    }

    /** Ce que le registre et les fichiers ne savent pas dire d'un plan, relevé au démarrage. */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** Une capture interrompue par un arrêt a laissé ses chunks tenus : ils sont relâchés. */
    private void releaseLeftovers() {
        for (ChunkHold hold : api.chunks().all()) {
            if (hold.reason().startsWith(HOLD_PREFIX)) {
                try {
                    api.chunks().release(hold.id());
                    EriniumSpace.LOGGER.info("Space plans: released the chunks a stopped job still held ({})", hold.id());
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.error("Space plans: cannot release the hold {}", hold.id(), e);
                }
            }
        }
    }

    // Pour les travaux

    void onServerThread() {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    @Nullable
    ServerLevel level(Id dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.fromNamespaceAndPath(dimension.namespace(), dimension.path())));
    }

    <T> CompletableFuture<T> async(Supplier<T> work) {
        return CompletableFuture.supplyAsync(work, background);
    }

    void write(Id id, byte[] file) {
        try {
            files.write(id, file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    void record(BlueprintEntry entry) {
        store.batch(true, () -> index.put(entry));
    }

    /**
     * Le journal d'un travail fini attend que chaque monde de ses zones soit sauvegardé <b>après</b> sa fin : tant qu'un
     * seul ne l'est pas, un arrêt brutal perdrait une part de ce que le travail a écrit, et le journal est ce qui permet de
     * tout défaire. Un monde absent est tenu pour sauvegardé (il l'a été en se fermant).
     *
     * @param job        le travail
     * @param file       son journal
     * @param dimensions les mondes de ses zones
     * @param how        ce que devient le journal quand tous sont sauvegardés
     */
    void awaitSave(UUID job, Path file, List<Id> dimensions, Settle how) {
        Set<Id> unsaved = new LinkedHashSet<>();
        for (Id dimension : dimensions) {
            if (level(dimension) != null) {
                unsaved.add(dimension);
            }
        }
        awaiting.add(new Awaiting(job, file, List.copyOf(dimensions), unsaved, how));
        settle();
    }

    /**
     * Un monde vient d'être sauvegardé (l'événement de sauvegarde de Minecraft : automatique, {@code /save-all}, arrêt). Les
     * journaux qui n'attendaient plus que lui sont clos.
     *
     * @param dimension le monde
     */
    public void saved(Id dimension) {
        for (Awaiting each : awaiting) {
            each.unsaved().remove(dimension);
        }
        settle();
    }

    /** {@return vrai si le journal de ce travail attend encore la sauvegarde de ses mondes} */
    public boolean awaitsSave(UUID job) {
        return awaiting.stream().anyMatch(each -> each.job().equals(job));
    }

    /** {@return le nombre de journaux de travaux finis qui attendent la sauvegarde de leurs mondes} */
    public int pendingJournals() {
        return awaiting.size();
    }

    /**
     * Clôt, dans l'ordre, les journaux dont tous les mondes sont sauvegardés. Un journal ne se clôt pas avant un plus ancien qui
     * touche l'un de ses mondes : sinon un arrêt rejouerait le retour arrière du plus ancien par-dessus le travail du plus
     * récent.
     */
    private void settle() {
        Set<Id> held = new HashSet<>();
        for (Awaiting each : List.copyOf(awaiting)) {
            boolean blocked = each.dimensions().stream().anyMatch(held::contains);
            if (each.unsaved().isEmpty() && !blocked) {
                awaiting.remove(each);
                close(each);
            } else {
                held.addAll(each.dimensions());
            }
        }
    }

    private void close(Awaiting each) {
        try {
            switch (each.how()) {
                case COMMIT -> {
                    try {
                        UndoJournal.append(each.file(), UndoJournal.frame(new UndoJournal.Committed()));
                    } catch (IOException e) {
                        EriniumSpace.LOGGER.error("Space plans: cannot mark the journal {} as finished: if it cannot be "
                                + "deleted either, the next start will undo a job that is done", each.file(), e);
                    }
                    Files.deleteIfExists(each.file());
                }
                case DELETE -> Files.deleteIfExists(each.file());
                case KEEP_INCOMPLETE -> Files.move(each.file(), each.file().resolveSibling(each.file().getFileName()
                        + ".incomplete"), StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            EriniumSpace.LOGGER.warn("Space plans: cannot close the journal {}: {}", each.file(), e.toString());
        }
    }

    /**
     * Le retour arrière d'un travail n'a pas pu aboutir : sa zone reste verrouillée, son journal gardé, et une reprise, avec
     * la même identité (donc les mêmes verrous), le défait dès que c'est possible. Rien n'est rendu avant.
     *
     * @param job   le travail
     * @param file  son journal
     * @param holds ses prises de chunks, rendues : la reprise tient les siennes
     * @return la reprise, ou {@code null} si le journal ne dit plus rien à défaire (les verrous sont alors rendus)
     */
    @Nullable
    RecoveryJob handOver(UUID job, Path file, List<UUID> holds) {
        for (UUID hold : holds) {
            release(hold);
        }
        try {
            UndoJournal.Contents contents = UndoJournal.read(file);
            if (contents.outcome() == UndoJournal.Outcome.UNDO) {
                RecoveryJob recovery = new RecoveryJob(this, file, contents);
                active.add(recovery);
                EriniumSpace.LOGGER.warn("Space plans: the job {} could not be undone now: the zone stays locked, a recovery "
                        + "retries", job);
                return recovery;
            }
        } catch (IOException | IllegalArgumentException e) {
            EriniumSpace.LOGGER.error("Space plans: the journal {} of the job {} cannot be read: it is kept, the zone is "
                    + "handed back", file, job, e);
            problems.add("the undo journal " + file.getFileName() + " cannot be read (" + e.getMessage() + "): kept");
        }
        locks.unlock(job);
        return null;
    }

    /** Un travail est fini : sa zone est rendue, ses chunks relâchés. */
    void ended(UUID id, List<UUID> holds) {
        locks.unlock(id);
        for (UUID hold : holds) {
            release(hold);
        }
    }

    void release(UUID hold) {
        try {
            api.chunks().release(hold);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space plans: cannot release the chunk hold {}", hold, e);
        }
    }

    /** Tient les chunks de cette zone pour ce travail. */
    ChunkHold holdFor(UUID job, Id dimension, Box zone, String what, double seconds) {
        return api.chunks().request(dimension).box(zone).owner(job).lifetime(seconds)
                .reason(HOLD_PREFIX + what + " " + job).hold();
    }

    ChunkHold holdFor(UUID job, Id dimension, Box zone, String what) {
        return holdFor(job, dimension, zone, what, HOLD_SECONDS);
    }

    StructureLocks locks() {
        return locks;
    }

    void add(Work job) {
        active.add(job);
    }

    /** {@return les poses et déplacements en cours} */
    List<PlacementJob> placements() {
        return active.stream().filter(work -> work instanceof PlacementJob && !work.ended())
                .map(work -> (PlacementJob) work).toList();
    }

    /** Le fichier de journal d'un travail : sous {@code <monde>/eriniumspace/jobs}. */
    Path journalFile(UUID job) {
        return directory.resolve("jobs").resolve(job + ".undo");
    }

    /**
     * Le temps d'un tick que chaque travail en cours peut prendre : {@code structures.nanosPerTick} se partage entre eux
     * (au moins 50 µs chacun, pour que tous avancent).
     */
    long share() {
        long running = active.stream().filter(work -> !work.ended()).count();
        return Math.max(50_000, SpaceConfig.STRUCTURES_NANOS_PER_TICK.get() / Math.max(1, running));
    }

    /** Lit le fichier d'un plan. */
    Blueprint readPlan(Id id) {
        if (index.get(id).isEmpty()) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "no plan named " + id);
        }
        try {
            // Le volume permis est vérifié dès l'en-tête, avant toute allocation : un plan plus grand que le réglage n'est
            // jamais déplié.
            return BlueprintCodec.read(files.read(id), Math.min(Blueprint.MAX_VOLUME, SpaceConfig.STRUCTURES_MAX_VOLUME.get()),
                    Nbts.margin());
        } catch (BlueprintCodec.TooBig e) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the plan " + id + " is too large: "
                    + e.getMessage());
        } catch (IOException | IllegalArgumentException e) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE, "the plan " + id + " cannot be read: "
                    + e.getMessage());
        }
    }

    /** Le disque doit avoir de quoi tenir le journal d'un travail de cette taille. */
    void checkDisk(long places) {
        try {
            Path jobs = directory.resolve("jobs");
            Files.createDirectories(jobs);
            long free = Files.getFileStore(jobs).getUsableSpace();
            long need = places * 24 + (1 << 20);
            if (free < need) {
                throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "the disk has " + free
                        + " bytes free, the undo journal of this job may need " + need);
            }
        } catch (IOException e) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED, "the folder of the undo journals cannot be "
                    + "used: " + e.getMessage());
        }
    }

    /**
     * Au démarrage : tout journal sans marque « fini » est un travail que l'arrêt a interrompu, ou un travail fini dont les
     * mondes n'étaient pas encore sauvegardés. Sa zone est verrouillée tout de suite, le travail la remet comme elle était, puis
     * le journal est clos après la sauvegarde. Les reprises se font du travail le plus récent au plus ancien, et un travail
     * attend les plus récents qui touchent les mêmes zones.
     */
    private void recover() {
        Path jobs = directory.resolve("jobs");
        if (!Files.isDirectory(jobs)) {
            return;
        }
        List<Path> journals;
        try (Stream<Path> list = Files.list(jobs)) {
            journals = list.filter(file -> file.getFileName().toString().endsWith(".undo")).sorted().toList();
        } catch (IOException e) {
            problems.add("the folder " + jobs + " cannot be read: " + e.getMessage());
            EriniumSpace.LOGGER.error("Space plans: {}", problems.get(problems.size() - 1));
            return;
        }
        record Found(Path file, UndoJournal.Contents contents) {
        }
        List<Found> found = new ArrayList<>();
        for (Path file : journals) {
            try {
                UndoJournal.Contents contents = UndoJournal.read(file);
                switch (contents.outcome()) {
                    case EMPTY -> {
                        if (contents.damaged()) {
                            // Pas d'en-tête lisible mais un fichier abîmé, pas seulement coupé : on ne sait pas ce qu'il
                            // disait, il est gardé.
                            Files.move(file, file.resolveSibling(file.getFileName() + ".incomplete"),
                                    StandardCopyOption.REPLACE_EXISTING);
                            String problem = "the undo journal " + file.getFileName() + " has a damaged header: kept as "
                                    + file.getFileName() + ".incomplete";
                            problems.add(problem);
                            EriniumSpace.LOGGER.error("Space plans: {}", problem);
                        } else {
                            Files.deleteIfExists(file);
                        }
                    }
                    case COMMITTED -> Files.deleteIfExists(file);
                    case UNDO -> found.add(new Found(file, contents));
                }
            } catch (IOException | IllegalArgumentException e) {
                String problem = "the undo journal " + file.getFileName() + " cannot be used (" + e.getMessage()
                        + "): left as it is, its zone is NOT locked";
                problems.add(problem);
                EriniumSpace.LOGGER.error("Space plans: {}", problem);
            }
        }
        found.sort(Comparator.comparingDouble((Found each) -> each.contents().header().startedAt()).reversed());
        List<RecoveryJob> started = new ArrayList<>();
        for (Found each : found) {
            RecoveryJob job = new RecoveryJob(this, each.file(), each.contents());
            for (RecoveryJob earlier : started) {
                if (job.overlaps(earlier)) {
                    job.after(earlier);
                }
            }
            for (int i = 0; i < job.dimensions().size(); i++) {
                locks.lock(job.id(), job.dimensions().get(i), job.boxes().get(i), true);
            }
            started.add(job);
            active.add(job);
            EriniumSpace.LOGGER.warn("Space plans: the job {} was interrupted by a stop: it is undone", job.id());
        }
    }

    static BlueprintInfo info(BlueprintEntry entry) {
        return new BlueprintInfo(entry.id(), entry.sizeX(), entry.sizeY(), entry.sizeZ(), entry.blocks(),
                entry.entities(), entry.bytes(), entry.createdAt(), entry.meta());
    }

    static AABB aabb(Box zone) {
        return new AABB(zone.minX(), zone.minY(), zone.minZ(), zone.maxX() + 1.0, zone.maxY() + 1.0, zone.maxZ() + 1.0);
    }

    /** Vrai si le bloc de cette entité est dans la zone, et dans le masque s'il y en a un. */
    static boolean inside(Box zone, @Nullable List<Box> mask, Entity entity) {
        BlockPos at = entity.blockPosition();
        if (!zone.contains(at.getX(), at.getY(), at.getZ())) {
            return false;
        }
        return mask == null || mask.stream().anyMatch(box -> box.contains(at.getX(), at.getY(), at.getZ()));
    }

    /** Un pas de chaque travail ; à appeler à chaque tick du serveur. */
    public void tick() {
        if (!awaiting.isEmpty()) {
            // Un monde qui n'est plus là a été sauvegardé en se fermant : il n'est plus attendu.
            awaiting.forEach(each -> each.unsaved().removeIf(dimension -> level(dimension) == null));
            settle();
        }
        sweep();
        for (Work job : List.copyOf(active)) {
            job.step();
        }
        sweep();
    }

    private void sweep() {
        for (Work job : List.copyOf(active)) {
            if (job.ended()) {
                active.remove(job);
                finished.addFirst(job);
                while (finished.size() > FINISHED_KEPT) {
                    finished.removeLast();
                }
            }
        }
    }

    // Lectures

    @Override
    public Optional<BlueprintInfo> blueprint(Id id) {
        onServerThread();
        return index.get(Objects.requireNonNull(id, "id")).map(StructureServiceImpl::info);
    }

    @Override
    public Optional<Blueprint> read(Id id) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(id, "id"));
        return index.get(id).isEmpty() ? Optional.empty() : Optional.of(readPlan(id));
    }

    @Override
    public List<BlueprintInfo> blueprints() {
        onServerThread();
        return index.all().stream().map(StructureServiceImpl::info).toList();
    }

    @Override
    public Optional<StructureJob<?>> job(UUID id) {
        return jobs().stream().filter(job -> job.id().equals(id)).findFirst();
    }

    @Override
    public List<StructureJob<?>> jobs() {
        onServerThread();
        sweep();
        List<StructureJob<?>> all = new ArrayList<>();
        active.forEach(work -> all.add(work.job()));
        finished.forEach(work -> all.add(work.job()));
        return List.copyOf(all);
    }

    // Plans

    @Override
    public void delete(Id id) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(id, "id"));
        if (active.stream().anyMatch(job -> job instanceof CaptureJob capture && capture.writing()
                && capture.blueprint().equals(id))) {
            throw new SpaceRefusedException(SpaceRefusedException.BUSY, "a capture is writing the plan " + id);
        }
        try {
            // Le fichier d'abord : une coupure entre les deux laisse une notice sans fichier, que le démarrage retire ; l'inverse
            // ressusciterait le plan.
            files.delete(id);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        store.batch(true, () -> index.remove(id));
    }

    // Structures de Minecraft

    @Override
    public Id importResource(Id structure) {
        onServerThread();
        Objects.requireNonNull(structure, "structure");
        BlueprintStore.checkId(structure);
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(structure.namespace(),
                "structures/" + structure.path() + ".nbt");
        var resource = server.getResourceManager().getResource(location);
        if (resource.isEmpty()) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "no data pack has the structure " + structure);
        }
        try (InputStream in = resource.get().open()) {
            return imported(in, structure, structure.toString());
        } catch (IOException e) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE,
                    "the structure " + structure + " cannot be read: " + e.getMessage());
        }
    }

    @Override
    public Id importFile(Path file, Id blueprint) {
        onServerThread();
        Objects.requireNonNull(file, "file");
        BlueprintStore.checkId(Objects.requireNonNull(blueprint, "blueprint"));
        try {
            if (Files.size(file) > SpaceConfig.STRUCTURES_MAX_FILE_BYTES.get()) {
                throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the file is over structures.maxFileBytes");
            }
            try (InputStream in = Files.newInputStream(file)) {
                return imported(in, blueprint, "file");
            }
        } catch (IOException e) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE, "cannot read " + file + ": " + e.getMessage());
        }
    }

    @Override
    public Id register(Id blueprint, Blueprint plan) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(blueprint, "blueprint"));
        Objects.requireNonNull(plan, "plan");
        if (files.exists(blueprint)) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "a plan named " + blueprint + " exists");
        }
        long volume = plan.volume();
        if (volume > Math.min(Blueprint.MAX_VOLUME, SpaceConfig.STRUCTURES_MAX_VOLUME.get())
                || plan.entities().size() > Math.min(Blueprint.MAX_ENTITIES, SpaceConfig.STRUCTURES_MAX_ENTITIES.get())) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the plan holds " + volume + " places and "
                    + plan.entities().size() + " entities, over structures.maxVolume or structures.maxEntities");
        }
        try {
            return stored(blueprint, withSource(plan, "code"));
        } catch (IOException e) {
            throw new SpaceRefusedException(SpaceRefusedException.LIMIT_REACHED,
                    "the plan " + blueprint + " could not be written: " + e.getMessage());
        }
    }

    private Id imported(InputStream in, Id blueprint, String source) throws IOException {
        if (files.exists(blueprint)) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "a plan named " + blueprint + " exists");
        }
        Blueprint plan;
        try {
            CompoundTag tag = Nbts.read(in, SpaceConfig.STRUCTURES_MAX_FILE_BYTES.get());
            Blueprint read = VanillaStructures.fromNbt(tag, SpaceConfig.STRUCTURES_MAX_VOLUME.get(),
                    SpaceConfig.STRUCTURES_MAX_ENTITIES.get());
            plan = withSource(read, source);
        } catch (VanillaStructures.TooLarge e) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, e.getMessage());
        } catch (IOException | RuntimeException e) {
            // Minecraft lève des exceptions ordinaires pour un nombre ou une étiquette qu'il ne comprend pas, ou quand la borne de
            // lecture est atteinte : un fichier hostile n'est jamais qu'un refus.
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE, "not a readable structure: " + e.getMessage());
        }
        return stored(blueprint, plan);
    }

    /** Écrit le plan comme fichier et le note au registre : la fin commune d'un import et d'un plan fait par du code. */
    private Id stored(Id blueprint, Blueprint plan) throws IOException {
        byte[] file = BlueprintCodec.write(plan);
        if (file.length > SpaceConfig.STRUCTURES_MAX_FILE_BYTES.get()) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the plan would be " + file.length
                    + " bytes, structures.maxFileBytes is " + SpaceConfig.STRUCTURES_MAX_FILE_BYTES.get());
        }
        files.write(blueprint, file);
        BlueprintEntry entry = BlueprintEntry.of(blueprint, plan, file.length, System.currentTimeMillis() / 1000.0);
        store.batch(true, () -> index.put(entry));
        return blueprint;
    }

    /** Le même plan, avec l'origine dans {@code meta}. */
    private static Blueprint withSource(Blueprint plan, String source) {
        Map<String, String> meta = new TreeMap<>(plan.meta());
        meta.putIfAbsent("source", source);
        return new Blueprint(plan.sizeX(), plan.sizeY(), plan.sizeZ(), plan.palette(), plan.blocks(), plan.blockData(),
                plan.entities(), plan.anchors(), plan.dataVersion(), meta);
    }

    @Override
    public void exportVanilla(Id blueprint, Path file) {
        onServerThread();
        Objects.requireNonNull(file, "file");
        BlueprintStore.checkId(Objects.requireNonNull(blueprint, "blueprint"));
        if (index.get(blueprint).isEmpty()) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "no plan named " + blueprint);
        }
        Blueprint plan;
        try {
            plan = BlueprintCodec.read(files.read(blueprint), Math.min(Blueprint.MAX_VOLUME,
                    SpaceConfig.STRUCTURES_MAX_VOLUME.get()), Nbts.margin());
        } catch (BlueprintCodec.TooBig e) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, "the plan " + blueprint + " is too large: "
                    + e.getMessage());
        } catch (IOException | IllegalArgumentException e) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE,
                    "the plan " + blueprint + " cannot be read: " + e.getMessage());
        }
        byte[] bytes;
        try {
            bytes = VanillaStructures.write(VanillaStructures.toNbt(plan));
        } catch (IllegalArgumentException e) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREADABLE,
                    "the plan " + blueprint + " cannot be written as a structure: " + e.getMessage());
        }
        try {
            DurableFiles.write(file, bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Où {@code /space structure export} écrit ce plan : sous {@code <monde>/eriniumspace/exports}, jamais ailleurs. */
    public Path exportPath(Id blueprint) {
        BlueprintStore.checkId(blueprint);
        return exports.resolve(blueprint.namespace()).resolve(blueprint.path() + ".nbt").normalize();
    }

    // Poses et déplacements

    @Override
    public PlacementRequest place(Id blueprint) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(blueprint, "blueprint"));
        return placements.place(blueprint);
    }

    /**
     * Une pose d'un plan qui n'est pas enregistré : le cratère d'une météorite, construit au choc et jamais relu. Tout le
     * reste (limites, verrou, journal, retour arrière) est celui d'une pose ordinaire.
     */
    public PlacementRequest place(Blueprint plan) {
        onServerThread();
        return placements.place(Objects.requireNonNull(plan, "plan"));
    }

    @Override
    public MoveRequest move() {
        onServerThread();
        return placements.move();
    }

    // Captures

    @Override
    public CaptureRequest capture(Id blueprint, Id dimension) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(blueprint, "blueprint"));
        return new Request(blueprint, Objects.requireNonNull(dimension, "dimension"));
    }

    private final class Request implements CaptureRequest {
        private final Id blueprint;
        private final Id dimension;
        private Box box;
        private UUID region;
        private boolean entities = true;
        private boolean overwrite;
        private ServerPlayer actor;
        private StructureProcessor processor;
        private boolean load;
        private final Map<String, BlockPos> anchors = new TreeMap<>();
        private final Map<String, String> meta = new TreeMap<>();
        private boolean used;

        Request(Id blueprint, Id dimension) {
            this.blueprint = blueprint;
            this.dimension = dimension;
        }

        @Override
        public CaptureRequest box(Box zone) {
            this.box = Objects.requireNonNull(zone, "box");
            return this;
        }

        @Override
        public CaptureRequest region(UUID id) {
            this.region = Objects.requireNonNull(id, "region");
            return this;
        }

        @Override
        public CaptureRequest withEntities(boolean value) {
            this.entities = value;
            return this;
        }

        @Override
        public CaptureRequest anchor(String name, BlockPos at) {
            Objects.requireNonNull(name, "name");
            if (name.isEmpty() || name.length() > Blueprint.MAX_KEY || name.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("an anchor name is 1 to " + Blueprint.MAX_KEY
                        + " characters without control characters, got " + name.length());
            }
            if (!anchors.containsKey(name) && anchors.size() >= Blueprint.MAX_ANCHORS) {
                throw new IllegalArgumentException("more than " + Blueprint.MAX_ANCHORS + " anchors");
            }
            anchors.put(name, Objects.requireNonNull(at, "at").immutable());
            return this;
        }

        @Override
        public CaptureRequest meta(String key, String value) {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(value, "value");
            // Refusé ici, à l'appel, et non au bout du travail : le plan n'accepterait pas cette note.
            if (key.isEmpty() || key.length() > Blueprint.MAX_KEY || key.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("a meta key is 1 to " + Blueprint.MAX_KEY
                        + " characters without control characters, got " + key.length());
            }
            if (value.length() > Blueprint.MAX_VALUE) {
                throw new IllegalArgumentException("a meta value of " + value.length() + " characters, at most "
                        + Blueprint.MAX_VALUE);
            }
            if (!meta.containsKey(key) && meta.size() >= Blueprint.MAX_META) {
                throw new IllegalArgumentException("more than " + Blueprint.MAX_META + " meta entries");
            }
            meta.put(key, value);
            return this;
        }

        @Override
        public CaptureRequest overwrite(boolean value) {
            this.overwrite = value;
            return this;
        }

        @Override
        public CaptureRequest processor(StructureProcessor value) {
            this.processor = Objects.requireNonNull(value, "processor");
            return this;
        }

        @Override
        public CaptureRequest loadChunks(boolean value) {
            this.load = value;
            return this;
        }

        @Override
        public CaptureRequest actor(@Nullable ServerPlayer player) {
            this.actor = player;
            return this;
        }

        @Override
        public StructureJob<BlueprintInfo> submit() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("a capture request is used once");
            }
            used = true;
            return submitted(this);
        }
    }

    private StructureJob<BlueprintInfo> submitted(Request request) {
        if (request.box == null && request.region == null) {
            throw new IllegalStateException("a capture needs a zone: a box or a region");
        }
        if (request.box != null && request.region != null) {
            throw new IllegalStateException("a capture takes a box or a region, not both");
        }
        ServerLevel level = level(request.dimension);
        if (level == null) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the world " + request.dimension
                    + " is not loaded");
        }
        Box zone = request.box;
        List<Box> mask = null;
        if (request.region != null) {
            Region region = api.regions().get(request.region)
                    .orElseThrow(() -> new IllegalArgumentException("no region " + request.region));
            if (!region.dimension().equals(request.dimension)) {
                throw new IllegalArgumentException("the region " + request.region + " is in " + region.dimension()
                        + ", not in " + request.dimension);
            }
            List<Box> boxes = region.boxes();
            zone = boxes.get(0);
            for (Box other : boxes) {
                zone = new Box(Math.min(zone.minX(), other.minX()), Math.min(zone.minY(), other.minY()),
                        Math.min(zone.minZ(), other.minZ()), Math.max(zone.maxX(), other.maxX()),
                        Math.max(zone.maxY(), other.maxY()), Math.max(zone.maxZ(), other.maxZ()));
            }
            mask = boxes.size() == 1 ? null : List.copyOf(boxes);
        }
        if (!Box.WORLD.contains(zone.minX(), zone.minY(), zone.minZ()) || !Box.WORLD.contains(zone.maxX(), zone.maxY(),
                zone.maxZ()) || zone.minY() < level.getMinBuildHeight() || zone.maxY() >= level.getMaxBuildHeight()) {
            throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE,
                    "the zone is not inside the world: heights " + level.getMinBuildHeight() + " to "
                            + (level.getMaxBuildHeight() - 1));
        }
        long maxVolume = SpaceConfig.STRUCTURES_MAX_VOLUME.get();
        double volume = ((double) zone.maxX() - zone.minX() + 1) * ((double) zone.maxY() - zone.minY() + 1)
                * ((double) zone.maxZ() - zone.minZ() + 1);
        if (volume > maxVolume) {
            throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE, String.format(java.util.Locale.ROOT,
                    "the zone has %.0f places, structures.maxVolume is %d", volume, maxVolume));
        }
        // Tout ce qui se vérifie sans toucher au monde, avant de le lire.
        Blueprint.Builder builder = Blueprint.builder(zone.maxX() - zone.minX() + 1, zone.maxY() - zone.minY() + 1,
                zone.maxZ() - zone.minZ() + 1);
        for (var anchor : request.anchors.entrySet()) {
            BlockPos at = anchor.getValue();
            if (!zone.contains(at.getX(), at.getY(), at.getZ())) {
                throw new IllegalArgumentException("the anchor " + anchor.getKey() + " at " + at.toShortString()
                        + " is not in the zone");
            }
            builder.anchor(anchor.getKey(), at.getX() - zone.minX(), at.getY() - zone.minY(), at.getZ() - zone.minZ());
        }
        request.meta.forEach(builder::meta);
        builder.dataVersion(net.minecraft.SharedConstants.getCurrentVersion().getDataVersion().getVersion());
        if (active.stream().anyMatch(job -> job instanceof CaptureJob capture && !capture.ended()
                && capture.blueprint().equals(request.blueprint))) {
            throw new SpaceRefusedException(SpaceRefusedException.BUSY, "a capture is already writing "
                    + request.blueprint);
        }
        if (locks.conflicts(request.dimension, zone, false)) {
            throw new SpaceRefusedException(SpaceRefusedException.OVERLAP,
                    "a placement or a move is writing a part of the zone");
        }
        if (files.exists(request.blueprint) && !request.overwrite) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "a plan named " + request.blueprint
                    + " exists: ask to overwrite it");
        }
        if (request.actor != null) {
            checkRights(request.actor, level, request.dimension, zone);
        }
        // Avec loadChunks, la capture les attend : engins et entités sont alors jugés par le travail.
        if (!request.load) {
            checkLoaded(level, zone, request.entities);
        }
        AABB area = aabb(zone);
        int crafts = request.load ? 0 : AxionBridge.assembliesIn(level, area);
        if (crafts > 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, crafts + " AxionEngine craft(s) are in the zone: "
                    + "AxionEngine cannot copy them yet, so the zone is not captured");
        }
        if (crafts < 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "AxionEngine does not say which craft are in the "
                    + "world: the zone is not captured, as a craft in it could not be copied");
        }
        if (request.entities && !request.load) {
            int count = 0;
            int max = SpaceConfig.STRUCTURES_MAX_ENTITIES.get();
            for (Entity entity : level.getEntities((Entity) null, area, candidate -> true)) {
                if (!(entity instanceof net.minecraft.world.entity.player.Player) && !entity.isPassenger()
                        && inside(zone, mask, entity) && ++count > max) {
                    throw new SpaceRefusedException(SpaceRefusedException.TOO_LARGE,
                            "more than " + max + " entities in the zone, structures.maxEntities is " + max);
                }
            }
        }
        // Les chunks tenus, la zone verrouillée : rien de ce qui précède n'a rien laissé derrière lui.
        UUID id = UUID.randomUUID();
        ChunkHold hold = api.chunks().request(request.dimension).box(zone).owner(id).lifetime(HOLD_SECONDS)
                .reason(HOLD_REASON + request.blueprint).hold();
        CaptureJob job;
        try {
            job = new CaptureJob(this, request.blueprint, request.dimension, zone, mask, request.entities,
                    request.processor, builder, hold.id());
        } catch (RuntimeException e) {
            api.chunks().release(hold.id());
            throw e;
        }
        locks.lock(job.id(), request.dimension, zone);
        active.add(job);
        return job;
    }

    void checkLoaded(ServerLevel level, Box zone, boolean withEntities) {
        for (int cx = zone.minX() >> 4; cx <= zone.maxX() >> 4; cx++) {
            for (int cz = zone.minZ() >> 4; cz <= zone.maxZ() >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the chunk " + cx + ", " + cz
                            + " of the zone is not loaded");
                }
                if (withEntities && !level.areEntitiesLoaded(ChunkPos.asLong(cx, cz))) {
                    throw new SpaceRefusedException(SpaceRefusedException.UNREACHABLE, "the entities of the chunk " + cx
                            + ", " + cz + " are not loaded");
                }
            }
        }
    }

    private void checkRights(ServerPlayer actor, ServerLevel level, Id dimension, Box zone) {
        checkRights(actor, level, dimension, zone, false);
    }

    /**
     * Pour poser ou déplacer, il faut {@code mayModify} de chaque région que la zone touche, et dans un espace fermé la
     * zone doit être entièrement couverte par de telles régions. Pour capturer : {@code mayCapture}. Un opérateur passe
     * outre, sauf réglage ou type contraire.
     */
    void checkBuild(ServerPlayer actor, ServerLevel level, Id dimension, Box zone) {
        checkRights(actor, level, dimension, zone, true);
    }

    private void checkRights(ServerPlayer actor, ServerLevel level, Id dimension, Box zone, boolean build) {
        boolean operator = SpaceConfig.OPERATOR_BYPASS.get() && api.ownership().isOperator(actor);
        List<Box> covers = new ArrayList<>();
        for (Region region : api.regions().all()) {
            if (!region.dimension().equals(dimension)) {
                continue;
            }
            Box touched = region.boxes().stream().filter(zone::intersects).findFirst().orElse(null);
            if (touched == null) {
                continue;
            }
            BlockPos at = new BlockPos(Math.max(zone.minX(), touched.minX()), Math.max(zone.minY(), touched.minY()),
                    Math.max(zone.minZ(), touched.minZ()));
            Access access = new CaptureAccess(level, at, actor, build ? JOB : CAPTURE);
            RegionType type = regionTypes.apply(region.type());
            if (operator && (type == null || bypasses(type, actor, region))) {
                covers.addAll(region.boxes());
                continue;
            }
            boolean allowed = false;
            if (type != null) {
                try {
                    allowed = build ? type.mayModify(actor, region, access) : type.mayCapture(actor, region, access);
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.error("The region type {} failed on a {}: refused", region.type(),
                            build ? "placement" : "capture", e);
                }
            }
            RegionProtectionEvent event = new RegionProtectionEvent(region, access, allowed);
            try {
                MinecraftForge.EVENT_BUS.post(event);
                allowed = event.allowed();
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("A listener of RegionProtectionEvent failed on a {}: refused",
                        build ? "placement" : "capture", e);
                allowed = false;
            }
            if (!allowed) {
                throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED, "the region " + region.id() + " ("
                        + region.type() + ") does not let you " + (build ? "build" : "capture") + " there");
            }
            covers.addAll(region.boxes());
        }
        if (build && !operator && SpaceConfig.PROTECTION.get() && RegionProtection.closed(dimension)
                && !Coverage.uncovered(zone, covers).isEmpty()) {
            throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED, "this world is closed outside its regions: "
                    + "the zone must lie in regions you may build in");
        }
    }

    /** Ce que dit le type ; une règle qui lève ne laisse pas passer. */
    private static boolean bypasses(RegionType type, ServerPlayer actor, Region region) {
        try {
            return type.operatorsBypass(actor, region);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("The region type {} failed on an operator: refused", region.type(), e);
            return false;
        }
    }

    /** Ce que reçoit {@code RegionType.mayCapture} ou, pour une pose, {@code RegionType.mayModify}. */
    private record CaptureAccess(ServerLevel level, BlockPos pos, ServerPlayer who, Id what) implements Access {
        @Override
        public Id action() {
            return what;
        }

        @Override
        public Optional<BlockPos> origin() {
            return Optional.empty();
        }

        @Override
        public Optional<net.minecraft.world.level.block.state.BlockState> state() {
            return Optional.empty();
        }

        @Override
        public Optional<Entity> target() {
            return Optional.empty();
        }

        @Override
        public Optional<Entity> actor() {
            return Optional.of(who);
        }
    }
}
