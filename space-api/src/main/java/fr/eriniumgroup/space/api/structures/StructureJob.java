package fr.eriniumgroup.space.api.structures;

import fr.eriniumgroup.space.core.Notice;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Un travail de construction qui s'étale sur plusieurs ticks : la capture d'une zone, la pose d'un plan et le
 * déplacement d'une zone. La zone du travail est verrouillée pour sa durée ({@link StructureService}). Fil du serveur.
 *
 * @param <T> ce que le travail rend quand il réussit
 */
public interface StructureJob<T> {
    /** Où en est un travail. */
    enum State {
        /** Accepté, pas encore commencé. */
        QUEUED,
        /** En cours. */
        RUNNING,
        /** Abandonné : ce qui a été fait est défait. */
        ROLLING_BACK,
        /** Fini, et son résultat est là. */
        DONE,
        /** Échoué : {@link StructureJob#failure()} dit pourquoi. */
        FAILED,
        /** Annulé par {@link StructureJob#cancel()}. */
        CANCELLED
    }

    /** {@return l'identifiant du travail} */
    UUID id();

    /** {@return où il en est} */
    State state();

    /** {@return l'avancement, de 0 à 1} */
    double progress();

    /** {@return pourquoi il a échoué ; vide tant qu'il n'a pas échoué} */
    Optional<Notice> failure();

    /**
     * {@return ce que le travail a noté en route : ce qu'il a laissé de côté (joueurs, entités qui ne s'écrivent pas…),
     * dans l'ordre} La liste ne se vide jamais ; elle est complète quand le travail est fini.
     */
    List<Notice> notes();

    /**
     * {@return le résultat} Il se complète sur le fil du serveur, à la fin du tick où le travail finit ; en cas d'échec
     * il se complète par une exception (la cause est {@link #failure()}), s'il est annulé il est annulé.
     */
    CompletableFuture<T> result();

    /**
     * Demande l'arrêt du travail. Un travail fini, échoué ou déjà annulé n'est pas changé. Un travail dont le fichier est en
     * cours d'écriture va jusqu'au bout. Une pose ou un déplacement qui a déjà écrit dans le monde passe à
     * {@link State#ROLLING_BACK} : tout ce qu'il a écrit est défait sur les ticks qui suivent, puis il est
     * {@link State#CANCELLED} ; une pose qui a fini d'écrire et force sa dernière marque n'est plus annulable.
     */
    void cancel();
}
