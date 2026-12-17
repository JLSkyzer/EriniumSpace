package fr.eriniumgroup.space.api.client;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/** Le point d'entrée côté client. */
public final class SpaceClientApi {
    private static volatile Supplier<Optional<ClientSpace>> provider;

    private SpaceClientApi() {
    }

    /** {@return ce que le client sait, vide hors d'un monde dont le moteur est actif} */
    public static Optional<ClientSpace> get() {
        Supplier<Optional<ClientSpace>> current = provider;
        return current == null ? Optional.empty() : current.get();
    }

    /**
     * Branche le moteur. Réservé à Erinium Space, une fois au chargement.
     *
     * @param engine le fournisseur
     * @throws IllegalStateException si un moteur est déjà branché
     */
    public static synchronized void install(Supplier<Optional<ClientSpace>> engine) {
        if (provider != null) {
            throw new IllegalStateException("a space client is already installed");
        }
        provider = Objects.requireNonNull(engine, "engine");
    }
}
