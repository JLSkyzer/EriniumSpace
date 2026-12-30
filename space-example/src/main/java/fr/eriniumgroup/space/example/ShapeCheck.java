package fr.eriniumgroup.space.example;

import fr.eriniumgroup.space.api.RegisterSpaceEvent;
import fr.eriniumgroup.space.api.SpaceService;
import fr.eriniumgroup.space.api.VisibilityFilter;
import fr.eriniumgroup.space.api.bodies.ComponentKey;
import fr.eriniumgroup.space.api.clock.ClockPolicy;
import fr.eriniumgroup.space.api.dimensions.LevelClock;
import fr.eriniumgroup.space.api.dimensions.LevelWeather;
import fr.eriniumgroup.space.api.environment.Environment;
import fr.eriniumgroup.space.api.environment.EnvironmentProvider;
import fr.eriniumgroup.space.api.objects.SpaceObjectType;
import fr.eriniumgroup.space.api.ownership.OwnershipProvider;
import fr.eriniumgroup.space.api.regions.Access;
import fr.eriniumgroup.space.api.regions.MachineOwners;
import fr.eriniumgroup.space.api.regions.Region;
import fr.eriniumgroup.space.api.regions.RegionType;
import fr.eriniumgroup.space.api.scheduling.ScheduledTask;
import fr.eriniumgroup.space.api.spaceevents.EventContext;
import fr.eriniumgroup.space.api.spaceevents.SpaceEventType;
import fr.eriniumgroup.space.api.storage.Durability;
import fr.eriniumgroup.space.api.storage.StorageBackendFactory;
import fr.eriniumgroup.space.api.storage.TableMigration;
import fr.eriniumgroup.space.api.vessels.DestinationType;
import fr.eriniumgroup.space.api.vessels.TrajectoryPlanner;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselAttachmentType;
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
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Motion;
import fr.eriniumgroup.space.core.motion.MotionContext;
import fr.eriniumgroup.space.core.motion.MotionType;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.orbits.OrbitElements;
import fr.eriniumgroup.space.core.storage.StorageBackend;
import fr.eriniumgroup.space.core.storage.Transaction;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.Destination;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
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
        event.trajectoryPlanner(new Hop());
        event.vesselAttachment(new Drive());
        event.visibilityFilter(new Fog());
        event.levelClock(new Noon());
        event.levelWeather(new Drizzle());
        event.destinationType(new Beacon());
        event.vesselBodyProvider(new Bodies());
        event.objectType(new Debris());
        event.regionType(new Claim());
        event.eventType(new Storm());
        event.ownershipProvider(new Guild());
        event.machineOwner(new Quarries());
        event.clockPolicy(new Frozen());
        event.storageBackend(id("memory"), Memory.FACTORY);
        event.tableMigration(new Ledger());
        event.systemGenerator(new Stars());
        event.surfaceProvider(new Terrain());
        event.environmentProvider(new Later());
        event.altitudeLaw(new Stretched());
        event.environmentRule(new Burn());
        event.environmentProtection(new Suit());
        event.breathableGas(id("oxygen"));
    }

    static void use(SpaceService space, ServerPlayer player, ServerLevel level) {
        Owner owner = space.ownership().of(player);
        Vessel ship = space.vessels().request(id("cargo")).owner(owner).name(Label.literal("Mule"))
                .at(Destination.surface(id("rock"), Surface.MAIN, 10, -20)).create();
        space.vessels().board(ship.id(), player, CrewMember.PILOT);
        space.vessels().attach(ship.id(), id("drive"), new CompoundTag());
        space.vessels().land(ship.id(), id("rock"), Surface.MAIN,
                new WorldPos(id("rock"), new Vec3d(10, 300, -20), Quat.IDENTITY));
        space.vessels().bodyOf(ship.id()).map(VesselBody::location);
        space.vessels().travel(player, ship.id(), new Destination(id("beacon"), "one"));
        space.objects().spawn(id("debris"), new Anchor(ship.ref(), Motion.fixed(0, 0, 20)), new CompoundTag(), 600);
        space.regions().request(id("claim")).at(id("rock"), List.of()).owner(owner).name(Label.literal("Base"))
                .anchor(new Anchor(ship.ref(), Motion.still())).create();
        space.regions().allAt(level, BlockPos.ZERO);
        space.events().request(id("storm")).duration(60).start();
        space.storage().batch(Durability.IMMEDIATE, batch -> batch.table(id("ledger")).remove(owner.key()));
        space.viewpoints().follow(player, ship.ref());
        space.transits().request(level, BlockPos.ZERO).passengers(List.of(player)).validIf(e -> e.isAlive())
                .effect(null, new CompoundTag()).preload(2).start();
        space.bodies().put(space.universe().body(id("rock")).orElseThrow().toBuilder().gravity(1)
                .motion(Motion.kepler(new OrbitElements(10_000, 0, 0, 0, 0, 0, 600))).build());
        space.bodies().reset(id("rock"));
        space.ownership().isOperator(player);
        space.dimensions().setClock(level.dimension(), id("noon"), new CompoundTag());
        space.dimensions().setWeather(level.dimension(), id("drizzle"), new CompoundTag());
        space.dimensions().info(level.dimension()).map(info -> info.seed() + info.clock().map(Id::toString).orElse(""));
        space.dimensions().all().forEach(info -> info.phase().name());
        space.dimensions().setClock(level.dimension(), null, new CompoundTag());
        // Créer, décharger, recharger, retirer : des futurs qui s'achèvent à la fin du tick.
        net.minecraft.world.level.dimension.LevelStem stem = new net.minecraft.world.level.dimension.LevelStem(
                level.dimensionTypeRegistration(), level.getChunkSource().getGenerator());
        net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> world = net.minecraft.resources.ResourceKey
                .create(net.minecraft.core.registries.Registries.DIMENSION, net.minecraft.resources.ResourceLocation.tryParse("example:copy"));
        space.dimensions().create(world, stem, 7L).thenAccept(created -> created.dimension());
        space.dimensions().load(world).thenAccept(found -> found.ifPresent(opened -> opened.dimension()));
        space.dimensions().unload(world).thenAccept(done -> done.booleanValue());
        space.dimensions().remove(world).thenAccept(done -> done.booleanValue());
        // Des chunks tenus sans joueur : demander, lire, relâcher, et tenir ceux d'une région.
        fr.eriniumgroup.space.api.chunks.ChunkHold held = space.chunks().request(id("rock")).chunks(0, 0, 3, 3)
                .owner(player.getUUID()).ticking(true).lifetime(3600)
                .reason("an example factory").hold();
        space.chunks().request(id("rock")).box(new fr.eriniumgroup.space.core.coordinates.Box(0, 0, 0, 40, 10, 40))
                .owner(held.owner()).hold();
        space.chunks().get(held.id()).map(hold -> hold.chunkCount() + hold.minX() + hold.dimension().toString());
        space.chunks().all().forEach(hold -> hold.expires());
        space.chunks().heldBy(held.owner()).forEach(hold -> hold.contains(0, 0));
        space.chunks().release(held.id());
        space.chunks().releaseAll(held.owner());
        space.regions().keepLoaded(UUID.randomUUID(), false);
        space.regions().keepLoaded(player, UUID.randomUUID(), true);
        space.regions().mayKeepLoaded(player, UUID.randomUUID());
        // Une machine demande avant d'agir ; les trémies ont leur cause.
        space.regions().mayChange(level, BlockPos.ZERO, RegionType.MACHINE, player);
        space.regions().mayChange(level, BlockPos.ZERO, RegionType.ITEMS, null, BlockPos.ZERO.above());
        // Des constructions : capturer une zone, suivre le travail, relire, importer et exporter.
        fr.eriniumgroup.space.api.structures.StructureJob<fr.eriniumgroup.space.api.structures.BlueprintInfo> capture =
                space.structures().capture(id("house"), id("rock"))
                        .box(new fr.eriniumgroup.space.core.coordinates.Box(0, 64, 0, 9, 70, 9)).withEntities(true)
                        .anchor("door", BlockPos.ZERO).meta("name", "A house").overwrite(true).actor(player).submit();
        space.structures().capture(id("hall"), id("rock")).region(UUID.randomUUID()).actor(null).submit();
        capture.state().name();
        capture.progress();
        capture.failure().ifPresent(failure -> failure.text().length());
        capture.notes().forEach(note -> note.text().length());
        capture.result().thenApply(info -> info.volume() + info.blocks() + info.bytes() + info.meta().size());
        capture.cancel();
        space.structures().blueprint(id("house")).map(info -> info.sizeX() + info.sizeY() + info.sizeZ());
        space.structures().blueprints().forEach(info -> info.id());
        space.structures().importResource(id("village_house"));
        space.structures().importFile(java.nio.file.Path.of("house.nbt"), id("village_house"));
        space.structures().exportVanilla(id("house"), java.nio.file.Path.of("house.nbt"));
        // Un plan que le code construit : enregistré d'un coup, posé comme les autres, supprimé quand on n'en a plus besoin.
        space.structures().register(id("tower"), fr.eriniumgroup.space.core.blueprint.Blueprint.builder(2, 2, 2)
                .block(0, 0, 0, "minecraft:stone").anchor("door", 0, 1, 0).meta("name", "A tower").build());
        space.structures().delete(id("house"));
        space.structures().job(capture.id()).ifPresent(job -> job.state());
        space.structures().jobs().forEach(job -> job.id());
        space.seed();
        // Les conditions en un point, qui les a dites, et l'oubli des réponses gardées quand un fournisseur change d'avis.
        fr.eriniumgroup.space.api.environment.EnvironmentService environment = space.environment();
        environment.at(level, BlockPos.ZERO).pressure();
        environment.explain(level, BlockPos.ZERO).forEach(said -> said.changed()
                .contains(fr.eriniumgroup.space.api.environment.Contribution.PRESSURE));
        space.poseOf(Ref.body(id("rock"))).ifPresent(pose -> {
            environment.at(pose).radiation();
            environment.explain(pose).forEach(said -> said.after().temperature());
        });
        environment.invalidate();
        // La dose d'un joueur, qu'un soin peut retirer.
        environment.setDose(player.getUUID(), environment.dose(player.getUUID()) / 2);
        // L'univers procédural : réaliser des cellules, savoir ce qui est engendré, matérialiser.
        fr.eriniumgroup.space.api.generation.ProceduralService procedural = space.procedural();
        procedural.seed();
        procedural.cellLightYears();
        procedural.realize(new GalacticPos(0, 0, 0), 2).thenApply(count -> count + 1);
        procedural.realized().forEach(cell -> cell.key());
        procedural.generated(id("rock"));
        procedural.materialize(id("rock"));
        // Les surfaces à la demande : état, préparation, déchargement, déclaration d'un changement.
        fr.eriniumgroup.space.api.surfaces.SurfaceService surfaces = space.surfaces();
        fr.eriniumgroup.space.api.surfaces.SurfaceState state = surfaces.state(id("rock"), Surface.MAIN);
        boolean ready = state.loaded() && state.unloadable()
                && state.lifecycle() == fr.eriniumgroup.space.api.surfaces.SurfaceLifecycle.GENERATED;
        surfaces.prepare(id("rock"), Surface.MAIN).thenAccept(opened -> opened.dimension());
        surfaces.unload(id("rock"), Surface.MAIN).thenApply(done -> done && ready);
        surfaces.markModified(id("rock"), Surface.MAIN);
        Surface described = Surface.builder(Surface.MAIN, id("rock")).heights(100, 400).template(id("flat"))
                .seed(12L).clock(new fr.eriniumgroup.space.core.bodies.LawRef(id("day"), "{}"))
                .weather(fr.eriniumgroup.space.core.bodies.LawRef.of(id("rain"))).provider(id("terrain"))
                .keepLoaded(true).build();
        described.template().ifPresent(Id::path);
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

    private static final class Cargo implements VesselType {
        @Override
        public Id id() {
            return ShapeCheck.id("cargo");
        }

        @Override
        public Id planner(Vessel vessel) {
            return ShapeCheck.id("hop");
        }

        @Override
        public int crewCapacity(Vessel vessel) {
            return 4;
        }
    }

    private static final class Hop implements TrajectoryPlanner {
        @Override
        public Id id() {
            return ShapeCheck.id("hop");
        }

        @Override
        public Plan plan(Vessel vessel, Pose from, Destination to, MotionContext context) {
            return Plan.of(60 + 10.0 * vessel.crew().size());
        }

        @Override
        public Pose position(VesselState.Travelling leg, double time, MotionContext context) {
            return leg.progress(time) < 1 ? leg.start() : context.poseOf(leg.to()).orElse(leg.start());
        }
    }

    private static final class Drive implements VesselAttachmentType {
        @Override
        public Id id() {
            return ShapeCheck.id("drive");
        }

        @Override
        public CompoundTag clientData(ServerPlayer player, Vessel vessel, CompoundTag data) {
            return data.copy();
        }
    }

    private static final class Fog implements VisibilityFilter {
        @Override
        public Id id() {
            return ShapeCheck.id("fog");
        }

        @Override
        public boolean body(ServerPlayer player, Body body) {
            return body.gravity() > 0;
        }

        @Override
        public boolean vesselField(ServerPlayer player, Vessel vessel, Id field) {
            return !VisibilityFilter.CREW.equals(field);
        }
    }

    private static final class Noon implements LevelClock {
        @Override
        public Id id() {
            return ShapeCheck.id("noon");
        }

        @Override
        public long dayTime(ServerLevel level, double universeTime, CompoundTag params) {
            return 6000;
        }
    }

    private static final class Drizzle implements LevelWeather {
        @Override
        public Id id() {
            return ShapeCheck.id("drizzle");
        }

        @Override
        public Conditions at(ServerLevel level, double universeTime, CompoundTag params) {
            return new Conditions(0.5f, 0);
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
        public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
            return Optional.empty();
        }

        @Override
        public WorldPos location() {
            return new WorldPos(ShapeCheck.id("rock"), Vec3d.ZERO, Quat.IDENTITY);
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

    private static final class Quarries implements MachineOwners {
        @Override
        public Id id() {
            return ShapeCheck.id("quarries");
        }

        @Override
        public java.util.Optional<fr.eriniumgroup.space.core.Owner> ownerOf(ServerPlayer machine) {
            return java.util.Optional.of(fr.eriniumgroup.space.core.Owner.player(machine.getUUID()));
        }
    }

    private static final class Claim implements RegionType {
        @Override
        public Id id() {
            return ShapeCheck.id("claim");
        }

        @Override
        public boolean mayModify(ServerPlayer player, Region region, Access access) {
            return access.state().isPresent();
        }

        @Override
        public boolean mayAffect(Region region, Access access) {
            return RegionType.FLUID.equals(access.action());
        }

        @Override
        public boolean mayOverlap(Region region, Region other) {
            return region.owner().equals(other.owner());
        }

        @Override
        public void touched(ServerLevel level, Region region, BlockPos at) {
        }

        @Override
        public void expired(MinecraftServer server, Region region) {
        }

        @Override
        public Environment environment(Region region, ServerLevel level, BlockPos pos, Environment current) {
            return current.toBuilder().pressure(region.data().getDouble("pressure")).build();
        }
    }

    /** Une loi d'altitude : chaque bloc vaut autant de mètres que le dit l'astre. */
    private static final class Stretched implements fr.eriniumgroup.space.core.environment.AltitudeLawType {
        @Override
        public Id id() {
            return ShapeCheck.id("stretched");
        }

        @Override
        public fr.eriniumgroup.space.core.environment.AltitudeLaw create(String paramsJson) {
            return fr.eriniumgroup.space.core.environment.BuiltinAltitudeLaws.identity();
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

        @Override
        public Optional<Anchor> place(EventContext context) {
            return context.catchUp() ? Optional.empty()
                    : context.universe().bodies().stream().findFirst()
                            .map(body -> new Anchor(Ref.body(body.id()), Motion.still()));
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
        public synchronized List<String> tables() {
            return shards.entrySet().stream().filter(e -> !e.getValue().isEmpty())
                    .map(e -> e.getKey().substring(0, e.getKey().indexOf('/'))).distinct().toList();
        }

        @Override
        public synchronized List<String> shards(String table) {
            return shards.keySet().stream().filter(k -> k.startsWith(table + '/'))
                    .map(k -> k.substring(table.length() + 1)).toList();
        }
    }

    private static final class Terrain implements fr.eriniumgroup.space.api.surfaces.SurfaceProvider {
        @Override
        public Id id() {
            return ShapeCheck.id("terrain");
        }

        @Override
        public fr.eriniumgroup.space.api.surfaces.SurfacePlan plan(net.minecraft.server.MinecraftServer server,
                Body body, Surface surface, long seed) {
            net.minecraft.world.level.dimension.LevelStem stem = server.registryAccess()
                    .registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                    .get(new net.minecraft.resources.ResourceLocation("minecraft", "overworld"));
            return new fr.eriniumgroup.space.api.surfaces.SurfacePlan(stem,
                    new fr.eriniumgroup.space.core.bodies.LawRef(ShapeCheck.id("day"), "{}"), null);
        }
    }

    private static final class Stars implements fr.eriniumgroup.space.api.generation.SystemGenerator {
        @Override
        public Id id() {
            return ShapeCheck.id("stars");
        }

        @Override
        public int dataVersion() {
            return 1;
        }

        @Override
        public List<fr.eriniumgroup.space.api.generation.Generated> generate(
                fr.eriniumgroup.space.core.generation.GenerationContext context) {
            double side = context.cellLightYears();
            Id system = context.id("system");
            Id star = context.id("star");
            return List.of(new fr.eriniumgroup.space.api.generation.Generated(
                    StarSystem.builder(system).position(new GalacticPos(context.origin().x() + context.random().nextDouble() * side,
                            context.origin().y(), context.origin().z())).build(),
                    List.of(Body.builder(star).system(system).radius(7e8).luminosity(1).build())));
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

    private static final class Burn implements fr.eriniumgroup.space.api.environment.EnvironmentRule {
        @Override
        public Id id() {
            return ShapeCheck.id("burn");
        }

        @Override
        public void apply(fr.eriniumgroup.space.api.environment.Subject subject,
                fr.eriniumgroup.space.api.environment.Environment environment,
                fr.eriniumgroup.space.api.environment.Exposure exposure) {
            if (exposure.hazard().equals(fr.eriniumgroup.space.api.environment.Hazard.HEAT)) {
                subject.player().ifPresent(player -> player.setSecondsOnFire((int) Math.ceil(exposure.seconds())));
            }
        }
    }

    private static final class Suit implements fr.eriniumgroup.space.api.environment.EnvironmentProtection {
        @Override
        public Id id() {
            return ShapeCheck.id("suit");
        }

        @Override
        public double factor(net.minecraft.world.entity.Entity entity,
                fr.eriniumgroup.space.api.environment.Hazard hazard) {
            return entity.isCrouching() ? 0.5 : 1;
        }
    }
}
