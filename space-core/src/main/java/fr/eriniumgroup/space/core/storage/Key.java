package fr.eriniumgroup.space.core.storage;

/** Adresse d'un enregistrement. Le {@code shard} est le fichier qui le regroupe avec ses voisins. */
public record Key(String table, String shard, String id) {
}
