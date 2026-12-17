package fr.eriniumgroup.space.api;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/** Le point d'entrée côté serveur. */
public final class SpaceApi {
    /** Augmente à chaque changement qui casse la compatibilité de cette API. */
    public static final int VERSION = 1;

    private static volatile SpaceProvider provider;

    private SpaceApi() {
    }

    /** {@return la version de l'API chargée, à comparer à celle contre laquelle on a compilé} */
    public static int version() {
        return VERSION;
    }

    /**
     * {@return les services de ce serveur, vide si le moteur dort ou si le serveur n'est pas démarré} Le moteur dort
     * tant qu'aucun mod n'enregistre rien et qu'aucun data pack ne déclare rien pour lui.
     *
     * @param server le serveur
     */
    public static Optional<SpaceService> of(MinecraftServer server) {
        Objects.requireNonNull(server, "server");
        SpaceProvider current = provider;
        return current == null ? Optional.empty() : current.service(server);
    }

    /**
     * {@return les services de ce serveur}
     *
     * @param server le serveur
     * @throws IllegalStateException si le moteur dort ou si le serveur n'est pas démarré
     */
    public static SpaceService require(MinecraftServer server) {
        return of(server).orElseThrow(() -> new IllegalStateException("Erinium Space is not running on this server"));
    }

    /**
     * Branche le moteur. Réservé à Erinium Space, une fois au chargement.
     *
     * @param engine le fournisseur des services
     * @throws IllegalStateException si un moteur est déjà branché
     */
    public static synchronized void install(SpaceProvider engine) {
        if (provider != null) {
            throw new IllegalStateException("a space engine is already installed");
        }
        provider = Objects.requireNonNull(engine, "engine");
    }
}
