package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.coordinates.Box;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Une région vue du client. */
public interface RegionView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return sa dimension} */
    Id dimension();

    /** {@return ses boîtes} */
    List<Box> boxes();

    /** {@return son propriétaire} */
    Optional<Owner> owner();

    /** {@return son nom} */
    Label name();

    /** {@return sa place dans l'espace} */
    Optional<Anchor> anchor();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();
}
