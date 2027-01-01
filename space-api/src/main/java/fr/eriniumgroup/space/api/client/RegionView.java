package fr.eriniumgroup.space.api.client;

import fr.eriniumgroup.space.api.damage.Integrity;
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

    /**
     * {@return la forme grossière de ses blocs quand son type est {@code mirrored} ; vide sinon, ou tant que rien n'a
     * été relevé} Le premier octet est la puissance de deux qu'est le côté d'un cube en blocs ({@code 1 << octet}), puis
     * viennent, pour chaque cube occupé, trois {@code short} (poids fort d'abord) : sa position, en cubes, depuis le
     * centre de la première boîte. Relevée aux sauvegardes du jeu.
     */
    Optional<byte[]> miniature();

    /** {@return ses points à cet instant, recharge comprise ; vide si elle n'en a pas ou s'ils sont cachés} */
    default Optional<Integrity> integrity() {
        return Optional.empty();
    }
}
