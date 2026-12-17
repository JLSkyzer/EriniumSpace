package fr.eriniumgroup.space.core.storage;

import java.util.List;
import java.util.Map;

/**
 * Le support des données de l'espace : des fichiers par défaut, une base de données ou autre chose si un mod le
 * remplace. Le moteur garde les données en mémoire devant lui et écrit par lots.
 *
 * <p>Fil : les lectures viennent du fil du serveur, les écritures d'un fil du moteur ; l'implémentation doit supporter
 * les deux à la fois. Les erreurs se signalent par une exception, que le moteur journalise ; un lot refusé est gardé et
 * retenté.
 */
public interface StorageBackend extends AutoCloseable {

    /**
     * {@return tous les enregistrements d'un fragment, par clé ; vide s'il n'existe pas}
     *
     * @param table la table
     * @param shard le fragment
     * @throws java.io.UncheckedIOException si la lecture échoue
     */
    Map<String, byte[]> read(String table, String shard);

    /**
     * Applique toutes les écritures ou aucune, y compris si le processus s'arrête au milieu. Au retour elles sont
     * durables.
     *
     * @param transaction les écritures
     * @throws java.io.UncheckedIOException si l'écriture échoue
     */
    void commit(Transaction transaction);

    /**
     * {@return les tables qui contiennent au moins un enregistrement} Le moteur les parcourt pour convertir ou
     * transférer les données d'un support.
     *
     * @throws java.io.UncheckedIOException si la lecture échoue
     */
    List<String> tables();

    /**
     * {@return les fragments existants d'une table}
     *
     * @param table la table
     * @throws java.io.UncheckedIOException si la lecture échoue
     */
    List<String> shards(String table);

    /** Libère les ressources à l'arrêt du serveur, après la dernière écriture. Ne fait rien par défaut. */
    @Override
    default void close() {
    }
}
