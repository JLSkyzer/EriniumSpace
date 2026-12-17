package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

/** Une sorte d'événement spatial. Appelé depuis le fil du serveur. */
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
}
