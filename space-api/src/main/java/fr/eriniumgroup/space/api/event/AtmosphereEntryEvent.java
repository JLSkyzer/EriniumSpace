package fr.eriniumgroup.space.api.event;

import fr.eriniumgroup.space.api.vessels.Vessel;
import fr.eriniumgroup.space.core.bodies.Body;
import fr.eriniumgroup.space.core.bodies.Surface;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Un véhicule ou une entité arrive sur une surface. La position d'arrivée est employée telle quelle : le moteur ne la
 * corrige jamais selon le terrain.
 */
@Cancelable
public class AtmosphereEntryEvent extends Event {

    private final Body body;
    private final Surface surface;
    private final Vessel vessel;
    private final Entity entity;
    private ResourceKey<Level> level;
    private BlockPos arrival;

    /**
     * Construit par le moteur.
     *
     * @param body    l'astre
     * @param surface la surface
     * @param vessel  le véhicule, {@code null} pour une entité seule
     * @param entity  l'entité qui mène l'arrivée, {@code null} s'il n'y en a pas
     * @param level   le monde d'arrivée
     * @param arrival l'endroit d'arrivée proposé
     */
    public AtmosphereEntryEvent(Body body, Surface surface, @Nullable Vessel vessel, @Nullable Entity entity,
            ResourceKey<Level> level, BlockPos arrival) {
        this.body = Objects.requireNonNull(body, "body");
        this.surface = Objects.requireNonNull(surface, "surface");
        this.vessel = vessel;
        this.entity = entity;
        this.level = Objects.requireNonNull(level, "level");
        this.arrival = Objects.requireNonNull(arrival, "arrival");
    }

    /** {@return l'astre} */
    public Body body() {
        return body;
    }

    /** {@return la surface} */
    public Surface surface() {
        return surface;
    }

    /** {@return le véhicule, vide pour une entité seule} */
    public Optional<Vessel> vessel() {
        return Optional.ofNullable(vessel);
    }

    /** {@return l'entité qui mène l'arrivée} */
    public Optional<Entity> entity() {
        return Optional.ofNullable(entity);
    }

    /** {@return le monde d'arrivée} */
    public ResourceKey<Level> level() {
        return level;
    }

    /** {@return l'endroit d'arrivée} */
    public BlockPos arrival() {
        return arrival;
    }

    /**
     * Change l'arrivée : piste, balise, zone tirée au hasard.
     *
     * @param world le monde
     * @param at    l'endroit
     */
    public void setArrival(ResourceKey<Level> world, BlockPos at) {
        level = Objects.requireNonNull(world, "world");
        arrival = Objects.requireNonNull(at, "at");
    }
}
