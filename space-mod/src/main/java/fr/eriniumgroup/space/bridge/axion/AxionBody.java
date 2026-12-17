package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.Seat;
import dev.axion.api.assembly.Transform;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.DockResult;
import fr.eriniumgroup.space.api.vessels.EnergyReading;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Temporary;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Quat;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** Le corps d'un véhicule tenu par AxionEngine : une assembly. Fil du serveur. */
final class AxionBody implements PilotableBody {
    /** L'espace de noms des données que le moteur range sur l'engin : l'identifiant du véhicule. */
    private static final String MARK = "eriniumspace";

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
    public void moveTo(WorldPos at, boolean keepMotion) {
        WorldPos now = location();
        if (!at.dimension().equals(now.dimension())) {
            throw new IllegalArgumentException("the craft is in " + now.dimension() + ", not " + at.dimension());
        }
        Vec3 by = vec(at.position()).subtract(vec(now.position()));
        // Ceux qui sont debout dessus restent sur place quand AxionEngine le déplace : on les emmène.
        List<Entity> standing = assembly.carried();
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
    public List<String> seats() {
        return assembly.seats().stream().map(Seat::name).toList();
    }

    @Override
    public Optional<UUID> occupant(String seat) {
        return seats().contains(seat) ? assembly.occupant(seat).map(Entity::getUUID) : Optional.empty();
    }

    @Override
    public boolean sit(String seat, Entity entity) {
        return assembly.seat(seat, entity).seated();
    }

    @Override
    public void unseat(Entity entity) {
        for (String seat : seats()) {
            if (assembly.occupant(seat).orElse(null) == entity) {
                assembly.eject(seat);
            }
        }
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "energy reading is not written yet")
    public Optional<EnergyReading> energy() {
        return Optional.empty();
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public DockResult dock(String socket, PilotableBody other, String otherSocket) {
        return DockResult.REFUSED;
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public void undock(String socket) {
    }

    @Override
    @Temporary(until = "Erinium Space lot 2, tâche 8", reason = "docking by AxionEngine attachments is not written yet")
    public List<BodyLink> links() {
        return List.of();
    }
}
