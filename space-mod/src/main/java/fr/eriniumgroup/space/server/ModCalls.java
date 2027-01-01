package fr.eriniumgroup.space.server;

import fr.eriniumgroup.space.EriniumSpace;
import fr.eriniumgroup.space.api.SpaceRefusedException;
import fr.eriniumgroup.space.core.internal.Refused;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.Event;

/**
 * Les appels au code des mods. Ce qui lève est journalisé et ne fait pas tomber le serveur ; une règle de droit, de
 * visibilité ou d'autorisation qui lève refuse.
 */
final class ModCalls {
    private ModCalls() {
    }

    static boolean allows(String what, BooleanSupplier rule) {
        try {
            return rule.getAsBoolean();
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("{} failed, refused", what, e);
            return false;
        }
    }

    static <T> T ask(String what, T otherwise, Supplier<T> question) {
        try {
            T answer = question.get();
            return answer == null ? otherwise : answer;
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("{} failed", what, e);
            return otherwise;
        }
    }

    /**
     * Comme {@link #ask}, pour une question posée sans cesse, à chaque chose ou à chaque recherche : sa panne est dite
     * une fois par minute.
     *
     * @param what la question, sans ce qui change d'une chose à l'autre
     */
    static <T> T askOften(String what, T otherwise, Supplier<T> question) {
        try {
            T answer = question.get();
            return answer == null ? otherwise : answer;
        } catch (RuntimeException e) {
            if (EriniumSpace.registrations().failures.toSay(what)) {
                EriniumSpace.LOGGER.error("{} failed (said once a minute, however often it is asked)", what, e);
            }
            return otherwise;
        }
    }

    /**
     * Publie un événement qui peut revenir sans cesse.
     *
     * @return faux si un auditeur l'annule, ou lève : sa panne est dite une fois par minute
     */
    static boolean postOften(Event event) {
        try {
            return !MinecraftForge.EVENT_BUS.post(event);
        } catch (RuntimeException e) {
            String name = event.getClass().getSimpleName();
            if (EriniumSpace.registrations().failures.toSay("a listener of " + name)) {
                EriniumSpace.LOGGER.error("A listener of {} failed (said once a minute)", name, e);
            }
            return false;
        }
    }

    static void tell(String what, Runnable action) {
        SpaceServer.guard(what, action);
    }

    /**
     * Publie un événement qui demande l'accord des mods.
     *
     * @throws SpaceRefusedException s'il est annulé, ou si un auditeur lève
     */
    static void publish(Event event) {
        if (!accepted(event)) {
            throw Convert.refused(Refused.Reason.CANCELLED,
                    event.getClass().getSimpleName() + " was cancelled by a mod");
        }
    }

    /**
     * {@return si personne n'a annulé} Un refus motivé qu'un auditeur reçoit en interrogeant l'événement (un trajet
     * impossible) remonte tel quel.
     */
    static boolean accepted(Event event) {
        try {
            return !MinecraftForge.EVENT_BUS.post(event);
        } catch (SpaceRefusedException e) {
            throw e;
        } catch (RuntimeException e) {
            EriniumSpace.LOGGER.error("A listener of {} failed", event.getClass().getSimpleName(), e);
            return !event.isCancelable();
        }
    }
}
