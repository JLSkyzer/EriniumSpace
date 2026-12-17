package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.bodies.RemovalPolicy;
import fr.eriniumgroup.space.core.bodies.Body;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/** Un astre va être retiré par le code, qu'il vienne du code ou d'un data pack. */
@Cancelable
public class BodyRemoveEvent extends Event {

    private final Body body;
    private RemovalPolicy policy;

    /**
     * Construit par le moteur.
     *
     * @param body   l'astre
     * @param policy que faire de ce qui en dépend
     */
    public BodyRemoveEvent(Body body, RemovalPolicy policy) {
        this.body = Objects.requireNonNull(body, "body");
        this.policy = Objects.requireNonNull(policy, "policy");
    }

    /** {@return l'astre} */
    public Body body() {
        return body;
    }

    /** {@return ce qu'on fera de ce qui en dépend} */
    public RemovalPolicy policy() {
        return policy;
    }

    /**
     * Change ce sort.
     *
     * @param value la politique
     */
    public void setPolicy(RemovalPolicy value) {
        policy = Objects.requireNonNull(value, "policy");
    }
}
