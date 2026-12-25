package fr.eriniumgroup.space.api.event;

import java.util.Objects;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un monde <b>neuf</b> va être créé par {@code DimensionService.create}. Publié à la fin du tick, avant que le moteur
 * n'écrive ou ne fasse quoi que ce soit : l'annuler refuse la création ({@code CANCELLED}). Un écouteur qui lève refuse
 * aussi.
 *
 * <p>Il n'est publié qu'une fois par monde créé : rouvrir un monde que le moteur a déjà (un {@code create} de la même
 * clé avec le même stem et la même graine, {@code DimensionService.load}, la reprise au démarrage) ne le publie pas. Un
 * monde retiré, dont la clé resservit, est de nouveau neuf.
 */
@Cancelable
public class DimensionCreateEvent extends Event {

    private final ResourceKey<Level> key;
    private final LevelStem stem;
    private final long seed;

    /**
     * Construit par le moteur.
     *
     * @param key  la clé du monde
     * @param stem son type et son générateur
     * @param seed sa graine
     */
    public DimensionCreateEvent(ResourceKey<Level> key, LevelStem stem, long seed) {
        this.key = Objects.requireNonNull(key, "key");
        this.stem = Objects.requireNonNull(stem, "stem");
        this.seed = seed;
    }

    /** {@return la clé du monde} */
    public ResourceKey<Level> key() {
        return key;
    }

    /** {@return son type de dimension et son générateur} */
    public LevelStem stem() {
        return stem;
    }

    /** {@return sa graine} */
    public long seed() {
        return seed;
    }
}
