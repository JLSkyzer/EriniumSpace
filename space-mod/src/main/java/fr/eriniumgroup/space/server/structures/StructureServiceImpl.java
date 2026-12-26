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
import fr.eriniumgroup.space.api.structures.StructureJob;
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
import fr.eriniumgroup.space.server.StructureLocks;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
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
    private final List<CaptureJob> active = new ArrayList<>();
    private final Deque<CaptureJob> finished = new ArrayDeque<>();
    private final List<String> problems = new ArrayList<>();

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
        this.index = new BlueprintIndex(store);
        this.files = new BlueprintStore(directory.resolve("blueprints"), index, store);
        this.exports = directory.resolve("exports").toAbsolutePath().normalize();
        problems.addAll(index.problems());
        problems.addAll(files.reconcile());
        problems.forEach(problem -> EriniumSpace.LOGGER.error("Space plans: {}", problem));
        releaseLeftovers();
    }

    /** Ce que le registre et les fichiers ne savent pas dire d'un plan, relevé au démarrage. */
    public List<String> problems() {
        return List.copyOf(problems);
    }

    /** Une capture interrompue par un arrêt a laissé ses chunks tenus : ils sont relâchés. */
    private void releaseLeftovers() {
        for (ChunkHold hold : api.chunks().all()) {
            if (hold.reason().startsWith(HOLD_REASON)) {
                try {
                    api.chunks().release(hold.id());
                    EriniumSpace.LOGGER.info("Space plans: released the chunks a stopped capture still held ({})", hold.id());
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

    void ended(CaptureJob job, UUID id, UUID hold) {
        locks.unlock(id);
        try {
            api.chunks().release(hold);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Space plans: cannot release the chunks of the capture {}", id, e);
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
        sweep();
        for (CaptureJob job : List.copyOf(active)) {
            job.step();
        }
        sweep();
    }

    private void sweep() {
        for (CaptureJob job : List.copyOf(active)) {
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
        List<StructureJob<?>> all = new ArrayList<>(active);
        all.addAll(finished);
        return List.copyOf(all);
    }

    // Plans

    @Override
    public void delete(Id id) {
        onServerThread();
        BlueprintStore.checkId(Objects.requireNonNull(id, "id"));
        if (active.stream().anyMatch(job -> job.writing() && job.blueprint().equals(id))) {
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
            plan = BlueprintCodec.read(files.read(blueprint), Blueprint.MAX_VOLUME);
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
        if (active.stream().anyMatch(job -> !job.ended() && job.blueprint().equals(request.blueprint))) {
            throw new SpaceRefusedException(SpaceRefusedException.BUSY, "a capture is already writing "
                    + request.blueprint);
        }
        if (files.exists(request.blueprint) && !request.overwrite) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "a plan named " + request.blueprint
                    + " exists: ask to overwrite it");
        }
        if (request.actor != null) {
            checkRights(request.actor, level, request.dimension, zone);
        }
        checkLoaded(level, zone, request.entities);
        AABB area = aabb(zone);
        int crafts = AxionBridge.assembliesIn(level, area);
        if (crafts > 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, crafts + " AxionEngine craft(s) are in the zone: "
                    + "AxionEngine cannot copy them yet, so the zone is not captured");
        }
        if (crafts < 0) {
            throw new SpaceRefusedException(SpaceRefusedException.IN_USE, "AxionEngine does not say which craft are in the "
                    + "world: the zone is not captured, as a craft in it could not be copied");
        }
        if (request.entities) {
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
            job = new CaptureJob(this, request.blueprint, request.dimension, zone, mask, request.entities, builder,
                    hold.id());
        } catch (RuntimeException e) {
            api.chunks().release(hold.id());
            throw e;
        }
        locks.lock(job.id(), request.dimension, zone);
        active.add(job);
        return job;
    }

    private void checkLoaded(ServerLevel level, Box zone, boolean withEntities) {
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

    /** Un opérateur passe ; tout autre doit avoir {@code mayCapture} de chaque région que la zone touche. */
    private void checkRights(ServerPlayer actor, ServerLevel level, Id dimension, Box zone) {
        if (api.ownership().isOperator(actor)) {
            return;
        }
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
            Access access = new CaptureAccess(level, at, actor);
            RegionType type = regionTypes.apply(region.type());
            boolean allowed = false;
            if (type != null) {
                try {
                    allowed = type.mayCapture(actor, region, access);
                } catch (RuntimeException e) {
                    EriniumSpace.LOGGER.error("The region type {} failed on a capture: refused", region.type(), e);
                }
            }
            RegionProtectionEvent event = new RegionProtectionEvent(region, access, allowed);
            try {
                MinecraftForge.EVENT_BUS.post(event);
                allowed = event.allowed();
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("A listener of RegionProtectionEvent failed on a capture: refused", e);
                allowed = false;
            }
            if (!allowed) {
                throw new SpaceRefusedException(SpaceRefusedException.NOT_ALLOWED, "the region " + region.id() + " ("
                        + region.type() + ") does not let you capture what it holds");
            }
        }
    }

    /** Ce que reçoit {@code RegionType.mayCapture}. */
    private record CaptureAccess(ServerLevel level, BlockPos pos, ServerPlayer who) implements Access {
        @Override
        public Id action() {
            return CAPTURE;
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
