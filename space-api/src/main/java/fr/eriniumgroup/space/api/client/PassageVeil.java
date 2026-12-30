package fr.eriniumgroup.space.api.client;

import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;

/**
 * Ce qui cache un changement de monde. Le moteur décide quand ; le voile décide à quoi cela ressemble et à quoi cela
 * sonne.
 */
public interface PassageVeil {

    /**
     * Un passage est annoncé : le joueur est encore dans son monde de départ.
     *
     * @param mc   le client
     * @param data ce que le serveur a joint au passage
     */
    void begin(Minecraft mc, CompoundTag data);

    /** Le monde part maintenant : tout cacher sans attendre. */
    void cover();

    /**
     * Le joueur est à l'arrivée. Un changement de monde a coupé tous les sons ; un passage à l'intérieur d'un même
     * monde n'en coupe aucun.
     *
     * @param mc le client
     */
    void arrived(Minecraft mc);

    /** Le terrain d'arrivée est prêt : se retirer. */
    void reveal();

    /** Le passage n'aura pas lieu : se retirer d'où on en est. */
    void abort();

    /**
     * {@return {@code false} quand il n'y a plus rien à montrer} Avance l'animation et la dessine.
     *
     * @param mc      le client
     * @param seconds le temps écoulé depuis le dernier appel
     */
    boolean render(Minecraft mc, double seconds);

    /** Couper net. */
    void stop();

    /**
     * {@return les secondes d'animation laissées, une fois le terrain d'arrivée prêt, à ce qui l'entoure avant de se
     * retirer}
     */
    default double settleSeconds() {
        return 0.35;
    }

    /** {@return les secondes d'attente du changement de monde annoncé avant d'abandonner le voile} */
    default double giveUpSeconds() {
        return 35;
    }

    /** {@return les secondes d'attente du terrain d'arrivée avant de montrer le monde quand même} */
    default double terrainTimeoutSeconds() {
        return 8;
    }

    /**
     * {@return les secondes au bout desquelles le voile est coupé quoi qu'il arrive} : le passage d'un serveur lent
     * (réglages {@code transit.timeoutSeconds}, {@code vessels.passageTimeoutSeconds}) peut en demander plus.
     */
    default double hardLimitSeconds() {
        return 60;
    }
}
