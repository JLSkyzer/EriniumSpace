package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un événement spatial à un moment donné. Instantané. */
public interface SpaceEvent {

    /** Où en est un événement. */
    enum State {
        /** Prévu. */
        SCHEDULED,
        /** En cours. */
        ACTIVE,
        /** Terminé. */
        ENDED
    }

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return où il en est} */
    State state();

    /** {@return l'heure d'univers de son début} */
    double start();

    /** {@return l'heure d'univers de sa fin, {@link Double#POSITIVE_INFINITY} s'il dure} */
    double end();

    /**
     * {@return la date réelle à laquelle il a commencé sur ce serveur} Vide tant qu'il n'a pas commencé, et pour celui
     * qui a eu lieu entièrement pendant que le serveur était arrêté.
     */
    Optional<Instant> startedAt();

    /** {@return la date réelle de sa fin, vide dans les mêmes cas que {@link #startedAt}} */
    Optional<Instant> endedAt();

    /** {@return sa place, vide pour un événement qui n'en a pas} */
    Optional<Anchor> anchor();

    /** {@return une copie de ses données} */
    CompoundTag data();

    /** {@return la version sous laquelle ces données sont écrites} */
    int dataVersion();
}
