package fr.eriniumgroup.space.api.vessels;

import fr.eriniumgroup.space.core.Id;
import fr.eriniumgroup.space.core.coordinates.WorldPos;
import java.util.Optional;
import java.util.UUID;

/**
 * Un corps qui dure, resté dans un monde, et que plus aucun véhicule ne mène : voir {@link VesselService#leftBodies}.
 * Instantané : après un changement, redemandez-le au service. Des informations pourront s'y ajouter, toujours avec une valeur
 * par défaut.
 */
public interface LeftBody {

    /**
     * {@return ce par quoi il se reconnaît ({@link VesselBody#key}) ; s'il n'en disait rien, l'identifiant du véhicule qui
     * l'avait} Le même engin peut être là deux fois, dans deux mondes, après un arrêt brutal : c'est la clé et le monde
     * ensemble qui en désignent un.
     */
    UUID key();

    /** {@return où il a été vu pour la dernière fois} */
    WorldPos at();

    /**
     * {@return ce pour quoi le moteur l'immobilise, vide s'il est libre} {@code eriniumspace:duplicate} : un second exemplaire,
     * ou un engin dont on ne sait pas à qui il est ; {@code eriniumspace:replaced} : son véhicule en a reçu un autre. Il le
     * reste jusqu'à {@link VesselService#freeBody}, ou jusqu'à ce qu'un véhicule le prenne.
     */
    Optional<Id> heldBy();

    /**
     * {@return {@code true} s'il est là en ce moment} {@code false} : ses chunks ne sont pas chargés, ou il a disparu sans que
     * rien ne l'ait dit. D'un corps de mod que le moteur ne suit plus, c'est son fournisseur qui le dit
     * ({@link VesselBodyProvider#loaded}).
     */
    boolean loaded();
}
