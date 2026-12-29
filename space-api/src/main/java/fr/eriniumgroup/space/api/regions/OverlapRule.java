package fr.eriniumgroup.space.api.regions;

import fr.eriniumgroup.space.core.Id;
import java.util.Optional;

/**
 * Dit si deux régions peuvent se chevaucher, avant leurs types : un mod qui assemble plusieurs autres (ou le sien avec
 * celui d'un autre) décide sans toucher à leurs types. Sans règle, ou quand aucune ne répond,
 * {@link RegionType#mayOverlap} des deux types doit dire oui.
 *
 * <p>Déclaré avec {@link fr.eriniumgroup.space.api.RegisterSpaceEvent#overlapRule}. Les règles sont interrogées dans
 * l'ordre de leur déclaration et la première qui répond l'emporte. Appelé depuis le fil du serveur ; une règle qui lève
 * ne répond pas.
 */
public interface OverlapRule {

    /** {@return l'identifiant de la règle, unique parmi les mods} */
    Id id();

    /**
     * {@return si ces deux régions peuvent se chevaucher ; vide pour laisser décider la suite}
     *
     * @param region la région demandée, ou dont la forme change
     * @param other  une région qu'elle toucherait
     */
    Optional<Boolean> mayOverlap(Region region, Region other);
}
