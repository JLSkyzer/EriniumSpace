package fr.eriniumgroup.space.api.meteors;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;

/**
 * Les météorites du serveur. Fil du serveur.
 *
 * <p>Une météorite en vol n'est <b>pas sauvegardée</b> : elle ne survit pas à un arrêt du serveur, ni à la fermeture de son
 * monde. Le cratère qu'elle a commencé, lui, est une pose de construction : fini ou défait par son journal.
 */
public interface MeteorService {

    /**
     * {@return la météorite lancée}
     *
     * @param level le monde
     * @param spec  ce qu'elle est
     * @throws IllegalArgumentException si sa description ne convient pas : bloc, particule ou ressource inconnus, loi
     *                                  inconnue, vitesse au-delà de {@code meteors.maxSpeed}
     * @throws fr.eriniumgroup.space.api.SpaceRefusedException {@code LIMIT_REACHED} si {@code meteors.maxActive} ou
     *                                  {@code meteors.maxPerChunkRadius} l'interdit ; {@code UNREACHABLE} si elle part sous
     *                                  le haut du monde dans un chunk non chargé sans l'attendre ni le charger
     *                                  ({@link MeteorSpec.UnloadedChunks}) ; {@code CANCELLED} si un écouteur de
     *                                  {@link MeteorSpawnEvent} l'a refusée
     */
    Meteor spawn(ServerLevel level, MeteorSpec spec);

    /** {@return les météorites en vol, de la plus ancienne à la plus récente} */
    Collection<Meteor> active();

    /** {@return les météorites arrivées dont le cratère attend encore ({@link Meteor#craterProblem})} */
    Collection<Meteor> awaitingCrater();

    /**
     * {@return la météorite de cet identifiant, en vol ou finie depuis peu} Les 64 dernières finies sont gardées, avec le
     * travail de leur cratère.
     *
     * @param id son identifiant
     */
    Optional<Meteor> get(UUID id);

    /**
     * {@return combien de météorites ont fini dans cet état depuis le démarrage du serveur}
     *
     * @param state l'état de fin ; un état en vol vaut zéro
     */
    long count(Meteor.State state);

    /** {@return le nombre de météorites en vol qu'on vient d'annuler} */
    int clear();
}
