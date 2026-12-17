package fr.eriniumgroup.space.api.storage;

import fr.eriniumgroup.space.core.Id;

/**
 * Des écritures qui atteignent le disque toutes ou aucune. Les changements demandés aux services du moteur pendant le
 * lot en font partie : « débiter puis créer » ne peut pas s'arrêter au milieu.
 */
public interface StorageBatch {

    /**
     * {@return une table, dont les écritures appartiennent au lot}
     *
     * @param id la table
     */
    SpaceTable table(Id id);
}
