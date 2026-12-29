package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite rencontre une entité : joueur, créature, objet ou autre, hors spectateurs et blocs affichés des
 * météorites. Le moteur ne fait <b>aucun dégât</b> et ne la pousse pas : un mod le fait d'ici, et peut dévier la
 * météorite ({@link Meteor#setVelocity}). Une météorite ne rencontre une même entité qu'une fois. L'annuler la laisse
 * passer, même si {@code meteors.stopAtEntities} est vrai ; un écouteur qui lève aussi.
 */
@Cancelable
public class MeteorEntityHitEvent extends Event {
    private final Meteor meteor;
    private final ServerLevel level;
    private final Entity entity;
    private final Vec3d point;
    private boolean consumed;

    /**
     * Construit par le moteur.
     *
     * @param meteor   la météorite
     * @param level    le monde
     * @param entity   l'entité rencontrée
     * @param point    où elle la rencontre, sur son chemin
     * @param consumed si la météorite s'arrête là, selon {@code meteors.stopAtEntities}
     */
    public MeteorEntityHitEvent(Meteor meteor, ServerLevel level, Entity entity, Vec3d point, boolean consumed) {
        this.meteor = Objects.requireNonNull(meteor, "meteor");
        this.level = Objects.requireNonNull(level, "level");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.point = Objects.requireNonNull(point, "point");
        this.consumed = consumed;
    }

    /** {@return la météorite} */
    public Meteor meteor() {
        return meteor;
    }

    /** {@return le monde} */
    public ServerLevel level() {
        return level;
    }

    /** {@return l'entité rencontrée} */
    public Entity entity() {
        return entity;
    }

    /** {@return le point de la rencontre} */
    public Vec3d point() {
        return point;
    }

    /** {@return si la météorite s'arrête sur elle ; {@code meteors.stopAtEntities} par défaut} */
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
