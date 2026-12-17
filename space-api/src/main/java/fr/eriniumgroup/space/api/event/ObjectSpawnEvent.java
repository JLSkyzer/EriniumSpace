package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.objects.SpaceObject;
import net.minecraftforge.eventbus.api.Cancelable;

/** Un objet libre va apparaître. */
@Cancelable
public class ObjectSpawnEvent extends ObjectEvent {

    /**
     * Construit par le moteur.
     *
     * @param object l'objet
     */
    public ObjectSpawnEvent(SpaceObject object) {
        super(object);
    }
}
