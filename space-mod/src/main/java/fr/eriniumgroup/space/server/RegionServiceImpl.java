package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.event.RegionCreateEvent;
import fr.eriniumgroup.space.api.event.CellEraseEvent;
import fr.eriniumgroup.space.api.event.RegionRemoveEvent;
import fr.eriniumgroup.space.api.regions.CellRelease;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionRequest;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.regions.OverlapRule;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.regions.RestoreReport;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.api.chunks.ChunkHold;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Notice;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.mirror.BlockMirror;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.regions.CellAllocator;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.core.regions.Cells;
import fr.eriniumgroup.space.core.regions.RegionImpl;
import fr.eriniumgroup.space.core.regions.RegionRegistry;
import fr.eriniumgroup.space.mixin.ChunkMapAccessor;
import fr.eriniumgroup.space.mixin.EntitySectionManagerAccessor;
import fr.eriniumgroup.space.mixin.EntityStorageAccessor;
import fr.eriniumgroup.space.mixin.ServerLevelAccessor;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.BiConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.registries.ForgeRegistries;

/**
 * Les régions : ce que les mods demandent, les durées qui s'écoulent, le rappel de qui sort d'une région qui le
 * retient et l'effacement des parcelles rendues. Fil du serveur seulement.
 *
 * <p>Une région dont le type est absent est gardée, au-delà même de sa durée ; la protection y refuse tout.
 */
final class RegionServiceImpl implements RegionService {
    private static final TicketType<ChunkPos> ERASING =
            TicketType.create("eriniumspace_erase", Comparator.comparingLong(ChunkPos::toLong));

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final RegionRegistry registry;
    private final CellAllocator cells;
    /** La dernière place de chaque joueur dans une région. */
    private final Map<UUID, Inside> inside = new HashMap<>();
    /** Jusqu'où chaque effacement en cours est allé. */
    private final Map<UUID, Erasure> erasures = new HashMap<>();
    /** Les parcelles rendues qu'on n'a pas su vider : toujours à vider, mais elles laissent passer les autres. */
    private final Map<UUID, Aside> aside = new LinkedHashMap<>();
    /** Les tics du vidage depuis le démarrage : le temps du serveur, pas celui de l'univers. */
    private long turn;

    private record Inside(UUID region, Id dimension, Vec3 at) {
    }

    /** Un essai de vider une parcelle rendue : le prochain morceau à regarder, et ceux qu'on a trouvés à vider. */
    private static final class Erasure {
        private long next;
        private final Set<Long> awaited = new LinkedHashSet<>();
        /** Ceux, déjà vidés, où quelque chose est arrivé depuis : à revider. */
        private final Set<Long> touched = new LinkedHashSet<>();
        /** Parmi ceux qui sont demandés, ceux qui l'ont déjà été : les revider n'est pas avancer. */
        private final Set<Long> again = new HashSet<>();
        /** Jusqu'où on a cherché, en dernier, ceux qui ne sont pas tout entiers à la parcelle : on les revide avant de la rendre. */
        private long last;
        /** Vrai si une région a cessé de couvrir une partie de la parcelle : ce qu'elle y gardait est à vider. */
        private boolean uncovered;
        /** La sorte de la dernière chose arrivée dans un morceau vidé. */
        private String arrived = "";
        /** Combien de morceaux ont été vidés depuis le premier. */
        private long cleared;
        /** Le plus loin que cet essai soit allé : ce qu'il refait après le passage de quelqu'un n'est pas avancer. */
        private long furthest;
        private long most;
        /** Ce qui n'a pas pu être lu et l'a déjà été dit. */
        private final Set<String> unread = new HashSet<>();
        /** Depuis combien de ses tics, rien d'autre n'avançant, chaque morceau demandé se fait attendre. Arrivé, il en sort. */
        private final Map<Long, Integer> waits = new HashMap<>();
        /** Depuis combien de ses tics cet essai n'avance pas, des morceaux se remplissant toujours. */
        private int refilled;
        private ResourceKey<Level> world;
        private Box box;
        /** Le monde où les morceaux sont demandés ; aucun pendant une pause. */
        @Nullable
        private ServerLevel level;
        private int minX;
        private int minZ;
        private long width;

        private ChunkPos at(long index) {
            return new ChunkPos((int) (minX + index % width), (int) (minZ + index / width));
        }

        /** Le morceau de cette place s'il a déjà été vidé, -1 sinon. */
        private long emptied(ResourceKey<Level> in, BlockPos pos) {
            if (in != world || !box.containsColumn(pos.getX(), pos.getZ())) {
                return -1;
            }
            long index = ((pos.getZ() >> 4) - minZ) * width + (pos.getX() >> 4) - minX;
            return index < next && !awaited.contains(index) ? index : -1;
        }

        /** Redemande les morceaux qu'une pause a lâchés. */
        private void resume(ServerLevel in) {
            if (level == null) {
                level = in;
                for (long index : awaited) {
                    level.getChunkSource().addRegionTicket(ERASING, at(index), 0, at(index));
                }
            }
        }

        /** Lâche les morceaux demandés, et leur monde, le temps qu'une autre parcelle passe. L'essai reprendra où il en est. */
        private void pause() {
            if (level != null) {
                for (long index : awaited) {
                    level.getChunkSource().removeRegionTicket(ERASING, at(index), 0, at(index));
                }
                level = null;
            }
        }

        /** Quelqu'un est passé : tout est à revoir, du premier morceau. Les attentes, elles, continuent de compter. */
        private void revisit() {
            pause();
            awaited.clear();
            touched.clear();
            again.clear();
            next = 0;
            last = 0;
            cleared = 0;
            uncovered = false;
        }

        /** Fin de l'essai. Le suivant repart du premier morceau : rien n'empêche d'y avoir posé quelque chose d'ici là. */
        private void restart() {
            revisit();
            furthest = 0;
            most = 0;
            waits.clear();
            refilled = 0;
        }

        /** Vrai si cet essai est allé plus loin que jamais. */
        private boolean further() {
            boolean further = next > furthest || cleared > most;
            furthest = Math.max(furthest, next);
            most = Math.max(most, cleared);
            return further;
        }
    }

    /**
     * Une parcelle mise de côté.
     *
     * @param why   ce qu'il y a à en dire à un administrateur
     * @param since le tic du vidage où elle l'a été, ou {@link #AT_ONCE}
     */
    private record Aside(Notice why, long since) {
        /** Son monde s'est refermé : rouvert, il relira tout, elle est donc retentée aussitôt, avant les autres. */
        private static final long AT_ONCE = -1;

        private boolean due(long turn) {
            int seconds = SpaceConfig.ERASE_RETRY_SECONDS.get();
            return since == AT_ONCE || seconds > 0 && turn - since >= seconds * 20L;
        }
    }

    RegionServiceImpl(SpaceServer space) {
        this.space = space;
        this.registry = new RegionRegistry(space.simulation().store(),
                law -> types.motions().type(law).map(MotionType::version).orElse(-1));
        registry.onChange(id -> space.feeder().changed(Ref.region(id), registry.get(id).isEmpty()));
        this.cells = new CellAllocator(space.simulation().store());
        registry.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        cells.problems().forEach(problem -> EriniumSpace.LOGGER.error("Space data: {}", problem));
        registry.all().forEach(this::upgrade);
    }

    private void upgrade(RegionImpl region) {
        RegionType type = types.regionTypes.get(region.type()).orElse(null);
        if (type == null || region.data().version() >= type.dataVersion()) {
            return;
        }
        try {
            CompoundTag data = type.upgrade(Convert.tag(region.data().bytes()), region.data().version());
            registry.update(region.withData(new Blob(type.dataVersion(), Convert.bytes(data))));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Data of region {} could not be upgraded and is kept as it is", region.id(), e);
        }
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private double now() {
        return space.simulation().clock().time();
    }

    static Region view(RegionImpl record) {
        return new RegionView(record);
    }

    private RegionImpl require(UUID id) {
        onServerThread();
        return registry.get(Objects.requireNonNull(id, "id"))
                .orElseThrow(() -> new IllegalArgumentException("no region " + id));
    }

    /** Change à chaque région créée, modifiée ou retirée. */
    long revision() {
        return registry.revision();
    }

    Optional<RegionImpl> record(UUID id) {
        return registry.get(id);
    }

    /** Combien de régions ne se lisent pas : on ne sait pas à quoi elles tiennent. */
    int unreadable() {
        return registry.unreadable();
    }

    Collection<RegionImpl> records() {
        return registry.all();
    }

    List<RegionImpl> recordsAt(Id dimension, BlockPos pos) {
        return registry.at(dimension, pos.getX(), pos.getY(), pos.getZ());
    }

    List<RegionImpl> overlapping(Id dimension, List<Box> boxes) {
        return registry.overlapping(dimension, boxes);
    }

    // Demandes

    @Override
    public RegionRequest request(Id type) {
        Objects.requireNonNull(type, "type");
        return new Request(type);
    }

    private final class Request implements RegionRequest {
        private final Id type;
        private Id spaceId;
        private int width;
        private int depth;
        private Id dimension;
        private List<Box> boxes;
        private Owner owner;
        private Label name;
        private Anchor anchor;
        private double lifetime = Double.POSITIVE_INFINITY;
        private CompoundTag data = new CompoundTag();
        private boolean used;
        private UUID former;

        Request(Id type) {
            this.type = type;
        }

        @Override
        public RegionRequest inSpace(Id space, int cellsX, int cellsZ) {
            int most = SpaceConfig.REGION_CELLS_PER_SIDE.get();
            if (cellsX < 1 || cellsZ < 1 || cellsX > most || cellsZ > most) {
                throw new IllegalArgumentException("a region takes 1 to " + most
                        + " cells each way (limits.regionCellsPerSide)");
            }
            spaceId = Objects.requireNonNull(space, "space");
            width = cellsX;
            depth = cellsZ;
            boxes = null;
            former = null;
            return this;
        }

        @Override
        public RegionRequest inReserved(UUID formerRegion) {
            former = Objects.requireNonNull(formerRegion, "formerRegion");
            spaceId = null;
            boxes = null;
            return this;
        }

        @Override
        public RegionRequest at(Id dimension, List<Box> boxes) {
            this.dimension = Objects.requireNonNull(dimension, "dimension");
            this.boxes = List.copyOf(boxes);
            if (this.boxes.isEmpty()) {
                throw new IllegalArgumentException("a region needs at least one box");
            }
            spaceId = null;
            former = null;
            return this;
        }

        @Override
        public RegionRequest owner(@Nullable Owner owner) {
            this.owner = owner;
            return this;
        }

        @Override
        public RegionRequest name(Label name) {
            this.name = Objects.requireNonNull(name, "name");
            return this;
        }

        @Override
        public RegionRequest anchor(Anchor anchor) {
            this.anchor = Objects.requireNonNull(anchor, "anchor");
            return this;
        }

        @Override
        public RegionRequest lifetime(double seconds) {
            this.lifetime = seconds;
            return this;
        }

        @Override
        public RegionRequest data(CompoundTag data) {
            this.data = data.copy();
            return this;
        }

        @Override
        public Region create() {
            onServerThread();
            if (used) {
                throw new IllegalStateException("a region request is used once");
            }
            if (boxes == null && spaceId == null && former == null) {
                throw new IllegalStateException("a region needs a place: inSpace, inReserved or at");
            }
            RegionType kind = types.regionTypes.get(type)
                    .orElseThrow(() -> new IllegalArgumentException("unknown region type " + type));
            Label label = name != null ? name
                    : Label.translatable("region." + type.namespace() + "." + type.path().replace('/', '.'));
            double expires = expiry(lifetime);
            Blob blob = new Blob(kind.dataVersion(), Convert.bytes(data));
            Anchor place = anchor == null ? null : checked(anchor);
            int limit = limit(owner);
            used = true;

            CellSpace geometry = null;
            Cells taken = null;
            Id where = dimension;
            List<Box> shape = boxes;
            if (former != null) {
                taken = cells.reservations().get(former);
                if (taken == null) {
                    throw Convert.refused(Refused.Reason.NOT_ALLOWED, "no cells are reserved for region " + former);
                }
                spaceId = taken.space();
                width = taken.width();
                depth = taken.depth();
                geometry = geometry(spaceId);
                ServerLevel level = Convert.level(space.server(), geometry.dimension());
                if (level == null) {
                    throw new IllegalArgumentException("space " + spaceId + " is in a missing dimension "
                            + geometry.dimension());
                }
                where = geometry.dimension();
                shape = List.of(box(geometry, taken, level));
            } else if (spaceId != null) {
                geometry = geometry(spaceId);
                ServerLevel level = Convert.level(space.server(), geometry.dimension());
                if (level == null) {
                    throw new IllegalArgumentException("space " + spaceId + " is in a missing dimension "
                            + geometry.dimension());
                }
                CellSpace found = geometry;
                taken = Convert.refusing(() -> cells.find(spaceId, width, depth,
                        c -> held(c)
                                || !registry.overlapping(found.dimension(), List.of(box(found, c, level))).isEmpty()));
                where = geometry.dimension();
                shape = List.of(box(geometry, taken, level));
            }
            RegionImpl record = new RegionImpl(UUID.randomUUID(), type, where, shape, owner, label, place, blob,
                    expires, taken);
            checkPlace(record, shape);
            Convert.refusing(() -> {
                registry.checkRoom(owner, limit);
                return null;
            });
            ModCalls.publish(new RegionCreateEvent(view(record)));
            // Un auditeur a pu prendre la place entre-temps.
            checkPlace(record, shape);
            if (geometry != null) {
                cells.freeze(spaceId, geometry);
            }
            Region made = view(Convert.refusing(() -> registry.add(record, limit)));
            if (former != null) {
                cells.unreserve(former);
            }
            return made;
        }
    }

    private CellSpace geometry(Id spaceId) {
        return cells.frozen(spaceId).or(() -> Optional.ofNullable(Definitions.spaces().get(spaceId)))
                .orElseThrow(() -> new IllegalArgumentException("unknown space " + spaceId));
    }

    private static Box box(CellSpace geometry, Cells taken, ServerLevel level) {
        return geometry.box(taken.x(), taken.z(), taken.width(), taken.depth(), level.getMinBuildHeight(),
                level.getMaxBuildHeight() - 1);
    }

    /** Vrai si une région garde une de ces parcelles, quelle que soit la forme qu'elle y a. */
    private boolean held(Cells asked) {
        return registry.all().stream().anyMatch(region -> region.cells() != null && region.cells().overlaps(asked));
    }

    /** Des boîtes choisies ne se posent ni sur une autre région ni sur ce qui va être effacé. */
    private void checkPlace(RegionImpl record, List<Box> shape) {
        checkOverlap(record, shape);
        if (record.cells() == null) {
            shape.forEach(box -> checkKept(record.dimension(), box));
        }
    }

    private void checkKept(Id dimension, Box box) {
        if (awaitingErasure(dimension, box)) {
            throw Convert.refused(Refused.Reason.OVERLAP, "it would cover cells that are still to be emptied");
        }
        if (overCells(cells.reservations().values(), dimension, box)) {
            throw Convert.refused(Refused.Reason.OVERLAP, "it would cover cells reserved for a removed region");
        }
    }

    private boolean overCells(Collection<Cells> parcels, Id dimension, Box box) {
        return parcels.stream().anyMatch(freed -> {
            CellSpace geometry = cells.frozen(freed.space()).orElse(null);
            return geometry != null && geometry.dimension().equals(dimension) && box.intersects(geometry.box(freed.x(),
                    freed.z(), freed.width(), freed.depth(), box.minY(), box.maxY()));
        });
    }

    /** Une région en parcelles n'en sort pas : ailleurs elles resserviraient, ou seraient vidées sous elle. */
    private void checkInCells(RegionImpl region, List<Box> boxes) {
        Cells own = region.cells();
        CellSpace geometry = cells.frozen(own.space())
                .orElseThrow(() -> Convert.refused(Refused.Reason.NOT_ALLOWED, "the cells of this region are unknown"));
        Box allowed = geometry.box(own.x(), own.z(), own.width(), own.depth(), Box.WORLD.minY(), Box.WORLD.maxY());
        for (Box box : boxes) {
            if (box.minX() < allowed.minX() || box.maxX() > allowed.maxX() || box.minZ() < allowed.minZ()
                    || box.maxZ() > allowed.maxZ()) {
                throw Convert.refused(Refused.Reason.NOT_ALLOWED, "a region made of cells stays inside them");
            }
        }
    }

    private static boolean within(Box inner, Box outer) {
        return outer.contains(inner.minX(), inner.minY(), inner.minZ())
                && outer.contains(inner.maxX(), inner.maxY(), inner.maxZ());
    }

    /** Une règle d'un mod tranche ; sinon il faut l'accord des deux types, et un type absent ne l'accorde pas. */
    private void checkOverlap(RegionImpl record, List<Box> shape) {
        Region asked = view(record);
        RegionType mine = types.regionTypes.get(record.type()).orElse(null);
        for (RegionImpl other : registry.overlapping(record.dimension(), shape)) {
            if (other.id().equals(record.id())) {
                continue;
            }
            Region there = view(other);
            Optional<Boolean> ruled = overlapRuled(asked, there);
            if (ruled.isPresent()) {
                if (ruled.get()) {
                    continue;
                }
                throw Convert.refused(Refused.Reason.OVERLAP, "it would cover region " + other.id());
            }
            RegionType theirs = types.regionTypes.get(other.type()).orElse(null);
            if (mine == null || theirs == null
                    || !ModCalls.allows("overlap rule of " + record.type(), () -> mine.mayOverlap(asked, there))
                    || !ModCalls.allows("overlap rule of " + other.type(), () -> theirs.mayOverlap(there, asked))) {
                throw Convert.refused(Refused.Reason.OVERLAP, "it would cover region " + other.id());
            }
        }
    }

    /** La réponse de la première règle de chevauchement qui en a une ; une règle qui lève n'en a pas. */
    private Optional<Boolean> overlapRuled(Region asked, Region there) {
        for (OverlapRule rule : types.overlapRules.all()) {
            Optional<Boolean> answer = ModCalls.ask("overlap rule " + rule.id(), Optional.<Boolean>empty(),
                    () -> rule.mayOverlap(asked, there));
            if (answer.isPresent()) {
                return answer;
            }
        }
        return Optional.empty();
    }

    /** Le nombre de régions que ce propriétaire peut avoir, négatif pour aucune limite. */
    private int limit(@Nullable Owner owner) {
        return OwnerLimits.of(space.server(), OwnerLimit.REGIONS, owner, SpaceConfig.REGIONS_PER_OWNER.get());
    }

    private Anchor checked(Anchor anchor) {
        return new Anchor(anchor.around(), types.motions().current(anchor.motion()));
    }

    private double expiry(double seconds) {
        if (!(seconds > 0)) {
            throw new IllegalArgumentException("a lifetime must be positive, got " + seconds);
        }
        return seconds == Double.POSITIVE_INFINITY ? seconds : now() + seconds;
    }

    // Lectures et changements

    @Override
    public Optional<Region> get(UUID id) {
        onServerThread();
        return registry.get(id).map(RegionServiceImpl::view);
    }

    @Override
    public List<Region> allAt(ServerLevel level, BlockPos pos) {
        onServerThread();
        return recordsAt(Convert.dimension(level), pos).stream().map(RegionServiceImpl::view).toList();
    }

    @Override
    public Collection<Region> all() {
        onServerThread();
        return registry.all().stream().map(RegionServiceImpl::view).toList();
    }

    @Override
    public Region setBoxes(UUID id, List<Box> boxes) {
        RegionImpl region = require(id);
        RegionImpl changed = region.withBoxes(boxes);
        checkOverlap(changed, changed.boxes());
        RegionType kind = types.regionTypes.get(region.type()).orElse(null);
        if (region.cells() != null && (kind == null
                || !ModCalls.ask("cells of " + region.type(), false, () -> kind.mayLeaveCells(view(region))))) {
            checkInCells(region, changed.boxes());
        } else {
            // Ce qu'elle couvrait déjà reste à elle : seul ce qu'elle gagne est refusé.
            changed.boxes().stream().filter(box -> region.boxes().stream().noneMatch(old -> within(box, old)))
                    .forEach(box -> checkKept(region.dimension(), box));
        }
        Region redrawn = view(registry.update(changed));
        uncovered(region.dimension(), region.boxes().stream()
                .filter(old -> changed.boxes().stream().noneMatch(box -> within(old, box))).toList());
        return redrawn;
    }

    /** Une région ne couvre plus ces places : si on y vide une parcelle, ce que le vidage lui laissait est à revoir. */
    private void uncovered(Id dimension, List<Box> places) {
        for (Erasure erasure : erasures.values()) {
            // Retenu seulement : un écouteur du vidage lui-même peut retirer une région.
            erasure.uncovered |= Convert.id(erasure.world.location()).equals(dimension)
                    && places.stream().anyMatch(columns(erasure.box)::intersects);
        }
    }

    @Override
    public Region rename(UUID id, Label name) {
        return view(registry.update(require(id).withName(Objects.requireNonNull(name, "name"))));
    }

    @Override
    public Region transfer(UUID id, @Nullable Owner owner) {
        RegionImpl region = require(id);
        if (Objects.equals(region.owner(), owner)) {
            return view(region);
        }
        int limit = limit(owner);
        Convert.refusing(() -> {
            registry.checkRoom(owner, limit);
            return null;
        });
        return view(registry.update(region.withOwner(owner)));
    }

    @Override
    public Region setData(UUID id, CompoundTag data) {
        RegionImpl region = require(id);
        RegionType type = types.regionTypes.get(region.type()).orElse(null);
        if (type == null) {
            throw Convert.refused(Refused.Reason.NEWER_DATA, "the mod of region type " + region.type() + " is missing");
        }
        Blob blob = Convert.refusing(() -> region.data().replacedBy(Convert.bytes(data), type.dataVersion()));
        return view(registry.update(region.withData(blob)));
    }

    @Override
    public Region setAnchor(UUID id, @Nullable Anchor anchor) {
        return view(registry.update(require(id).withAnchor(anchor == null ? null : checked(anchor))));
    }

    @Override
    public Region setLifetime(UUID id, double seconds) {
        return view(registry.update(require(id).expiring(expiry(seconds))));
    }

    @Override
    public void release(ServerPlayer player) {
        onServerThread();
        forget(player.getUUID());
    }

    @Override
    public void remove(UUID id) {
        onServerThread();
        RegionImpl region = registry.get(id).orElse(null);
        if (region != null) {
            RegionRemoveEvent event = removal(view(region), false);
            ModCalls.publish(event);
            drop(region, event.cells());
        }
    }

    /** L'annonce d'un retrait, avec ce que le type veut faire des parcelles. */
    private RegionRemoveEvent removal(Region region, boolean expired) {
        RegionRemoveEvent event = new RegionRemoveEvent(region, expired);
        RegionType type = types.regionTypes.get(region.type()).orElse(null);
        if (type != null) {
            event.setCells(ModCalls.ask("cells of " + region.type(), CellRelease.ERASE,
                    () -> type.releaseCells(region)));
        }
        return event;
    }

    @Override
    public Map<UUID, Cells> reservedCells() {
        onServerThread();
        return cells.reservations();
    }

    @Override
    public boolean freeReserved(UUID formerRegion, boolean erase) {
        onServerThread();
        Optional<Cells> kept = cells.unreserve(Objects.requireNonNull(formerRegion, "formerRegion"));
        if (erase) {
            kept.ifPresent(parcels -> cells.release(formerRegion, parcels));
        }
        return kept.isPresent();
    }

    @Override
    public boolean mayChange(ServerLevel level, BlockPos pos, Id cause, @Nullable Entity actor,
            @Nullable BlockPos origin) {
        onServerThread();
        Objects.requireNonNull(level, "level");
        Objects.requireNonNull(pos, "pos");
        Objects.requireNonNull(cause, "cause");
        return RegionProtection.mayChange(level, pos, cause, actor, origin);
    }

    @Override
    public void actingAs(Entity actor, Runnable changes) {
        onServerThread();
        BlockGuard.actingAs(Objects.requireNonNull(actor, "actor"), Objects.requireNonNull(changes, "changes"));
    }

    @Override
    public ChunkHold keepLoaded(UUID region, boolean ticking) {
        onServerThread();
        RegionImpl record = require(region);
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Box box : record.boxes()) {
            minX = Math.min(minX, box.minX() >> 4);
            minZ = Math.min(minZ, box.minZ() >> 4);
            maxX = Math.max(maxX, box.maxX() >> 4);
            maxZ = Math.max(maxZ, box.maxZ() >> 4);
        }
        return space.holds().request(record.dimension()).chunks(minX, minZ, maxX, maxZ).owner(region).ticking(ticking)
                .reason("region " + region).hold();
    }

    @Override
    public boolean mayKeepLoaded(ServerPlayer player, UUID region) {
        onServerThread();
        RegionImpl record = require(region);
        return space.operatorBypass(player, view(record)) || record.ownerIfAny()
                .map(owner -> space.ownership().may(owner, player.getUUID(), KEEP_LOADED)).orElse(false);
    }

    private void drop(RegionImpl region, CellRelease parcels) {
        // Les parcelles d'abord : un arrêt entre les deux les laisse à effacer plutôt que libres avec leurs blocs.
        if (region.cells() != null) {
            switch (parcels) {
                case ERASE -> cells.release(region.id(), region.cells());
                case RESERVE -> cells.reserve(region.id(), region.cells());
                case KEEP -> {
                    // Libres telles quelles.
                }
            }
        }
        // Les chunks tenus pour elle, avec elle (registre et billets).
        space.holds().releaseAll(region.id());
        space.integrity().leaving(Ref.region(region.id()), () -> registry.remove(region.id()));
        uncovered(region.dimension(), region.boxes());
        // La copie n'est pas dans le lot : elle ne part que s'il aboutit.
        space.simulation().store().afterCommit(() -> space.mirrors().delete(region.id()));
    }

    @Override
    public RestoreReport restore(UUID id, @Nullable String backup) {
        RegionImpl region = require(id);
        RegionType type = types.regionTypes.get(region.type())
                .orElseThrow(() -> new IllegalArgumentException("unknown region type " + region.type()));
        ServerLevel level = Convert.level(space.server(), region.dimension());
        if (level == null) {
            throw new IllegalArgumentException("missing dimension " + region.dimension());
        }
        BlockMirror source;
        try {
            source = backup == null ? space.mirrors().current() : space.simulation().mirrorOf(backup);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return space.mirrors().restore(level, view(region), type, source);
    }

    @Override
    public List<String> backups() {
        onServerThread();
        return space.simulation().backups();
    }

    /** Les fichiers écartés au chargement, et les parcelles qu'on n'a pas su vider. */
    List<Notice> problems() {
        List<Notice> all = new ArrayList<>(registry.problems());
        all.addAll(cells.problems());
        aside.values().forEach(parcel -> all.add(parcel.why()));
        return all;
    }

    /** La pose d'une région ancrée, pour tout ce qui s'y réfère. */
    Optional<Pose> pose(UUID id, MotionContext context) {
        return registry.get(id).flatMap(region -> region.anchorIfAny())
                .flatMap(anchor -> Optional.ofNullable(space.laws().at(Ref.region(id), anchor, context)));
    }

    /** Vrai si une région est placée autour de cet astre. */
    boolean refersTo(Id body) {
        Ref ref = Ref.body(body);
        return registry.all().stream().anyMatch(region -> region.anchor() != null
                && region.anchor().around().equals(ref));
    }

    /** Les astres autour desquels des régions sont placées. */
    void referencedBodies(java.util.function.Consumer<Id> sink) {
        registry.all().forEach(region -> {
            if (region.anchor() != null) {
                Procedural.bodyOf(region.anchor().around()).ifPresent(sink);
            }
        });
    }

    /** Vrai si une région est dans ce monde. */
    boolean refersToDimension(Id dimension) {
        return registry.all().stream().anyMatch(region -> region.dimension().equals(dimension));
    }

    /** Un bloc d'une région vient de changer de la main d'un joueur. */
    void touched(ServerLevel level, BlockPos pos) {
        recordsAt(Convert.dimension(level), pos).stream().findFirst().ifPresent(region -> types.regionTypes
                .get(region.type()).ifPresent(type -> ModCalls.tell("change in region " + region.id(),
                        () -> type.touched(level, view(region), pos))));
    }

    // Temps qui passe

    /** Retire celles dont la durée est écoulée, leur type prévenu d'abord. */
    void tick() {
        List<RegionImpl> due = registry.due(now()).stream()
                .filter(region -> types.regionTypes.get(region.type()).isPresent()).toList();
        if (due.isEmpty()) {
            return;
        }
        // Ce qui les a touchées jusque-là se dit tant qu'elles existent.
        space.collisions().ending(due.stream().map(region -> Ref.region(region.id())).toList());
        for (RegionImpl ended : due) {
            RegionImpl region = registry.get(ended.id()).orElse(null);
            // Retirée ou prolongée entre-temps, par une réponse à l'un de ces chocs ou par le rappel d'une autre.
            if (region == null || region.expiresAt() > now()) {
                continue;
            }
            RegionType type = types.regionTypes.get(region.type()).orElseThrow();
            Region view = view(region);
            RegionRemoveEvent event = removal(view, true);
            ModCalls.accepted(event);
            ModCalls.tell("expiry of " + region.type(), () -> type.expired(space.server(), view));
            registry.get(region.id()).ifPresent(gone -> drop(gone, event.cells()));
        }
    }

    void forget(UUID player) {
        inside.remove(player);
    }

    /** Ramène qui est sorti d'une région qui le retient ; les opérateurs vont où ils veulent, s'ils passent outre. */
    void recall() {
        for (ServerPlayer player : List.copyOf(space.server().getPlayerList().getPlayers())) {
            if (player.isSpectator() || !player.isAlive()) {
                inside.remove(player.getUUID());
                continue;
            }
            Id dimension = Convert.dimension(player.level());
            BlockPos pos = player.blockPosition();
            Inside last = inside.get(player.getUUID());
            RegionImpl left = last == null ? null : registry.get(last.region()).orElse(null);
            if (left != null && !(left.dimension().equals(dimension)
                    && left.contains(pos.getX(), pos.getY(), pos.getZ())) && confines(player, left)
                    && !space.operatorBypass(player, view(left))) {
                ServerLevel level = Convert.level(space.server(), last.dimension());
                if (level != null) {
                    player.teleportTo(level, last.at().x, last.at().y, last.at().z, player.getYRot(),
                            player.getXRot());
                    player.resetFallDistance();
                    continue;
                }
            }
            List<RegionImpl> here = recordsAt(dimension, pos);
            if (here.isEmpty()) {
                inside.remove(player.getUUID());
            } else {
                inside.put(player.getUUID(), new Inside(here.get(0).id(), dimension, player.position()));
            }
        }
    }

    private boolean confines(ServerPlayer player, RegionImpl region) {
        RegionType type = types.regionTypes.get(region.type()).orElse(null);
        if (type == null) {
            return false;
        }
        try {
            return type.confines(player, view(region));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Confinement rule of {} failed", region.type(), e);
            return false;
        }
    }

    /** Vrai si une parcelle rendue et pas encore vidée touche cette boîte : rien de neuf ne doit s'y poser. */
    boolean awaitingErasure(Id dimension, Box box) {
        return overCells(cells.toErase().values(), dimension, box);
    }

    /**
     * Vrai si une parcelle de ce monde est rendue et pas encore vidée : le monde ne se décharge ni ne se retire avant. Une
     * parcelle mise de côté ne le retient pas, sinon il ne partirait jamais ; elle attend qu'il soit rechargé.
     */
    boolean erasesIn(Id dimension) {
        return cells.toErase().entrySet().stream()
                .anyMatch(freed -> !aside.containsKey(freed.getKey()) && isIn(freed.getValue(), dimension));
    }

    private boolean isIn(Cells parcel, Id dimension) {
        return cells.frozen(parcel.space()).filter(geometry -> geometry.dimension().equals(dimension)).isPresent();
    }

    /** Ce monde va se fermer : le vidage y lâche ses morceaux, et retentera aussitôt rouvertes les parcelles mises de côté. */
    void closing(ServerLevel level) {
        Id dimension = Convert.dimension(level);
        cells.toErase().forEach((freed, parcel) -> {
            if (isIn(parcel, dimension)) {
                Erasure erasure = erasures.get(freed);
                if (erasure != null) {
                    erasure.restart();
                }
                aside.computeIfPresent(freed, (id, put) -> new Aside(put.why(), Aside.AT_ONCE));
            }
        });
    }

    /**
     * Retire, comme le vidage, celles de ces entités qui sont dans une parcelle rendue. Une qui s'y refuse reste, et c'est dit.
     *
     * @return vrai si au moins une est partie : ce qu'elle a laissé en partant, s'il y en a, reste à retirer
     */
    boolean eraseEntities(ServerLevel level, List<Entity> entities) {
        Id dimension = Convert.dimension(level);
        cells.toErase().forEach((freed, parcel) -> {
            CellSpace geometry = cells.frozen(parcel.space()).orElse(null);
            if (geometry == null || !geometry.dimension().equals(dimension)) {
                return;
            }
            Box box = box(geometry, parcel, level);
            for (Entity entity : entities) {
                BlockPos at = entity.blockPosition();
                if (box.containsColumn(at.getX(), at.getZ()) && !covered(level, at)) {
                    SpaceServer.guard("erasure of entity " + entity.getUUID(), () -> erase(freed, level, entity));
                }
            }
        });
        return entities.stream().anyMatch(Entity::isRemoved);
    }

    /** Une entité apparaît ici, ou y vient : dans un morceau qu'on vient de vider, elle n'y restera pas. */
    void arrived(Entity entity) {
        if (!erasures.isEmpty() && !(entity instanceof ServerPlayer)) {
            touched(entity.level(), entity.blockPosition(), () -> String.valueOf(EntityType.getKey(entity.getType())));
        }
    }

    /** Un bloc est posé ici, par qui que ce soit : de même. Chemin chaud, appelé à chaque bloc changé. */
    void placed(ServerLevel level, int x, int y, int z, BlockState state) {
        if (!erasures.isEmpty() && !state.isAir()) {
            touched(level, new BlockPos(x, y, z), () -> String.valueOf(ForgeRegistries.BLOCKS.getKey(state.getBlock())));
        }
    }

    private void touched(Level level, BlockPos pos, Supplier<String> what) {
        for (Erasure erasure : erasures.values()) {
            long index = erasure.emptied(level.dimension(), pos);
            // Ce qui vit dans une région qui couvre la parcelle y est chez soi.
            if (index >= 0 && !covered(level, pos)) {
                erasure.touched.add(index);
                erasure.arrived = what.get();
            }
        }
    }

    /**
     * Vrai si une région est là : le vidage n'y touche pas. Ce qui flotte au-dessus du monde, ou dessous, est à celle qui couvre
     * la dernière hauteur constructible de sa colonne.
     */
    private boolean covered(Level level, BlockPos at) {
        Id dimension = Convert.dimension(level);
        int inWorld = Mth.clamp(at.getY(), level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        return !registry.at(dimension, at.getX(), at.getY(), at.getZ()).isEmpty()
                || inWorld != at.getY() && !registry.at(dimension, at.getX(), inWorld, at.getZ()).isEmpty();
    }

    /** Les colonnes de ce pavé, sur toute la hauteur qu'une région peut avoir. */
    private static Box columns(Box box) {
        return new Box(box.minX(), Box.WORLD.minY(), box.minZ(), box.maxX(), Box.WORLD.maxY(), box.maxZ());
    }

    /** Vrai si ce morceau n'est pas tout entier à la parcelle : il en dépasse, ou une de ces régions en couvre une partie. */
    private static boolean shared(ChunkPos at, Box box, List<RegionImpl> regions) {
        return !box.containsColumn(at.getMinBlockX(), at.getMinBlockZ())
                || !box.containsColumn(at.getMaxBlockX(), at.getMaxBlockZ())
                || regions.stream().flatMap(region -> region.boxes().stream()).anyMatch(other ->
                        other.minX() <= at.getMaxBlockX() && other.maxX() >= at.getMinBlockX()
                                && other.minZ() <= at.getMaxBlockZ() && other.maxZ() >= at.getMinBlockZ());
    }

    /**
     * Ce monde est retiré, avec ce que ses parcelles portaient : il n'y a plus rien à en dire. Elles restent à vider, au cas où
     * un monde du même nom reviendrait.
     */
    void removed(Id dimension) {
        cells.toErase().forEach((id, parcel) -> {
            if (isIn(parcel, dimension)) {
                aside.remove(id);
                erasures.remove(id);
            }
        });
    }

    /** Où en sont les parcelles rendues, pour un message d'essai ou de journal : celles qui attendent et leur balayage. */
    String erasureReport() {
        StringBuilder report = new StringBuilder();
        cells.toErase().forEach((id, freed) -> {
            CellSpace geometry = cells.frozen(freed.space()).orElse(null);
            ServerLevel level = geometry == null ? null : Convert.level(space.server(), geometry.dimension());
            Erasure erasure = erasures.get(id);
            report.append("[").append(freed.space()).append(" x=").append(freed.x()).append(" z=").append(freed.z())
                    .append(" ").append(freed.width()).append("x").append(freed.depth())
                    .append(geometry == null ? " no geometry" : " in " + geometry.dimension())
                    .append(level == null ? ", world not loaded" : ", world loaded")
                    .append(aside.containsKey(id) ? ", set aside" : erasure == null ? ", not started"
                            : ", at chunk " + erasure.next + ", awaiting " + erasure.awaited.size())
                    .append("] ");
        });
        return report.toString();
    }

    /**
     * Vide, quelques morceaux par tic (réglages {@code regions.erase*}), les parcelles rendues ; elles ne resservent
     * qu'ensuite. Ce qu'une région couvre entre-temps est laissé, et une parcelle où quelqu'un se tient attend son départ, puis
     * tout y est revu. Celle qu'on n'arrive pas à vider est mise de côté : les autres passent, et on y revient quand il n'y en
     * a plus.
     */
    void erase() {
        turn++;
        // Même celles qui attendent derrière une autre : on n'y repassera pas avant leur tour.
        erasures.values().forEach(erasure -> {
            ServerLevel level = space.server().getLevel(erasure.world);
            boolean visited = level != null && visited(level, erasure.box);
            if (visited) {
                // Celui qu'on attendait et qui est venu n'est plus en faute, même si on doit le redemander.
                erasure.waits.keySet().removeIf(index -> ready(level, erasure.at(index)));
            }
            if (visited || erasure.uncovered) {
                erasure.revisit();
            }
        });
        // Les petites d'abord : une grande région rendue ne fait pas attendre toutes les autres. Puis celles de côté, l'essai
        // le plus ancien d'abord : sinon une petite, retentée sans cesse, les ferait toutes attendre.
        List<Map.Entry<UUID, Cells>> queue = new ArrayList<>(cells.toErase().entrySet());
        queue.sort(Comparator.comparingLong((Map.Entry<UUID, Cells> entry) -> {
            Aside put = aside.get(entry.getKey());
            return put == null ? Long.MIN_VALUE : put.since();
        }).thenComparingLong(entry -> (long) entry.getValue().width() * entry.getValue().depth()));
        for (Map.Entry<UUID, Cells> waiting : queue) {
            Cells freed = waiting.getValue();
            CellSpace geometry = cells.frozen(freed.space()).orElse(null);
            ServerLevel level = geometry == null ? null : Convert.level(space.server(), geometry.dimension());
            if (level == null) {
                continue;
            }
            Aside put = aside.get(waiting.getKey());
            if (put != null && !put.due(turn)) {
                continue;
            }
            Box box = box(geometry, freed, level);
            if (!visited(level, box)) {
                // Une seule parcelle tient des morceaux à la fois.
                erasures.forEach((other, erasure) -> {
                    if (!other.equals(waiting.getKey())) {
                        erasure.pause();
                    }
                });
                erase(waiting.getKey(), geometry.dimension(), level, box);
                return;
            }
        }
        erasures.values().forEach(Erasure::pause);
    }

    /** Vrai si quelqu'un est dans cette parcelle, ou au-dessus d'elle : ce qu'il lâche y tombe. */
    private static boolean visited(ServerLevel level, Box box) {
        return level.players().stream().anyMatch(player -> box.containsColumn(player.getBlockX(), player.getBlockZ()));
    }

    /**
     * Les entités d'un morceau sont lues après lui, par un autre fil : vidé aussitôt, il les garderait. Il est donc
     * demandé, puis vidé quand elles sont là. Ce qui y arrive ensuite, tant que la parcelle n'est pas finie, le fait redemander.
     */
    private void erase(UUID freed, Id dimension, ServerLevel level, Box box) {
        Erasure erasure = erasures.computeIfAbsent(freed, id -> new Erasure());
        erasure.world = level.dimension();
        erasure.box = box;
        erasure.minX = box.minX() >> 4;
        erasure.minZ = box.minZ() >> 4;
        erasure.width = (box.maxX() >> 4) - erasure.minX + 1;
        erasure.resume(level);
        long total = erasure.width * ((box.maxZ() >> 4) - erasure.minZ + 1);
        int perTick = SpaceConfig.ERASE_CHUNKS_PER_TICK.get();
        int held = SpaceConfig.ERASE_CHUNKS_HELD.get();
        long nanos = SpaceConfig.ERASE_NANOS_PER_TICK.get();
        long start = System.nanoTime();
        for (Iterator<Long> touched = erasure.touched.iterator(); touched.hasNext()
                && (held == 0 || erasure.awaited.size() < held); ) {
            long index = touched.next();
            touched.remove();
            level.getChunkSource().addRegionTicket(ERASING, erasure.at(index), 0, erasure.at(index));
            erasure.awaited.add(index);
            erasure.again.add(index);
        }
        int cleared = 0;
        long done = erasure.cleared;
        // Au moins un morceau vidé, s'il en est arrivé un, et un morceau à regarder par tic, si court que soit le temps : la
        // parcelle finit, et celui qui n'arrive pas ne cache pas les suivants.
        for (Iterator<Long> awaited = erasure.awaited.iterator(); awaited.hasNext()
                && (perTick == 0 || cleared < perTick) && (cleared == 0 || inTime(start, nanos)); ) {
            long index = awaited.next();
            ChunkPos at = erasure.at(index);
            if (ready(level, at)) {
                erasure.waits.remove(index);
                // D'abord : ce qui y naît pendant qu'on le vide le fera revider.
                awaited.remove();
                try {
                    clear(freed, level, level.getChunkSource().getChunkNow(at.x, at.z), box, pos -> covered(level, pos));
                } catch (RuntimeException e) {
                    setAside(freed, erasure, dimension, box, at, Notice.of("parcel.failed",
                            "a block or an entity of it cannot be removed, the log has the details: %1$s", e), e);
                    return;
                } finally {
                    level.getChunkSource().removeRegionTicket(ERASING, at, 0, at);
                }
                cleared++;
                if (!erasure.again.remove(index)) {
                    erasure.cleared++;
                }
            }
        }
        long before = erasure.next;
        for (; erasure.next < total && (held == 0 || erasure.awaited.size() < held)
                && (erasure.next == before || inTime(start, nanos)); erasure.next++) {
            ChunkPos at = erasure.at(erasure.next);
            if (exists(level, at, (what, failure) -> unread(freed, erasure, dimension, what + " of chunk " + at, failure))) {
                level.getChunkSource().addRegionTicket(ERASING, at, 0, at);
                erasure.awaited.add(erasure.next);
            }
        }
        long last = erasure.last;
        if (erasure.next >= total && (last > 0 || erasure.awaited.isEmpty() && erasure.touched.isEmpty())) {
            // Ce qui y est entré sans changer de morceau, par le bord ou en sortant d'une région, ne s'est pas vu entrer.
            List<RegionImpl> regions = registry.overlapping(dimension, List.of(columns(box)));
            for (; erasure.last < total && (held == 0 || erasure.awaited.size() < held)
                    && (erasure.last == last || inTime(start, nanos)); erasure.last++) {
                ChunkPos at = erasure.at(erasure.last);
                if (shared(at, box, regions) && exists(level, at,
                        (what, failure) -> unread(freed, erasure, dimension, what + " of chunk " + at, failure))) {
                    level.getChunkSource().addRegionTicket(ERASING, at, 0, at);
                    erasure.awaited.add(erasure.last);
                }
            }
        }
        if (erasure.last >= total && erasure.awaited.isEmpty() && erasure.touched.isEmpty() && !erasure.uncovered) {
            erasures.remove(freed);
            cells.erased(freed);
            if (aside.remove(freed) != null) {
                EriniumSpace.LOGGER.info("Space: the parcel of removed region {} is emptied at last", freed);
            }
            return;
        }
        if (erasure.further()) {
            erasure.waits.clear();
            erasure.refilled = 0;
            return;
        }
        if (erasure.next > before || erasure.last > last || erasure.cleared > done) {
            // Il refait ce qu'il avait fait avant que quelqu'un passe : ni avancer, ni attendre.
            return;
        }
        // Celui qu'on revide est déjà venu : s'il n'est pas là, c'est qu'il s'est déchargé depuis, et il revient.
        Optional<Long> missing = erasure.awaited.stream()
                .filter(index -> !erasure.again.contains(index) && !ready(level, erasure.at(index))).findFirst();
        int stalled = missing.isPresent() ? erasure.waits.merge(missing.get(), 1, Integer::sum) : ++erasure.refilled;
        int wait = SpaceConfig.ERASE_WAIT_SECONDS.get();
        if (wait > 0 && stalled >= wait * 20L) {
            if (missing.isEmpty()) {
                // Tout est venu et rien n'avance : des morceaux se remplissent aussi vite qu'on les vide.
                ChunkPos at = erasure.at(Stream.concat(erasure.touched.stream(), erasure.awaited.stream()).findFirst().orElseThrow());
                setAside(freed, erasure, dimension, box, at, Notice.of("parcel.returns", "something appears in it each time it "
                        + "is emptied, %1$s the last time", erasure.arrived), null);
                return;
            }
            ChunkPos at = erasure.at(missing.get());
            boolean blocks = level.getChunkSource().getChunkNow(at.x, at.z) == null;
            setAside(freed, erasure, dimension, box, at, Notice.of(blocks ? "parcel.blocks" : "parcel.entities",
                    (blocks ? "it never loads" : "its entities never load") + ", the log of Minecraft may say why. With the "
                            + "server stopped, put %1$s of this world back from a backup, or delete this chunk from it with "
                            + "a world editor", (blocks ? "region" : "entities") + "/r." + at.getRegionX() + "."
                            + at.getRegionZ() + ".mca"), null);
        }
    }

    /**
     * On n'arrive pas à vider cette parcelle : elle laisse passer les autres et on y reviendra, depuis le début (réglage
     * {@code regions.eraseRetrySeconds}). Elle reste à vider, donc n'est donnée à personne. Dite une fois, tant que c'est pour
     * la même raison.
     */
    private void setAside(UUID freed, Erasure erasure, Id dimension, Box box, ChunkPos at, Notice reason,
            @Nullable RuntimeException failure) {
        erasure.restart();
        Notice why = Notice.of("data.parcel_aside", "the parcel of removed region %1$s (x %2$s to %3$s, z %4$s to %5$s in "
                + "%6$s) cannot be emptied: it is set aside, given to nobody, and will be tried again. Chunk %7$s: %8$s",
                freed, box.minX(), box.maxX(), box.minZ(), box.maxZ(), dimension, at, reason);
        Aside before = aside.put(freed, new Aside(why, turn));
        if (before == null || !before.why().equals(why)) {
            EriniumSpace.LOGGER.error("Space data: {}", why, failure);
        }
    }

    /** Dit une fois ce qui ne se lit pas, même si un autre essai y repasse. */
    private static void unread(UUID freed, Erasure erasure, Id dimension, String what, Throwable failure) {
        if (erasure.unread.add(what)) {
            EriniumSpace.LOGGER.error("Space data: the {} in {} cannot be read; the chunk is asked for all the same, to empty "
                    + "the parcel of removed region {}", what, dimension, freed, failure);
        }
    }

    private static boolean inTime(long start, long nanos) {
        return nanos == 0 || System.nanoTime() - start < nanos;
    }

    /**
     * Vrai s'il y a quelque chose à vider dans ce morceau : des blocs, s'il est entier en mémoire (même déjà rendu et en
     * attente d'écriture) ou sur le disque, ou des entités, qu'un téléport range même là où aucun morceau n'est entier. Un
     * morceau où il n'y a rien n'est pas fabriqué pour être vidé. Ce qui ne se lit pas est tenu pour plein.
     *
     * @param unread reçoit ce qui n'a pas pu être lu, « blocks » ou « entities », et pourquoi
     */
    private static boolean exists(ServerLevel level, ChunkPos at, BiConsumer<String, Throwable> unread) {
        ChunkMapAccessor map = (ChunkMapAccessor) level.getChunkSource().chunkMap;
        EntitySectionManagerAccessor entities = entities(level);
        return held(map.eriniumspace$visible(at.toLong()))
                || held(map.eriniumspace$pendingUnloads().get(at.toLong()))
                || entities.eriniumspace$sections().getExistingSectionsInChunk(at.toLong()).anyMatch(part -> !part.isEmpty())
                || written(level.getChunkSource().chunkMap.read(at), RegionServiceImpl::whole, "blocks", unread)
                // Un rangement d'entités remplacé par un autre mod ne se lit pas d'ici.
                || entities.eriniumspace$storage() instanceof EntityStorageAccessor storage
                && written(storage.eriniumspace$worker().loadAsync(at),
                        saved -> !saved.getList("Entities", Tag.TAG_COMPOUND).isEmpty(), "entities", unread);
    }

    /** Vrai si ce morceau peut être vidé : il est là, et ses entités aussi. */
    private static boolean ready(ServerLevel level, ChunkPos at) {
        return level.getChunkSource().getChunkNow(at.x, at.z) != null && entitiesShown(level, at);
    }

    private static EntitySectionManagerAccessor entities(ServerLevel level) {
        return (EntitySectionManagerAccessor) ((ServerLevelAccessor) level).eriniumspace$entities();
    }

    /**
     * Vrai si les entités de ce morceau sont lues, et que le monde les rend. Une sauvegarde les relit parfois avant que le
     * morceau soit chargé : elles restent alors cachées un instant après lui, et le vidage ne les verrait pas.
     */
    private static boolean entitiesShown(ServerLevel level, ChunkPos at) {
        return level.areEntitiesLoaded(at.toLong()) && entities(level).eriniumspace$sections()
                .getExistingSectionsInChunk(at.toLong()).allMatch(part -> part.getStatus().isAccessible());
    }

    /** Vrai si ce qui est écrit compte, ou ne se lit pas. */
    private static boolean written(CompletableFuture<Optional<CompoundTag>> reading, Predicate<CompoundTag> counts,
            String what, BiConsumer<String, Throwable> unread) {
        try {
            return reading.join().filter(counts).isPresent();
        } catch (CompletionException e) {
            unread.accept(what, e.getCause());
            return true;
        }
    }

    /**
     * Vrai si ce qui est écrit est un morceau entier. Autour de chacun, Minecraft en écrit des centaines d'à peine commencés,
     * où personne n'a pu poser de bloc : demandés, ils seraient fabriqués jusqu'au bout, et le resteraient pour le vidage
     * suivant. Ce qui ne dit pas où il en est vient d'un vieux Minecraft : dans le doute, il est entier.
     */
    private static boolean whole(CompoundTag saved) {
        return !saved.contains("Status") || ChunkSerializer.getChunkTypeFromTag(saved) == ChunkStatus.ChunkType.LEVELCHUNK;
    }

    /**
     * Vrai si ce porteur tient en mémoire un morceau entier. On le lit par {@code getLastAvailable} et non par
     * {@code getChunkToSave} : quand un voisin fait remonter un morceau qui allait être déchargé, Minecraft rechaîne la
     * sauvegarde de celui-ci pendant une dizaine de tics, et {@code getChunkToSave().getNow(null)} y rend {@code null}
     * alors que le morceau, ses blocs et ses entités sont bien là, pas encore écrits.
     */
    private static boolean held(@Nullable ChunkHolder holder) {
        if (holder == null) {
            return false;
        }
        ChunkAccess chunk = holder.getLastAvailable();
        return chunk instanceof LevelChunk || chunk instanceof ImposterProtoChunk;
    }

    private static void clear(UUID region, ServerLevel level, LevelChunk chunk, Box box, Predicate<BlockPos> kept) {
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int index = 0; index < sections.length; index++) {
            if (sections[index].hasOnlyAir()) {
                continue;
            }
            int bottom = level.getSectionYFromSectionIndex(index) << 4;
            for (int i = 0; i < 4096; i++) {
                pos.set(chunk.getPos().getMinBlockX() + (i & 15), bottom + (i >> 8),
                        chunk.getPos().getMinBlockZ() + (i >> 4 & 15));
                if (box.contains(pos.getX(), pos.getY(), pos.getZ()) && !chunk.getBlockState(pos).isAir()
                        && !kept.test(pos)
                        && erases(new CellEraseEvent.Block(region, level, pos.immutable(), chunk.getBlockState(pos),
                                level.getBlockEntity(pos)))) {
                    // L'inventaire d'abord : rien ne tombe au sol.
                    level.removeBlockEntity(pos);
                    BlockGuard.trusted(() -> level.setBlock(pos, Blocks.AIR.defaultBlockState(),
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE));
                }
            }
        }
        // Au-dessus du monde aussi : ce qui s'y trouve tombera dedans.
        AABB area = new AABB(chunk.getPos().getMinBlockX(), Level.MIN_ENTITY_SPAWN_Y, chunk.getPos().getMinBlockZ(),
                chunk.getPos().getMaxBlockX() + 1, Level.MAX_ENTITY_SPAWN_Y, chunk.getPos().getMaxBlockZ() + 1);
        // Mais pas à côté : un morceau au bord de la parcelle est aussi à ses voisines.
        level.getEntities((Entity) null, area, entity -> !(entity instanceof ServerPlayer)
                && box.containsColumn(entity.getBlockX(), entity.getBlockZ()) && !kept.test(entity.blockPosition()))
                .forEach(entity -> erase(region, level, entity));
    }

    private static void erase(UUID region, ServerLevel level, Entity entity) {
        if (erases(new CellEraseEvent.Creature(region, level, entity))) {
            if (entity instanceof ContainerEntity vehicle) {
                // Comme un coffre : rien ne tombe au sol.
                vehicle.clearContent();
            }
            entity.discard();
        }
    }

    /** Vrai si aucun écouteur ne garde cette chose ; un écouteur qui échoue la garde. */
    private static boolean erases(CellEraseEvent event) {
        return ModCalls.ask("erasure of cells of region " + event.region(), false,
                () -> !MinecraftForge.EVENT_BUS.post(event));
    }
}
