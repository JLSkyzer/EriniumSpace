package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.core.bodies.Universe;
import java.util.Random;
import net.minecraft.server.MinecraftServer;

/** Ce qu'un type d'événement reçoit pour en préparer un. Valable pendant l'appel seulement. */
public interface EventContext {

    /** {@return le serveur} */
    MinecraftServer server();

    /** {@return l'univers à cet instant} */
    Universe universe();

    /** {@return l'heure d'univers du début de l'événement préparé, en secondes} */
    double time();

    /** {@return le hasard à employer} */
    Random random();

    /**
     * {@return {@code true} si cet événement rattrape un temps passé sans le moteur (serveur arrêté)} L'état du monde
     * est alors celui d'aujourd'hui, pas celui de {@link #time()} : ne pas y réagir comme à du présent.
     */
    boolean catchUp();
}
