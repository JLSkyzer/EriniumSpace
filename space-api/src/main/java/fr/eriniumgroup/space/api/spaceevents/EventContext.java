package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.Random;
import net.minecraft.server.MinecraftServer;

/** Ce qu'un type d'événement et les conditions reçoivent. Valable pendant l'appel seulement. */
public interface EventContext {

    /** {@return le serveur} */
    MinecraftServer server();

    /** {@return l'univers à cet instant} */
    Universe universe();

    /**
     * {@return l'heure d'univers, en secondes} Pour préparer un événement, celle de son début ; pendant qu'il dure et à
     * sa fin, celle de maintenant.
     */
    double time();

    /** {@return le hasard à employer} */
    Random random();

    /**
     * {@return {@code true} si cet événement rattrape un temps passé sans le moteur (serveur arrêté)} L'état du monde
     * est alors celui d'aujourd'hui, pas celui de {@link #time()} : ne pas y réagir comme à du présent.
     */
    boolean catchUp();

    /**
     * {@return la place de l'événement concerné} Vide tant qu'elle n'est pas préparée
     * ({@link SpaceEventType#place}), et pour un événement sans place.
     */
    default Optional<Anchor> anchor() {
        return Optional.empty();
    }
}
