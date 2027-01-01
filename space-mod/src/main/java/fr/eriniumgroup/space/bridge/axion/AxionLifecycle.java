package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.AxionApi;
import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.AssemblyListener;
import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.core.coordinates.Pose;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import net.minecraft.world.entity.Entity;

/**
 * La vie des engins. AxionEngine appelle au milieu d'un chargement ou d'un retrait, et retire un écouteur qui lève :
 * on note seulement, le moteur lit la file à son tick. Fil du serveur.
 */
final class AxionLifecycle implements AssemblyListener {
    static final AxionLifecycle INSTANCE = new AxionLifecycle();

    private final Queue<Consumer<Reader>> seen = new ArrayDeque<>();
    /** Vrai tant qu'un serveur de l'espace lira la file : sinon rien n'est noté, elle grossirait sans fin. */
    private boolean followed;

    private record Reader(BodyChanges changes, Function<UUID, Pose> poses, BiConsumer<UUID, Pose> relocate) {
    }

    @Override
    public void added(Assembly assembly, Cause cause) {
        note(assembly, () -> {
            UUID key = assembly.id();
            WorldPos at = AxionBody.locate(assembly);
            boolean loaded = cause == Cause.LOADED;
            seen.add(reader -> {
                reader.changes().moved(key, at, loaded);
                // Sa marque est posée après son apparition : elle se lit maintenant.
                if (assembly.isValid()) {
                    Optional<UUID> vessel = AxionBody.mark(assembly);
                    reader.changes().appeared(
                            new AxionBody(assembly, () -> vessel.map(reader.poses()).orElse(null),
                                    pose -> vessel.ifPresent(id -> reader.relocate().accept(id, pose))), vessel, loaded);
                }
            });
        });
    }

    @Override
    public void removed(Assembly assembly, Cause cause) {
        note(assembly, () -> {
            UUID key = assembly.id();
            Entity leaving = assembly.entity();
            // Dite avant que l'engin soit rendu : sa place se lit encore, déchargement compris.
            WorldPos last = AxionBody.locate(assembly);
            // Passé dans un autre monde, il y est peut-être déjà : c'est cette place-là qui compte.
            boolean elsewhere = cause == Cause.LEFT_DIMENSION;
            seen.add(reader -> reader.changes().gone(key, leaving, elsewhere ? AxionApi.get().assemblies().byId(key)
                    .map(AxionBody::locate).orElse(last) : last, cause == Cause.DESTROYED));
        });
    }

    private void note(Assembly assembly, Runnable action) {
        try {
            if (followed && !assembly.entity().level().isClientSide()) {
                action.run();
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Could not follow an AxionEngine craft", e);
        }
    }

    void drain(BodyChanges changes, Function<UUID, Pose> poses, BiConsumer<UUID, Pose> relocate) {
        Reader reader = new Reader(changes, poses, relocate);
        for (Consumer<Reader> next = seen.poll(); next != null; next = seen.poll()) {
            try {
                next.accept(reader);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Could not follow an AxionEngine craft", e);
            }
        }
    }

    /** Commence ou cesse de noter ; ce qui n'a pas été lu est oublié. */
    void follow(boolean value) {
        followed = value;
        seen.clear();
    }
}
