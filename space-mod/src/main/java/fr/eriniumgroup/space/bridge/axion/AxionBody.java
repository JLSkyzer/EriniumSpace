package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.EnergyStore;
import dev.axion.api.assembly.Seat;
import dev.axion.api.assembly.Transform;
import dev.axion.api.attach.AttachResult;
import dev.axion.api.attach.Attachments;
import dev.axion.api.content.DefinitionDescription;
import dev.axion.api.physics.DistanceScale;
import dev.axion.api.vehicle.VehicleControl;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.BodySeat;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.ForgeHooks;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Le corps d'un véhicule tenu par AxionEngine : une assembly. Fil du serveur. */
final class AxionBody implements PilotableBody {
    /** L'espace de noms des données que le moteur range sur l'engin : l'identifiant du véhicule. */
    private static final String MARK = "eriniumspace";
    /** Sous l'emprise d'un engin sans lecture de contact, ce qui compte comme toucher le sol, en blocs. */
    private static final double GROUND_REACH = 0.3;
    /** Ce dont un engin au repos peut s'enfoncer dans le sol sans cesser de le toucher, en blocs. */
    private static final double GROUND_SKIN = 0.05;

    private final Assembly assembly;
    private final Supplier<Pose> pose;
    private final Consumer<Pose> relocate;

    /** Ce que cet engin traîne et que chaque cause a mis à l'échelle avec lui : détaché, il la perd. */
    private final Map<Id, List<Assembly>> scaledWith = new HashMap<>();

    AxionBody(Assembly assembly, Supplier<Pose> pose, Consumer<Pose> relocate) {
        this.assembly = assembly;
        this.pose = pose;
        this.relocate = relocate;
    }

    /** {@return l'engin d'AxionEngine de ce corps} */
    Assembly assembly() {
        return assembly;
    }

    /** Marque l'engin comme celui de ce véhicule. Faux si AxionEngine n'a plus de place pour ces données. */
    static boolean mark(Assembly assembly, UUID vessel) {
        return assembly.customData().put(MARK, vessel.toString().getBytes(StandardCharsets.UTF_8));
    }

    static Optional<UUID> mark(Assembly assembly) {
        return assembly.customData().get(MARK).map(bytes -> {
            try {
                return UUID.fromString(new String(bytes, StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                return null;
            }
        });
    }

    static WorldPos locate(Assembly assembly) {
        Transform transform = assembly.transform();
        var dimension = assembly.entity().level().dimension().location();
        Quaternionf rotation = transform.rotation();
        return new WorldPos(new Id(dimension.getNamespace(), dimension.getPath()), vec(transform.position()),
                new Quat(rotation.x, rotation.y, rotation.z, rotation.w));
    }

    /** Ce que la definition de cet engin déclare, vide tant qu'AxionEngine ne l'a pas lue. */
    private static Optional<DefinitionDescription> definition(Assembly assembly) {
        return AxionApi.get().content().describe(assembly.definition().id().toString());
    }

    private static boolean driver(Optional<DefinitionDescription> definition, String seat) {
        return definition.map(found -> found.seats().stream().anyMatch(one -> one.driver() && one.name().equals(seat)))
                .orElse(false);
    }

    /** Le siège de ce nom, avec ce que la definition dit de lui. */
    static BodySeat seat(Assembly assembly, String name) {
        return BodySeat.of(name, driver(definition(assembly), name));
    }

    private static Vec3d vec(Vec3 v) {
        return new Vec3d(v.x, v.y, v.z);
    }

    private static Vec3 vec(Vec3d v) {
        return new Vec3(v.x(), v.y(), v.z());
    }

    private static Quaternionf rotation(Quat q) {
        return new Quaternionf((float) q.x(), (float) q.y(), (float) q.z(), (float) q.w());
    }

    @Override
    public WorldPos location() {
        return locate(assembly);
    }

    @Override
    public Pose pose() {
        return pose.get();
    }

    /**
     * En vol, sa place dans l'espace devient celle de la pose sans rien bouger dans la zone ; ailleurs, un monde a sa
     * place fixe dans l'espace. Dans les deux cas il prend l'orientation de la pose.
     */
    @Override
    public void teleport(Pose to) {
        Transform now = assembly.transform();
        assembly.teleport(new Transform(now.position(), rotation(to.orientation()), now.scale()), false);
        relocate.accept(to);
    }

    @Override
    public void release() {
        // Ce qu'il traînait lui survit : il ne doit pas garder l'échelle.
        List.copyOf(scaledWith.keySet()).forEach(this::unstretch);
        if (assembly.isValid()) {
            assembly.remove();
        }
    }

    @Override
    public boolean valid() {
        return assembly.isValid() && !assembly.entity().isRemoved();
    }

    @Override
    public boolean ready() {
        // Les sièges arrivent avec la definition compilée.
        return definition(assembly).map(found -> found.seats().isEmpty() || !assembly.seats().isEmpty()).orElse(false);
    }

    @Override
    public boolean holds(Entity entity) {
        return entity == assembly.entity();
    }

    @Override
    public Optional<UUID> key() {
        return Optional.of(assembly.id());
    }

    @Override
    public Vec3d velocity() {
        return vec(assembly.linearVelocity());
    }

    @Override
    public Vec3d angularVelocity() {
        return vec(assembly.angularVelocity());
    }

    @Override
    public OptionalDouble mass() {
        if (!AxionBridge.masses() || !assembly.isValid()) {
            return OptionalDouble.empty();
        }
        return assembly.massProperties().map(found -> OptionalDouble.of(found.mass())).orElse(OptionalDouble.empty());
    }

    @Override
    public double distanceFactor() {
        return assembly.distanceScale();
    }

    @Override
    public void stretch(Id cause, double metresPerBlock, double near, double far) {
        if (AxionBridge.stretches()) {
            scale(cause, new DistanceScale(metresPerBlock, DistanceScale.Axes.ALL, near, far));
        }
    }

    @Override
    public boolean loadAhead(int ticks) {
        return AxionBridge.leases() && assembly.isValid()
                && assembly.requestTrajectoryLoading(Math.min(ticks, Assembly.MAX_TRAJECTORY_LOADING_TICKS));
    }

    @Override
    public void stopLoadingAhead() {
        if (AxionBridge.leases() && assembly.isValid()) {
            assembly.cancelTrajectoryLoading();
        }
    }

    /** AxionEngine ne charge de lui-même que la course d'un véhicule dont un joueur tient le siège de conduite. */
    @Override
    public boolean loadsOwnPath() {
        if (!assembly.isValid() || assembly.vehicle().isEmpty()) {
            return false;
        }
        // Le joueur d'abord : demandé à chaque tick, et un engin vide n'a pas à lire sa définition.
        return assembly.seats().stream().map(Seat::name)
                .anyMatch(name -> assembly.occupant(name).filter(Player.class::isInstance).isPresent()
                        && driver(definition(assembly), name));
    }

    @Override
    public void unstretch(Id cause) {
        if (AxionBridge.stretches()) {
            scale(cause, null);
        }
    }

    /**
     * Pose ou retire ({@code null}) l'échelle d'une cause sur l'engin et ce qu'il traîne : AxionEngine juge un ensemble
     * attaché comme un tout, à la plus petite échelle de ses membres. Un engin d'un autre véhicule est laissé à sa
     * propre échelle.
     */
    private void scale(Id cause, @Nullable DistanceScale scale) {
        String name = cause.toString();
        List<Assembly> towed = scale == null || !assembly.isValid() ? List.of()
                : attached().stream().filter(other -> mark(other).isEmpty()).toList();
        Set<UUID> kept = towed.stream().map(Assembly::id).collect(Collectors.toSet());
        for (Assembly other : scaledWith.getOrDefault(cause, List.of())) {
            if (!kept.contains(other.id()) && other.isValid()) {
                other.clearDistanceScale(name);
            }
        }
        if (towed.isEmpty()) {
            scaledWith.remove(cause);
        } else {
            scaledWith.put(cause, towed);
        }
        if (!assembly.isValid()) {
            return;
        }
        if (scale == null) {
            assembly.clearDistanceScale(name);
        } else {
            assembly.setDistanceScale(scale, name);
            towed.forEach(other -> other.setDistanceScale(scale, name));
        }
    }

    /**
     * Le contact avec le sol que le véhicule lit lui-même ; pour tout autre engin (fusée, aéroglisseur qui n'est pas de
     * type véhicule), une boîte juste sous son emprise qui rencontre un bloc.
     */
    @Override
    @Temporary(until = "AxionEngine D5 (contact au sol de toute assembly)",
            reason = "AxionEngine only says if a vehicle is on the ground: the others are read by a box under their footprint")
    public boolean grounded() {
        Optional<VehicleControl> vehicle = assembly.vehicle();
        if (vehicle.isPresent()) {
            return vehicle.get().state().body().onGround();
        }
        Entity entity = assembly.entity();
        AABB footprint = entity.getBoundingBox();
        AABB below = new AABB(footprint.minX, footprint.minY - GROUND_REACH, footprint.minZ, footprint.maxX,
                footprint.minY + GROUND_SKIN, footprint.maxZ);
        return entity.level().getBlockCollisions(null, below).iterator().hasNext();
    }

    @Override
    public void setMotion(Vec3d velocity, Vec3d angularVelocity) {
        assembly.setLinearVelocity(vec(velocity));
        assembly.setAngularVelocity(vec(angularVelocity));
    }

    @Override
    public void applyImpulse(Vec3d impulse, Vec3d at) {
        if (!AxionBridge.impulses() || !impulse.isFinite() || !at.isFinite()) {
            return;
        }
        try {
            assembly.applyImpulse(vec(impulse), vec(at));
        } catch (UnsupportedOperationException e) {
            // Une assembly qui ne se pousse pas : rien à faire.
        }
    }

    @Override
    public List<Entity> carried() {
        return assembly.carried();
    }

    @Override
    public void moveTo(WorldPos at, boolean keepMotion) {
        WorldPos now = location();
        if (!at.dimension().equals(now.dimension())) {
            throw new IllegalArgumentException("the craft is in " + now.dimension() + ", not " + at.dimension());
        }
        // L'ensemble attaché bouge d'un seul bloc rigide : ce qui est debout dessus fait de même, et tourne avec lui quand
        // l'orientation change (autour de la place de l'engin qu'on déplace), au lieu d'être seulement translaté.
        Quat turn = at.orientation().multiply(now.orientation().conjugate());
        // Ceux qui sont debout dessus restent sur place quand AxionEngine le déplace : on les emmène. Il emmène aussi
        // tout ce qui lui est attaché, d'un seul bloc ; ceux qui sont debout sur ces engins-là, ou assis dedans, aussi.
        List<Assembly> hauled = attached();
        List<Entity> standing = new ArrayList<>(assembly.carried());
        hauled.forEach(other -> standing.addAll(other.carried()));
        SeatRules rules = AxionSeats.INSTANCE.rules;
        if (rules != null) {
            List<Entity> moved = new ArrayList<>(standing);
            assembly.seats().forEach(seat -> assembly.occupant(seat.name()).ifPresent(moved::add));
            hauled.forEach(other -> other.seats().forEach(seat -> other.occupant(seat.name()).ifPresent(moved::add)));
            rules.carriedAway(moved);
        }
        List<Vec3> arrivals = new ArrayList<>();
        for (Entity entity : standing) {
            Vec3d offset = new Vec3d(entity.getX(), entity.getY(), entity.getZ()).minus(now.position());
            arrivals.add(vec(at.position().plus(turn.rotate(offset))));
        }
        assembly.teleport(new Transform(vec(at.position()), rotation(at.orientation()), assembly.transform().scale()),
                !keepMotion);
        for (int i = 0; i < standing.size(); i++) {
            standing.get(i).teleportTo(arrivals.get(i).x, arrivals.get(i).y, arrivals.get(i).z);
        }
    }

    /** {@return le corps d'AxionEngine qui porte cette clé, s'il est chargé} */
    static Optional<PilotableBody> loose(UUID key) {
        return AxionApi.get().assemblies().byId(key).map(found -> new AxionBody(found, () -> null, to -> {
        }));
    }

    /** {@return ce que cet engin traîne sans être un véhicule du moteur} */
    List<Assembly> towed() {
        return assembly.isValid() ? attached().stream().filter(other -> other.isValid() && mark(other).isEmpty())
                .toList() : List.of();
    }

    /** Les autres engins qu'AxionEngine déplace avec celui-ci : tout ce qui lui est attaché, de proche en proche. */
    private List<Assembly> attached() {
        List<Assembly> found = new ArrayList<>(List.of(assembly));
        Set<UUID> known = new java.util.HashSet<>(Set.of(assembly.id()));
        for (int i = 0; i < found.size(); i++) {
            for (Attachments.Attachment each : found.get(i).attachments().list()) {
                each.other().flatMap(id -> AxionApi.get().assemblies().byId(id)).filter(one -> known.add(one.id()))
                        .ifPresent(found::add);
            }
        }
        return found.subList(1, found.size());
    }

    /**
     * Minecraft recopie l'engin dans l'autre monde : même identifiant, données, énergie et variables. Les passagers en
     * descendent et les attaches se perdent ; le moteur les fait descendre avant et les remet après.
     */
    @Override
    public boolean canChangeWorld(ServerLevel to, WorldPos at) {
        Entity entity = assembly.entity();
        return to != null && assembly.isValid() && !entity.isRemoved() && entity.level() != to;
    }

    @Override
    @Temporary(until = "AxionEngine M11",
            reason = "the assembly is copied by Minecraft; seats, attachments and velocities are restored by the engine")
    public Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        Entity entity = assembly.entity();
        // Les mods peuvent refuser, comme pour tout changement de monde.
        if (!ForgeHooks.onTravelToDimension(entity, to.dimension())) {
            return Optional.empty();
        }
        Vec3 place = vec(at.position());
        if (!entity.teleportTo(to, place.x, place.y, place.z, Set.of(), entity.getYRot(), entity.getXRot())) {
            return Optional.empty();
        }
        Entity copy = to.getEntity(entity.getUUID());
        return Optional.ofNullable(copy).flatMap(found -> AxionApi.get().assemblies().byEntity(found)).map(found -> {
            found.teleport(new Transform(place, rotation(at.orientation()), found.transform().scale()), true);
            return new AxionBody(found, pose, relocate);
        });
    }

    @Override
    public void hold(Id cause) {
        assembly.freeze(cause.toString());
    }

    @Override
    public void unhold(Id cause) {
        assembly.unfreeze(cause.toString());
    }

    @Override
    public List<BodySeat> seats() {
        Optional<DefinitionDescription> definition = definition(assembly);
        return assembly.seats().stream().map(Seat::name)
                .map(name -> BodySeat.of(name, driver(definition, name))).toList();
    }

    private boolean has(String seat) {
        return assembly.seats().stream().anyMatch(one -> one.name().equals(seat));
    }

    @Override
    public Optional<UUID> occupant(String seat) {
        return has(seat) ? assembly.occupant(seat).map(Entity::getUUID) : Optional.empty();
    }

    @Override
    public boolean sit(String seat, Entity entity) {
        return assembly.seat(seat, entity).seated();
    }

    @Override
    public void unseat(Entity entity) {
        for (Seat seat : assembly.seats()) {
            if (assembly.occupant(seat.name()).orElse(null) == entity) {
                assembly.eject(seat.name());
            }
        }
    }

    @Override
    public Optional<EnergyReading> energy() {
        List<EnergyReading.Store> stores = assembly.energy().stores().stream()
                .map(store -> EnergyReading.Store.of(store.name(),
                        store.carrier().map(ResourceLocation::toString).orElse(""), store.amount(), store.capacity()))
                .toList();
        return stores.isEmpty() ? Optional.empty() : Optional.of(() -> stores);
    }

    private Optional<EnergyStore> store(String name) {
        return assembly.energy().store(name);
    }

    @Override
    public double fillEnergy(String store, String carrier, double amount) {
        ResourceLocation type = carrier.isEmpty() ? null : new ResourceLocation(carrier);
        return store(store).map(found -> found.fill(type, amount)).orElse(0.0);
    }

    @Override
    public boolean setEnergy(String store, double amount) {
        Optional<EnergyStore> found = store(store);
        found.ifPresent(one -> one.set(amount));
        return found.isPresent();
    }

    @Override
    public boolean anchor(String socket, BlockPos block) {
        return AxionLinks.INSTANCE.quietly(() -> assembly.attachments()
                .anchor(socket, block.getX(), block.getY(), block.getZ())).status() == AttachResult.Status.ATTACHED;
    }

    @Override
    public boolean undock(String socket) {
        return AxionLinks.INSTANCE.quietly(() -> assembly.attachments().detach(socket));
    }

    @Override
    public DockResult dock(String socket, VesselBody other, String otherSocket) {
        Optional<Assembly> there = other.key().flatMap(key -> AxionApi.get().assemblies().byId(key));
        if (there.isEmpty() || there.get().entity().level() != assembly.entity().level()) {
            return there.isEmpty() ? DockResult.NO_BODY : DockResult.UNREACHABLE;
        }
        AttachResult result = AxionLinks.INSTANCE.quietly(
                () -> assembly.attachments().attach(socket, there.get(), otherSocket));
        if (result.status() != AttachResult.Status.ATTACHED) {
            EriniumSpace.LOGGER.debug("AxionEngine refused to attach {} to {}: {} ({})", socket, otherSocket,
                    result.status(), result.message());
        }
        return switch (result.status()) {
            case ATTACHED -> DockResult.DOCKED;
            case UNKNOWN_SOCKET -> DockResult.UNKNOWN_SOCKET;
            case INCOMPATIBLE -> DockResult.INCOMPATIBLE;
            case SOCKET_BUSY -> DockResult.SOCKET_BUSY;
            case UNREACHABLE -> DockResult.UNREACHABLE;
            default -> DockResult.REFUSED;
        };
    }

    @Override
    public List<BodyLink> links() {
        return assembly.attachments().list().stream().map(AxionBody::link).toList();
    }

    private static BodyLink link(Attachments.Attachment attached) {
        BodyLink.Builder link = BodyLink.builder(attached.socket()).otherBody(attached.other().orElse(null))
                .otherVessel(attached.other().flatMap(id -> AxionApi.get().assemblies().byId(id))
                        .flatMap(AxionBody::mark).orElse(null))
                .anchor(attached.anchor().map(at -> new BlockPos(at[0], at[1], at[2])).orElse(null));
        if (attached.otherSocket() != null) {
            link.otherSocket(attached.otherSocket());
        }
        return link.build();
    }
}
