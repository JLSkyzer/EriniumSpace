package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.motion.Anchor;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un événement spatial vu du client. */
public interface EventView {

    /** {@return son identifiant} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return l'heure d'univers de son début} */
    double start();

    /** {@return l'heure d'univers de sa fin} */
    double end();

    /** {@return sa place} */
    Optional<Anchor> anchor();

    /** {@return ce que son type a choisi d'envoyer à ce joueur} */
    CompoundTag clientData();
}
