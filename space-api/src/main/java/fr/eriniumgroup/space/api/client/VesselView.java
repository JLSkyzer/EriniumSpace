package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un véhicule vu du client. */
public interface VesselView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return son propriétaire} */
    Optional<Owner> owner();

    /** {@return son nom} */
    Label name();

    /** {@return ce qu'il fait} */
    VesselState state();

    /** {@return qui est à bord} */
    List<CrewMember> crew();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();
}
