package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.List;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/**
 * Une sorte d'événement spatial. Appelé depuis le fil du serveur.
 *
 * <p>Avant qu'un événement ne commence, sa place et ses données sont préparées, puis {@link #canStart} et
 * {@link #conditions} sont jugés, puis {@code SpaceEventStartEvent} est publié. Une condition fausse : l'événement
 * n'a pas lieu et compte dans {@link EventService#skippedByCondition} ; un déclenchement spontané revient à la période
 * suivante.
 */
public interface SpaceEventType extends DataType {

    /** {@return le temps moyen en secondes d'univers entre deux déclenchements spontanés, zéro pour aucun} */
    double interval();

    /** {@return la durée en secondes d'univers} */
    double duration();

    /**
     * {@return où un nouvel événement a lieu, vide s'il n'a pas de place}
     *
     * @param context le serveur, l'instant et le hasard
     */
    default Optional<Anchor> place(EventContext context) {
        return Optional.empty();
    }

    /**
     * {@return les données d'un nouvel événement}
     *
     * @param context le serveur, l'instant et le hasard
     */
    default CompoundTag data(EventContext context) {
        return new CompoundTag();
    }

    /**
     * {@return {@code true} si ce joueur doit connaître cet événement}
     *
     * @param player le joueur
     * @param event  l'événement
     */
    default boolean visibleTo(ServerPlayer player, SpaceEvent event) {
        return true;
    }

    /**
     * {@return ce que le client de ce joueur reçoit avec l'événement}
     *
     * @param player le joueur
     * @param event  l'événement
     */
    default CompoundTag clientData(ServerPlayer player, SpaceEvent event) {
        return new CompoundTag();
    }

    /**
     * {@return {@code true} si un nouvel événement peut commencer maintenant} Appelée avec la place préparée.
     *
     * @param context le serveur, l'instant et la place
     */
    default boolean canStart(EventContext context) {
        return true;
    }

    /** {@return ce qui doit tenir pour qu'un événement commence, en plus de {@link #canStart}} */
    default List<EventCondition> conditions() {
        return List.of();
    }

    /**
     * {@return ce qui doit tenir tant qu'un événement dure} Jugées toutes les {@code events.tickSeconds} secondes ; la
     * première fausse termine l'événement ({@link EndReason#CONDITION}). Un événement commencé avant le démarrage du
     * serveur n'est pas jugé pendant {@code events.restartGraceSeconds}, le temps que les joueurs reviennent.
     */
    default List<EventCondition> whileConditions() {
        return List.of();
    }

    /**
     * Appelée toutes les {@code events.tickSeconds} secondes pendant qu'un événement est en cours : ses conséquences.
     * Si elle lève, l'événement est terminé ({@link EndReason#ERROR}).
     *
     * @param context le serveur, l'instant, le hasard et la place
     * @param event   l'événement
     */
    default void onTick(EventContext context, SpaceEvent event) {
    }

    /**
     * {@return les événements qu'entraîne la fin de celui-ci} Appelée quand un événement en cours se termine, quelle
     * qu'en soit la raison (pas pour un programmé annulé, ni pour celui qui a eu lieu entièrement serveur arrêté).
     * La chaîne est bornée par {@code events.maxChainDepth}.
     *
     * @param context le serveur, l'instant, le hasard et la place
     * @param event   l'événement terminé
     * @param reason  pourquoi il s'est terminé
     */
    default List<EventChain> onEnd(EventContext context, SpaceEvent event, EndReason reason) {
        return List.of();
    }
}
