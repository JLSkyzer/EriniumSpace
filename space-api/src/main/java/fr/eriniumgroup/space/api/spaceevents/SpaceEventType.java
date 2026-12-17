package fr.eriniumgroup.space.api.spaceevents;

import fr.eriniumgroup.space.api.DataType;
import fr.eriniumgroup.space.core.bodies.Universe;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.Random;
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
     * @param universe l'univers
     * @param random   le hasard à employer
     */
    default Optional<Anchor> place(Universe universe, Random random) {
        return Optional.empty();
    }

    /**
     * {@return les données d'un nouvel événement}
     *
     * @param random le hasard à employer
     */
    default CompoundTag data(Random random) {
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
