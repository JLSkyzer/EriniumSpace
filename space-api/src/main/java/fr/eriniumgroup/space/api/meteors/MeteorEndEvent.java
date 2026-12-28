package fr.eriniumgroup.space.api.meteors;

import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * Une météorite a fini son vol ({@link Meteor#state}). Son cratère, s'il y en a, se suit par {@link Meteor#craterJob}.
 * Un écouteur qui lève est journalisé.
 */
public class MeteorEndEvent extends Event {
    private final Meteor meteor;
    private final ServerLevel level;

    /**
     * Construit par le moteur.
     *
     * @param meteor la météorite
     * @param level  son monde
     */
    public MeteorEndEvent(Meteor meteor, ServerLevel level) {
        this.meteor = Objects.requireNonNull(meteor, "meteor");
        this.level = Objects.requireNonNull(level, "level");
    }

    /** {@return la météorite} */
    public Meteor meteor() {
        return meteor;
    }

    /** {@return son monde} */
    public ServerLevel level() {
        return level;
    }
}
