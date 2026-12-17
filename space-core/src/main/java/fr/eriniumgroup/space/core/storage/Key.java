package fr.eriniumgroup.space.core.storage;

/**
 * Adresse d'un enregistrement.
 *
 * @param table la table
 * @param shard le fragment qui regroupe l'enregistrement avec ses voisins
 * @param id    la clé dans la table
 */
public record Key(String table, String shard, String id) {
}
