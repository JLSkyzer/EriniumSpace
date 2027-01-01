package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Notice;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Entity;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.environment.EnvironmentOverride;
import fr.eriniumgroup.space.api.ownership.OwnerLimit;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.zones.SubjectKind;
import fr.eriniumgroup.space.api.zones.Zone;
import fr.eriniumgroup.space.api.zones.ZoneService;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneShapes;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.environment.CellSet;
import fr.eriniumgroup.space.core.internal.Blob;
import fr.eriniumgroup.space.core.internal.Refused;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import fr.eriniumgroup.space.core.zones.ZoneGrid;
import fr.eriniumgroup.space.core.zones.ZoneRecord;
import fr.eriniumgroup.space.core.zones.ZoneRegistry;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Les zones du serveur : celles créées en jeu, sauvegardées, et celles des data packs, dont les changements faits en jeu
 * sont sauvegardés à part. Une zone est fixée à une chose de
 * l'univers ou à un monde ; une zone fixée à un véhicule posé suit aussi le véhicule dans son monde.
 */
final class ZoneServiceImpl implements ZoneService {
    /** Ce que l'arrondi peut ajouter au rayon d'une zone, en mètres. */
    private static final double EDGE = 1e-6;
    /**
     * Jusqu'à tant de zones dans l'espace, les regarder une à une coûte moins que de ranger tout l'univers pour elles.
     * Choisi, non mesuré ; il ne change que ce coût, jamais une réponse.
     */
    private static final int FEW = 64;

    private final SpaceServer space;
    private final Registrations types = EriniumSpace.registrations();
    private final ZoneRegistry registry;
    private final ZoneTracker tracker = new ZoneTracker();
    private ZoneDataPacks.Read packs;
    /** Augmente à chaque rechargement des data packs, comme la révision du registre pour les zones sauvegardées. */
    private long reloads;
    /** La forme lue et la loi de chaque enregistrement, refaites quand il change. */
    private final Map<UUID, Entry> entries = new HashMap<>();
    /** Les zones dont une recherche a regardé la place depuis le démarrage, pour les essais. */
    private long examined;
    /** Les zones rangées pour les recherches, refaites quand {@link #revision} change ou à l'heure {@link #resize}. */
    private Index index;
    /** Le dernier rayon que la forme de chaque zone a su dire, à l'index des zones ou à celui de l'espace. */
    private Map<UUID, Double> sizes = new HashMap<>();
    /** Quand redemander ceux qu'une forme n'a pas su dire. */
    private long resize = Long.MAX_VALUE;

    /** Une zone lisible, prête à être placée ; {@code fixed} : sa place, quand elle ne bouge pas dans son monde. */
    private record Indexed(ZoneRecord record, Entry entry, double radius, @Nullable Pose fixed) {
    }

    /**
     * Les zones à une révision : celles d'un monde par colonnes, celles des véhicules, celles de l'espace, que l'index
     * commun à toutes les choses trouve pour elles.
     * {@code environmental} : l'une d'elles modifie les conditions.
     */
    private record Index(long revision, ZoneGrid<Indexed> worlds, List<Indexed> vessels, Map<Ref, Indexed> space,
            boolean environmental, Map<Id, List<ZoneRecord>> environmentalByWorld) {
    }

    /**
     * Ce qui ne se calcule qu'une fois par enregistrement ; {@code problem} dit pourquoi il ne contient rien.
     * {@code anchor} est la forme courante de sa place : la même avant et après un redémarrage.
     */
    private record Entry(ZoneRecord record, Anchor anchor, ZoneShape shape,
            @Nullable Function<MotionContext, Pose> law, @Nullable Notice problem) {
    }

    /** Une zone placée à un instant ; {@code world} : la dimension dont sa place est en blocs, sinon l'espace. */
    private record Located(ZoneSnapshot zone, Pose pose, @Nullable Id world, double radius) {
    }

    /** Où se trouve quelqu'un : dans un monde, et dans l'univers quand il y a une place. */
    private record Place(@Nullable Id world, @Nullable Vec3d at, @Nullable SpacePos space) {
    }

    /** Une forme que rien ne sait lire : gardée telle quelle, elle ne contient rien. */
    private record Unread(Id type, String params) implements ZoneShape {
        @Override
        public boolean contains(Vec3d offset) {
            return false;
        }

        @Override
        public double boundingRadius() {
            return 0;
        }
    }

    ZoneServiceImpl(SpaceServer space) {
        this.space = space;
        this.registry = new ZoneRegistry(space.simulation().store(),
                law -> types.motions().type(law).map(type -> type.version()).orElse(0),
                type -> types.zoneTypes.get(type).isPresent());
        registry.onChange(id -> space.feeder().changed(Ref.zone(id), registry.get(id).isEmpty()));
        this.packs = ZoneDataPacks.read(Definitions.zones());
        registry.all().forEach(zone -> upgrade(zone, registry::update));
        registry.changes().values().stream().map(ZoneRegistry.Change::zone).filter(java.util.Objects::nonNull)
                .forEach(zone -> upgrade(zone, registry::override));
        problems().forEach(problem -> EriniumSpace.LOGGER.warn("Space zones: {}", problem));
    }

    private void upgrade(ZoneRecord zone, java.util.function.Consumer<ZoneRecord> save) {
        ZoneType type = types.zoneTypes.get(zone.type()).orElse(null);
        if (type == null || zone.data().version() >= type.dataVersion()) {
            return;
        }
        try {
            CompoundTag data = type.upgrade(Convert.tag(zone.data().bytes()), zone.data().version());
            save.accept(zone.withData(new Blob(type.dataVersion(), Convert.bytes(data))));
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Data of zone {} could not be upgraded and is kept as it is", zone.id(), e);
        }
    }

    boolean fromPack(UUID id) {
        return packs.zones().containsKey(id);
    }

    /** Vrai si cette zone de data pack a été changée en jeu. */
    boolean changedPack(UUID id) {
        return fromPack(id) && registry.change(id) != null;
    }

    /** Les zones des data packs sont relues ; ceux qui sont dans une zone disparue en sortiront au prochain relevé. */
    void dataReloaded() {
        packs = ZoneDataPacks.read(Definitions.zones());
        entries.clear();
        reloads++;
    }

    List<Notice> problems() {
        List<Notice> problems = new ArrayList<>(registry.problems());
        problems.addAll(packs.problems());
        for (ZoneRecord zone : packs.zones().values()) {
            if (types.zoneTypes.get(zone.type()).isEmpty()) {
                problems.add(Notice.of("data.pack_zone_type", "zone %1$s of a data pack has the unknown type %2$s",
                        zone.id(), zone.type()));
            }
        }
        for (ZoneRecord zone : records()) {
            Notice problem = entry(zone).problem();
            if (problem != null) {
                problems.add(Notice.of("data.zone_file", "zone %1$s: %2$s", zone.id(), problem));
            }
        }
        return problems;
    }

    // Les changements

    @Override
    public Zone create(Id type, Anchor at, ZoneShape shape, CompoundTag data) {
        return add(null, type, at, shape, data);
    }

    @Override
    public Zone create(Owner owner, Id type, Anchor at, ZoneShape shape, CompoundTag data) {
        return add(java.util.Objects.requireNonNull(owner, "owner"), type, at, shape, data);
    }

    /** Change à chaque changement d'une zone, rechargement et lot abandonné compris. */
    long revision() {
        return registry.revision() + reloads;
    }

    /** Vrai si une zone créée ou changée en jeu est fixée à ce monde, volumes compris. */
    boolean refersToDimension(Id dimension) {
        return java.util.stream.Stream.concat(registry.all().stream(),
                registry.changes().values().stream().map(ZoneRegistry.Change::zone).filter(java.util.Objects::nonNull))
                .map(record -> record.anchor().around()).anyMatch(
                around -> around.kind().equals(Ref.LEVEL) && dimension.toString().equals(around.key()));
    }

    long examined() {
        return examined;
    }

    /** Les enregistrements des zones sauvegardées, sans ceux des data packs. */
    Collection<ZoneRecord> stored() {
        return registry.all();
    }

    /** Les données d'une zone sauvegardée telles qu'elles sont données : l'état d'un volume, que lui seul écrit. */
    Zone replace(UUID id, CompoundTag data) {
        ZoneRecord record = current(id);
        ZoneType kind = type(record.type());
        Blob replaced = Convert.refusing(() -> record.data().replacedBy(Convert.bytes(data), kind.dataVersion()));
        return save(record.withData(replaced));
    }

    /** La forme et les données d'une zone sauvegardée, écrites d'un coup. */
    Zone replace(UUID id, ZoneShape shape, CompoundTag data) {
        ZoneRecord record = current(id);
        ZoneShape.Factory factory = factory(shape);
        ZoneType kind = type(record.type());
        Blob replaced = Convert.refusing(() -> record.data().replacedBy(Convert.bytes(data), kind.dataVersion()));
        return save(record.withShape(factory.type(), shape.params(), factory.version()).withData(replaced));
    }

    /** Les zones qui modifient les conditions et contiennent ce bloc, de la plus forte à la plus faible. */
    List<Zone> environmental(ServerLevel level, BlockPos pos) {
        // La plupart des mondes n'en ont aucune : rien à calculer.
        if (!index().environmental()) {
            return List.of();
        }
        return atBlock(level, pos, this::environmental);
    }

    /** Les mêmes en un point de l'espace. */
    List<Zone> environmental(SpacePos position) {
        if (!index().environmental()) {
            return List.of();
        }
        return inSpace(position, this::environmental);
    }

    /** Une zone qui modifie les conditions, fixée à un monde, à sa place de cet instant, en blocs. */
    record Standing(Zone zone, Vec3d centre, Quat orientation) {
    }

    /**
     * Les zones qui modifient les conditions, fixées à ce monde : celles qui suivent un véhicule ou un point de
     * l'espace n'y sont pas.
     */
    List<Standing> environmentalIn(Id dimension) {
        if (!index().environmental()) {
            return List.of();
        }
        MotionContext context = context();
        List<Standing> found = new ArrayList<>();
        for (ZoneRecord record : index().environmentalByWorld().getOrDefault(dimension, List.of())) {
            examined++;
            Entry entry = entry(record);
            Pose pose = entry.law() == null || entry.problem() != null ? null : pose(record, entry, context);
            if (pose != null) {
                found.add(new Standing(new ZoneSnapshot(record, entry.anchor(), entry.shape()),
                        pose.position().relativeTo(SpacePos.origin(dimension)), pose.orientation()));
            }
        }
        return found;
    }

    private boolean environmental(ZoneRecord record) {
        if (record.type().equals(EnvironmentOverride.TYPE)) {
            return true;
        }
        ZoneType type = types.zoneTypes.get(record.type()).orElse(null);
        return type != null && ModCalls.allows("environment of zone type " + record.type(), type::changesEnvironment);
    }

    private Zone add(@Nullable Owner owner, Id type, Anchor at, ZoneShape shape, CompoundTag data) {
        onServerThread();
        ZoneType kind = type(type);
        ZoneShape.Factory factory = factory(shape);
        int perOwner = OwnerLimits.of(space.server(), OwnerLimit.ZONES, owner, SpaceConfig.ZONES_PER_OWNER.get());
        int total = SpaceConfig.ZONES_TOTAL.get();
        ZoneRecord record = new ZoneRecord(UUID.randomUUID(), type, checked(at), factory.type(), shape.params(),
                factory.version(), new Blob(kind.dataVersion(), Convert.bytes(data)), owner);
        Convert.refusing(() -> registry.add(record, perOwner, total == 0 ? -1 : total));
        return snapshot(record);
    }

    @Override
    public Zone move(UUID id, Anchor at) {
        onServerThread();
        return save(plain(id).withAnchor(checked(at)));
    }

    @Override
    public Zone setShape(UUID id, ZoneShape shape) {
        onServerThread();
        ZoneRecord record = plain(id);
        ZoneShape.Factory factory = factory(shape);
        return save(record.withShape(factory.type(), shape.params(), factory.version()));
    }

    @Override
    public Zone setData(UUID id, CompoundTag data) {
        onServerThread();
        ZoneRecord record = current(id);
        ZoneType kind = type(record.type());
        CompoundTag given = VolumeServiceImpl.keepingState(record, data);
        Blob replaced = Convert.refusing(() -> record.data().replacedBy(Convert.bytes(given), kind.dataVersion()));
        return save(record.withData(replaced));
    }

    @Override
    public Zone setPriority(UUID id, int priority) {
        onServerThread();
        return save(current(id).withPriority(priority));
    }

    @Override
    public void remove(UUID id) {
        onServerThread();
        current(id);
        space.integrity().leaving(Ref.zone(id), () -> {
            if (registry.get(id).isPresent()) {
                registry.remove(id);
            } else {
                Convert.refusing(() -> {
                    registry.hide(id);
                    return null;
                });
            }
        });
        entries.remove(id);
        tracker.removed(id);
    }

    @Override
    public Zone restore(UUID id) {
        onServerThread();
        ZoneRecord file = packs.zones().get(id);
        if (file == null) {
            throw new IllegalArgumentException("zone " + id + " is not a zone of a data pack");
        }
        registry.forget(id);
        entries.remove(id);
        return snapshot(file);
    }

    /** La zone, si elle se déplace et se reforme : un volume suit ses blocs, ses cellules partent de sa place. */
    private ZoneRecord plain(UUID id) {
        ZoneRecord record = current(id);
        if (VolumeServiceImpl.isVolume(record)) {
            throw Convert.refused(Refused.Reason.NOT_ALLOWED,
                    "zone " + id + " is a pressurized volume, which follows its blocks: release it instead");
        }
        return record;
    }

    /** La zone telle qu'elle vaut maintenant. */
    private ZoneRecord current(UUID id) {
        return record(id).orElseThrow(() -> new IllegalArgumentException("no zone " + id));
    }

    /** Sauvegarde une zone changée, créée en jeu ou venue d'un data pack. */
    private Zone save(ZoneRecord record) {
        ZoneRecord saved = registry.get(record.id()).isPresent() ? registry.update(record)
                : Convert.refusing(() -> registry.override(record));
        return snapshot(saved);
    }

    private ZoneType type(Id id) {
        return types.zoneTypes.get(id).orElseThrow(() -> new IllegalArgumentException("unknown zone type " + id));
    }

    /** La fabrique de cette forme, qui sait relire ses paramètres : sans quoi elle ne survivrait pas. */
    private ZoneShape.Factory factory(ZoneShape shape) {
        ZoneShape.Factory factory = types.zoneShapes.get(shape.type())
                .orElseThrow(() -> new IllegalArgumentException("unknown zone shape " + shape.type()));
        factory.read(shape.params());
        if (factory.type().equals(ZoneShapes.CELLS)) {
            int most = SpaceConfig.VOLUME_MAX_BLOCKS.get();
            Convert.refusing(() -> bounded(shape.params(), most));
        }
        return factory;
    }

    /** Une zone faite de cellules n'en a pas plus qu'un volume. */
    private static CellSet bounded(String params, int most) {
        try {
            return CellSet.read(VolumeServiceImpl.runs(params), most);
        } catch (IllegalArgumentException e) {
            throw new Refused(Refused.Reason.LIMIT_REACHED, "a zone has at most " + most + " cells");
        }
    }

    private Anchor checked(Anchor anchor) {
        return new Anchor(anchor.around(), types.motions().current(anchor.motion()));
    }

    // Les recherches

    @Override
    public Optional<Zone> get(UUID id) {
        onServerThread();
        return record(id).map(this::snapshot);
    }

    @Override
    public Collection<Zone> all() {
        onServerThread();
        return records().stream().<Zone>map(this::snapshot).toList();
    }

    @Override
    public Collection<Zone> at(SpacePos position) {
        onServerThread();
        return inSpace(position, zone -> true);
    }

    @Override
    public List<Zone> at(ServerLevel level, BlockPos pos) {
        onServerThread();
        return atBlock(level, pos, zone -> true);
    }

    private List<Zone> atBlock(ServerLevel level, BlockPos pos, Predicate<ZoneRecord> wanted) {
        Index index = index();
        MotionContext context = context();
        // La place dans l'univers ne se calcule que si quelque zone peut en dépendre.
        SpacePos at = index.space().isEmpty() && index.vessels().isEmpty() ? null : spaceAt(level, pos, context);
        Place place = new Place(Convert.dimension(level), new Vec3d(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5),
                at);
        return containing(index, context, new IdentityHashMap<>(), wanted, place).stream()
                .<Zone>map(Function.identity()).toList();
    }

    private List<Zone> inSpace(SpacePos position, Predicate<ZoneRecord> wanted) {
        return containing(index(), context(), new IdentityHashMap<>(), wanted, new Place(null, null, position)).stream()
                .<Zone>map(Function.identity()).toList();
    }

    @Override
    public Set<UUID> occupants(Zone zone) {
        onServerThread();
        return tracker.occupants(zone.id());
    }

    /** Combien de zones ne se lisent pas : on ne sait pas à quoi elles tiennent. */
    int unreadable() {
        return registry.unreadable();
    }

    /** Les zones qui ont une place dans l'univers : toutes, sauf celles d'un monde. */
    List<UUID> anchored() {
        return records().stream().filter(zone -> !zone.anchor().around().kind().equals(Ref.LEVEL)).map(ZoneRecord::id)
                .toList();
    }

    /** L'ancrage de cette zone dans l'univers, vide pour celle d'un monde. */
    Optional<Anchor> anchor(UUID id) {
        return record(id).map(record -> entry(record).anchor())
                .filter(anchor -> !anchor.around().kind().equals(Ref.LEVEL));
    }

    /** Le rayon de la boule qui la contient toute, que dit sa forme : le code d'un mod, qui peut lever. */
    double radius(UUID id) {
        ZoneRecord record = record(id).orElse(null);
        if (record == null) {
            return 0;
        }
        double radius = entry(record).shape().boundingRadius();
        sizes.put(id, radius);
        return radius;
    }

    /** Le dernier rayon qu'elle a su dire ; nul si elle n'a jamais répondu. */
    double lastRadius(UUID id) {
        return sizes.getOrDefault(id, 0.0);
    }

    /** Sa place dans l'univers, pour tout ce qui s'y réfère ; vide pour celle d'un monde. */
    Optional<Pose> pose(UUID id, MotionContext context) {
        ZoneRecord record = record(id).orElse(null);
        if (record == null || record.anchor().around().kind().equals(Ref.LEVEL)) {
            return Optional.empty();
        }
        Entry entry = entry(record);
        return entry.law() == null ? Optional.empty() : Optional.ofNullable(pose(record, entry, context));
    }

    Optional<ZoneRecord> record(UUID id) {
        Optional<ZoneRecord> made = registry.get(id);
        if (made.isPresent()) {
            return made;
        }
        ZoneRecord file = packs.zones().get(id);
        return file == null ? Optional.empty() : Optional.ofNullable(packed(file));
    }

    /** La version d'une zone de data pack qui vaut : celle du fichier, celle changée en jeu, ou {@code null}. */
    @Nullable
    private ZoneRecord packed(ZoneRecord file) {
        ZoneRegistry.Change change = registry.change(file.id());
        return change == null ? file : change.zone();
    }

    private List<ZoneRecord> records() {
        List<ZoneRecord> records = new ArrayList<>(registry.all());
        for (ZoneRecord file : packs.zones().values()) {
            ZoneRecord zone = packed(file);
            if (zone != null) {
                records.add(zone);
            }
        }
        return records;
    }

    private Entry entry(ZoneRecord record) {
        Entry entry = entries.get(record.id());
        if (entry == null || entry.record() != record) {
            entry = read(record);
            entries.put(record.id(), entry);
        }
        return entry;
    }

    private Entry read(ZoneRecord record) {
        Function<MotionContext, Pose> law = null;
        Anchor anchor = record.anchor();
        try {
            anchor = checked(anchor);
            law = types.motions().compile(anchor);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Anchor of zone {} cannot be read", record.id(), e);
        }
        ZoneShape unread = new Unread(record.shape(), record.shapeParams());
        ZoneShape.Factory factory = types.zoneShapes.get(record.shape()).orElse(null);
        if (factory == null) {
            return new Entry(record, anchor, unread, law,
                    Notice.of("data.shape_unknown", "unknown shape %1$s: kept, contains nothing", record.shape()));
        }
        try {
            if (record.shapeVersion() > factory.version()) {
                return new Entry(record, anchor, unread, law,
                        Notice.of("data.shape_newer", "shape written by a newer version: kept, contains nothing"));
            }
            String params = record.shapeVersion() < factory.version()
                    ? factory.upgrade(record.shapeParams(), record.shapeVersion()) : record.shapeParams();
            return new Entry(record, anchor, java.util.Objects.requireNonNull(factory.read(params), "shape"), law, null);
        } catch (RuntimeException e) {
            return new Entry(record, anchor, unread, law,
                    Notice.of("data.shape_unreadable", "unreadable shape, contains nothing: %1$s", e.getMessage()));
        }
    }

    private Zone snapshot(ZoneRecord record) {
        Entry entry = entry(record);
        return new ZoneSnapshot(record, entry.anchor(), entry.shape());
    }

    // Les places

    private MotionContext context() {
        return levels(space.places().context(space.simulation().clock().time()));
    }

    /**
     * Le même univers, où un monde a aussi une pose : son origine, pour les zones qui y sont fixées. Chaque chose n'est
     * placée qu'une fois : mille zones autour d'un astre ne recalculent pas mille fois son orbite.
     */
    private static MotionContext levels(MotionContext base) {
        Map<Ref, Optional<Pose>> placed = new HashMap<>();
        return new MotionContext() {
            @Override
            public double time() {
                return base.time();
            }

            @Override
            public MotionContext at(double time) {
                return levels(base.at(time));
            }

            @Override
            public Optional<Pose> poseOf(Ref ref) {
                if (!ref.kind().equals(Ref.LEVEL)) {
                    Optional<Pose> known = placed.get(ref);
                    if (known == null) {
                        known = base.poseOf(ref);
                        placed.put(ref, known);
                    }
                    return known;
                }
                try {
                    return Optional.of(Pose.at(SpacePos.origin(Id.parse(ref.key()))));
                } catch (IllegalArgumentException e) {
                    return Optional.empty();
                }
            }

            @Override
            public Optional<Pose> poseOf(Destination destination) {
                return base.poseOf(destination);
            }
        };
    }

    // Le rangement

    private Index index() {
        long revision = revision();
        if (index == null || index.revision() != revision
                || resize != Long.MAX_VALUE && space.feeder().profiles().due(resize)) {
            index = build(revision);
        }
        return index;
    }

    /** La question qu'on pose à la forme d'une zone de ce type. */
    static String sizeOf(Id type) {
        return "the size of a zone of " + type;
    }

    /** Le rayon que dit cette forme ; si elle lève, celui d'avant, et la question lui sera reposée. */
    private double size(ZoneRecord record, ZoneShape shape, Map<UUID, Double> before) {
        double radius;
        try {
            radius = shape.boundingRadius();
        } catch (RuntimeException e) {
            Profiles profiles = space.feeder().profiles();
            profiles.say(sizeOf(record.type()), Ref.zone(record.id()), e);
            resize = Math.min(resize, profiles.again());
            radius = before.getOrDefault(record.id(), 0.0);
        }
        sizes.put(record.id(), radius);
        return radius;
    }

    private Index build(long revision) {
        ZoneGrid<Indexed> worlds = new ZoneGrid<>();
        List<Indexed> vessels = new ArrayList<>();
        Map<Ref, Indexed> elsewhere = new LinkedHashMap<>();
        boolean environmental = false;
        Map<Id, List<ZoneRecord>> environmentalByWorld = new HashMap<>();
        MotionContext context = context();
        Map<UUID, Double> before = sizes;
        sizes = new HashMap<>();
        resize = Long.MAX_VALUE;
        for (ZoneRecord record : records()) {
            boolean shapes = environmental(record);
            environmental |= shapes;
            if (shapes && record.anchor().around().kind().equals(Ref.LEVEL)) {
                Id world = parse(record.anchor().around().key());
                if (world != null) {
                    environmentalByWorld.computeIfAbsent(world, ignored -> new ArrayList<>()).add(record);
                }
            }
            Entry entry = entry(record);
            if (entry.law() == null || entry.problem() != null) {
                continue;
            }
            ZoneShape shape = entry.shape();
            double radius = size(record, shape, before);
            Ref around = record.anchor().around();
            if (around.kind().equals(Ref.VESSEL)) {
                vessels.add(new Indexed(record, entry, radius, null));
                continue;
            }
            if (!around.kind().equals(Ref.LEVEL)) {
                elsewhere.put(Ref.zone(record.id()), new Indexed(record, entry, radius, null));
                continue;
            }
            Id world = parse(around.key());
            if (world == null) {
                continue;
            }
            Pose fixed = entry.anchor().motion().type().equals(Motion.FIXED) ? pose(record, entry, context) : null;
            if (fixed == null) {
                worlds.everywhere(world, new Indexed(record, entry, radius, null));
            } else {
                Vec3d centre = fixed.position().relativeTo(SpacePos.origin(world));
                worlds.add(world, centre.x(), centre.z(), radius, new Indexed(record, entry, radius, fixed));
            }
        }
        return new Index(revision, worlds, vessels, elsewhere, environmental, environmentalByWorld);
    }

    @Nullable
    private Pose pose(ZoneRecord record, Entry entry, MotionContext context) {
        try {
            return entry.law().apply(context);
        } catch (RuntimeException e) {
            space.feeder().profiles().say("the law " + record.anchor().motion().type() + " of a zone",
                    Ref.zone(record.id()), e);
            return null;
        }
    }

    /** La zone à sa place de cet instant, ou {@code null} si elle ne peut pas contenir cet endroit. */
    @Nullable
    private Located locate(Indexed zone, MotionContext context) {
        Ref around = zone.record().anchor().around();
        Id world = null;
        MotionContext seen = context;
        if (around.kind().equals(Ref.LEVEL)) {
            world = parse(around.key());
        } else if (around.kind().equals(Ref.VESSEL)) {
            WorldPos landed = landed(around.key());
            if (landed != null) {
                world = landed.dimension();
                seen = standing(context, around, landed);
            }
        }
        Pose pose = zone.fixed() != null ? zone.fixed() : pose(zone.record(), zone.entry(), seen);
        if (pose == null) {
            return null;
        }
        return new Located(new ZoneSnapshot(zone.record(), zone.entry().anchor(), zone.entry().shape()), pose, world,
                zone.radius());
    }

    @Nullable
    private static Id parse(String id) {
        try {
            return Id.parse(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Où ce véhicule est posé, ou {@code null} : posé, sa place dans l'univers ne le distingue pas de son astre. */
    @Nullable
    private WorldPos landed(String key) {
        try {
            return space.vessels().get(UUID.fromString(key))
                    .map(vessel -> vessel.state() instanceof VesselState.Landed state ? state.at() : null).orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Le même univers, où ce véhicule posé a sa pose dans son monde, en blocs. */
    private static MotionContext standing(MotionContext base, Ref vessel, WorldPos at) {
        Pose here = new Pose(SpacePos.origin(at.dimension()).plus(at.position()), at.orientation(), Vec3d.ZERO,
                Vec3d.ZERO);
        return new MotionContext() {
            @Override
            public double time() {
                return base.time();
            }

            @Override
            public MotionContext at(double time) {
                return standing(base.at(time), vessel, at);
            }

            @Override
            public Optional<Pose> poseOf(Ref ref) {
                return ref.equals(vessel) ? Optional.of(here) : base.poseOf(ref);
            }

            @Override
            public Optional<Pose> poseOf(Destination destination) {
                return base.poseOf(destination);
            }
        };
    }

    /** La place d'un bloc dans l'univers : région ancrée, véhicule en vol tout près, sinon l'astre de cette surface. */
    @Nullable
    private SpacePos spaceAt(ServerLevel level, BlockPos pos, MotionContext context) {
        Id dimension = Convert.dimension(level);
        boolean anchored = space.regions().recordsAt(dimension, pos).stream().findFirst()
                .filter(here -> here.anchorIfAny().isPresent()).isPresent();
        Optional<Pose> flying = anchored ? Optional.empty() : space.flights().poseAt(dimension, pos);
        return flying.or(() -> space.viewpoints().positionOf(level, pos)).map(Pose::position).orElse(null);
    }

    /**
     * Les zones voulues qui contiennent cette place, de la plus forte à la plus faible : priorité la plus haute, puis la
     * plus petite, puis par identifiant.
     *
     * @param placed les zones déjà placées à cet instant, {@code null} pour celles qui n'ont pas de place : un relevé
     *               de beaucoup de sujets ne les redemande pas
     */
    private List<ZoneSnapshot> containing(Index index, MotionContext context, Map<Indexed, Located> placed,
            Predicate<ZoneRecord> wanted, Place place) {
        List<Located> found = new ArrayList<>();
        if (place.world() != null) {
            keep(index.worlds().near(place.world(), place.at().x(), place.at().z()), context, placed, wanted, place,
                    found);
        }
        keep(index.vessels(), context, placed, wanted, place, found);
        if (place.space() != null) {
            keep(near(index, place.space()), context, placed, wanted, place, found);
        }
        if (found.size() > 1) {
            found.sort(Comparator.<Located>comparingInt(zone -> zone.zone().priority()).reversed()
                    .thenComparingDouble(Located::radius).thenComparing(zone -> zone.zone().id()));
        }
        return found.stream().map(Located::zone).toList();
    }

    /**
     * Celles de l'espace qui peuvent contenir ce point. Toutes, quand l'index commun ne peut pas répondre parce qu'il est
     * en train de demander où sont les choses, ou qu'il dort et qu'elles sont trop peu pour le réveiller : la suite
     * juge chacune à sa vraie place, la réponse est la même.
     */
    private Collection<Indexed> near(Index index, SpacePos at) {
        IndexFeeder feeder = space.feeder();
        if (feeder.busy() || !feeder.awake() && index.space().size() <= FEW) {
            return index.space().values();
        }
        return feeder.near(at, EDGE).stream().map(index.space()::get).filter(java.util.Objects::nonNull)
                .toList();
    }

    private void keep(Collection<Indexed> zones, MotionContext context, Map<Indexed, Located> placed,
            Predicate<ZoneRecord> wanted, Place place, List<Located> found) {
        for (Indexed zone : zones) {
            if (!wanted.test(zone.record())) {
                continue;
            }
            examined++;
            Located located = placed.get(zone);
            if (located == null && !placed.containsKey(zone)) {
                located = locate(zone, context);
                placed.put(zone, located);
            }
            if (located != null && contains(located, place)) {
                found.add(located);
            }
        }
    }

    private static boolean contains(Located zone, Place place) {
        Vec3d offset;
        if (zone.world() != null) {
            if (!zone.world().equals(place.world())) {
                return false;
            }
            offset = place.at().minus(zone.pose().position().relativeTo(SpacePos.origin(zone.world())));
        } else {
            SpacePos at = place.space();
            if (at == null || !at.system().equals(zone.pose().position().system())) {
                return false;
            }
            offset = at.relativeTo(zone.pose().position());
        }
        if (offset.length() > zone.radius() + EDGE) {
            return false;
        }
        Vec3d local = zone.pose().orientation().conjugate().rotate(offset);
        return ModCalls.allows("shape of zone " + zone.zone().id(), () -> zone.zone().shape().contains(local));
    }

    // Les occupants

    /** Relève qui est dans les zones dont le type est là, et annonce les entrées, les sorties et le temps passé. */
    void sample() {
        if (tracker.isEmpty() && packs.zones().isEmpty() && registry.all().isEmpty()) {
            return;
        }
        MotionContext context = context();
        Index index = index();
        Predicate<ZoneRecord> known = record -> types.zoneTypes.get(record.type()).isPresent();
        Map<Indexed, Located> placed = new IdentityHashMap<>();
        Map<ZoneTracker.Subject, ZoneTracker.Present> now = new LinkedHashMap<>();
        for (ServerPlayer player : space.server().getPlayerList().getPlayers()) {
            if (player.isAlive()) {
                now.put(new ZoneTracker.Subject(player.getUUID(), SubjectKind.PLAYER),
                        new ZoneTracker.Present(player,
                                containing(index, context, placed, known, place(player, context))));
            }
        }
        for (Vessel vessel : space.vessels().all()) {
            now.put(new ZoneTracker.Subject(vessel.id(), SubjectKind.VESSEL),
                    new ZoneTracker.Present(vessel,
                            containing(index, context, placed, known, place(vessel, context))));
        }
        entities(index, context, placed, now);
        tracker.apply(now, id -> record(id).isPresent());
    }

    /** Les autres entités, pour les zones dont le type les suit : sans aucun, aucune n'est regardée. */
    private void entities(Index index, MotionContext context, Map<Indexed, Located> placed,
            Map<ZoneTracker.Subject, ZoneTracker.Present> now) {
        Set<Id> following = new HashSet<>();
        for (ZoneType type : types.zoneTypes.all()) {
            if (ModCalls.allows("tracksEntities of zone type " + type.id(), type::tracksEntities)) {
                following.add(type.id());
            }
        }
        if (following.isEmpty()) {
            return;
        }
        Predicate<ZoneRecord> known = record -> following.contains(record.type());
        for (ServerLevel level : space.server().getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Player || entity.isRemoved()) {
                    continue;
                }
                Place place = new Place(Convert.dimension(level),
                        new Vec3d(entity.getX(), entity.getY(), entity.getZ()),
                        spaceAt(level, entity.blockPosition(), context));
                List<ZoneSnapshot> inside = containing(index, context, placed, known, place).stream()
                        .filter(zone -> types.zoneTypes.get(zone.type()).map(type -> ModCalls.allows(
                                "tracks of zone type " + type.id(), () -> type.tracks(zone, entity))).orElse(false))
                        .toList();
                if (!inside.isEmpty()) {
                    now.put(new ZoneTracker.Subject(entity.getUUID(), SubjectKind.ENTITY),
                            new ZoneTracker.Present(entity, inside));
                }
            }
        }
    }

    private Place place(ServerPlayer player, MotionContext context) {
        SpacePos at = space.vessels().vesselOf(player.getUUID())
                .flatMap(vessel -> context.poseOf(vessel.ref())).map(Pose::position)
                .orElseGet(() -> spaceAt(player.serverLevel(), player.blockPosition(), context));
        return new Place(Convert.dimension(player.level()), new Vec3d(player.getX(), player.getY(), player.getZ()), at);
    }

    private Place place(Vessel vessel, MotionContext context) {
        SpacePos at = context.poseOf(vessel.ref()).map(Pose::position).orElse(null);
        VesselState state = vessel.state();
        WorldPos world = state instanceof VesselState.Landed landed ? landed.at()
                : state instanceof VesselState.Flying flying ? flying.at() : null;
        return world == null ? new Place(null, null, at) : new Place(world.dimension(), world.position(), at);
    }

    /** Un joueur parti, ou réapparu : il sort de toutes les zones. */
    void left(UUID player) {
        tracker.leaveAll(new ZoneTracker.Subject(player, SubjectKind.PLAYER));
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }
}
