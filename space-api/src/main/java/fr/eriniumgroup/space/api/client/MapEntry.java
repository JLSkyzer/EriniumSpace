package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.vessels.Destination;
import java.util.Optional;
import net.minecraft.nbt.CompoundTag;

/** Une destination proposée pour un véhicule : ce qu'une carte montre. */
public interface MapEntry {

    /** {@return la destination, à donner à {@link ClientSpace#requestTravel}} */
    Destination destination();

    /** {@return son nom} */
    Label name();

    /** {@return sa place, pour la dessiner ; vide si elle n'en a pas} */
    Optional<Anchor> anchor();

    /** {@return la durée du trajet depuis la position actuelle, en secondes d'univers} */
    double duration();

    /** {@return ce que le type de destination a choisi d'envoyer} */
    CompoundTag data();
}
