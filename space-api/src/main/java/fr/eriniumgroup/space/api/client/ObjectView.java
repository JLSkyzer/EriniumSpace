package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.api.damage.Integrity;
import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un objet libre vu du client. */
public interface ObjectView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return sa place} */
    Anchor anchor();

    /** {@return son propriétaire} */
    Optional<Owner> owner();

    /** {@return son rayon en mètres, zéro pour un point} */
    double radius();

    /** {@return l'heure d'univers à laquelle il disparaît} */
    double expiresAt();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();

    /** {@return ses points à cet instant, recharge comprise ; vide s'il n'en a pas ou s'ils sont cachés} */
    default Optional<Integrity> integrity() {
        return Optional.empty();
    }
}
