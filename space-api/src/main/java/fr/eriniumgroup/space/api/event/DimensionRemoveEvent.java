package fr.eriniumgroup.space.api.event;

import java.util.Objects;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un monde créé va être retiré par {@code DimensionService.remove}. Publié à la fin du tick, avant que le moteur ne
 * touche à rien : l'annuler refuse le retrait ({@code CANCELLED}). Un écouteur qui lève refuse aussi.
 */
@Cancelable
public class DimensionRemoveEvent extends Event {

    private final ResourceKey<Level> key;

    /**
     * Construit par le moteur.
     *
     * @param key la clé du monde
     */
    public DimensionRemoveEvent(ResourceKey<Level> key) {
        this.key = Objects.requireNonNull(key, "key");
    }

    /** {@return la clé du monde} */
    public ResourceKey<Level> key() {
        return key;
    }
}
