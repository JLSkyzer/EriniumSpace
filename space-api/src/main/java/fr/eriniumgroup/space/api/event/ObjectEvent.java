package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/** Ce qui arrive à un objet libre. */
public abstract class ObjectEvent extends Event {

    private final SpaceObject object;

    /**
     * Construit par le moteur.
     *
     * @param object l'objet
     */
    protected ObjectEvent(SpaceObject object) {
        this.object = Objects.requireNonNull(object, "object");
    }

    /** {@return l'objet} */
    public SpaceObject object() {
        return object;
    }
}
