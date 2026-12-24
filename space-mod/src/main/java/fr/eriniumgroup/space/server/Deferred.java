package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import java.util.ArrayDeque;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Ce qui s'exécute à la fin du tick du serveur, jamais dans la pile de celui qui le demande : créer, décharger ou retirer
 * un monde pendant que Minecraft parcourt la liste de ses mondes la casserait (lot 3, fait 8). Fil du serveur seulement.
 *
 * <p>Ce qui est demandé pendant l'exécution (par un écouteur de futur, par exemple) attend le tick suivant : un travail ne
 * s'exécute jamais dans la pile d'un autre. Les demandes d'un même tick s'exécutent dans l'ordre où elles ont été faites.
 */
final class Deferred {
    private record Job(Runnable work, CompletableFuture<?> future) {
    }

    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private boolean closed;

    /**
     * Demande un travail pour la fin du tick.
     *
     * @return un futur qui s'achève avec son résultat, ou avec ce qu'il a levé ; annulé si le serveur s'arrête avant
     */
    <T> CompletableFuture<T> post(Supplier<T> work) {
        CompletableFuture<T> future = new CompletableFuture<>();
        if (closed) {
            future.cancel(false);
            return future;
        }
        queue.add(new Job(() -> {
            try {
                future.complete(work.get());
            } catch (RuntimeException | Error e) {
                future.completeExceptionally(e);
            }
        }, future));
        return future;
    }

    /** Exécute ce qui attendait au début de cet appel. */
    void run() {
        for (int waiting = queue.size(); waiting > 0 && !queue.isEmpty(); waiting--) {
            Job next = queue.poll();
            try {
                next.work().run();
            } catch (RuntimeException e) {
                // Un écouteur de futur qui lève ne doit ni arrêter les autres travaux ni faire tomber le serveur.
                EriniumSpace.LOGGER.error("A listener of a deferred result failed", e);
            }
        }
    }

    /** Le serveur s'arrête : plus rien ne s'exécutera, ce qui attend est annulé (un futur annulé le dit). */
    void close() {
        closed = true;
        queue.forEach(job -> job.future().cancel(false));
        queue.clear();
    }

    /** Le nombre de travaux en attente, pour les essais. */
    int pending() {
        return queue.size();
    }
}
