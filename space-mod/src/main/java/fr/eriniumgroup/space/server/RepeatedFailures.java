package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.core.internal.Throttle;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Le code de mod que le moteur interroge sans cesse : une loi, une destination, un profil, demandés pour chaque chose et
 * à chaque recherche. S'il lève, il lèvera encore : le journal le dit une fois par minute et par question, quel que soit
 * le nombre de choses. De n'importe quel fil.
 */
final class RepeatedFailures {
    /** Ce qu'attend le journal avant de redire la même panne, en millisecondes. */
    static final long PACE = 60_000;
    /** Une heure qui ne recule pas, contrairement à celle de la machine. */
    static final LongSupplier REAL_MILLIS = () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime());

    /** Par question, quand sa panne a été dite. Le nom d'une question ne contient que des types : il y en a peu. */
    private final Map<String, Throttle> said = new ConcurrentHashMap<>();
    private volatile LongSupplier millis = REAL_MILLIS;

    /**
     * Un serveur commence : rien n'a encore été dit.
     *
     * @param millis une heure réelle qui ne recule pas, en millisecondes
     */
    void restart(LongSupplier millis) {
        this.millis = millis;
        said.clear();
    }

    /** {@return si la panne de cette question est à dire maintenant} */
    boolean toSay(String what) {
        return said.computeIfAbsent(what, same -> new Throttle(PACE)).pass(millis.getAsLong());
    }
}
