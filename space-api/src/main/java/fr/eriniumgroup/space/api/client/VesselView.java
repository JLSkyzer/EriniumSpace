package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un véhicule vu du client. Le serveur peut en cacher des champs à ce joueur ({@code VisibilityFilter}). */
public interface VesselView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return son propriétaire, vide s'il n'en a pas ou s'il est caché} */
    Optional<Owner> owner();

    /** {@return son nom, vide s'il est caché} */
    Optional<Label> name();

    /** {@return ce qu'il fait, vide si c'est caché : il n'a alors pas de pose} */
    Optional<VesselState> state();

    /** {@return qui est à bord, vide aussi si c'est caché} */
    List<CrewMember> crew();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();

    /**
     * {@return ce que le type d'une attache a choisi d'envoyer à ce joueur, vide si rien}
     *
     * @param key l'identifiant de l'attache
     */
    Optional<CompoundTag> attachmentData(Id key);

    /** {@return ses points à cet instant, recharge comprise ; vide s'il n'en a pas ou s'ils sont cachés} */
    default Optional<Integrity> integrity() {
        return Optional.empty();
    }
}
