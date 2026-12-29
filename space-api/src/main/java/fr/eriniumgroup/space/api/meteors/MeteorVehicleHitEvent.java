package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite touche un engin, à moins de {@code meteors.craftHitRadius} blocs de sa place. Le moteur ne fait <b>aucun
 * dégât</b> : il donne une impulsion à un corps pilotable ({@code PilotableBody.applyImpulse}), et un mod fait le reste
 * d'ici, qui peut aussi la dévier ({@link Meteor#setVelocity}, avec {@code consumed} à faux). L'annuler laisse passer la météorite sans rien faire à l'engin ; un écouteur qui lève aussi. Une météorite ne
 * touche un même engin qu'une fois.
 */
@Cancelable
public class MeteorVehicleHitEvent extends Event {
    private final Meteor meteor;
    private final ServerLevel level;
    private final UUID vessel;
    private final VesselBody body;
    private final Vec3d point;
    private Vec3d impulse;
    private boolean consumed = true;

    /**
     * Construit par le moteur.
     *
     * @param meteor  la météorite
     * @param level   le monde
     * @param vessel  le véhicule
     * @param body    son corps
     * @param point   où elle le touche, au plus près de son chemin
     * @param impulse l'impulsion, {@code masse × vitesse × meteors.impulseEfficiency}, en N·s
     */
    public MeteorVehicleHitEvent(Meteor meteor, ServerLevel level, UUID vessel, VesselBody body, Vec3d point,
            Vec3d impulse) {
        this.meteor = Objects.requireNonNull(meteor, "meteor");
        this.level = Objects.requireNonNull(level, "level");
        this.vessel = Objects.requireNonNull(vessel, "vessel");
        this.body = Objects.requireNonNull(body, "body");
        this.point = Objects.requireNonNull(point, "point");
        this.impulse = Objects.requireNonNull(impulse, "impulse");
    }

    /** {@return la météorite} */
    public Meteor meteor() {
        return meteor;
    }

    /** {@return le monde} */
    public ServerLevel level() {
        return level;
    }

    /** {@return le véhicule touché} */
    public UUID vessel() {
        return vessel;
    }

    /** {@return son corps} */
    public VesselBody body() {
        return body;
    }

    /** {@return le point du choc} */
    public Vec3d point() {
        return point;
    }

    /** {@return l'impulsion qui sera donnée} */
    public Vec3d impulse() {
        return impulse;
    }

    /**
     * Change l'impulsion.
     *
     * @param value en N·s
     */
    public void setImpulse(Vec3d value) {
        this.impulse = Objects.requireNonNull(value, "impulse");
    }

    /** {@return si la météorite s'arrête sur l'engin ; vrai par défaut} */
    public boolean consumed() {
        return consumed;
    }

    /**
     * Choisit si la météorite s'arrête là ({@link Meteor.State#IMPACTED}, sans cratère) ou continue son vol.
     *
     * @param value vrai pour l'arrêter
     */
    public void setConsumed(boolean value) {
        this.consumed = value;
    }
}
