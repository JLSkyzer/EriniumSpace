package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.Objects;
import net.minecraftforge.eventbus.api.Event;

/**
 * Ce qui arrive à une pose ou à un déplacement. Posté sur le bus de Forge, sur le fil du serveur. Un écouteur qui lève est
 * journalisé : il refuse (début), annule (avancement), ou n'est pas écouté (fin).
 */
public abstract class StructureEvent extends Event {
    /** Ce que le travail fait. */
    public enum Kind {
        /** Une pose. */
        PLACE,
        /** Un déplacement. */
        MOVE
    }

    private final StructureJob<?> job;
    private final Kind kind;
    private final Id dimension;
    private final Box box;

    /**
     * Construit par le moteur.
     *
     * @param job       le travail
     * @param kind      ce qu'il fait
     * @param dimension le monde de la cible
     * @param box       la zone que le travail écrit dans ce monde (la cible)
     */
    protected StructureEvent(StructureJob<?> job, Kind kind, Id dimension, Box box) {
        this.job = Objects.requireNonNull(job, "job");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.dimension = Objects.requireNonNull(dimension, "dimension");
        this.box = Objects.requireNonNull(box, "box");
    }

    /** {@return le travail ; son état est celui du moment de l'événement} */
    public StructureJob<?> job() {
        return job;
    }

    /** {@return ce que le travail fait} */
    public Kind kind() {
        return kind;
    }

    /** {@return le monde où le travail écrit} */
    public Id dimension() {
        return dimension;
    }

    /** {@return la zone où il écrit, bornes comprises (pour un déplacement, la cible)} */
    public Box box() {
        return box;
    }
}
