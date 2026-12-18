package fr.eriniumgroup.space.gametest;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.vessels.BodyLink;
import fr.eriniumgroup.space.api.vessels.PilotableBody;
import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.api.vessels.VesselBodyProvider;
import fr.eriniumgroup.space.api.vessels.VesselType;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.bodies.StarSystem;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.SpacePos;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/**
 * Le corps d'un mod, sans AxionEngine : une simple place que les essais font avancer. Il doit passer par la même
 * logique de vol que les engins du moteur.
 */
final class TestDrone implements PilotableBody {
    static final Id TYPE = new Id(EriniumSpace.ID, "test_drone");
    /** Les mètres d'un de ses blocs. */
    static final double FACTOR = 10;
    static final Map<UUID, TestDrone> CRAFTS = new HashMap<>();

    WorldPos location;
    Vec3d velocity = Vec3d.ZERO;
    final Set<Id> holds = new LinkedHashSet<>();
    private boolean released;
    boolean grounded;
    final List<BodyLink> links = new ArrayList<>();

    private TestDrone(WorldPos at) {
        location = at;
    }

    /** Un tick de sa propre physique : en blocs, sa vitesse divisée par l'échelle. */
    void step() {
        if (holds.isEmpty()) {
            location = new WorldPos(location.dimension(), location.position().plus(velocity.scale(0.05 / FACTOR)),
                    location.orientation());
        }
    }

    static VesselType type() {
        return new VesselType() {
            @Override
            public Id id() {
                return TYPE;
            }

            @Override
            public boolean holdWhenUnattended(Vessel vessel) {
                return !vessel.data().contains("Alone");
            }
        };
    }

    static VesselBodyProvider provider() {
        return new VesselBodyProvider() {
            @Override
            public Id id() {
                return TYPE;
            }

            @Override
            public Optional<VesselBody> embody(Vessel vessel, ServerLevel level, WorldPos at) {
                return embodyInFlight(vessel, level, at).map(VesselBody.class::cast);
            }

            @Override
            public Optional<PilotableBody> embodyInFlight(Vessel vessel, ServerLevel level, WorldPos at) {
                if (!vessel.type().equals(TYPE)) {
                    return Optional.empty();
                }
                TestDrone craft = new TestDrone(at);
                CRAFTS.put(vessel.id(), craft);
                return Optional.of(craft);
            }
        };
    }

    /** Quitte le sol en montant d'autant, ou redescend. */
    void lift(double up) {
        grounded = false;
        location = new WorldPos(location.dimension(), location.position().plus(new Vec3d(0, up, 0)),
                location.orientation());
    }

    @Override
    public boolean grounded() {
        return grounded;
    }

    @Override
    public List<BodyLink> links() {
        return List.copyOf(links);
    }

    @Override
    public boolean undock(String socket) {
        return links.removeIf(link -> link.socket().equals(socket));
    }

    @Override
    public Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        location = at;
        return Optional.of(this);
    }

    @Override
    public WorldPos location() {
        return location;
    }

    @Override
    public Pose pose() {
        return Pose.at(SpacePos.origin(StarSystem.DEFAULT));
    }

    @Override
    public void teleport(Pose pose) {
    }

    @Override
    public void release() {
        released = true;
    }

    @Override
    public boolean valid() {
        return !released;
    }

    @Override
    public Vec3d velocity() {
        return velocity;
    }

    @Override
    public double distanceFactor() {
        return FACTOR;
    }

    @Override
    public void setMotion(Vec3d linear, Vec3d angular) {
        velocity = linear;
    }

    @Override
    public void moveTo(WorldPos at, boolean keepMotion) {
        location = at;
        if (!keepMotion) {
            velocity = Vec3d.ZERO;
        }
    }

    @Override
    public void hold(Id cause) {
        holds.add(cause);
    }

    @Override
    public void unhold(Id cause) {
        holds.remove(cause);
    }
}
