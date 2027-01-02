package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

/**
 * Un corps qui en habille un autre : chaque méthode va à {@link #delegate()}, redéfinissez celles que vous changez
 * ({@code grounded}, {@code energy}, {@code canChangeWorld}…). C'est ce que rend d'ordinaire un
 * {@link PilotableBodyDecorator}. Le moteur reconnaît le corps du dessous : forces d'environnement et attaches d'un
 * engin AxionEngine continuent d'agir.
 */
public class ForwardingPilotableBody implements PilotableBody {
    private final PilotableBody delegate;

    /**
     * Habille ce corps.
     *
     * @param delegate le corps du dessous
     */
    public ForwardingPilotableBody(PilotableBody delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /** {@return le corps du dessous} */
    public final PilotableBody delegate() {
        return delegate;
    }

    @Override
    public WorldPos location() {
        return delegate.location();
    }

    @Override
    public Pose pose() {
        return delegate.pose();
    }

    @Override
    public void teleport(Pose pose) {
        delegate.teleport(pose);
    }

    @Override
    public void release() {
        delegate.release();
    }

    @Override
    public Optional<UUID> key() {
        return delegate.key();
    }

    @Override
    public boolean valid() {
        return delegate.valid();
    }

    @Override
    public boolean ready() {
        return delegate.ready();
    }

    @Override
    public boolean holds(Entity entity) {
        return delegate.holds(entity);
    }

    @Override
    public Vec3d velocity() {
        return delegate.velocity();
    }

    @Override
    public void applyImpulse(Vec3d impulse, Vec3d at) {
        delegate.applyImpulse(impulse, at);
    }

    @Override
    public Vec3d angularVelocity() {
        return delegate.angularVelocity();
    }

    @Override
    public OptionalDouble mass() {
        return delegate.mass();
    }

    @Override
    public double distanceFactor() {
        return delegate.distanceFactor();
    }

    @Override
    public void stretch(Id cause, double metresPerBlock, double near, double far) {
        delegate.stretch(cause, metresPerBlock, near, far);
    }

    @Override
    public void unstretch(Id cause) {
        delegate.unstretch(cause);
    }

    @Override
    public boolean loadAhead(int ticks) {
        return delegate.loadAhead(ticks);
    }

    @Override
    public void stopLoadingAhead() {
        delegate.stopLoadingAhead();
    }

    @Override
    public boolean loadsOwnPath() {
        return delegate.loadsOwnPath();
    }

    @Override
    public boolean grounded() {
        return delegate.grounded();
    }

    @Override
    public void setMotion(Vec3d velocity, Vec3d angularVelocity) {
        delegate.setMotion(velocity, angularVelocity);
    }

    @Override
    public void moveTo(WorldPos at, boolean keepMotion) {
        delegate.moveTo(at, keepMotion);
    }

    @Override
    public Collection<Entity> carried() {
        return delegate.carried();
    }

    @Override
    public boolean canChangeWorld(ServerLevel to, WorldPos at) {
        return delegate.canChangeWorld(to, at);
    }

    /** La copie arrivée est rendue nue : le moteur la redonne à ses décorateurs. */
    @Override
    public Optional<PilotableBody> changeWorld(ServerLevel to, WorldPos at) {
        return delegate.changeWorld(to, at);
    }

    @Override
    public void hold(Id cause) {
        delegate.hold(cause);
    }

    @Override
    public void unhold(Id cause) {
        delegate.unhold(cause);
    }

    @Override
    public List<BodySeat> seats() {
        return delegate.seats();
    }

    @Override
    public boolean impact(BodyImpact impact) {
        return delegate.impact(impact);
    }

    @Override
    public List<BodyPart> parts() {
        return delegate.parts();
    }

    @Override
    public boolean setPart(String name, double health) {
        return delegate.setPart(name, health);
    }

    @Override
    public Optional<BodyHit> raycast(Vec3d from, Vec3d to) {
        return delegate.raycast(from, to);
    }

    @Override
    public Optional<UUID> occupant(String seat) {
        return delegate.occupant(seat);
    }

    @Override
    public boolean sit(String seat, Entity entity) {
        return delegate.sit(seat, entity);
    }

    @Override
    public void unseat(Entity entity) {
        delegate.unseat(entity);
    }

    @Override
    public Optional<EnergyReading> energy() {
        return delegate.energy();
    }

    @Override
    public double fillEnergy(String store, String carrier, double amount) {
        return delegate.fillEnergy(store, carrier, amount);
    }

    @Override
    public boolean setEnergy(String store, double amount) {
        return delegate.setEnergy(store, amount);
    }

    @Override
    public DockResult dock(String socket, VesselBody other, String otherSocket) {
        return delegate.dock(socket, other, otherSocket);
    }

    @Override
    public boolean anchor(String socket, net.minecraft.core.BlockPos block) {
        return delegate.anchor(socket, block);
    }

    @Override
    public boolean undock(String socket) {
        return delegate.undock(socket);
    }

    @Override
    public List<BodyLink> links() {
        return delegate.links();
    }
}
