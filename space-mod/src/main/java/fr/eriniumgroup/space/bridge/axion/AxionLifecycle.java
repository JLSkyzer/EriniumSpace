package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.AssemblyListener;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * La vie des engins. AxionEngine appelle au milieu d'un chargement ou d'un retrait, et retire un écouteur qui lève :
 * on note seulement, le moteur lit la file à son tick. Fil du serveur.
 */
final class AxionLifecycle implements AssemblyListener {
    static final AxionLifecycle INSTANCE = new AxionLifecycle();

    private final Queue<Consumer<Reader>> seen = new ArrayDeque<>();

    private record Reader(BodyChanges changes, Function<UUID, Pose> poses) {
    }

    @Override
    public void added(Assembly assembly, Cause cause) {
        note(assembly, () -> seen.add(reader -> {
            // Sa marque est posée après son apparition : elle se lit maintenant.
            if (assembly.isValid()) {
                Optional<UUID> vessel = AxionBody.mark(assembly);
                reader.changes().appeared(
                        new AxionBody(assembly, () -> vessel.map(reader.poses()).orElse(null)), vessel);
            }
        }));
    }

    @Override
    public void removed(Assembly assembly, Cause cause) {
        note(assembly, () -> {
            UUID key = assembly.id();
            WorldPos last = AxionBody.locate(assembly);
            boolean destroyed = cause == Cause.DESTROYED;
            seen.add(reader -> reader.changes().gone(key, last, destroyed));
        });
    }

    private static void note(Assembly assembly, Runnable action) {
        try {
            if (!assembly.entity().level().isClientSide()) {
                action.run();
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Could not follow an AxionEngine craft", e);
        }
    }

    void drain(BodyChanges changes, Function<UUID, Pose> poses) {
        Reader reader = new Reader(changes, poses);
        for (Consumer<Reader> next = seen.poll(); next != null; next = seen.poll()) {
            try {
                next.accept(reader);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Could not follow an AxionEngine craft", e);
            }
        }
    }

    void clear() {
        seen.clear();
    }
}
