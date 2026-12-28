package fr.eriniumgroup.space.server.environment;

import fr.eriniumgroup.space.core.Id;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;

/**
 * Les réponses par bloc, gardées quelques ticks. Elles sont toutes oubliées ensemble : passé ce délai, ou dès que change
 * ce dont elles dépendent.
 *
 * @param <V> la réponse gardée
 */
public final class EnvironmentCache<V> {
    /** Au-delà, tout est oublié : la mémoire reste bornée quel que soit le nombre de blocs demandés dans un tick. */
    private static final int MOST = 8192;

    private record Key(Id dimension, BlockPos pos) {
    }

    private final Map<Key, V> entries = new HashMap<>();
    private Object stamp;
    private int since;

    /**
     * {@return la réponse gardée pour ce bloc, ou celle qu'on calcule}
     *
     * @param dimension le monde
     * @param pos       le bloc
     * @param tick      le tick du serveur
     * @param lifetime  les ticks pendant lesquels une réponse vaut
     * @param seen      ce dont les réponses dépendent ; s'il change, elles sont oubliées
     * @param compute   la réponse à calculer
     */
    public V get(Id dimension, BlockPos pos, int tick, int lifetime, Object seen, Supplier<V> compute) {
        if (!seen.equals(stamp) || tick - since >= lifetime || tick < since || entries.size() >= MOST) {
            entries.clear();
            stamp = seen;
            since = tick;
        }
        Key key = new Key(dimension, pos.immutable());
        V kept = entries.get(key);
        if (kept == null) {
            // Pas de computeIfAbsent : un fournisseur peut demander un autre bloc pendant qu'on calcule celui-ci.
            kept = compute.get();
            entries.put(key, kept);
        }
        return kept;
    }

    /** Oublie tout. */
    public void clear() {
        entries.clear();
    }
}
