package fr.eriniumgroup.space.api.settings;

import fr.eriniumgroup.space.core.Id;
import java.util.List;

/**
 * Les réglages du moteur, lus et posés en cours de partie. Un réglage posé par un mod passe avant le fichier du serveur
 * ; rien n'est écrit dans ce fichier ni sauvegardé : le mod le redit à chaque démarrage, ou le déclare une fois par
 * {@code RegisterSpaceEvent.setting}. Tout ce qu'un mod pose en cours de partie est oublié à l'arrêt du serveur.
 *
 * <p>Ce qui vaut pour un réglage en un lieu, du plus précis au plus général : la valeur du monde, celle de l'astre
 * ({@link BodySettings}), celle du serveur, puis le fichier. Seuls les réglages {@linkplain #byPlace par lieu} lisent
 * les deux premières.
 *
 * <p>Les valeurs : {@link Boolean}, {@link Integer}, {@link Double}, {@link String} ou liste de chaînes, selon le
 * réglage ; un choix parmi des noms ({@code AUTO}, {@code ON}…) s'écrit comme une chaîne.
 */
public interface SettingsService {

    /** {@return toutes les clés, dans l'ordre du fichier} */
    List<String> paths();

    /**
     * {@return vrai si ce réglage peut aussi valoir pour un monde ou un astre seulement}
     *
     * @param path la clé
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    boolean byPlace(String path);

    /**
     * {@return la valeur pour tout le serveur}
     *
     * @param path la clé
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    Object get(String path);

    /**
     * {@return la valeur qui vaut dans ce monde : la sienne, celle de l'astre à son origine, ou celle du serveur}
     *
     * @param path      la clé
     * @param dimension le monde
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    Object get(String path, Id dimension);

    /**
     * Pose une valeur pour tout le serveur.
     *
     * @param path  la clé
     * @param value la valeur
     * @throws IllegalArgumentException si la clé n'existe pas ou si la valeur ne lui convient pas
     */
    void set(String path, Object value);

    /**
     * Pose une valeur pour un seul monde.
     *
     * @param path      la clé, d'un réglage {@linkplain #byPlace par lieu}
     * @param dimension le monde
     * @param value     la valeur
     * @throws IllegalArgumentException si la clé n'existe pas, ne vaut pas par lieu, ou si la valeur ne lui convient pas
     */
    void set(String path, Id dimension, Object value);

    /**
     * Retire la valeur posée en cours de partie pour tout le serveur : la déclaration du mod, sinon le fichier, vaut de
     * nouveau.
     *
     * @param path la clé
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    void reset(String path);

    /**
     * Retire la valeur posée en cours de partie pour ce monde.
     *
     * @param path      la clé
     * @param dimension le monde
     * @throws IllegalArgumentException si la clé n'existe pas
     */
    void reset(String path, Id dimension);
}
