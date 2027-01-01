package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.Label;
import fr.eriniumgroup.space.core.Owner;
import fr.eriniumgroup.space.core.motion.Ref;
import fr.eriniumgroup.space.core.vessels.CrewMember;
import fr.eriniumgroup.space.core.vessels.VesselState;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Un véhicule à un moment donné. Instantané : après un changement, redemandez-le au service. */
public interface Vessel {

    /** {@return son identifiant, stable pour toujours} */
    UUID id();

    /** {@return son type} */
    Id type();

    /** {@return son propriétaire, vide pour un véhicule sans propriétaire (PNJ, épave)} */
    Optional<Owner> owner();

    /** {@return son nom} */
    Label name();

    /** {@return ce qu'il fait} */
    VesselState state();

    /** {@return qui est à bord} */
    List<CrewMember> crew();

    /** {@return {@code true} s'il a été détruit, lui ou son corps : une épave, jusqu'à {@code VesselService.repair}} */
    default boolean wrecked() {
        return false;
    }

    /**
     * {@return {@code true} si son corps qui dure n'est pas là où il devrait être, sans qu'il ait été dit détruit} État
     * passager : le corps reparu, le véhicule le reprend. Constaté à sa place chargée, et connu tant que le serveur
     * tourne. {@code VesselService.repair} en redemande un neuf.
     */
    default boolean bodyMissing() {
        return false;
    }

    /**
     * {@return ce que son corps qui dure a dit de lui ({@link VesselBody#key}) ; vide s'il n'en a pas ou qu'il n'en dit
     * rien} Pour une épave, celui qu'elle a laissé dans le monde et que sa réparation reprendra.
     */
    default Optional<UUID> bodyKey() {
        return Optional.empty();
    }

    /** {@return une copie des données du type du véhicule} */
    CompoundTag data();

    /** {@return la version sous laquelle ces données sont écrites} */
    int dataVersion();

    /** {@return les identifiants des attaches, ceux de mods retirés compris} */
    Set<Id> attachmentKeys();

    /**
     * {@return une copie des données d'une attache, vide s'il n'en a pas}
     *
     * @param key l'identifiant de l'attache
     */
    Optional<CompoundTag> attachment(Id key);

    /**
     * {@return la version sous laquelle une attache est écrite, zéro s'il n'en a pas}
     *
     * @param key l'identifiant de l'attache
     */
    int attachmentVersion(Id key);

    /** {@return la référence de ce véhicule, pour ancrer quelque chose à lui ou demander sa pose} */
    default Ref ref() {
        return Ref.vessel(id());
    }
}
