package fr.eriniumgroup.space.api.storage;

import fr.eriniumgroup.space.core.storage.StorageBackend;
import java.nio.file.Path;
import net.minecraft.server.MinecraftServer;

/** Ouvre un support de stockage pour un monde. */
@FunctionalInterface
public interface StorageBackendFactory {

    /**
     * {@return le support de ce monde}
     *
     * @param server    le serveur
     * @param directory le dossier de l'espace dans le monde, que le support peut utiliser ou non
     * @throws java.io.UncheckedIOException si l'ouverture échoue : le serveur ne démarre pas avec des données vides
     */
    StorageBackend open(MinecraftServer server, Path directory);
}
