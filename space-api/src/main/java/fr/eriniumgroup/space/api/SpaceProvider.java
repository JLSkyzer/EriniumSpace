package fr.eriniumgroup.space.api;

import java.util.Optional;
import net.minecraft.server.MinecraftServer;

/** Ce que le moteur branche dans {@link SpaceApi}. Les mods n'ont pas à l'implémenter. */
@FunctionalInterface
public interface SpaceProvider {

    /**
     * {@return les services d'un serveur, vide si le moteur n'y tourne pas}
     *
     * @param server le serveur
     */
    Optional<SpaceService> service(MinecraftServer server);
}
