package fr.eriniumgroup.space.server;

import java.util.List;
import fr.eriniumgroup.space.config.SpaceConfig;
import fr.eriniumgroup.space.config.SettingOverrides;
import fr.eriniumgroup.space.api.settings.SettingsService;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.BodyService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.api.dimensions.DimensionService;
import fr.eriniumgroup.space.api.objects.ObjectService;
import fr.eriniumgroup.space.api.ownership.OwnershipService;
import fr.eriniumgroup.space.api.regions.RegionService;
import fr.eriniumgroup.space.api.spaceevents.EventService;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.storage.SpaceStorage;
import fr.eriniumgroup.space.api.storage.SpaceTable;
import fr.eriniumgroup.space.api.storage.StorageBatch;
import fr.eriniumgroup.space.api.storage.TableMigration;
import fr.eriniumgroup.space.api.transit.TransitService;
import fr.eriniumgroup.space.api.transit.ViewpointService;
import fr.eriniumgroup.space.api.vessels.VesselService;
import fr.eriniumgroup.space.api.layouts.LayoutService;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.flight.FlightZone;
import fr.eriniumgroup.space.core.regions.CellSpace;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.LiveUniverse;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.VersionedTable;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;

/** Les services offerts aux mods sur un serveur qui tourne. */
final class ApiImpl implements SpaceService, BodyService, SpaceStorage {
    /** Sépare les tables des mods de celles du moteur. */
    private static final String MOD_TABLES = "api/";

    private final SpaceServer space;
    private final Map<Id, SpaceTable> tables = new HashMap<>();

    ApiImpl(SpaceServer space) {
        this.space = space;
    }

    private void onServerThread() {
        if (!space.server().isSameThread()) {
            throw new IllegalStateException("Erinium Space services are for the server thread only");
        }
    }

    private LiveUniverse live() {
        onServerThread();
        return space.universe();
    }

    private CachedStore store() {
        onServerThread();
        return space.simulation().store();
    }

    // Services

    @Override
    public Universe universe() {
        return space.universe().universe();
    }

    @Override
    public double time() {
        onServerThread();
        return space.simulation().clock().time();
    }

    @Override
    public double timeRate() {
        onServerThread();
        return space.simulation().clock().rate();
    }

    @Override
    public void setTime(double seconds) {
        onServerThread();
        space.setTime(seconds);
    }

    @Override
    public void setTimeRate(double rate) {
        onServerThread();
        space.setTimeRate(rate);
    }

    @Override
    public Optional<Pose> poseOf(Ref ref) {
        return poseOf(ref, time());
    }

    @Override
    public Optional<Pose> poseOf(Ref ref, double time) {
        onServerThread();
        Objects.requireNonNull(ref, "ref");
        return space.places().context(time).poseOf(ref);
    }

    @Override
    public Optional<Pose> poseOf(Anchor anchor, double time) {
        onServerThread();
        Objects.requireNonNull(anchor, "anchor");
        return Optional.ofNullable(EriniumSpace.registrations().motions().at(anchor, space.places().context(time)));
    }

    @Override
    public BodyService bodies() {
        onServerThread();
        return this;
    }

    @Override
    public SpaceStorage storage() {
        onServerThread();
        return this;
    }

    @Override
    public VesselService vessels() {
        onServerThread();
        return space.vessels();
    }

    @Override
    public ObjectService objects() {
        onServerThread();
        return space.objects();
    }

    @Override
    public RegionService regions() {
        onServerThread();
        return space.regions();
    }

    @Override
    public EventService events() {
        onServerThread();
        return space.events();
    }

    @Override
    public TransitService transits() {
        onServerThread();
        return space.transits();
    }

    @Override
    public ViewpointService viewpoints() {
        onServerThread();
        return space.viewpoints();
    }

    @Override
    public OwnershipService ownership() {
        onServerThread();
        return space.ownership();
    }

    @Override
    public SettingsService settings() {
        onServerThread();
        return new Settings();
    }

    /** Les réglages du moteur et ce que les mods posent par-dessus. */
    private final class Settings implements SettingsService {
        @Override
        public List<String> paths() {
            return SpaceConfig.paths();
        }

        @Override
        public boolean byPlace(String path) {
            return SpaceConfig.setting(path).byPlace();
        }

        @Override
        public Object get(String path) {
            onServerThread();
            return seen(SpaceConfig.setting(path).get());
        }

        @Override
        public Object get(String path, Id dimension) {
            onServerThread();
            Objects.requireNonNull(dimension, "dimension");
            return seen(SpaceConfig.setting(path).at(space.environment().place(dimension)));
        }

        /** Un choix parmi des noms se lit comme il s'écrit : par son nom. */
        private Object seen(Object value) {
            return value instanceof Enum<?> named ? named.name() : value;
        }

        @Override
        public void set(String path, Object value) {
            onServerThread();
            SettingOverrides.set(false, path, null, value);
        }

        @Override
        public void set(String path, Id dimension, Object value) {
            onServerThread();
            SettingOverrides.set(false, path, Objects.requireNonNull(dimension, "dimension"), value);
        }

        @Override
        public void reset(String path) {
            onServerThread();
            SettingOverrides.reset(path, null);
        }

        @Override
        public void reset(String path, Id dimension) {
            onServerThread();
            SettingOverrides.reset(path, Objects.requireNonNull(dimension, "dimension"));
        }
    }

    @Override
    public LayoutService layouts() {
        onServerThread();
        return new Layouts();
    }

    /** Les zones de vol et les espaces à parcelles, tels que le serveur les lit. */
    private final class Layouts implements LayoutService {
        @Override
        public Map<Id, FlightZone> flightZones() {
            onServerThread();
            return Definitions.flightZones();
        }

        @Override
        public void putFlightZone(Id name, FlightZone zone) {
            onServerThread();
            Definitions.flightZones.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(zone, "zone"));
        }

        @Override
        public boolean removeFlightZone(Id name) {
            onServerThread();
            return Definitions.flightZones.remove(name);
        }

        @Override
        public boolean resetFlightZone(Id name) {
            onServerThread();
            return Definitions.flightZones.reset(name);
        }

        @Override
        public Map<Id, CellSpace> cellSpaces() {
            onServerThread();
            return Definitions.spaces();
        }

        @Override
        public void putCellSpace(Id name, CellSpace value) {
            onServerThread();
            Definitions.spaces.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(value, "space"));
        }

        @Override
        public boolean removeCellSpace(Id name) {
            onServerThread();
            return Definitions.spaces.remove(name);
        }

        @Override
        public boolean resetCellSpace(Id name) {
            onServerThread();
            return Definitions.spaces.reset(name);
        }
    }

    @Override
    public DimensionService dimensions() {
        onServerThread();
        return space.dimensions();
    }

    @Override
    public fr.eriniumgroup.space.api.chunks.ChunkHoldService chunks() {
        onServerThread();
        return space.holds();
    }

    @Override
    public fr.eriniumgroup.space.api.structures.StructureService structures() {
        onServerThread();
        return space.structures();
    }

    @Override
    public fr.eriniumgroup.space.api.generation.ProceduralService procedural() {
        onServerThread();
        return space.procedural();
    }

    @Override
    public fr.eriniumgroup.space.api.environment.EnvironmentService environment() {
        onServerThread();
        return space.environment();
    }

    @Override
    public fr.eriniumgroup.space.api.weather.SpaceWeatherService weather() {
        onServerThread();
        return space.weather();
    }

    @Override
    public fr.eriniumgroup.space.api.meteors.MeteorService meteors() {
        onServerThread();
        return space.meteors();
    }

    @Override
    public fr.eriniumgroup.space.api.environment.VolumeService volumes() {
        onServerThread();
        return space.volumes();
    }

    @Override
    public fr.eriniumgroup.space.api.spatial.SpatialService spatial() {
        onServerThread();
        return space.spatial();
    }

    @Override
    public fr.eriniumgroup.space.api.damage.IntegrityService integrity() {
        onServerThread();
        return space.integrity();
    }

    @Override
    public fr.eriniumgroup.space.api.sectors.SectorService sectors() {
        onServerThread();
        return space.sectors();
    }

    @Override
    public fr.eriniumgroup.space.api.zones.ZoneService zones() {
        onServerThread();
        return space.zones();
    }

    @Override
    public fr.eriniumgroup.space.api.surfaces.SurfaceService surfaces() {
        onServerThread();
        return space.surfaces();
    }

    @Override
    public long seed() {
        onServerThread();
        return space.simulation().worldSeed();
    }

    // Astres et systèmes

    @Override
    public void put(Collection<Body> bodies) {
        refusing(() -> {
            live().put(bodies);
            return null;
        });
    }

    @Override
    public boolean remove(Id id, RemovalPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        return leaving(id, () -> live().remove(id, policy == RemovalPolicy.REATTACH_TO_PARENT));
    }

    /** Un changement qui peut retirer cet astre : ce qui est écrit de ses points s'en va alors avec lui. */
    private boolean leaving(Id id, Supplier<Boolean> change) {
        boolean[] changed = new boolean[1];
        space.integrity().leaving(Ref.body(id), () -> changed[0] = refusing(change));
        return changed[0];
    }

    @Override
    public boolean reset(Id id) {
        return leaving(id, () -> live().reset(id));
    }

    @Override
    public void putSystems(Collection<StarSystem> systems) {
        refusing(() -> {
            live().putSystems(systems);
            return null;
        });
    }

    @Override
    public boolean removeSystem(Id id) {
        return refusing(() -> live().removeSystem(id));
    }

    @Override
    public boolean resetSystem(Id id) {
        return refusing(() -> live().resetSystem(id));
    }

    private static <T> T refusing(Supplier<T> action) {
        try {
            return action.get();
        } catch (LiveUniverse.Refused refused) {
            Id reason = switch (refused.reason()) {
                case CANCELLED -> SpaceRefusedException.CANCELLED;
                case DEPENDENTS -> SpaceRefusedException.IN_USE;
                case NEWER_DATA -> SpaceRefusedException.NEWER_DATA;
            };
            throw new SpaceRefusedException(reason, refused.getMessage());
        }
    }

    // Stockage

    @Override
    public SpaceTable table(Id id) {
        onServerThread();
        Objects.requireNonNull(id, "id");
        return tables.computeIfAbsent(id, this::open);
    }

    @Override
    public void batch(Durability durability, Consumer<StorageBatch> work) {
        Objects.requireNonNull(durability, "durability");
        Objects.requireNonNull(work, "work");
        store().batch(durability == Durability.IMMEDIATE, () -> work.accept(this::table));
    }

    @Override
    public void flush() {
        store().flush();
    }

    private SpaceTable open(Id id) {
        TableMigration migration = EriniumSpace.registrations().migrations.get(id).orElse(null);
        VersionedTable table = new VersionedTable(space.simulation().store(), MOD_TABLES + id,
                migration == null ? 1 : migration.version(), (key, value, from) -> {
                    if (migration == null) {
                        return value;
                    }
                    return Convert.bytes(migration.upgrade(key, Convert.tag(value), from));
                });
        return new SpaceTable() {
            @Override
            public Optional<CompoundTag> get(String key) {
                return guarded(() -> table.get(key).map(Convert::tag));
            }

            @Override
            public void put(String key, CompoundTag value) {
                byte[] encoded = Convert.bytes(value);
                guarded(() -> {
                    table.put(key, encoded);
                    return null;
                });
            }

            @Override
            public void remove(String key) {
                guarded(() -> {
                    table.remove(key);
                    return null;
                });
            }

            @Override
            public Set<String> keys() {
                return guarded(table::keys);
            }
        };
    }

    private <T> T guarded(Supplier<T> action) {
        onServerThread();
        try {
            return action.get();
        } catch (VersionedTable.NewerDataException e) {
            throw new SpaceRefusedException(SpaceRefusedException.NEWER_DATA, e.getMessage());
        }
    }
}
