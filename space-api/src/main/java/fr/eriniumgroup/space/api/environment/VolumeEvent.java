package fr.eriniumgroup.space.api.environment;

import fr.eriniumgroup.space.api.zones.Zone;
import java.util.Objects;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * Ce qui arrive à un volume pressurisé. Posté sur le bus de Forge depuis le fil du serveur, après l'enregistrement du
 * changement ; non annulable. Un écouteur qui lève est journalisé.
 */
public class VolumeEvent extends Event {

    /** Ce qui est arrivé. */
    public enum Kind {
        /** Le volume vient d'être pressurisé. */
        SEALED,
        /** Un contrôle vient de le trouver percé, ou trop grand : sa pression tombe vers celle du dehors. */
        LEAKING,
        /** Un contrôle vient de le trouver de nouveau étanche : sa pression est rétablie. */
        RESTORED
    }

    private final ServerLevel level;
    private final Zone zone;
    private final Kind kind;

    /**
     * Construit par le moteur.
     *
     * @param level le monde du volume
     * @param zone  la zone du volume, telle qu'elle est après le changement
     * @param kind  ce qui est arrivé
     */
    public VolumeEvent(ServerLevel level, Zone zone, Kind kind) {
        this.level = Objects.requireNonNull(level, "level");
        this.zone = Objects.requireNonNull(zone, "zone");
        this.kind = Objects.requireNonNull(kind, "kind");
    }

    /** {@return le monde du volume} */
    public ServerLevel level() {
        return level;
    }

    /** {@return la zone du volume} */
    public Zone zone() {
        return zone;
    }

    /** {@return ce qui est arrivé} */
    public Kind kind() {
        return kind;
    }
}
