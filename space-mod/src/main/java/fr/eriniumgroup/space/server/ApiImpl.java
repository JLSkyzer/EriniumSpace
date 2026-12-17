package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.BodyService;
import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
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
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.simulation.LiveUniverse;
import fr.eriniumgroup.space.core.storage.CachedStore;
import fr.eriniumgroup.space.core.storage.VersionedTable;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;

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
        return universe().poseOf(ref, time);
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
    @Temporary(until = "tâche 6", reason = "les véhicules ne sont pas encore construits sur la nouvelle API")
    public VesselService vessels() {
        throw notYet("vehicles");
    }

    @Override
    @Temporary(until = "tâche 8", reason = "les objets libres ne sont pas encore construits")
    public ObjectService objects() {
        throw notYet("free objects");
    }

    @Override
    @Temporary(until = "tâche 9", reason = "les régions ne sont pas encore construites")
    public RegionService regions() {
        throw notYet("regions");
    }

    @Override
    @Temporary(until = "tâche 10", reason = "les événements sont encore ceux du prototype")
    public EventService events() {
        throw notYet("space events");
    }

    @Override
    @Temporary(until = "tâche 6", reason = "les passages sont encore ceux des navettes du prototype")
    public TransitService transits() {
        throw notYet("transits");
    }

    @Override
    @Temporary(until = "tâche 11", reason = "les points de vue sont encore ceux du prototype")
    public ViewpointService viewpoints() {
        throw notYet("viewpoints");
    }

    @Override
    @Temporary(until = "tâche 7", reason = "les propriétaires et leurs droits ne sont pas encore construits")
    public OwnershipService ownership() {
        throw notYet("ownership");
    }

    private UnsupportedOperationException notYet(String what) {
        onServerThread();
        return new UnsupportedOperationException("Erinium Space: " + what + " are not available yet");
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
        return refusing(() -> live().remove(id, policy == RemovalPolicy.REATTACH_TO_PARENT));
    }

    @Override
    public boolean reset(Id id) {
        return refusing(() -> live().reset(id));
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
                    return bytes(migration.upgrade(key, tag(value), from));
                });
        return new SpaceTable() {
            @Override
            public Optional<CompoundTag> get(String key) {
                return guarded(() -> table.get(key).map(ApiImpl::tag));
            }

            @Override
            public void put(String key, CompoundTag value) {
                byte[] encoded = bytes(value);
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

    private static byte[] bytes(CompoundTag tag) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            NbtIo.write(tag, new DataOutputStream(out));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private static CompoundTag tag(byte[] bytes) {
        try {
            return NbtIo.read(new DataInputStream(new ByteArrayInputStream(bytes)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
