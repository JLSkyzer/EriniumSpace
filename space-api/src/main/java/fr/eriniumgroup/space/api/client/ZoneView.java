package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.api.zones.ZoneShape;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Une zone vue du client. */
public interface ZoneView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return son propriétaire} */
    Optional<Owner> owner();

    /** {@return sa place} Autour de {@code Ref.level}, les décalages sont des blocs de ce monde. */
    Anchor anchor();

    /** {@return l'identifiant de la sorte de forme} */
    Id shapeType();

    /** {@return les paramètres de sa forme} */
    String shapeParams();

    /** {@return sa forme, quand le client en connaît la sorte et sait lire ses paramètres} */
    Optional<ZoneShape> shape();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();
}
