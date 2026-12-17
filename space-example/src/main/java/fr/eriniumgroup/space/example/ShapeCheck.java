package fr.eriniumgroup.space.example;

import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.scheduling.ScheduledTask;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.api.storage.TableMigration;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.api.zones.ZoneType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.bodies.Surface;
import fr.eriniumgroup.space.core.coordinates.GalacticPos;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.storage.StorageBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Jamais chargée en jeu : sa compilation prouve qu'un mod peut remplacer chaque pièce avec la seule API et les paquets
 * publics du cœur.
 */
final class ShapeCheck {
    private static final ComponentKey<Double> ALBEDO =
            new ComponentKey<>(id("albedo"), com.mojang.serialization.Codec.DOUBLE);

    private ShapeCheck() {
    }

    private static Id id(String path) {
        return new Id(EriniumSpaceExample.ID, path);
    }

    static void declare(RegisterSpaceEvent event) {
        event.system(StarSystem.builder(id("far")).position(new GalacticPos(4.2, 0, 0)).build());
        Surface surface = Surface.builder(Surface.MAIN, id("rock")).heights(300, 400).build();
        Body.Builder rock = Body.builder(id("rock")).system(id("far")).radius(3_000).gravity(2)
                .motion(new Motion(id("wobble"), "{}")).surface(surface);
        event.body(ALBEDO.set(rock, 0.3).build());
        event.component(ALBEDO);
        event.motionType(new Wobble());
        event.vesselType(new Cargo());
        event.destinationType(new Beacon());
        event.vesselBodyProvider(new Bodies());
        event.objectType(new Debris());
        event.regionType(new Claim());
        event.eventType(new Storm());
        event.ownershipProvider(new Guild());
        event.clockPolicy(new Frozen());
        event.storageBackend(id("memory"), Memory.FACTORY);
        event.tableMigration(new Ledger());
    }

    static void use(SpaceService space, ServerPlayer player, ServerLevel level) {
        Owner owner = space.ownership().of(player);
        Vessel ship = space.vessels().create(id("cargo"), owner, Label.literal("Mule"),
                Destination.orbit(id("rock")));
        space.vessels().board(ship.id(), player, CrewMember.PILOT);
        space.vessels().travel(player, ship.id(), new Destination(id("beacon"), "one"));
        space.objects().spawn(id("debris"), new Anchor(ship.ref(), Motion.still()), new CompoundTag(), 600);
        space.regions().request(id("claim")).at(id("rock"), List.of()).owner(owner).name(Label.literal("Base"))
                .create();
        space.events().request(id("storm")).duration(60).start();
        space.storage().batch(Durability.IMMEDIATE, batch -> batch.table(id("ledger")).remove(owner.key()));
        space.viewpoints().follow(player, ship.ref());
        space.transits().move(List.of(player), level, BlockPos.ZERO, e -> e.isAlive(), moved -> {
        }, null, new CompoundTag());
        space.bodies().put(space.universe().body(id("rock")).orElseThrow().toBuilder().gravity(1).build());
    }

    private static final class Wobble implements MotionType {
        @Override
        public Id id() {
            return ShapeCheck.id("wobble");
        }

        @Override
        public Function<MotionContext, Pose> read(Anchor anchor) {
            return context -> context.poseOf(anchor.around())
                    .map(around -> Pose.at(around.position().plus(new Vec3d(Math.sin(context.time()), 0, 0))))
                    .orElse(null);
        }
    }

    private static final class Cargo implements VesselType, TrajectoryPlanner {
        @Override
        public Id id() {
            return ShapeCheck.id("cargo");
        }

        @Override
        public TrajectoryPlanner planner() {
            return this;
        }

        @Override
        public double duration(Vessel vessel, Pose from, Destination to, MotionContext context) {
            return 60 + 10.0 * vessel.crew().size();
        }

        @Override
        public int crewCapacity(Vessel vessel) {
            return 4;
        }
    }

    private static final class Beacon implements DestinationType {
        @Override
        public Id id() {
            return ShapeCheck.id("beacon");
        }

        @Override
        public Optional<Anchor> anchor(String key, MotionContext context) {
            return Optional.of(new Anchor(Ref.body(ShapeCheck.id("rock")), Motion.still()));
        }

        @Override
        public Label name(String key) {
            return Label.literal(key);
        }
    }

    private static final class Bodies implements VesselBodyProvider, VesselBody {
        private Pose pose;

        @Override
        public Id id() {
            return ShapeCheck.id("bodies");
        }

        @Override
        public Optional<VesselBody> embody(Vessel vessel, ServerLevel level) {
            return Optional.empty();
        }

        @Override
        public Pose pose() {
            return pose;
        }

        @Override
        public void teleport(Pose to) {
            pose = to;
        }

        @Override
        public void release() {
            pose = null;
        }
    }

    private static final class Debris implements SpaceObjectType {
        @Override
        public Id id() {
            return ShapeCheck.id("debris");
        }

        @Override
        public int dataVersion() {
            return 1;
        }

        @Override
        public CompoundTag upgrade(CompoundTag data, int fromVersion) {
            data.putInt("mass", 1);
            return data;
        }
    }

    private static final class Claim implements RegionType {
        @Override
        public Id id() {
            return ShapeCheck.id("claim");
        }

        @Override
        public boolean mayAffect(Region region, BlockPos at, Id cause, net.minecraft.world.entity.Entity source) {
            return RegionType.FLUID.equals(cause);
        }
    }

    private static final class Storm implements SpaceEventType {
        @Override
        public Id id() {
            return ShapeCheck.id("storm");
        }

        @Override
        public double interval() {
            return 3600;
        }

        @Override
        public double duration() {
            return 120;
        }
    }

    private static final class Guild implements OwnershipProvider {
        @Override
        public Id id() {
            return ShapeCheck.id("guild");
        }

        @Override
        public boolean isMember(Owner owner, java.util.UUID player) {
            return false;
        }

        @Override
        public Label name(Owner owner) {
            return Label.literal(owner.key());
        }
    }

    private static final class Frozen implements ClockPolicy {
        @Override
        public Id id() {
            return ShapeCheck.id("frozen");
        }

        @Override
        public double catchUp(double stoppedRealSeconds, double rate) {
            return 0;
        }
    }

    private static final class Memory implements StorageBackend {
        static final StorageBackendFactory FACTORY = (server, directory) -> new Memory();
        private final Map<String, Map<String, byte[]>> shards = new HashMap<>();

        @Override
        public synchronized Map<String, byte[]> read(String table, String shard) {
            return Map.copyOf(shards.getOrDefault(table + '/' + shard, Map.of()));
        }

        @Override
        public synchronized void commit(Transaction transaction) {
            for (Transaction.Op op : transaction.operations()) {
                Map<String, byte[]> shard = shards.computeIfAbsent(op.key().table() + '/' + op.key().shard(),
                        k -> new HashMap<>());
                if (op.value() == null) {
                    shard.remove(op.key().id());
                } else {
                    shard.put(op.key().id(), op.value());
                }
            }
        }

        @Override
        public synchronized List<String> shards(String table) {
            return shards.keySet().stream().filter(k -> k.startsWith(table + '/'))
                    .map(k -> k.substring(table.length() + 1)).toList();
        }
    }

    private static final class Ledger implements TableMigration {
        @Override
        public Id table() {
            return ShapeCheck.id("ledger");
        }

        @Override
        public int version() {
            return 2;
        }

        @Override
        public CompoundTag upgrade(String key, CompoundTag value, int fromVersion) {
            return value;
        }
    }

    /** Les formes des lots suivants. */
    static final class Later implements EnvironmentProvider, ZoneType, ZoneShape, ScheduledTask {
        static final ZoneShape.Factory SPHERE = new ZoneShape.Factory() {
            @Override
            public Id type() {
                return ShapeCheck.id("sphere");
            }

            @Override
            public ZoneShape read(String params) {
                return new Later();
            }
        };
        static final LevelClock NOON = (level, universeTime) -> 6000;

        @Override
        public Id id() {
            return ShapeCheck.id("later");
        }

        @Override
        public Environment apply(ServerLevel level, BlockPos pos, Environment current) {
            return current.toBuilder().pressure(101).gas(ShapeCheck.id("oxygen"), 0.21).build();
        }

        @Override
        public Id type() {
            return ShapeCheck.id("sphere");
        }

        @Override
        public String params() {
            return "{}";
        }

        @Override
        public boolean contains(Vec3d offset) {
            return offset.length() <= boundingRadius();
        }

        @Override
        public double boundingRadius() {
            return 100;
        }

        @Override
        public void run(MinecraftServer server, CompoundTag data, int missed) {
        }
    }
}
