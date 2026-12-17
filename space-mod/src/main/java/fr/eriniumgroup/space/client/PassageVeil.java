package fr.eriniumgroup.space.client;

import net.minecraft.client.Minecraft;

/**
 * Ce qui cache un changement de monde. {@link WorldPassage} décide quand ; le voile décide à quoi cela ressemble
 * et à quoi cela sonne.
 */
public interface PassageVeil {
    /** Un passage est annoncé : le joueur est encore dans son monde de départ. */
    void begin(Minecraft mc);

    /** Le monde part maintenant : tout cacher sans attendre. */
    void cover();

    /** Le nouveau monde est en place. Le changement a coupé tous les sons. */
    void arrived(Minecraft mc);

    /** Le terrain d'arrivée est prêt : se retirer. */
    void reveal();

    /** Le passage n'aura pas lieu : se retirer d'où on en est. */
    void abort();

    /** Avance de {@code seconds} et dessine ; {@code false} quand il n'y a plus rien à montrer. */
    boolean render(Minecraft mc, double seconds);

    /** Couper net. */
    void stop();
}
