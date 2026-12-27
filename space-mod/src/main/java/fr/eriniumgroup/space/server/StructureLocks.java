package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.Box;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Les zones verrouillées par les travaux de construction en cours : tant qu'un travail est dans sa zone, rien n'y change
 * (la protection des régions refuse tout geste qui y tombe, d'un joueur, d'une machine ou d'un opérateur). Vide tant
 * qu'aucun travail n'est en cours. Fil du serveur seulement.
 */
public final class StructureLocks {
    private record Lock(UUID job, Id dimension, Box box, boolean writes) {
    }

    private final List<Lock> locks = new ArrayList<>();

    /**
     * Verrouille une zone pour la durée d'un travail.
     *
     * @param job       le travail
     * @param dimension le monde
     * @param box       la zone, bornes comprises
     */
    public void lock(UUID job, Id dimension, Box box) {
        lock(job, dimension, box, false);
    }

    /**
     * Verrouille une zone pour la durée d'un travail, en disant s'il y écrit.
     *
     * @param job       le travail
     * @param dimension le monde
     * @param box       la zone, bornes comprises
     * @param writes    vrai si le travail modifie la zone (pose, déplacement, retour arrière) : aucun autre travail n'y est
     *                  admis ; faux s'il ne fait que la lire (capture)
     */
    public void lock(UUID job, Id dimension, Box box, boolean writes) {
        locks.add(new Lock(job, dimension, box, writes));
    }

    /**
     * {@return vrai si un travail verrouille déjà une part de cette zone} Un travail qui écrit ne s'y admet pas ; un travail
     * qui lit seulement ne se heurte qu'à ceux qui écrivent.
     *
     * @param dimension le monde
     * @param box       la zone
     * @param writes    vrai si le travail qui la demande y écrit
     */
    public boolean conflicts(Id dimension, Box box, boolean writes) {
        for (Lock lock : locks) {
            if (lock.dimension.equals(dimension) && lock.box.intersects(box) && (writes || lock.writes)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Rend les zones d'un travail.
     *
     * @param job le travail
     */
    public void unlock(UUID job) {
        locks.removeIf(lock -> lock.job.equals(job));
    }

    /**
     * Rend les zones d'un travail dans un seul monde (une reprise qui a défait ce monde garde les autres).
     *
     * @param job       le travail
     * @param dimension le monde dont on rend les zones
     */
    public void unlock(UUID job, Id dimension) {
        locks.removeIf(lock -> lock.job.equals(job) && lock.dimension.equals(dimension));
    }

    /**
     * {@return vrai si un travail verrouille une zone de ce monde}
     *
     * @param dimension le monde
     */
    public boolean anyIn(Id dimension) {
        for (Lock lock : locks) {
            if (lock.dimension.equals(dimension)) {
                return true;
            }
        }
        return false;
    }

    /** {@return vrai si rien n'est verrouillé} */
    public boolean isEmpty() {
        return locks.isEmpty();
    }

    /**
     * {@return le travail qui verrouille ce bloc, s'il y en a un}
     *
     * @param dimension le monde
     * @param x         x du bloc
     * @param y         y du bloc
     * @param z         z du bloc
     */
    public Optional<UUID> at(Id dimension, int x, int y, int z) {
        for (Lock lock : locks) {
            if (lock.dimension.equals(dimension) && lock.box.contains(x, y, z)) {
                return Optional.of(lock.job);
            }
        }
        return Optional.empty();
    }

    /**
     * {@return vrai si ce bloc est dans une zone verrouillée}
     *
     * @param dimension le monde
     * @param x         x du bloc
     * @param y         y du bloc
     * @param z         z du bloc
     */
    public boolean locked(Id dimension, int x, int y, int z) {
        return !locks.isEmpty() && at(dimension, x, y, z).isPresent();
    }
}
