package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.EnergyStore;
import dev.axion.api.assembly.Seat;
import dev.axion.api.assembly.SeatListener;
import dev.axion.api.assembly.Transform;
import dev.axion.api.content.DefinitionDescription;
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
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Le corps d'un véhicule tenu par AxionEngine : une assembly. Fil du serveur. */
final class AxionBody implements PilotableBody {
    /** L'espace de noms des données que le moteur range sur l'engin : l'identifiant du véhicule. */
    private static final String MARK = "eriniumspace";
    /** Un AxionEngine plus récent que l'épingle juge et dit lui-même un changement de siège dans le même engin. */
    private static final boolean JUDGES_SWITCHES = Arrays.stream(SeatListener.class.getMethods())
            .anyMatch(method -> method.getName().equals("allowSwitch"));

    private final Assembly assembly;
    private final Supplier<Pose> pose;

    AxionBody(Assembly assembly, Supplier<Pose> pose) {
        this.assembly = assembly;
        this.pose = pose;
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

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 6",
            reason = "a pose in space has no place in a world until flight zones exist: only its orientation is used")
    public void teleport(Pose to) {
        Transform now = assembly.transform();
        assembly.teleport(new Transform(now.position(), rotation(to.orientation()), now.scale()), false);
    }

    @Override
    public void release() {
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
    public double distanceFactor() {
        return assembly.distanceScale();
    }

    @Override
    public boolean grounded() {
        return assembly.vehicle().map(vehicle -> vehicle.state().body().onGround()).orElse(false);
    }

    @Override
    public void setMotion(Vec3d velocity, Vec3d angularVelocity) {
        assembly.setLinearVelocity(vec(velocity));
        assembly.setAngularVelocity(vec(angularVelocity));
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
        Vec3 by = vec(at.position()).subtract(vec(now.position()));
        // Ceux qui sont debout dessus restent sur place quand AxionEngine le déplace : on les emmène.
        List<Entity> standing = assembly.carried();
        SeatRules rules = AxionSeats.INSTANCE.rules;
        if (rules != null) {
            List<Entity> moved = new ArrayList<>(standing);
            assembly.seats().forEach(seat -> assembly.occupant(seat.name()).ifPresent(moved::add));
            rules.carriedAway(moved);
        }
        assembly.teleport(new Transform(vec(at.position()), rotation(at.orientation()), assembly.transform().scale()),
                !keepMotion);
        standing.forEach(entity -> entity.teleportTo(entity.getX() + by.x, entity.getY() + by.y,
                entity.getZ() + by.z));
    }

    @Override
    @Temporary(until = "AxionEngine M11", reason = "a craft cannot change world with its occupants yet")
    public Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        return Optional.empty();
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
        SeatRules rules = AxionSeats.INSTANCE.rules;
        if (rules == null || JUDGES_SWITCHES || entity.getVehicle() != assembly.entity() || !has(seat)) {
            return assembly.seat(seat, entity).seated();
        }
        // Déjà à bord, AxionEngine change de siège sans le dire à personne : les règles sont demandées ici.
        if (assembly.occupant(seat).orElse(null) == entity) {
            return true;
        }
        BodySeat wanted = seat(assembly, seat);
        if (rules.mayEnter(assembly.id(), wanted, entity) != null) {
            return false;
        }
        boolean seated = assembly.seat(seat, entity).seated();
        if (seated) {
            rules.entered(assembly.id(), wanted, entity);
        }
        return seated;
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
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public boolean undock(String socket) {
        return false;
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public DockResult dock(String socket, VesselBody other, String otherSocket) {
        return DockResult.REFUSED;
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public List<BodyLink> links() {
        return List.of();
    }
}
