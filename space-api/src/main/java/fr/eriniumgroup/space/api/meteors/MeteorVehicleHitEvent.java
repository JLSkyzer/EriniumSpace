package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.api.vessels.VesselBody;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite touche un engin : la forme que son profil déclare, sinon une boule de {@code meteors.craftHitRadius} blocs
 * autour de sa place. Tout le chemin que l'un et l'autre ont fait pendant le tick est regardé, et plusieurs engins sont
 * touchés du plus proche au plus lointain.
 *
 * <p>Le moteur lui donne ensuite une impulsion ({@code PilotableBody.applyImpulse}), puis les dégâts ({@link #damagePoints})
 * si {@code meteors.craftDamage} le veut. Un écouteur change l'une et les autres, et peut dévier la météorite
 * ({@link Meteor#setVelocity}, avec {@code consumed} à faux). L'annuler laisse passer la météorite sans rien faire à l'engin ;
 * un écouteur qui lève aussi. Une météorite ne touche un même engin qu'une fois.
 */
@Cancelable
public class MeteorVehicleHitEvent extends Event {
    private final Meteor meteor;
    private final ServerLevel level;
    private final UUID vessel;
    private final VesselBody body;
    private final Vec3d point;
    private final double energy;
    private Vec3d impulse;
    private double damagePoints;
    private boolean consumed = true;

    /**
     * Construit par le moteur.
     *
     * @param meteor  la météorite
     * @param level   le monde
     * @param vessel  le véhicule
     * @param body    son corps
     * @param point   où elle le touche
     * @param impulse l'impulsion, {@code masse × vitesse × meteors.impulseEfficiency}, en N·s
     * @param energy  l'énergie du choc, {@code ½ × masse × vitesse²}, en joules
     * @param damagePoints les points qu'il va perdre
     */
    public MeteorVehicleHitEvent(Meteor meteor, ServerLevel level, UUID vessel, VesselBody body, Vec3d point,
            Vec3d impulse, double energy, double damagePoints) {
        this.meteor = Objects.requireNonNull(meteor, "meteor");
        this.level = Objects.requireNonNull(level, "level");
        this.vessel = Objects.requireNonNull(vessel, "vessel");
        this.body = Objects.requireNonNull(body, "body");
        this.point = Objects.requireNonNull(point, "point");
        this.impulse = Objects.requireNonNull(impulse, "impulse");
        this.energy = energy;
        this.damagePoints = damagePoints;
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

    /** {@return le point du choc : sur la forme vraie de l'engin quand son corps sait la dire} */
    public Vec3d point() {
        return point;
    }

    /**
     * {@return l'impulsion qui sera donnée} La vitesse qui compte, pour elle comme pour l'énergie, est celle de la météorite
     * vue de l'engin : un engin rapide qui heurte une météorite immobile y prend autant.
     */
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

    /** {@return l'énergie du choc, en joules : {@code ½ × masse × vitesse²}, la vitesse étant celle vue de l'engin} */
    public double energy() {
        return energy;
    }

    /**
     * {@return les points que le véhicule va perdre} Par défaut, {@link #energy} en mégajoules × {@code
     * damage.pointsPerMegajoule}, ou zéro si {@code meteors.craftDamage} est faux. Les règles de dégâts
     * ({@code DamageRule}), {@code damage.multiplier} et {@code SpaceDamageEvent} passent encore après. Là où le mod a relié
     * ses composants aux pièces d'AxionEngine, c'est l'énergie du choc qu'AxionEngine reçoit, dans la même proportion : le
     * double des points par défaut vaut le double de l'énergie.
     */
    public double damagePoints() {
        return damagePoints;
    }

    /**
     * Change les points que le véhicule va perdre.
     *
     * @param value fini, zéro (aucun dégât) ou plus
     * @throws IllegalArgumentException si la valeur est négative ou n'est pas finie
     */
    public void setDamagePoints(double value) {
        if (!(value >= 0) || value == Double.POSITIVE_INFINITY) {
            throw new IllegalArgumentException("damage points must be finite, zero or more: " + value);
        }
        this.damagePoints = value;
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
