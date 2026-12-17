package fr.eriniumgroup.space.api.storage;

import fr.eriniumgroup.space.core.Id;

/**
 * Des écritures qui atteignent le disque toutes ou aucune. Les changements demandés aux services du moteur pendant le
 * lot en font partie : « débiter puis créer » ne peut pas s'arrêter au milieu.
 *
 * <p><strong>Ce qui est défait quand le lot lève :</strong> les écritures dans les tables et les changements d'état du
 * moteur (véhicules, objets, régions, événements, zones, astres). <strong>Ce qui ne l'est pas :</strong> les événements
 * Forge déjà publiés (leurs auditeurs ont vu quelque chose qui n'aura pas eu lieu, et ne sont pas rappelés), ce qui a
 * été fait dans les mondes (blocs, entités, corps, passages), et la mémoire des mods. Ce qui a un effet hors du moteur
 * se fait donc après le lot. Un lot ouvert dans un lot en fait partie.
 */
public interface StorageBatch {

    /**
     * {@return une table, dont les écritures appartiennent au lot}
     *
     * @param id la table
     */
    SpaceTable table(Id id);
}
