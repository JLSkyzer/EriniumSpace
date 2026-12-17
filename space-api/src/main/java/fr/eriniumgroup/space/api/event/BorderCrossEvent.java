package fr.eriniumgroup.space.api.event;

import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une entité passe le bord de la carte d'un astre et va ressortir ailleurs. Publié à partir du lot des planètes rondes.
 */
@Cancelable
public class BorderCrossEvent extends Event {

    private final Entity entity;
    private final ResourceKey<Level> from;
    private final BlockPos at;
    private ResourceKey<Level> level;
    private BlockPos target;

    /**
     * Construit par le moteur.
     *
     * @param entity l'entité
     * @param from   le monde de départ
     * @param at     l'endroit du franchissement
     * @param level  le monde d'arrivée prévu
     * @param target l'endroit d'arrivée prévu
     */
    public BorderCrossEvent(Entity entity, ResourceKey<Level> from, BlockPos at, ResourceKey<Level> level,
            BlockPos target) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.from = Objects.requireNonNull(from, "from");
        this.at = Objects.requireNonNull(at, "at");
        this.level = Objects.requireNonNull(level, "level");
        this.target = Objects.requireNonNull(target, "target");
    }

    /** {@return l'entité} */
    public Entity entity() {
        return entity;
    }

    /** {@return le monde de départ} */
    public ResourceKey<Level> from() {
        return from;
    }

    /** {@return l'endroit du franchissement} */
    public BlockPos at() {
        return at;
    }

    /** {@return le monde d'arrivée} */
    public ResourceKey<Level> level() {
        return level;
    }

    /** {@return l'endroit d'arrivée} */
    public BlockPos target() {
        return target;
    }

    /**
     * Change l'arrivée.
     *
     * @param world le monde
     * @param to    l'endroit
     */
    public void setTarget(ResourceKey<Level> world, BlockPos to) {
        level = Objects.requireNonNull(world, "world");
        target = Objects.requireNonNull(to, "to");
    }
}
