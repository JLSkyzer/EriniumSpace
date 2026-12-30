package fr.eriniumgroup.space.api.meteors;

import fr.eriniumgroup.space.api.structures.StructureJob;
import fr.eriniumgroup.space.api.structures.StructureResult;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Vec3d;
import java.util.Optional;
import java.util.UUID;

/**
 * Une météorite. Vivante : ses valeurs avancent avec elle, et restent celles de sa fin. Fil du serveur.
 */
public interface Meteor {
    /** Où elle en est. */
    enum State {
        /** En vol, pas encore dans un air ni sous le haut du monde. */
        ENTERING,
        /** En vol, dans un air ou sous le haut du monde. */
        FALLING,
        /** Elle a touché le sol ou un engin. */
        IMPACTED,
        /** Consumée par l'air avant d'arriver. */
        BURNED,
        /**
         * Perdue : arrivée sur un chunk non chargé (voir {@link MeteorSpec.UnloadedChunks}), sortie par le bas, trop
         * longue en vol, ou loi en panne.
         */
        ABANDONED,
        /** Annulée : par {@link Meteor#cancel}, un écouteur, ou la fermeture de son monde. */
        CANCELLED
    }

    /** {@return son identifiant} */
    UUID id();

    /** {@return la description reçue au lancement} */
    MeteorSpec spec();

    /** {@return son monde} */
    Id dimension();

    /** {@return sa position, en blocs} */
    Vec3d position();

    /** {@return sa vitesse, en mètres par seconde} */
    Vec3d velocity();

    /** {@return sa masse, en kg} */
    double mass();

    /** {@return son rayon, en mètres : il rétrécit avec la masse} */
    double radius();

    /** {@return où elle en est} */
    State state();

    /** {@return depuis combien de ticks elle vole} */
    long age();

    /**
     * {@return le nombre de places de son cratère que la protection lui a refusées : zones de régions, blocs
     * incassables, et, sauf {@code meteors.destroyBlockEntities}, blocs à données (coffres)}
     */
    int refusedCells();

    /** {@return la pose de son cratère, une fois commencée} Elle se suit et s'annule comme toute construction. */
    Optional<StructureJob<StructureResult>> craterJob();

    /** {@return pourquoi son cratère n'a pas pu être posé ; vide tant qu'il n'a pas été abandonné} */
    Optional<String> craterFailure();

    /**
     * {@return ce qui empêche son cratère : présent tant qu'il attend (retenté par le moteur) et après son abandon,
     * vide dès qu'il est posé} Annoncé par {@link MeteorCraterEvent}.
     */
    Optional<CraterProblem> craterProblem();

    /**
     * La déplace. Sans effet sur une météorite qui ne vole plus.
     *
     * @param position en blocs
     * @throws IllegalArgumentException si la position n'est pas finie
     */
    void setPosition(Vec3d position);

    /**
     * La dévie : sa loi part de cette vitesse au pas suivant. Appelée pendant qu'elle touche un engin ou une créature, elle
     * s'arrête à ce point et repart de là. Sans effet sur une météorite qui ne vole plus.
     *
     * @param velocity en mètres par seconde
     * @throws IllegalArgumentException si la vitesse n'est pas finie ou dépasse {@code meteors.maxSpeed}
     */
    void setVelocity(Vec3d velocity);

    /**
     * Change sa masse, et avec elle son rayon. Sans effet sur une météorite qui ne vole plus.
     *
     * @param mass en kg
     * @throws IllegalArgumentException si la masse n'est pas un nombre positif
     */
    void setMass(double mass);

    /**
     * Arrête son vol : {@link State#CANCELLED}. Son cratère en attente est abandonné ; un cratère déjà en cours de pose se
     * défait en annulant {@link #craterJob}. Sans effet sur une météorite finie sans cratère en attente.
     */
    void cancel();
}
