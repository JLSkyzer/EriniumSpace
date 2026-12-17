package fr.eriniumgroup.space.api.objects;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Anchor;
import fr.eriniumgroup.space.core.motion.Ref;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un objet libre à un moment donné. Instantané : après un changement, redemandez-le au service. */
public interface SpaceObject {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return sa place} */
    Anchor anchor();

    /** {@return son propriétaire, vide s'il n'en a pas} */
    Optional<Owner> owner();

    /** {@return une copie des données du mod} */
    CompoundTag data();

    /** {@return la version sous laquelle ces données sont écrites} */
    int dataVersion();

    /** {@return l'heure d'univers à laquelle il disparaît, {@link Double#POSITIVE_INFINITY} s'il reste} */
    double expiresAt();

    /** {@return la référence de cet objet} */
    default Ref ref() {
        return Ref.object(id());
    }
}
