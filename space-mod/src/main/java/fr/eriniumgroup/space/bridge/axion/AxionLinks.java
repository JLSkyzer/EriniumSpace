package fr.eriniumgroup.space.bridge.axion;

import dev.axion.api.assembly.Assembly;
import dev.axion.api.assembly.InteractionListener;
import dev.axion.api.attach.AttachmentListener;
import fr.eriniumgroup.space.EriniumSpace;
import java.util.ArrayDeque;
import java.util.Optional;
import java.util.Queue;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * Les attaches d'AxionEngine. Il appelle au milieu d'un tick, et retire un écouteur qui lève : on note seulement, le
 * moteur lit la file à son tick. Ce que le moteur fait lui-même ({@link #quietly}) n'est pas noté. Fil du serveur.
 *
 * <p>Il juge aussi, avant qu'elles aient lieu, les attaches et les détaches que provoque un joueur par un geste, et
 * les attaches d'un autre mod : un geste ne passe pas là où {@code VesselService.dock} ne passerait pas.
 */
final class AxionLinks implements AttachmentListener, InteractionListener {
    static final AxionLinks INSTANCE = new AxionLinks();
    /** La clé de traduction que lit un joueur à qui l'on refuse de défaire ou de poser un amarrage : à traduire par le mod. */
    static final String NOT_ALLOWED = "eriniumspace.dock.not_allowed";

    private final Queue<Consumer<BodyChanges>> seen = new ArrayDeque<>();
    private boolean followed;
    @Nullable
    private LinkRules rules;
    /** Combien d'appels du moteur sont en cours : ce qu'ils posent ou défont, il le sait déjà. */
    private int quiet;
    /**
     * Le joueur dont le geste est en cours de jugement, l'engin sur lequel il a cliqué, et le tick du serveur : l'attache
     * qui en sort part de cet engin dans ce tick, et le geste fini ({@link #interacted}) ne vaut plus.
     */
    @Nullable
    private ServerPlayer actor;
    @Nullable
    private UUID actorAssembly;
    private int actorTick;

    /** Fait ce que le moteur demande à AxionEngine sans que cela lui soit redit. */
    <T> T quietly(Supplier<T> action) {
        quiet++;
        try {
            return action.get();
        } finally {
            quiet--;
        }
    }

    @Override
    public boolean allow(Assembly assembly, String socket, Optional<Assembly> other, String otherSocket, String kind) {
        // Ce que le service fait lui-même passe aussi par ses règles : elles savent quand c'est lui (pour ne pas se juger,
        // ou pour demander aux mods au bon moment).
        if (rules == null || other.isEmpty() || quiet > 0 && !rules.awaitsOwnAttach()) {
            return true;
        }
        boolean gesture = actor != null && actorTick == actor.server.getTickCount() && assembly.id().equals(actorAssembly);
        ServerPlayer by = gesture ? actor : null;
        if (gesture) {
            forgetActor();
        }
        try {
            return rules.mayAttach(AxionBody.mark(assembly), AxionBody.mark(other.get()), socket, otherSocket, by);
        } catch (RuntimeException e) {
            // Une autorisation qui échoue refuse.
            EriniumSpace.LOGGER.error("Could not judge an AxionEngine attachment: refused", e);
            return false;
        }
    }

    @Override
    public void attached(Assembly assembly, String socket, Optional<Assembly> other, String otherSocket, String kind) {
        if (assembly.id().equals(actorAssembly)) {
            forgetActor();
        }
        if (quiet == 0) {
            note(() -> {
                BodyChanges.End from = end(assembly, socket);
                BodyChanges.End to = other.map(one -> end(one, otherSocket)).orElse(null);
                seen.add(changes -> changes.linkMade(from, to));
            });
        }
    }

    @Override
    public void detached(Assembly assembly, String socket, Optional<Assembly> other, String otherSocket, String cause) {
        if (quiet == 0) {
            note(() -> {
                BodyChanges.End from = end(assembly, socket);
                BodyChanges.End to = other.map(one -> end(one, otherSocket)).orElse(null);
                seen.add(changes -> changes.linkEnded(from, to, cause));
            });
        }
    }

    @Override
    public String allow(Assembly assembly, String node, Player player, String action) {
        if (rules == null || !(player instanceof ServerPlayer by) || !action.equals("attach") && !action.equals("detach")) {
            return null;
        }
        try {
            Optional<UUID> vessel = AxionBody.mark(assembly);
            String refused = vessel.isPresent() ? rules.mayInteract(vessel.get(), by, action) : null;
            if (refused == null && action.equals("attach")) {
                actor = by;
                actorAssembly = assembly.id();
                actorTick = by.server.getTickCount();
            }
            return refused;
        } catch (RuntimeException e) {
            // Une autorisation qui échoue refuse.
            EriniumSpace.LOGGER.error("Could not judge an AxionEngine interaction: refused", e);
            return NOT_ALLOWED;
        }
    }

    /** Le geste est fini, avec ou sans attache : le joueur n'est plus à donner à personne. */
    @Override
    public void interacted(Assembly assembly, String node, Player player, String action) {
        forgetActor();
    }

    private void forgetActor() {
        actor = null;
        actorAssembly = null;
    }

    private static BodyChanges.End end(Assembly assembly, String socket) {
        Optional<UUID> vessel = Optional.empty();
        try {
            vessel = AxionBody.mark(assembly);
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.debug("No mark on a craft that is gone", e);
        }
        return new BodyChanges.End(assembly.id(), vessel, socket);
    }

    private void note(Runnable action) {
        try {
            if (followed) {
                action.run();
            }
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("Could not follow an AxionEngine attachment", e);
        }
    }

    void drain(BodyChanges changes) {
        for (Consumer<BodyChanges> next = seen.poll(); next != null; next = seen.poll()) {
            try {
                next.accept(changes);
            } catch (RuntimeException e) {
                EriniumSpace.LOGGER.error("Could not follow an AxionEngine attachment", e);
            }
        }
    }

    /** Commence ou cesse de noter ; ce qui n'a pas été lu est oublié. */
    void follow(boolean value) {
        followed = value;
        forgetActor();
        seen.clear();
    }

    /** Les règles du serveur en cours, {@code null} quand il n'y en a plus. */
    void rules(@Nullable LinkRules judge) {
        rules = judge;
    }

    @Nullable
    LinkRules rules() {
        return rules;
    }
}
